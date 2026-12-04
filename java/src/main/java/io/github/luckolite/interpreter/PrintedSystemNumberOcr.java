// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SheetInterpreter.NumberToken;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Small system-number crops follow independently verified printed five-line groups. */
final class PrintedSystemNumberOcr extends PrintedSystemNumberEvidence {
    record Crop(int left, int top, int right, int bottom, int systemMeasure) {}

    record Raster(byte[] pixels, int width, int height) {}

    record Reading(int value, int systemMeasure) {}

    record Bounds(float left, float top, float right, float bottom) {}

    interface Reader {
        String read(byte[] gray, int width, int height) throws Exception;
    }

    interface TextReader {
        OcrText read(byte[] gray, int width, int height) throws Exception;
    }

    private static final int[] OCR_SCALES = {3, 5, 7};

    private record CropKey(int left, int top, int right, int bottom, int scale) {
        CropKey(Crop crop, int scale) {
            this(crop.left, crop.top, crop.right, crop.bottom, scale);
        }
    }

    /** The two number passes use this fixed reader and original annotation plane for one page. */
    static final class PageReads {
        private final byte[] labels, gray;
        private final int width, height;
        private final TextReader reader;
        private final PortableOcr.RepeatableNumberInference provider;
        private Map<CropKey, String> evidence = Map.of();

        PageReads(byte[] labels, byte[] gray, int width, int height, TextReader reader,
                PortableOcr.Inference inference) {
            this.labels = labels;
            this.gray = gray;
            this.width = width;
            this.height = height;
            this.reader = reader;
            this.provider = inference instanceof PortableOcr.RepeatableNumberInference repeatable
                    ? repeatable : null;
        }

        List<SheetInterpreter.NumberToken> supplement(List<MeasureRegion> measures,
                List<SheetInterpreter.NumberToken> existing) throws Exception {
            evidence = Map.of();
            Map<CropKey, String> pending = provider != null && provider.canReuseSystemNumberText()
                    ? new HashMap<>() : null;
            var tokens = PrintedSystemNumberOcr.supplement(
                    labels, gray, width, height, measures, existing, reader, pending);
            if (pending != null) evidence = pending;
            return tokens;
        }

        int firstMeasureNumber(List<MeasureRegion> measures) throws Exception {
            return PrintedSystemNumberOcr.firstMeasureNumber(read(labels, gray, width, height,
                    measures, (pixels, w, h) -> reader.read(pixels, w, h).text(), this));
        }

        private String previous(Crop crop, int scale) {
            return evidence.isEmpty() || !provider.canReuseSystemNumberText()
                    ? null : evidence.get(new CropKey(crop, scale));
        }
    }

    private PrintedSystemNumberOcr() {}

    static List<Reading> read(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Reader reader)
            throws Exception {
        return read(labels, gray, width, height, measures, reader, null);
    }

    private static List<Reading> read(byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, Reader reader, PageReads page) throws Exception {
        if (reader == null) return List.of();
        List<Reading> result = new ArrayList<>();
        for (Crop crop : candidates(labels, gray, width, height, measures)) {
            List<String> readings = new ArrayList<>();
            for (int scale : OCR_SCALES) {
                String previous = page == null ? null : page.previous(crop, scale);
                if (previous != null) {
                    readings.add(previous);
                } else {
                    Raster raster = raster(gray, width, height, crop, scale);
                    readings.add(reader.read(raster.pixels, raster.width, raster.height));
                }
            }
            int value = agreedNumber(readings);
            if (value != 0) result.add(new Reading(value, crop.systemMeasure));
        }
        return List.copyOf(result);
    }

    /** Reads source-box evidence for only header crops not already covered by a printed token. */
    static List<SheetInterpreter.NumberToken> supplement(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<SheetInterpreter.NumberToken> existing,
            TextReader reader)
            throws Exception {
        return supplement(labels, gray, width, height, measures, existing, reader, null);
    }

    private static List<SheetInterpreter.NumberToken> supplement(byte[] labels, byte[] gray,
            int width, int height, List<MeasureRegion> measures,
            List<SheetInterpreter.NumberToken> existing, TextReader reader,
            Map<CropKey, String> pending) throws Exception {
        long pageArea = (long) width * height;
        if (reader == null
                || labels == null
                || gray == null
                || width <= 0
                || height <= 0
                || pageArea > 20_000_000L
                || pageArea != labels.length
                || gray.length != labels.length) return List.of();
        var occupied = new ArrayList<Bounds>();
        if (existing != null)
            for (var token : existing) {
                if (token == null
                        || !Float.isFinite(token.left())
                        || !Float.isFinite(token.top())
                        || !Float.isFinite(token.right())
                        || !Float.isFinite(token.bottom())
                        || token.left() < 0
                        || token.top() < 0
                        || token.right() > 1
                        || token.bottom() > 1
                        || token.right() <= token.left()
                        || token.bottom() <= token.top()) return List.of();
                occupied.add(new Bounds(token.left(), token.top(), token.right(), token.bottom()));
            }
        var result = new ArrayList<SheetInterpreter.NumberToken>();
        for (Crop crop : candidates(labels, gray, width, height, measures)) {
            float left = crop.left / (float) width, top = crop.top / (float) height;
            float right = crop.right / (float) width, bottom = crop.bottom / (float) height;
            if (occupied.stream()
                    .anyMatch(
                            b ->
                                    overlaps(
                                            left, top, right, bottom, b.left, b.top, b.right,
                                            b.bottom))) continue;
            var reads = new ArrayList<OcrText>();
            for (int scale : OCR_SCALES) {
                Raster raster = raster(gray, width, height, crop, scale);
                OcrText text = reader.read(raster.pixels, raster.width, raster.height);
                reads.add(text);
                if (pending != null && text != null) pending.put(new CropKey(crop, scale), text.text());
            }
            var reading = resolve(crop, width, height, reads);
            if (reading == null) continue;
            result.add(reading);
            occupied.add(
                    new Bounds(reading.left(), reading.top(), reading.right(), reading.bottom()));
        }
        return List.copyOf(result);
    }

