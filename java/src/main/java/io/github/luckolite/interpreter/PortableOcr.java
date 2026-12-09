// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.*;
import java.util.function.IntPredicate;

/** Shared CPU OCR pipeline. No platform bitmap, image library or SDK result types.
 * Symbol boxes are CTC alignment estimates, not measured ink contours. */
public final class PortableOcr extends OcrRasterPacking {
    static final boolean CACHES_PACKING_GEOMETRY = true;
    static final boolean SKIPS_OPAQUE_ALPHA_BLEND = true;
    static final boolean TIGHTENS_WORDS_DURING_ASSEMBLY = true;
    static final boolean PACKS_DETECTOR_MASK = true;
    static final boolean PRESIZES_DETECTED_BLOCKS = true;

    public static final String REVISION = "portable-ocr-1";

    /** Opt-in for a fixed, deterministic pair of number OCR sessions while it remains open. */
    interface RepeatableNumberInference extends Inference {
        boolean canReuseSystemNumberText();
    }

    public interface Inference {
        float[][] detect(float[] chw, int width, int height) throws Exception;

        float[][] recognize(float[] chw, int width, int height) throws Exception;

        List<String> dictionary();
    }

    /** Synchronously consumes a native-order tensor and releases it before returning. */
    interface DirectDetectorInference extends Inference {
        float[][] detectDirect(FloatBuffer input, int width, int height) throws Exception;
    }

    /** Optional arena owner for bounded ordinary detector requests. */
    interface ReusableDetectorInference extends DirectDetectorInference {
        DetectorInputArena.Lease borrowDetectorInput(int width, int height);
    }

    private final Inference inference;
    // Full-page detector inputs can otherwise allocate tens of MiB twice.
    private static final int DIRECT_DETECTOR_MIN_PIXELS = 2_000_000;

    private static final int REGIONAL_DIRECT_MIN_PIXELS = 32_768;
    private static final int REGIONAL_DIRECT_MAX_PIXELS = 400_000;
    // Consume these bounded regional inputs synchronously on the calling thread.
    private static final ThreadLocal<DetectorBuffer> DETECTOR_BUFFERS =
            ThreadLocal.withInitial(DetectorBuffer::new);

    private static final class DetectorBuffer {
        FloatBuffer data;
        float[] row;
        boolean inUse;

        void prepare(int width, int height) {
            int values = 3 * width * height;
            if (data == null || data.capacity() < values)
                data = ByteBuffer.allocateDirect(values * Float.BYTES)
                        .order(ByteOrder.nativeOrder())
                        .asFloatBuffer();
            data.clear().limit(values);
            if (row == null || row.length < 3 * width) row = new float[3 * width];
        }
    }

    public PortableOcr(Inference inference) {
        this.inference = Objects.requireNonNull(inference);
    }

    public OcrText read(int[] argb, int width, int height) throws Exception {
        if (width < 1
                || height < 1
                || (long) width * height > 20_000_000
                || argb.length != (long) width * height)
            throw new IllegalArgumentException("Invalid OCR raster");
        byte[] gray = opaqueGrayCopy(argb, width, height);
        return readPixels(gray == null ? argb : null, gray, width, height);
    }

    /** Opaque unsigned grayscale; no ARGB storage or alpha composition is required. */
    public OcrText readGray(byte[] gray, int width, int height) throws Exception {
        if (width < 1
                || height < 1
                || (long) width * height > 20_000_000
                || gray.length != (long) width * height)
            throw new IllegalArgumentException("Invalid OCR raster");
        return readPixels(null, gray, width, height);
    }

    /** Read an integer-scaled crop using original pixels and expanded coordinates. */
    OcrText readGrayCrop(
            byte[] gray, int stride, int offset, int width, int height, int scale) throws Exception {
        return readRaster(null, new GrayView(gray, stride, offset, scale), width, height);
    }

