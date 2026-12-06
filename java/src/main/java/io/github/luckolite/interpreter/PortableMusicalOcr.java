// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

/** Portable raster invocation and bounded musical text recognition. */
final class PortableMusicalOcr {
    /** Read a bounded gray crop directly from its source raster. */
    static OcrText readCrop(
            PortableOcr reader,
            byte[] gray, int width, int height, int left, int top, int right, int bottom, int scale)
            throws Exception {
        left = Math.max(0, left);
        top = Math.max(0, top);
        right = Math.min(width, right);
        bottom = Math.min(height, bottom);
        if (right <= left || bottom <= top) return new OcrText("", List.of());
        long scaledWidth = (long) (right - left) * scale;
        long scaledHeight = (long) (bottom - top) * scale;
        if (scaledWidth > 20_000_000 || scaledHeight > 20_000_000
                || scaledWidth * scaledHeight > 20_000_000)
            return new OcrText("", List.of());
        return reader.readGrayCrop(
                gray, width, top * width + left, (int) scaledWidth, (int) scaledHeight, scale);
    }

    /** Scale packed ARGB before invoking the portable reader. */
    static OcrText readPixels(PortableOcr reader, int[] source, int width, int height, int scale) throws Exception {
        long outWidth = (long) width * scale, outHeight = (long) height * scale;
        if (width <= 0 || height <= 0 || outWidth > 20_000_000 || outHeight > 20_000_000
                || outWidth * outHeight > 20_000_000)
            return new OcrText("", List.of());
        return reader.read(PortableOcr.scaleArgb(source, width, height, scale),
                (int) outWidth, (int) outHeight);
    }

    static String digits(PortableOcr reader, int[] pixels, int width, int height, int top, int bottom, int scale)
            throws Exception {
        return digits(reader, pixels, width, height, top, bottom, scale, null);
    }

    static String digits(PortableOcr reader, int[] pixels, int width, int height, int top, int bottom,
            int scale, MeterDigitCache cache) throws Exception {
        var padded = MeterDigitPadding.pad(pixels, width, height, top, bottom);
        if (cache == null || padded.pixels().length > 65_536 || Thread.currentThread().isInterrupted())
            return readDigit(reader, padded, scale);
        return cache.read(reader, padded, scale);
    }

    /** Retains up to eight identical digit crops during a single meter scan. */
    static final class MeterDigitCache {
        private record Entry(int scale, MeterDigitPadding.Raster raster, String result) {}
        private final List<Entry> entries = new ArrayList<>(8);

        private String read(PortableOcr reader, MeterDigitPadding.Raster raster, int scale)
                throws Exception {
            for (int index = 0; index < entries.size(); index++) {
                var entry = entries.get(index);
                if (entry.scale() != scale || entry.raster().width() != raster.width()
                        || entry.raster().height() != raster.height()
                        || !Arrays.equals(entry.raster().pixels(), raster.pixels())) continue;
                if (index != 0) {
                    entries.remove(index);
                    entries.add(0, entry);
                }
                return entry.result();
            }
            String result = readDigit(reader, raster, scale);
            if (entries.size() == 8) entries.remove(7);
            entries.add(0, new Entry(scale, raster, result));
            return result;
        }
    }

    private static String readDigit(PortableOcr reader, MeterDigitPadding.Raster padded, int scale)
            throws Exception {
        OcrText text = readPixels(reader, padded.pixels(), padded.width(), padded.height(), scale);
        var values = new HashSet<String>();
        for (var block : text.blocks())
            for (var line : block.lines()) {
                String value = line.text().trim();
                if (value.matches("[0-9]{1,2}")) values.add(value);
            }
        return values.size() == 1 ? values.iterator().next() : "";
    }

    static String corroboratedDigit(List<String> readings) {
        String selected = "";
        int votes = 0;
        for (String text : readings) {
            if (text == null || text.isBlank()) continue;
            if (!text.matches("[0-9]{1,2}") || !selected.isEmpty() && !selected.equals(text))
                return "";
            selected = text;
            votes++;
        }
        return votes >= 2 ? selected : "";
    }

