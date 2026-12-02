# Copyright 2026 Luckolite
# SPDX-License-Identifier: Apache-2.0

from pathlib import Path
import tempfile
from types import SimpleNamespace
import unittest

import numpy as np
from PIL import Image

from sheet_music_recognition._staff_scale import has_oversized_staff_system
from sheet_music_recognition.reader import Interpreter, recognition_grayscale


def score_raster(*, gap=38, height=1000, end=1820, slope=0, count=2):
    image = np.full((height, 2048), 250, np.uint8)
    for x in range(220, end):
        rise = slope * x // 128
        for staff in range(count):
            for line in range(5):
                y = 180 + staff * 370 + line * gap + rise
                image[y:y + 3, x] = 135
    return image


class OversizedStaffScaleTest(unittest.TestCase):
    def test_proves_sloped_or_faint_local_five_line_families(self):
        self.assertTrue(has_oversized_staff_system(score_raster(count=1, slope=2)))
        self.assertTrue(has_oversized_staff_system(score_raster()))

    def test_declines_normal_spacing_tall_page_or_short_ink(self):
        self.assertFalse(has_oversized_staff_system(score_raster(gap=18)))
        self.assertFalse(has_oversized_staff_system(score_raster(height=1300)))
        self.assertFalse(has_oversized_staff_system(score_raster(end=740)))

    def test_fixed_width_retains_the_requested_raster(self):
        image = Image.fromarray(score_raster())
        self.assertEqual(recognition_grayscale(image).shape, (469, 960))
        self.assertEqual(recognition_grayscale(image, 2048).shape, (1000, 2048))
        self.assertEqual(recognition_grayscale(image, 1024).shape, (500, 1024))

    def test_supplied_annotations_keep_nominal_width(self):
        engine = object.__new__(Interpreter)
        engine._predict_prepared_page = np.zeros_like
        engine.paper_whitening = SimpleNamespace(correct=lambda gray, labels: None)
        prepared = engine._prepare_page(Image.fromarray(score_raster()), None, {})
        self.assertEqual(prepared.gray.shape, (1000, 2048))


    def test_custom_interpret_keeps_nominal_document_width(self):
        widths = []

        class CustomInterpreter(Interpreter):
            def interpret(self, image, *, width, **kwargs):
                widths.append(width)
                return {"score": {"notes": [], "measures": [], "keyChanges": [], "meterChanges": []},
                        "events": [], "measureBeats": []}

        engine = object.__new__(CustomInterpreter)
        with tempfile.TemporaryDirectory() as folder:
            source = Path(folder) / "page.png"
            Image.new("L", (64, 64), color=255).save(source)
            engine.interpret_document(source)
        self.assertEqual(widths, [2048])


if __name__ == "__main__":
    unittest.main()
