# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
"""Crop the final DirectML decoder layers to the tile's affected output."""

import hashlib
from threading import Event

import numpy as np

from ._onnx_segmentation import WINDOW, OnnxTileSegmentation, _label_plane, _open_session, _read_model
from ._tile_plan import tile_edges as _tile_edges, tile_windows as _tile_windows, tile_starts


CROP_MODEL_SHA256 = "7cad41c135dfeb88db14465cae8c5b6e15476aff8f9da9b068f44280efc562ba"
COMPARISON_CROP_MODEL_SHA256 = "a3c7bf28c7d2201bdbecafac466defe8c96678a739eb3b2d8a92bee9bcbebd51"
PHASE_CROP_MODEL_SHA256 = "6e1d137e32c9cb1d3f6bc202229af1a45403efe3373b51dbda45dd447b17a233"
FIXED_CROP_MODEL_SHA256 = "7e149f91199f5b9e18c803c2ac6eb2156e3386838851da74b8d10eef6423c1eb"
CORE = 192
HALO = 2
FIXED_ORIGIN = 64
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


def _fixed_window(windows):
    if len(windows) == 1:
        _, extent = windows[0]
        if FIXED_ORIGIN <= extent.start and extent.stop <= FIXED_ORIGIN + CORE:
            return ((FIXED_ORIGIN, extent),)
    return ()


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


class _CpuRetry:
    """One stock tile running on the existing CPU session's workers."""

    def __init__(self, session, name, tensor, labels, owned):
        self.tensor = tensor.copy()
        self._labels = labels
        self._owned = owned.copy()
        self._finished = Event()
        session.run_async(None, {name: self.tensor}, self._complete, None)

    def _complete(self, outputs, _, error):
        self._outputs = outputs
        self._error = error
        self._finished.set()

    def paint(self, predict_cpu):
        self._finished.wait()
        if self._error:
            result = predict_cpu(self.tensor)
        else:
            raw, = self._outputs
            result = _label_plane(raw)
        np.copyto(self._labels, result, where=self._owned, casting="unsafe")

    def wait(self):
        self._finished.wait()


class CroppedDirectMlSegmentation(OnnxTileSegmentation):
    """Use one cropped GPU graph on large pages, with a stock fallback."""

    def __init__(self, model_path, *, directml_adapter, guarded_model, crop_model):
        super().__init__(model_path, directml_adapter=directml_adapter, guarded_model=guarded_model,
                         _defer_guarded=True)
        self._crop_path = crop_model
        self._crop = None
        self._fixed_crop = False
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
                model = _read_model(self._crop_path, CROP_MODEL_SHA256, COMPARISON_CROP_MODEL_SHA256,
                                    PHASE_CROP_MODEL_SHA256, FIXED_CROP_MODEL_SHA256)
                digest = hashlib.sha256(model).hexdigest()
                self._fixed_crop = digest == FIXED_CROP_MODEL_SHA256
                self._mixed_windows = digest != CROP_MODEL_SHA256
                self._gpu = None
                self._crop = _open_session(self._ort, model, self._threads, self._adapter,
                                           crop=None if self._fixed_crop else CORE)
                white = np.full((1, 3, WINDOW, WINDOW), 255, dtype=np.float32)
                if self._cpu_prediction(white).any():
                    return None
                origins = (FIXED_ORIGIN,) if self._fixed_crop else (0, WINDOW - CORE)
                for y in origins:
                    for x in origins:
                        labels, flags = self._run_crop(white, y, x)
                        if labels.any() or flags.any():
                            return None
            return self._predict_crop(gray, owners, jobs, mixed=getattr(self, "_mixed_windows", False),
                                      fixed=self._fixed_crop)
        except Exception:
            # Unsupported GPU operations or an absent/corrupt crop asset may
            # be recovered by reprocessing the whole page with the full graph.
            return None

    def _run_crop(self, tensor, y, x):
        core, name = self._crop
        inputs = {name: tensor}
        if not self._fixed_crop:
            ys, xs = self._indices + y, self._indices + x
            inside = ((ys[:, None] >= 0) & (ys[:, None] < WINDOW)
                      & (xs[None, :] >= 0) & (xs[None, :] < WINDOW))
            inputs.update({"crop.y": ys.clip(0, WINDOW - 1), "crop.x": xs.clip(0, WINDOW - 1),
                           "crop.inside": inside[None, None]})
        raw, flags = core.run(None, inputs)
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

    def _paint_full_tile(self, tensor, labels, owned):
        self._load_gpu()
        session, name = self._gpu
        raw, flags = session.run(None, {name: tensor})
        result = _label_plane(raw)
        if flags.shape != (1, 1, WINDOW, WINDOW) or flags.dtype != np.bool_:
            raise ValueError("Unexpected ONNX segmentation ambiguity flags")
        if np.any(flags[0, 0], where=owned):
            return False
        np.copyto(labels, result, where=owned, casting="unsafe")
        return True

    def _predict_crop(self, gray, owners, jobs, *, mixed=False, fixed=False):
        labels = np.zeros_like(gray)
        tensor = np.empty((1, 3, WINDOW, WINDOW), dtype=np.float32)
        owned = np.zeros((WINDOW, WINDOW), dtype=np.bool_)
        full_jobs = []
        pending = None
        overlap = fixed and self._threads > 1
        try:
            for job in jobs:
                index, tile, affected, windows_y, windows_x = job
                if fixed:
                    windows_y, windows_x = _fixed_window(windows_y), _fixed_window(windows_x)
                if mixed and (len(windows_y) != 1 or len(windows_x) != 1):
                    full_jobs.append(job)
                    continue
                tensor[0] = gray[tile]
                owned[affected] = owners[tile][affected] == index
                if not self._paint_tile(tensor, labels[tile], owned, windows_y, windows_x):
                    pending = self._retry_cpu(pending, overlap, tensor, labels[tile], owned)
                owned[affected] = False
            if full_jobs:
                # Final ownership is independent of call order. Releasing the crop
                # before opening the full graph keeps only one GPU model resident.
                self._crop = None
                for index, tile, affected, _, _ in full_jobs:
                    tensor[0] = gray[tile]
                    owned[affected] = owners[tile][affected] == index
                    if not self._paint_full_tile(tensor, labels[tile], owned):
                        pending = self._retry_cpu(pending, overlap, tensor, labels[tile], owned)
                    owned[affected] = False
        except BaseException:
            if pending is not None:
                pending.wait()
            raise
        if pending is not None:
            pending.paint(self._cpu_prediction)
        return labels

    def _retry_cpu(self, pending, overlap, tensor, labels, owned):
        if pending is not None:
            pending.paint(self._cpu_prediction)
        if overlap:
            session, name = self._load_cpu()
            try:
                return _CpuRetry(session, name, tensor, labels, owned)
            except (AttributeError, RuntimeError):
                # A provider without async submission can run the stock fallback directly.
                pass
        np.copyto(labels, self._cpu_prediction(tensor), where=owned, casting="unsafe")
        return None