    /** Read bounded raw and staff-cleared strips for ornament text. */
    static List<PlayingTechniqueDetector.Word> ornamentWords(
            PortableOcr reader,
            byte[] gray, int width, int height, List<PlayingTechniqueDetector.Staff> staffs)
            throws Exception {
        var words = new ArrayList<PlayingTechniqueDetector.Word>();
        byte[] clean =
                NoteSlideDetector.removeStaffLines(
                        gray,
                        width,
                        height,
                        staffs.stream()
                                .map(s -> new NoteSlideDetector.Staff(s.top(), s.bottom(), s.gap()))
                                .toList());
        for (var staff : staffs)
            for (boolean inside : new boolean[] {false, true}) {
                int top =
                        Math.max(0, Math.round(staff.top() - staff.gap() * (inside ? .5f : 5.5f)));
                int bottom =
                        Math.min(
                                height,
                                Math.round(staff.bottom() + staff.gap() * (inside ? .25f : 1)));
                if (bottom <= top) continue;
                int scale = Math.max(2, Math.min(3, Math.round(30f / staff.gap())));
                for (byte[] view : new byte[][] {gray, clean}) {
                    OcrText text = readCrop(reader, view, width, height, 0, top, width, bottom, scale);
                    for (var block : text.blocks())
                        for (var line : block.lines())
                            for (var element : line.elements()) {
                                String token = MusicalOcrEvidence.ornamentToken(element.text());
                                if (token.isEmpty()) continue;
                                var box = element.box();
                                if (box == null) continue;
                                var word =
                                        new PlayingTechniqueDetector.Word(
                                                token,
                                                box.left / (float) (scale * width),
                                                (top + box.top / (float) scale) / height,
                                                box.right / (float) (scale * width),
                                                (top + box.bottom / (float) scale) / height);
                                if (words.stream()
                                        .noneMatch(
                                                old ->
                                                        old.text().equals(word.text())
                                                                && Math.abs(
                                                                                        old.left()
                                                                                                - word
                                                                                                        .left())
                                                                                * width
                                                                        < staff.gap() * .5f
                                                                && Math.abs(old.top() - word.top())
                                                                                * height
                                                                        < staff.gap() * .5f))
                                    words.add(word);
                            }
                }
            }
        return List.copyOf(words);
    }

    static List<PlayingTechniqueDetector.Word> crossRowPortWords(
            PortableOcr reader,
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes)
            throws Exception {
        var words = new ArrayList<PlayingTechniqueDetector.Word>();
        for (var r : CrossRowPortamento.regions(gray, width, height, staffs, measures, notes)) {
            var twice = readCrop(reader, gray, width, height, r.left(), r.top(), r.right(), r.bottom(), 2);
            var thrice = readCrop(reader, gray, width, height, r.left(), r.top(), r.right(), r.bottom(), 3);
            var word = CrossRowPortamento.consensus(twice, thrice, r, width, height);
            if (word != null) words.add(word);
        }
        return List.copyOf(words);
    }

    static List<PlayingTechniqueDetector.Word> forzandoWords(
            PortableOcr reader, List<PlayingTechniqueDetector.Word> words,
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] prepared, byte[] original, int width, int height) {
        return PrintedForzando.recover(words, score, staffs, prepared, original, width, height,
                (crop, scale) -> readCrop(reader, prepared, width, height,
                        crop.left(), crop.top(), crop.right(), crop.bottom(), scale));
    }

    /** Verify complete playing words across two local scales. */
    static List<PlayingTechniqueDetector.Word> techniques(
            PortableOcr reader,
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes)
            throws Exception {
        var words = new ArrayList<PlayingTechniqueDetector.Word>();
        for (var region : TechniqueTextRegions.above(staffs, measures, notes, width, height)) {
            var first =
                    TechniqueTextRegions.readings(
                            readCrop(
                                    reader,
                                    gray,
                                    width,
                                    height,
                                    region.left(),
                                    region.top(),
                                    region.right(),
                                    region.bottom(),
                                    1),
                            region,
                            1,
                            width,
                            height);
            if (first.isEmpty()) continue;
            var second =
                    TechniqueTextRegions.readings(
                            readCrop(
                                    reader,
                                    gray,
                                    width,
                                    height,
                                    region.left(),
                                    region.top(),
                                    region.right(),
                                    region.bottom(),
                                    2),
                            region,
                            2,
                            width,
                            height);
            words.addAll(
                    TechniqueTextRegions.consensus(
                            first, second, region.staff().gap(), width, height));
        }
        return List.copyOf(words);
    }

    /** Read the two arranged meter rows across the existing three scales. */
    static String readReflowedFraction(
            PortableOcr reader, int[] arranged, int outWidth, int outHeight, int slot, int slash)
            throws Exception {
        var readings = new ArrayList<String>();
        for (int scale : new int[] {2, 3, 4}) {
            var text = readPixels(reader, arranged, outWidth, outHeight, scale);
            var tokens = new ArrayList<MeterOcrEvidence.Token>();
            for (var block : text.blocks())
                for (var line : block.lines())
                    for (var element : line.elements()) {
                        var box = element.box();
                        if (box != null)
                            tokens.add(
                                    new MeterOcrEvidence.Token(
                                            element.text(),
                                            box.left,
                                            box.top,
                                            box.right,
                                            box.bottom));
                    }
            readings.add(
                    MeterOcrEvidence.reflowedFraction(
                            tokens, slot * scale, (slot + slash) * scale));
        }
        return MeterOcrEvidence.consensus(readings);
    }
}