    /** Resolves only a single numeric element with a two-scale value and box consensus. */
    static NumberToken resolve(
            Crop crop, int width, int height, List<OcrText> reads) {
        if (crop == null
                || width <= 0
                || height <= 0
                || (long) width * height > 20_000_000L
                || reads == null
                || reads.size() != 3
                || crop.systemMeasure < 0
                || crop.left < 0
                || crop.top < 0
                || crop.right > width
                || crop.bottom > height
                || crop.right <= crop.left
                || crop.bottom <= crop.top
                || (long) ((crop.right - crop.left) * 7 + 40) * ((crop.bottom - crop.top) * 7 + 40)
                        > 2_000_000L) return null;
        var valid = new ArrayList<NumberToken>();
        for (int i = 0; i < reads.size(); i++) {
            OcrText text = reads.get(i);
            if (text == null
                    || text.text().length() > 256
                    || text.blocks().isEmpty()
                    || text.blocks().size() > 8) continue;
            String fullText = text.text().trim();
            int value;
            OcrText.Box box;
            if (PrintedSystemNumberPolicy.USE_SINGLE_ELEMENT_VALIDATOR) {
                value = positiveNumber(fullText);
                if (value == 0) continue;
                OcrText.Element element = singleNumberElement(text, fullText);
                if (element == null) continue;
                box = element.box();
                if (box == null || box.width() <= 0 || box.height() <= 0)
                    continue;
            } else {
                if (!fullText.matches("[0-9]{1,3}")) continue;
                var numeric = new ArrayList<OcrText.Element>();
                int lineCount = 0, elementCount = 0;
                boolean oversized = false;
                for (var block : text.blocks()) {
                    if (block.text().length() > 256
                            || !fullText.equals(block.text().trim())
                            || block.lines().size() > 32) {
                        oversized = true;
                        break;
                    }
                    lineCount += block.lines().size();
                    if (lineCount > 32) {
                        oversized = true;
                        break;
                    }
                    for (var line : block.lines()) {
                        if (line.text().length() > 256
                                || !fullText.equals(line.text().trim())
                                || line.elements().size() > 64) {
                            oversized = true;
                            break;
                        }
                        elementCount += line.elements().size();
                        if (elementCount > 64) {
                            oversized = true;
                            break;
                        }
                        for (var element : line.elements()) {
                            if (element.text().length() > 256) {
                                oversized = true;
                                break;
                            }
                            if (element.text().trim().matches("[0-9]{1,3}")) numeric.add(element);
                        }
                        if (oversized) break;
                    }
                    if (oversized) break;
                }
                if (oversized
                        || elementCount != 1
                        || numeric.size() != 1
                        || !fullText.equals(numeric.get(0).text().trim())) continue;
                var element = numeric.get(0);
                try {
                    value = Integer.parseInt(element.text().trim());
                } catch (NumberFormatException ignored) {
                    continue;
                }
                box = element.box();
                if (value < 1 || value > 999 || box == null || box.width() <= 0 || box.height() <= 0)
                    continue;
            }
            int scale = OCR_SCALES[i], border = 20;
            int contentRight = border + (crop.right - crop.left) * scale;
            int contentBottom = border + (crop.bottom - crop.top) * scale;
            if (box.left < border
                    || box.top < border
                    || box.right > contentRight
                    || box.bottom > contentBottom) continue;
            float left = (crop.left + (box.left - border) / (float) scale) / width;
            float top = (crop.top + (box.top - border) / (float) scale) / height;
            float right = (crop.left + (box.right - border) / (float) scale) / width;
            float bottom = (crop.top + (box.bottom - border) / (float) scale) / height;
            if (!Float.isFinite(left)
                    || !Float.isFinite(top)
                    || !Float.isFinite(right)
                    || !Float.isFinite(bottom)
                    || left < 0
                    || top < 0
                    || right > 1
                    || bottom > 1
                    || right <= left
                    || bottom <= top) continue;
            valid.add(new NumberToken(value, left, top, right, bottom, left));
        }
        for (int i = 0; i < valid.size(); i++)
            for (int j = i + 1; j < valid.size(); j++) {
                var a = valid.get(i);
                var b = valid.get(j);
                if (a.value() != b.value()
                        || !overlaps(
                                a.left(),
                                a.top(),
                                a.right(),
                                a.bottom(),
                                b.left(),
                                b.top(),
                                b.right(),
                                b.bottom())) continue;
                float left = Math.max(a.left(), b.left()), top = Math.max(a.top(), b.top());
                float right = Math.min(a.right(), b.right()),
                        bottom = Math.min(a.bottom(), b.bottom());
                return new NumberToken(a.value(), left, top, right, bottom, left);
            }
        return null;
    }

    /** Independent physical system starts must agree with actual preceding written bars. */
    static int firstMeasureNumber(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Reader reader)
            throws Exception {
        return firstMeasureNumber(read(labels, gray, width, height, measures, reader));
    }
}
