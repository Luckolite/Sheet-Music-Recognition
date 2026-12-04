// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.TablatureDecoder.Staff;
import io.github.luckolite.interpreter.TablatureDecoder.Word;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Standalone raster and OCR backend for the shared tablature decoder. */
final class TablaturePlatform {
    private TablaturePlatform() {}

    static final boolean USE_OPTIMIZED_PATHS = true;
    static final int[] ROW_THRESHOLDS = {180, 200, 220, 235, 245, 248};
    static final int[] IDENTICAL_INK_THRESHOLD = {ROW_THRESHOLDS[0]};
    static final float LOW_COVERAGE = .06f;
    private static final java.lang.invoke.VarHandle GRAY_WORDS =
            java.lang.invoke.MethodHandles.byteArrayViewVarHandle(
                    long[].class, java.nio.ByteOrder.nativeOrder());
    private static final long HIGH_BITS = 0x8080808080808080L;
    private static final long PAPER_BIAS = 0x0101010101010101L * (248 - 128);
    static final Pattern PLAIN_FRET = Pattern.compile("[0-9]{1,2}|[xX]");

    static int[][] countRowProjections(byte[] gray, int w, int h) {
        int[][] result = new int[256][];
        for (int threshold : ROW_THRESHOLDS) result[threshold] = new int[h];
        int[] histogram = new int[248];
        for (int y = 0; y < h; y++) {
            int end = (y + 1) * w;
            int index = y * w;
            for (; index <= end - Long.BYTES && allAboveProjectionThreshold(gray, index);
                    index += Long.BYTES) {}
            while (index < end && (gray[index] & 255) >= histogram.length) index++;
            if (index == end) continue;
            Arrays.fill(histogram, 0);
            for (; index < end; index++) {
                int value = gray[index] & 255;
                if (value < histogram.length) histogram[value]++;
            }
            int total = 0, value = 0;
            for (int threshold : ROW_THRESHOLDS) {
                while (value < threshold) total += histogram[value++];
                result[threshold][y] = total;
            }
        }
        return result;
    }

    private static boolean allAboveProjectionThreshold(byte[] gray, int index) {
        long word = (long) GRAY_WORDS.get(gray, index);
        return (((word | HIGH_BITS) - PAPER_BIAS) & word & HIGH_BITS) == HIGH_BITS;
    }

    record Prepared(
            List<Word> words, List<Staff> recognized, List<Staff> withRhythm) {}

    static Prepared prepare(
            byte[] gray, int width, int height, List<SheetInterpreter.Word> words,
            List<SheetInterpreter.Word> nativeWords) throws Exception {
        return prepare(gray, width, height, words, nativeWords, null);
    }

    static Prepared prepare(
            byte[] gray, int width, int height, List<SheetInterpreter.Word> words,
            List<SheetInterpreter.Word> nativeWords, MusicalOcr ocr) throws Exception {
        var combined = java.util.stream.Stream.concat(words.stream(), nativeWords.stream())
                .map(word -> new Word(word.text(), word.left(), word.top(), word.right(), word.bottom()))
                .toList();
        var recognized = TablatureDecoder.withWords(TablatureDecoder.detect(gray, width, height), combined, width, height);
        recognized = ocr == null
                ? TabFretRaster.supplement(gray, width, height, recognized, combined, null)
                : ocr.supplementTabFrets(gray, width, height, recognized, combined);
        return new Prepared(
                combined, recognized, TabNotation.rasterRhythm(recognized, gray, width, height, combined));
    }
}
