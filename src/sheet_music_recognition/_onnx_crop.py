# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Crop the final DirectML decoder layers to the tile's affected output."""

import numpy as np

from ._onnx_segmentation import WINDOW, OnnxTileSegmentation, _open_session, _read_model
from .reader import _tile_edges, _tile_windows, tile_starts


CROP_MODEL_SHA256 = "7cad41c135dfeb88db14465cae8c5b6e15476aff8f9da9b068f44280efc562ba"
CORE = 192
HALO = 2
MIN_CROP_TILES = 32


def _span(occupied):
    indices = np.flatnonzero(occupied)
    if not indices.size:
        return None
    return int(indices[0]), int(indices[-1]) + 1


def _affected(plane):
    ink = plane != 255
    rows = _span(ink.any(axis=1))
    if rows is None:
        return None
    columns = _span(ink.any(axis=0))
    # A stock v3 output group starting at p reads at most p-78 through p+85.
    return tuple(slice(max(0, 8 * ((first - 85 + 7) // 8)),
                       min(WINDOW, 8 * ((end - 1 + 78) // 8 + 1)))
                 for first, end in (rows, columns))


def _windows(first, end):
    if end - first <= CORE:
        start = max(0, end - CORE)
        return ((start, slice(first, end)),)
    return ((0, slice(first, CORE)), (WINDOW - CORE, slice(CORE, end)))

def _tile_plan(gray):
    height, width = gray.shape
    rows = [slice(at, at + WINDOW) for at in tile_starts(height)]
    columns = [slice(at, at + WINDOW) for at in tile_starts(width)]
    tiles = list(_tile_windows(height, width, _tile_edges(), rows, columns))
    # Later tiles win ties in the stock row-major stitch.
    owners = np.empty(gray.shape, dtype=np.int16)
    for index, (tile, eligible) in enumerate(tiles):
        np.copyto(owners[tile], index, where=eligible)
    jobs = []
    for index, (tile, _) in enumerate(tiles):
        affected = _affected(gray[tile])
        if affected is None:
            continue
        owned = owners[tile][affected] == index
        ys = _span(owned.any(axis=1))
        if ys is None:
            continue
        xs = _span(owned.any(axis=0))
        ys = tuple(v + affected[0].start for v in ys)
        xs = tuple(v + affected[1].start for v in xs)
        jobs.append((index, tile, affected, _windows(*ys), _windows(*xs)))
    return owners, jobs


class CroppedDirectMlSegmentation(OnnxTileSegmentation):
    """Use one cropped GPU graph on large pages, with a stock fallback."""

    def __init__(self, model_path, *, directml_adapter, guarded_model, crop_model):
        super().__init__(model_path, directml_adapter=directml_adapter, guarded_model=guarded_model,
                         _defer_guarded=True)
        self._crop_path = crop_model
        self._crop = None
        self._indices = np.arange(-HALO, CORE + HALO, dtype=np.int64)

    def _predict(self, gray):
        if self._crop_path is not None and min(gray.shape) >= WINDOW:
            rows, columns = (tile_starts(length) for length in gray.shape)
            if len(rows) * len(columns) >= MIN_CROP_TILES:
                owners, jobs = _tile_plan(gray)
                if sum(len(ys) == len(xs) == 1 for _, _, _, ys, xs in jobs) >= MIN_CROP_TILES:
                    cropped = self._try_crop(gray, owners, jobs)
                    if cropped is not None:
                        return cropped
        # A short page or runtime failure retires the crop for this worker.
        # The stock GPU session is only opened after dropping the cropped one.
        self._crop_path = None
        self._crop = None
        return super()._predict(gray)

    def _try_crop(self, gray, owners, jobs):
        try:
            if self._crop is None:
                model = _read_model(self._crop_path, CROP_MODEL_SHA256)
                self._crop = _open_session(self._ort, model, self._threads, self._adapter, crop=CORE)
                white = np.full((1, 3, WINDOW, WINDOW), 255, dtype=np.float32)
                if self._cpu_prediction(white).any():
                    return None
                for y in (0, WINDOW - CORE):
                    for x in (0, WINDOW - CORE):
                        labels, flags = self._run_crop(white, y, x)
                        if labels.any() or flags.any():
                            return None
            return self._predict_crop(gray, owners, jobs)
        except Exception:
            # Unsupported GPU operations or an absent/corrupt crop asset may
            # be recovered by reprocessing the whole page with the full graph.
            return None

    def _run_crop(self, tensor, y, x):
        core, name = self._crop
        ys, xs = self._indices + y, self._indices + x
        inside = ((ys[:, None] >= 0) & (ys[:, None] < WINDOW)
                  & (xs[None, :] >= 0) & (xs[None, :] < WINDOW))
        raw, flags = core.run(None, {
            name: tensor,
            "crop.y": ys.clip(0, WINDOW - 1),
            "crop.x": xs.clip(0, WINDOW - 1),
            "crop.inside": inside[None, None],
        })
        if raw.shape != (1, CORE, CORE) or raw.dtype != np.int64 or raw.min() < 0 or raw.max() > 5:
            raise ValueError("Unexpected ONNX segmentation labels")
        if flags.shape != (1, 1, CORE, CORE) or flags.dtype != np.bool_:
            raise ValueError("Unexpected ONNX segmentation ambiguity flags")
        return raw[0], flags[0, 0]

    def _paint_tile(self, tensor, labels, owned, windows_y, windows_x):
        for y, rows in windows_y:
            for x, columns in windows_x:
                area = rows, columns
                mask = owned[area]
                if not mask.any():
                    continue
                local = (slice(rows.start - y, rows.stop - y),
                         slice(columns.start - x, columns.stop - x))
                result, flags = self._run_crop(tensor, y, x)
                if np.any(flags[local], where=mask):
                    return False
                np.copyto(labels[area], result[local], where=mask, casting="unsafe")
        return True

    def _predict_crop(self, gray, owners, jobs):
        labels = np.zeros_like(gray)
        tensor = np.empty((1, 3, WINDOW, WINDOW), dtype=np.float32)
        for index, tile, affected, windows_y, windows_x in jobs:
            tensor[0] = gray[tile]
            owned = np.zeros((WINDOW, WINDOW), dtype=np.bool_)
            owned[affected] = owners[tile][affected] == index
            if not self._paint_tile(tensor, labels[tile], owned, windows_y, windows_x):
                np.copyto(labels[tile], self._cpu_prediction(tensor), where=owned, casting="unsafe")
        return labels
