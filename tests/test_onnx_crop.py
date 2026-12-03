# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0
import unittest
from unittest.mock import Mock, patch

import numpy as np

from sheet_music_recognition import _onnx_crop as crop
from sheet_music_recognition.reader import _tile_edges, _tile_windows, tile_starts


class CroppedDirectMlTest(unittest.TestCase):
    def test_deferred_retry_keeps_the_owned_pixels_and_original_input(self):
        for error in ("", "provider error"):
            with self.subTest(error=error):
                session = Mock()
                tensor = np.full((1, 3, 320, 320), 233, dtype=np.float32)
                owned = np.zeros((320, 320), dtype=bool)
                owned[4, 8] = True
                labels = np.zeros((320, 320), dtype=np.uint8)
                raw = np.full((1, 320, 320), 3, dtype=np.int64)

                retry = crop._CpuRetry(session, "input", tensor, labels, owned)
                _, inputs, complete, user_data = session.run_async.call_args.args
                tensor.fill(255)
                owned.fill(True)
                self.assertTrue(np.all(inputs["input"] == 233))
                self.assertFalse(labels.any())
                complete([] if error else [raw], user_data, error)
                predict = Mock(return_value=raw[0])
                retry.paint(predict)
                self.assertEqual(labels[4, 8], 3)
                self.assertEqual(np.count_nonzero(labels), 1)
                if error:
                    predict.assert_called_once_with(inputs["input"])
                else:
                    predict.assert_not_called()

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

    def test_fixed_window_requires_containment_on_both_edges(self):
        self.assertEqual(crop._fixed_window(crop._windows(64, 256)), ((64, slice(64, 256)),))
        self.assertEqual(crop._fixed_window(crop._windows(72, 240)), ((64, slice(72, 240)),))
        for first, stop in ((63, 100), (230, 257), (20, 300)):
            self.assertEqual(crop._fixed_window(crop._windows(first, stop)), ())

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

    def test_mixed_windows_retire_crop_before_full_tile_and_keep_final_ownership(self):
        reader = crop.CroppedDirectMlSegmentation.__new__(crop.CroppedDirectMlSegmentation)
        gray = np.zeros((320, 640), dtype=np.uint8)
        owners = np.full(gray.shape, -1, dtype=np.int16)
        owners[0, 0] = 0
        owners[0, 320] = owners[0, 639] = 1
        row, left, right = slice(0, 320), slice(0, 320), slice(320, 640)
        narrow = (slice(0, 1), slice(0, 1))
        wide = (slice(0, 1), slice(0, 320))
        jobs = [
            (0, (row, left), narrow, crop._windows(0, 1), crop._windows(0, 1)),
            (1, (row, right), wide, crop._windows(0, 1), crop._windows(0, 320)),
        ]
        crop_labels = np.ones((192, 192), dtype=np.int64)
        crop_flags = np.zeros_like(crop_labels, dtype=bool)
        full_labels = np.full((1, 320, 320), 3, dtype=np.int64)
        cpu_labels = np.full((320, 320), 4, dtype=np.int64)
        for flag_in_owned in (False, True):
            with self.subTest(flag_in_owned=flag_in_owned):
                reader._crop = object()
                flags = np.zeros((1, 1, 320, 320), dtype=bool)
                flags[0, 0, 0, 0 if flag_in_owned else 10] = True

                def load():
                    self.assertIsNone(reader._crop)
                    reader._gpu = Mock(run=Mock(return_value=(full_labels, flags))), "input"

                with (
                    patch.object(reader, "_load_gpu", side_effect=load) as open_full,
                    patch.object(reader, "_run_crop", return_value=(crop_labels, crop_flags)) as run_crop,
                    patch.object(reader, "_cpu_prediction", return_value=cpu_labels) as cpu,
                ):
                    result = reader._predict_crop(gray, owners, jobs, mixed=True)
                expected = np.zeros_like(gray)
                expected[0, 0] = 1
                expected[0, 320] = expected[0, 639] = 4 if flag_in_owned else 3
                np.testing.assert_array_equal(result, expected)
                run_crop.assert_called_once()
                open_full.assert_called_once()
                self.assertEqual(cpu.call_count, int(flag_in_owned))
