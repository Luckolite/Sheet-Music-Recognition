# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Crop the final DirectML decoder layers to the tile's affected output."""

import numpy as np

from ._onnx_segmentation import WINDOW, OnnxTileSegmentation, _open_session, _read_model
from .reader import _tile_edges, _tile_windows, tile_starts


CROP_MODEL_SHA256 = "6d88aeb6d47bdfd43071b222bb55323585d1c20ecce995ad60759df11a76ffc1"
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


def _crop_start(first, end):
    start = max(HALO, end - CORE)
    return start if start <= first and start + CORE + HALO <= WINDOW else None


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
        y, x = _crop_start(*ys), _crop_start(*xs)
        offsets = (y, x) if y is not None and x is not None else None
        jobs.append((index, tile, affected, offsets))
    return owners, jobs


class CroppedDirectMlSegmentation(OnnxTileSegmentation):
    """Use the checked crop for large pages and retain the stock DirectML decoder."""

    def __init__(self, model_path, *, directml_adapter, guarded_model, crop_model):
        super().__init__(model_path, directml_adapter=directml_adapter, guarded_model=guarded_model)
        self._crop_path = crop_model
        self._adapter = directml_adapter
        self._crop = None

    def _predict(self, gray):
        if self._crop_path is not None and min(gray.shape) >= WINDOW:
            if len(tile_starts(gray.shape[0])) * len(tile_starts(gray.shape[1])) >= MIN_CROP_TILES:
                owners, jobs = _tile_plan(gray)
                if sum(job[3] is not None for job in jobs) >= MIN_CROP_TILES:
                    cropped = self._try_crop(gray, owners, jobs)
                    if cropped is not None:
                        return cropped
        return super()._predict(gray)

    def _try_crop(self, gray, owners, jobs):
        # GPU memory pressure, unavailable crop artifacts, and runtime shape failures
        # leave the existing full-tile path available for this worker.
        try:
            if self._crop is None:
                model = _read_model(self._crop_path, CROP_MODEL_SHA256)
                tensor = np.full((1, 3, WINDOW, WINDOW), 255, dtype=np.float32)
                full, name = self._gpu
                white, flags = full.run(None, {name: tensor})
                if white.any() or flags.any() or self._cpu_prediction(tensor).any():
                    raise ValueError("Stock white tile is not provably background")
                self._crop = _open_session(self._ort, model, self._threads, self._adapter, crop=CORE)
            return self._predict_crop(gray, owners, jobs)
        except Exception:
            self._crop_path = None
            self._crop = None
            return None

    def _predict_crop(self, gray, owners, jobs):
        labels = np.zeros_like(gray)
        tensor = np.full((1, 3, WINDOW, WINDOW), 255, dtype=np.float32)
        full, name = self._gpu
        core, core_name = self._crop
        indices = np.arange(-HALO, CORE + HALO, dtype=np.int64)
        for index, tile, affected, offsets in jobs:
            tensor[0] = gray[tile]
            if offsets is None:
                model, feed = full, {name: tensor}
                area = (slice(None), slice(None))
                size = WINDOW
            else:
                y, x = offsets
                model = core
                feed = {core_name: tensor, "crop.y": indices + y, "crop.x": indices + x}
                area = (slice(y, y + CORE), slice(x, x + CORE))
                size = CORE
            local = np.zeros((WINDOW, WINDOW), dtype=np.bool_)
            local[affected] = owners[tile][affected] == index
            owned = local[area]
            raw, flags = model.run(None, feed)
            if raw.shape != (1, size, size) or raw.dtype != np.int64 or raw.min() < 0 or raw.max() > 5:
                raise ValueError("Unexpected ONNX segmentation labels")
            if flags.shape != (1, 1, size, size) or flags.dtype != np.bool_:
                raise ValueError("Unexpected ONNX segmentation ambiguity flags")
            prediction = raw[0]
            if np.any(flags[0, 0], where=owned):
                prediction = self._cpu_prediction(tensor)[area]
            np.copyto(labels[tile][area], prediction, where=owned, casting="unsafe")
        return labels
