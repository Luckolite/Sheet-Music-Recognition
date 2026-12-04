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
            var reading = PrintedSystemNumberEvidence.resolveNumberConsensus(
                    crop.left, crop.top, crop.right, crop.bottom, crop.systemMeasure,
                    width, height, reads, OCR_SCALES);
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
        if (crop == null) return null;
        return PrintedSystemNumberEvidence.resolveNumberConsensus(
                crop.left, crop.top, crop.right, crop.bottom, crop.systemMeasure,
                width, height, reads, OCR_SCALES);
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