    private OcrText readPixels(int[] argb, byte[] gray, int width, int height) throws Exception {
        return readRaster(argb, gray == null ? null : new GrayView(gray, width, 0, 1), width, height);
    }

    private OcrText readRaster(int[] argb, GrayView gray, int width, int height) throws Exception {
        double scale = Math.min(1, 2048.0 / Math.max(width, height));
        int dw = Math.max(32, (int) Math.round(width * scale / 32) * 32);
        int dh = Math.max(32, (int) Math.round(height * scale / 32) * 32);
        float[][] prediction = detectOrdinary(argb, gray, width, height, dw, dh);
        IntPredicate isInk = gray == null
                ? index -> isColorInk(argb[index])
                : gray.ink(width);
        var regions = OcrDetectedRegions.regions(prediction, width, height, false);
        var boxes = new ArrayList<OcrText.Box>(regions.size());
        for (var region : regions) boxes.addAll(splitStackedRows(width, region, isInk));
        var lines = new ArrayList<OcrText.Line>();
        for (var box : boxes) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            int contentWidth = Math.max(1, (int) Math.ceil(48.0 * box.width() / box.height()));
            if (contentWidth > 4096) continue;
            int rw = Math.max(320, contentWidth);
            var probabilities =
                    inference.recognize(
                            gray == null
                                    ? normalize(
                                            argb,
                                            width,
                                            height,
                                            box.left,
                                            box.top,
                                            box.right,
                                            box.bottom,
                                            contentWidth,
                                            48,
                                            rw,
                                            false)
                                    : normalizeGrayView(
                                            gray,
                                            box.left,
                                            box.top,
                                            box.right,
                                            box.bottom,
                                            contentWidth,
                                            48,
                                            rw,
                                            false),
                            rw,
                            48);
            var decoded = OcrCtcDecoder.decode(probabilities, inference.dictionary(), 0);
            if (decoded.confidence() < .5f || decoded.text().isBlank()) continue;
            var words = DecodedOcrWords.words(decoded, box, probabilities.length, rw, contentWidth, width, isInk);
            if (!words.isEmpty()) lines.add(new OcrText.Line(decoded.text(), box, words));
        }
        return OcrDetectedRegions.groupLines(lines);
    }

    private float[][] detectOrdinary(int[] argb, GrayView gray, int width, int height,
            int detectorWidth, int detectorHeight) throws Exception {
        if (inference instanceof ReusableDetectorInference reusable) {
            try (var lease = reusable.borrowDetectorInput(detectorWidth, detectorHeight)) {
                if (lease != null) {
                    if (gray == null)
                        normalizeArgbDetectorInto(argb, width, height, detectorWidth, detectorHeight, lease);
                    else normalizeGrayDetectorInto(gray, width, height, detectorWidth, detectorHeight, lease);
                    var prediction = reusable.detectDirect(lease.input(), detectorWidth, detectorHeight);
                    lease.trace(gray != null, detectorWidth, detectorHeight);
                    return prediction;
                }
            }
        }
        return gray == null
                ? inference.detect(normalize(argb, width, height, 0, 0, width, height,
                        detectorWidth, detectorHeight, detectorWidth, true), detectorWidth, detectorHeight)
                : detectGray(gray, width, height, detectorWidth, detectorHeight);
    }

    private float[][] detectGray(
            GrayView gray, int width, int height, int outWidth, int outHeight) throws Exception {
        int pixels = outWidth * outHeight;
        if (inference instanceof DirectDetectorInference direct) {
            if (pixels >= DIRECT_DETECTOR_MIN_PIXELS)
                return direct.detectDirect(normalizeGrayDirect(gray, width, height, outWidth, outHeight),
                        outWidth, outHeight);
            if (pixels >= REGIONAL_DIRECT_MIN_PIXELS
                    && pixels <= REGIONAL_DIRECT_MAX_PIXELS)
                return detectRegional(direct, gray, width, height, outWidth, outHeight);
        }
        return inference.detect(
                normalizeGrayView(gray, 0, 0, width, height, outWidth, outHeight, outWidth, true),
                outWidth, outHeight);
    }

    private static float[][] detectRegional(
            DirectDetectorInference detector, GrayView gray,
            int width, int height, int outWidth, int outHeight) throws Exception {
        var buffer = DETECTOR_BUFFERS.get();
        if (buffer.inUse)
            return detector.detectDirect(normalizeGrayDirect(gray, width, height, outWidth, outHeight),
                    outWidth, outHeight);
        buffer.inUse = true;
        try {
            buffer.prepare(outWidth, outHeight);
            normalizeGrayRows(
                    gray, 0, 0, width, height, outWidth, outHeight, outWidth, true,
                    buffer.row, buffer.data);
            buffer.data.position(0);
            return detector.detectDirect(buffer.data, outWidth, outHeight);
        } finally {
            buffer.inUse = false;
        }
    }

    static OcrText.Box inkBoundsGray(byte[] pixels, int width, OcrText.Box region) {
        return DecodedOcrWords.inkBounds(width, region, index -> (pixels[index] & 255) < 190);
    }

    /** Remove detector padding without searching beyond the CTC-assigned text area.
     * This is still an alignment estimate where neighboring glyphs overlap. */
    static OcrText.Box inkBounds(int[] pixels, int width, OcrText.Box region) {
        return DecodedOcrWords.inkBounds(width, region, index -> isColorInk(pixels[index]));
    }

    private static boolean isColorInk(int color) {
        int alpha = color >>> 24;
        int channelSum = (color & 255) + ((color >>> 8) & 255) + ((color >>> 16) & 255);
        int darkness = alpha * (3 * 255 - channelSum);
        int threshold = 3 * 255 * (255 - 190);
        if (darkness != threshold) return darkness > threshold;
        // At exact equality, preserve the rounding of the original channel conversions.
        return (channel(color, 0) + channel(color, 8) + channel(color, 16)) / 3 < 190;
    }



    /** A detector may enclose both stacked meter digits. Split only tall crops with
     * two substantial ink bands and a genuine empty horizontal gutter, not dots. */
    static List<OcrText.Box> splitStackedRows(int[] pixels, int width, OcrText.Box box) {
        return splitStackedRows(width, box, index -> isColorInk(pixels[index]));
    }

    static List<OcrText.Box> splitStackedGrayRows(byte[] pixels, int width, OcrText.Box box) {
        return splitStackedRows(width, box, index -> (pixels[index] & 255) < 190);
    }

    private static List<OcrText.Box> splitStackedRows(
            int width, OcrText.Box box, IntPredicate isInk) {
        if (box.height() < box.width() * 1.5 || box.height() < 24) return List.of(box);
        int start = -1, last = -1, firstEnd = -1;
        int gap = Math.max(4, (int) Math.ceil(box.height() * .1));
        int minimumInk = Math.max(2, box.width() / 20);
        for (int y = box.top; y < box.bottom; y++) {
            int row = y * width, ink = 0;
            for (int index = row + box.left; index < row + box.right && ink < minimumInk; index++) {
                if (isInk.test(index)) ink++;
            }
            if (ink < minimumInk) continue;
            if (start < 0) start = y;
            else if (y - last > gap) {
                if (firstEnd >= 0 || last + 1 - start < 6) return List.of(box);
                firstEnd = last + 1;
                start = y;
            }
            last = y;
        }
        if (firstEnd < 0 || last + 1 - start < 6) return List.of(box);
        int middle = (firstEnd + start) / 2;
        return OcrDetectedRegions.splitStackedBox(box, middle);
    }

    /** Bounded connected text components from the detector probability map. */
    public static List<OcrText.Box> regions(float[][] map, int width, int height) {
        return OcrDetectedRegions.regions(map, width, height, false);
    }
}
