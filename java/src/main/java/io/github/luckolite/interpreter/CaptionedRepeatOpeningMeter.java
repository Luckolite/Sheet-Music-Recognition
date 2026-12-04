// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.Optional;

/** Reads the two handwritten numeral slots immediately before a proved opening repeat. */
final class CaptionedRepeatOpeningMeter {
    record Digit(String text, float confidence) {}

    interface DigitReader {
        Digit read(int[] pixels, int width, int height) throws Exception;
    }

    private CaptionedRepeatOpeningMeter() {}

    static Digit classify(PortableOcr.Inference inference, int[] pixels, int width, int height) throws Exception {
        int content = (int) Math.ceil(48d * width / height);
        int padded = Math.max(320, content);
        var prediction = inference.recognize(PortableOcr.normalize(
                pixels, width, height, 0, 0, width, height, content, 48, padded, false), padded, 48);
        var reading = OcrCtcDecoder.decode(prediction, inference.dictionary(), 0);
        return new Digit(reading.text(), reading.confidence());
    }

    static Optional<ScoreMeterChange> read(byte[] original, int width, int height, int boundary,
            float brace, float staffCenter, float gap, DigitReader classifier) throws Exception {
        if (original == null || width <= 0 || height <= 0 || original.length != (long) width * height
                || boundary < 0 || !Float.isFinite(brace) || !Float.isFinite(staffCenter)
                || !Float.isFinite(gap) || gap < 5 || gap > 40) return Optional.empty();
        int left = Math.round(brace - 3.95f * gap), right = Math.round(brace - 1.07f * gap);
        int top = Math.round(staffCenter - 2.9f * gap), bottom = Math.round(staffCenter + 2.57f * gap);
        if (left < 7 || right + 7 > width || top < 0 || bottom > height) return Optional.empty();

        int middleUpper = Math.round(staffCenter - .16f * gap);
        var topA = cropDigit(original, width, left, right, top, middleUpper, classifier);
        var topB = cropDigit(original, width, left, right, top, Math.round(staffCenter), classifier);
        if (topA.confidence() < .96f || topB.confidence() < .96f || !topA.text().equals(topB.text())
                || !topA.text().matches("[1-9][0-9]?")) return Optional.empty();
        int numerator = Integer.parseInt(topA.text());
        if (numerator > 32) return Optional.empty();

        String selected = "";
        int votes = 0;
        boolean strong = false;
        for (float offset : new float[] {-.46f,-.23f,-.16f}) {
            int first = Math.round(staffCenter + offset * gap);
            var digit = cropDigit(original, width, left, right, first, bottom, classifier);
            if (digit.confidence() < .60f || !digit.text().matches("2|4|8|16|32")) continue;
            if (!selected.isEmpty() && !selected.equals(digit.text())) return Optional.empty();
            selected = digit.text();
            votes++;
            strong |= digit.confidence() >= .8f;
        }
        if (votes < 2 || !strong) return Optional.empty();
        return Optional.of(new ScoreMeterChange(boundary, numerator, Integer.parseInt(selected)));
    }

    private static Digit cropDigit(byte[] original, int stride, int left, int right, int top,
            int bottom, DigitReader classifier) throws Exception {
        // Estimate the paper from each scan row. A shaded horizontal rule can cross either slot.
        int pad = 4, width = right - left + pad * 2, height = bottom - top + pad * 2;
        int[] pixels = new int[width * height];
        int[] nearby = new int[14];
        Arrays.fill(pixels, 0xffffffff);
        for (int y = top; y < bottom; y++) {
            int scan = y * stride;
            for (int i = 0; i < 7; i++) {
                nearby[i] = original[scan + left - 1 - i] & 255;
                nearby[i + 7] = original[scan + right + i] & 255;
            }
            Arrays.sort(nearby);
            int background = nearby[7];
            for (int x = left; x < right; x++) {
                int raw = original[scan + x] & 255;
                int tone = Math.min(255, Math.max(0, 255 - (background - raw - 8) * 3));
                pixels[(y - top + pad) * width + x - left + pad] = 0xff000000 | tone << 16 | tone << 8 | tone;
            }
        }
        return classifier.read(pixels, width, height);
    }
}
