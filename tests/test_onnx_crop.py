# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
import unittest
from unittest.mock import patch

import numpy as np

from sheet_music_recognition import _onnx_crop as crop
from sheet_music_recognition.reader import _tile_edges, _tile_windows, tile_starts


class CroppedDirectMlTest(unittest.TestCase):
    def test_final_owner_matches_stock_for_tail_tiles_and_ties(self):
        shape = (707, 629)
        gray = np.zeros(shape, dtype=np.uint8)
        owners, jobs = crop._tile_plan(gray)
        rows, columns = ([slice(start, start + 320) for start in tile_starts(size)]
                         for size in shape)
        stock = np.full(shape, -1, dtype=np.int16)
        for index, (tile, eligible) in enumerate(
            _tile_windows(*shape, _tile_edges(), rows, columns)
        ):
            stock[tile][eligible] = index
        self.assertTrue((stock >= 0).all())
        np.testing.assert_array_equal(owners, stock)
        self.assertEqual({job[0] for job in jobs}, set(np.unique(stock)))

    def test_failed_crop_is_disabled_and_returns_stock_on_retry(self):
        reader = crop.CroppedDirectMlSegmentation.__new__(crop.CroppedDirectMlSegmentation)
        reader._crop_path = "bad.onnx"
        reader._crop = None
        page = np.zeros((1500, 1500), dtype=np.uint8)
        expected = np.full_like(page, 2)
        jobs = [(0, None, None, ((2, None),), ((2, None),))] * crop.MIN_CROP_TILES
        with (patch.object(crop, "_tile_plan", return_value=(None, jobs)),
              patch.object(crop, "_read_model", side_effect=ValueError("checksum")) as load,
              patch.object(crop.OnnxTileSegmentation, "_predict", return_value=expected)):
            self.assertIs(reader._predict(page), expected)
            self.assertIs(reader._predict(page), expected)
        load.assert_called_once()
        self.assertIsNone(reader._crop_path)


    def test_runtime_failure_discards_crop_and_restarts_the_page(self):
        reader = crop.CroppedDirectMlSegmentation.__new__(crop.CroppedDirectMlSegmentation)
        reader._crop = object()
        reader._crop_path = "verified.onnx"
        gray = np.zeros((1500, 1500), dtype=np.uint8)
        expected = np.full_like(gray, 4)
        jobs = [(0, None, None, ((2, None),), ((2, None),))] * crop.MIN_CROP_TILES
        with (patch.object(crop, "_tile_plan", return_value=(None, jobs)),
              patch.object(reader, "_predict_crop", side_effect=RuntimeError("device lost")),
              patch.object(crop.OnnxTileSegmentation, "_predict", return_value=expected) as stock):
            self.assertIs(reader._predict(gray), expected)
        stock.assert_called_once_with(gray)
        self.assertIsNone(reader._crop)
        self.assertIsNone(reader._crop_path)

    def test_window_partition_covers_boundaries_once(self):
        for first, end in ((0, 320), (0, 193), (127, 320), (128, 320),
                           (0, 1), (319, 320), (12, 270)):
            coordinates = []
            for offset, window in crop._windows(first, end):
                self.assertGreaterEqual(window.start, offset)
                self.assertLessEqual(window.stop, offset + crop.CORE)
                coordinates.extend(range(window.start, window.stop))
            self.assertEqual(coordinates, list(range(first, end)))

    def test_short_page_retires_crop_before_stock_opens(self):
        reader = crop.CroppedDirectMlSegmentation.__new__(crop.CroppedDirectMlSegmentation)
        reader._crop = object()
        reader._crop_path = "valid.onnx"
        gray = np.ones((240, 320), dtype=np.uint8)

        def stock(page):
            self.assertIsNone(reader._crop)
            self.assertIsNone(reader._crop_path)
            return page

        with patch.object(crop.OnnxTileSegmentation, "_predict", side_effect=stock):
            self.assertIs(reader._predict(gray), gray)

    def test_late_ambiguous_window_restores_all_owned_pixels_from_cpu(self):
        reader = crop.CroppedDirectMlSegmentation.__new__(crop.CroppedDirectMlSegmentation)
        gray = np.zeros((320, 320), dtype=np.uint8)
        owners = np.zeros(gray.shape, dtype=np.int16)
        tile = (slice(0, 320), slice(0, 320))
        affected = (slice(0, 192), slice(0, 320))
        jobs = [(0, tile, affected, crop._windows(0, 192), crop._windows(0, 320))]
        labels = np.ones((192, 192), dtype=np.int64)
        clear = np.zeros_like(labels, dtype=bool)
        ambiguous = np.ones_like(clear)
        cpu_labels = np.full(gray.shape, 2, dtype=np.int64)
        with (patch.object(reader, "_run_crop", side_effect=((labels, clear), (labels, ambiguous))),
              patch.object(reader, "_cpu_prediction", return_value=cpu_labels) as cpu):
            result = reader._predict_crop(gray, owners, jobs)
        expected = np.zeros_like(gray)
        expected[affected] = 2
        np.testing.assert_array_equal(result, expected)
        cpu.assert_called_once()
