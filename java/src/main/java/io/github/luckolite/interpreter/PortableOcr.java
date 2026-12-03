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
public final class PortableOcr {
    public static final String REVISION = "portable-ocr-1";

    public interface Inference {
        float[][] detect(float[] chw, int width, int height) throws Exception;

        float[][] recognize(float[] chw, int width, int height) throws Exception;

        List<String> dictionary();
    }

    /** Synchronously consumes a native-order tensor and releases it before returning. */
    interface DirectDetectorInference extends Inference {
        float[][] detectDirect(FloatBuffer input, int width, int height) throws Exception;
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

    /** Snapshot only opaque equal-channel input; all other rasters retain the ARGB path. */
    private static byte[] opaqueGrayCopy(int[] pixels, int width, int height) {
        // Cheap rejection only; the copy still validates every pixel before gray dispatch.
        if (Thread.currentThread().isInterrupted()) return null;
        for (int sample = 0; sample < 3; sample++) {
            int index = sample == 0 ? 0 : sample == 1 ? pixels.length - 1 : pixels.length / 2;
            int pixel = pixels[index], value = pixel & 255;
            if (pixel != (0xff000000 | value * 0x00010101)) return null;
        }
        byte[] gray = new byte[pixels.length];
        for (int y = 0; y < height; y++) {
            // Leave cancellation and its exception type to the original normalization path.
            if (Thread.currentThread().isInterrupted()) return null;
            int end = (y + 1) * width;
            for (int i = y * width; i < end; i++) {
                int pixel = pixels[i], value = pixel & 255;
                if (pixel != (0xff000000 | value * 0x00010101)) return null;
                gray[i] = (byte) value;
            }
        }
        return gray;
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

    private record GrayView(byte[] pixels, int stride, int offset, int scale) {
        IntPredicate ink(int width) {
            if (stride == width && offset == 0 && scale == 1)
                return index -> (pixels[index] & 255) < 190;
            return index -> (pixels[offset + (index / width / scale) * stride
                    + index % width / scale] & 255) < 190;
        }
    }

    /** Materialize only at a platform/remote boundary that still requires opaque ARGB. */
    public static int[] opaqueGrayPixels(byte[] gray) {
        int[] pixels = new int[gray.length];
        for (int i = 0; i < pixels.length; i++) {
            int value = gray[i] & 255;
            pixels[i] = 0xff000000 | (value << 16) | (value << 8) | value;
        }
        return pixels;
    }

    /** Materialize an in-bounds grayscale OCR crop with optional white padding. */
    static int[] scaleArgb(int[] argb, int width, int height, int scale) {
        return scaleOpaquePixels(argb, null, width, height, scale);
    }

    static int[] scaleOpaqueGray(byte[] gray, int width, int height, int scale) {
        return scale == 1 ? opaqueGrayPixels(gray) : scaleOpaquePixels(null, gray, width, height, scale);
    }

    /** Integer nearest-neighbor expansion of already bounded OCR pixels. */
    private static int[] scaleOpaquePixels(int[] argb, byte[] gray, int width, int height, int scale) {
        int stride = width * scale;
        int[] expanded = new int[stride * height * scale];
        for (int y = 0, first = 0; y < height; y++, first += stride * scale) {
            int source = y * width;
            // Stage the compact row at the right, where forward expansion cannot overwrite unread samples.
            int packed = first + stride - width;
            if (gray == null) {
                System.arraycopy(argb, source, expanded, packed, width);
            } else {
                for (int x = 0; x < width; x++)
                    expanded[packed + x] = 0xff000000 | (gray[source + x] & 255) * 0x00010101;
            }
            if (scale == 1) continue;
            int target = first;
            for (int x = 0; x < width; x++) {
                int pixel = expanded[packed + x];
                for (int copy = 0; copy < scale; copy++) expanded[target++] = pixel;
            }
            for (int copy = 1; copy < scale; copy++)
                System.arraycopy(expanded, first, expanded, first + copy * stride, stride);
        }
        return expanded;
    }

    static byte[] copyGrayCrop(byte[] gray, int stride, int left, int top,
            int cropWidth, int cropHeight, int scale, int border) {
        int scaledWidth = cropWidth * scale;
        int outWidth = scaledWidth + border * 2;
        int outHeight = cropHeight * scale + border * 2;
        byte[] pixels = new byte[outWidth * outHeight];
        if (border != 0) Arrays.fill(pixels, (byte) 255);
        int source = top * stride + left;
        int target = border * outWidth + border;
        for (int row = 0; row < cropHeight; row++, source += stride, target += scale * outWidth) {
            if (scale == 1) {
                System.arraycopy(gray, source, pixels, target, cropWidth);
            } else {
                int at = target;
                for (int x = 0; x < cropWidth; x++) {
                    byte value = gray[source + x];
                    for (int copy = 0; copy < scale; copy++) pixels[at++] = value;
                }
                for (int copy = 1; copy < scale; copy++)
                    System.arraycopy(pixels, target, pixels, target + copy * outWidth, scaledWidth);
            }
        }
        return pixels;
    }

    private OcrText readPixels(int[] argb, byte[] gray, int width, int height) throws Exception {
        return readRaster(argb, gray == null ? null : new GrayView(gray, width, 0, 1), width, height);
    }

    private OcrText readRaster(int[] argb, GrayView gray, int width, int height) throws Exception {
        double scale = Math.min(1, 2048.0 / Math.max(width, height));
        int dw = Math.max(32, (int) Math.round(width * scale / 32) * 32);
        int dh = Math.max(32, (int) Math.round(height * scale / 32) * 32);
        float[][] prediction = gray == null
                ? inference.detect(normalize(argb, width, height, 0, 0, width, height, dw, dh, dw, true),
                        dw, dh)
                : detectGray(gray, width, height, dw, dh);
        IntPredicate isInk = gray == null
                ? index -> isColorInk(argb[index])
                : gray.ink(width);
        var regions = regions(prediction, width, height);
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
            var words = words(decoded, box, probabilities.length, rw, contentWidth, width, isInk);
            if (!words.isEmpty()) lines.add(new OcrText.Line(decoded.text(), box, words));
        }
        lines.sort(
                Comparator.comparingInt((OcrText.Line l) -> l.box().top)
                        .thenComparingInt(l -> l.box().left));
        var blocks = new ArrayList<OcrText.Block>(lines.size());
        var text = new StringBuilder();
        for (var line : lines) {
            if (text.length() > 0) text.append('\n');
            text.append(line.text());
            blocks.add(new OcrText.Block(line.text(), line.box(), List.of(line)));
        }
        return new OcrText(text.toString(), blocks, OcrText.Grouping.DETECTED_LINES);
    }

    /** Half-pixel bilinear resize, white alpha composition and explicit CHW normalization. */
    public static float[] normalize(
            int[] pixels,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            int outWidth,
            int outHeight,
            int paddedWidth,
            boolean detector) {
        if (width <= 0
                || height <= 0
                || (long) width * height != pixels.length
                || left < 0
                || top < 0
                || right > width
                || bottom > height
                || right <= left
                || bottom <= top
                || outWidth < 1
                || outHeight < 1
                || paddedWidth < outWidth
                || (long) paddedWidth * outHeight > 5_000_000)
            throw new IllegalArgumentException("Invalid OCR resize");
        float[] output = new float[paddedWidth * outHeight * 3];
        int planeSize = paddedWidth * outHeight;
        float[] mean = {.485f, .456f, .406f}, std = {.229f, .224f, .225f};
        int[] xs0 = new int[outWidth], xs1 = new int[outWidth];
        float[] fractions = new float[outWidth];
        for (int x = 0; x < outWidth; x++) {
            double sx =
                    Math.max(
                            left,
                            Math.min(right - 1, left + (x + .5) * (right - left) / outWidth - .5));
            xs0[x] = (int) sx;
            xs1[x] = Math.min(right - 1, xs0[x] + 1);
            fractions[x] = (float) (sx - xs0[x]);
        }
        for (int y = 0; y < outHeight; y++) {
            if (Thread.currentThread().isInterrupted())
                throw new java.util.concurrent.CancellationException();
            double sy =
                    Math.max(
                            top,
                            Math.min(bottom - 1, top + (y + .5) * (bottom - top) / outHeight - .5));
            int y0 = (int) sy, y1 = Math.min(bottom - 1, y0 + 1);
            float fy = (float) (sy - y0);
            int row0 = y0 * width, row1 = y1 * width;
            int outputRow = y * paddedWidth;
            for (int x = 0; x < outWidth; x++) {
                int x0 = xs0[x], x1 = xs1[x];
                float fx = fractions[x];
                int p00 = pixels[row0 + x0],
                        p01 = pixels[row0 + x1],
                        p10 = pixels[row1 + x0],
                        p11 = pixels[row1 + x1];
                for (int c = 0; c < 3; c++) {
                    // Paddle OCR's reference reader supplies BGR, not RGB.
                    int shift = c * 8;
                    float a = channel(p00, shift), b = channel(p01, shift);
                    float d = channel(p10, shift), e = channel(p11, shift);
                    float value =
                            Math.round((a + (b - a) * fx) * (1 - fy) + (d + (e - d) * fx) * fy)
                                    / 255f;
                    output[c * planeSize + outputRow + x] =
                            detector ? (value - mean[c]) / std[c] : (value - .5f) / .5f;
                }
            }
        }
        return output;
    }

    /** Same half-pixel interpolation and CHW math for an opaque unsigned gray raster. */
    public static float[] normalizeGray(
            byte[] pixels,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            int outWidth,
            int outHeight,
            int paddedWidth,
            boolean detector) {
        validateGrayResize(
                pixels, width, height, left, top, right, bottom, outWidth, outHeight, paddedWidth);
        return normalizeGrayView(
                new GrayView(pixels, width, 0, 1), left, top, right, bottom,
                outWidth, outHeight, paddedWidth, detector);
    }

    private static float[] normalizeGrayView(
            GrayView gray, int left, int top, int right, int bottom,
            int outWidth, int outHeight, int paddedWidth, boolean detector) {
        float[] output = new float[3 * paddedWidth * outHeight];
        normalizeGrayRows(
                gray,
                left,
                top,
                right,
                bottom,
                outWidth,
                outHeight,
                paddedWidth,
                detector,
                output,
                null);
        return output;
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

    private static FloatBuffer normalizeGrayDirect(
            GrayView gray, int width, int height, int outWidth, int outHeight) {
        FloatBuffer direct =
                ByteBuffer.allocateDirect(3 * outWidth * outHeight * Float.BYTES)
                        .order(ByteOrder.nativeOrder())
                        .asFloatBuffer();
        float[] row = new float[3 * outWidth];
        normalizeGrayRows(
                gray, 0, 0, width, height, outWidth, outHeight, outWidth, true, row,
                direct);
        direct.position(0);
        return direct;
    }

    private static void validateGrayResize(
            byte[] pixels,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            int outWidth,
            int outHeight,
            int paddedWidth) {
        if (width <= 0
                || height <= 0
                || (long) width * height != pixels.length
                || left < 0
                || top < 0
                || right > width
                || bottom > height
                || right <= left
                || bottom <= top
                || outWidth < 1
                || outHeight < 1
                || paddedWidth < outWidth
                || (long) paddedWidth * outHeight > 5_000_000)
            throw new IllegalArgumentException("Invalid OCR resize");
    }

    private static void normalizeGrayRows(
            GrayView gray,
            int left,
            int top,
            int right,
            int bottom,
            int outWidth,
            int outHeight,
            int paddedWidth,
            boolean detector,
            float[] output,
            FloatBuffer direct) {
        byte[] pixels = gray.pixels();
        int stride = gray.stride(), offset = gray.offset(), scale = gray.scale();
        int planeStride = direct == null ? paddedWidth * outHeight : paddedWidth;
        int[] xs0 = new int[outWidth], xs1 = new int[outWidth];
        float[] fractions = new float[outWidth];
        // Some integer-expanded OCR bands collapse back to one source column per output column.
        boolean aligned = true;
        for (int x = 0; x < outWidth; x++) {
            double sx =
                    Math.max(
                            left,
                            Math.min(right - 1, left + (x + .5) * (right - left) / outWidth - .5));
            int x0 = (int) sx;
            xs0[x] = x0 / scale;
            xs1[x] = Math.min(right - 1, x0 + 1) / scale;
            fractions[x] = (float) (sx - x0);
            aligned &= xs0[x] == x && xs1[x] == x;
        }
        for (int y = 0; y < outHeight; y++) {
            if (Thread.currentThread().isInterrupted())
                throw new java.util.concurrent.CancellationException();
            double sy =
                    Math.max(
                            top,
                            Math.min(bottom - 1, top + (y + .5) * (bottom - top) / outHeight - .5));
            int y0 = (int) sy, y1 = Math.min(bottom - 1, y0 + 1);
            float fy = (float) (sy - y0);
            int row0 = offset + (y0 / scale) * stride;
            int row1 = offset + (y1 / scale) * stride;
            int destination = direct == null ? y * paddedWidth : 0;
            for (int x = 0; x < outWidth; x++) {
                int rounded;
                if (aligned) {
                    float upper = pixels[row0 + x] & 255;
                    float lower = pixels[row1 + x] & 255;
                    rounded = Math.round(upper * (1 - fy) + lower * fy);
                } else {
                    int x0 = xs0[x], x1 = xs1[x];
                    float fx = fractions[x];
                    float a = pixels[row0 + x0] & 255, b = pixels[row0 + x1] & 255;
                    float d = pixels[row1 + x0] & 255, e = pixels[row1 + x1] & 255;
                    rounded = Math.round((a + (b - a) * fx) * (1 - fy) + (d + (e - d) * fx) * fy);
                }
                if (detector) {
                    for (int c = 0; c < 3; c++)
                        output[c * planeStride + destination + x] =
                                GrayDetectorNormalization.VALUES[c][rounded];
                } else {
                    float normalized = GrayRecognizerNormalization.VALUES[rounded];
                    for (int c = 0; c < 3; c++)
                        output[c * planeStride + destination + x] = normalized;
                }
            }
            if (direct != null) {
                for (int plane = 0; plane < 3; plane++) {
                    direct.position((plane * outHeight + y) * paddedWidth);
                    direct.put(output, plane * paddedWidth, paddedWidth);
                }
            }
        }
    }

    private static final class GrayDetectorNormalization {
        private static final float[][] VALUES = values();

        private static float[][] values() {
            float[] mean = {.485f, .456f, .406f}, std = {.229f, .224f, .225f};
            float[][] values = new float[3][256];
            for (int intensity = 0; intensity < 256; intensity++) {
                float value = intensity / 255f;
                for (int c = 0; c < 3; c++) values[c][intensity] = (value - mean[c]) / std[c];
            }
            return values;
        }
    }

    private static final class GrayRecognizerNormalization {
        private static final float[] VALUES = values();

        private static float[] values() {
            float[] values = new float[256];
            for (int intensity = 0; intensity < 256; intensity++) {
                float value = intensity / 255f;
                values[intensity] = (value - .5f) / .5f;
            }
            return values;
        }
    }

    private static float channel(int color, int shift) {
        int alpha = color >>> 24;
        if (alpha == 255) return (color >>> shift) & 255;
        return (((color >>> shift) & 255) * alpha + 255 * (255 - alpha)) / 255f;
    }

    static OcrText.Box inkBoundsGray(byte[] pixels, int width, OcrText.Box region) {
        return inkBounds(width, region, index -> (pixels[index] & 255) < 190);
    }

    /** Remove detector padding without searching beyond the CTC-assigned text area.
     * This is still an alignment estimate where neighboring glyphs overlap. */
    static OcrText.Box inkBounds(int[] pixels, int width, OcrText.Box region) {
        return inkBounds(width, region, index -> isColorInk(pixels[index]));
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

    private static OcrText.Box inkBounds(int width, OcrText.Box region, IntPredicate isInk) {
        int l = region.right, r = -1, t = region.bottom, b = -1;
        // A row's outermost ink is sufficient to update the crop bounds.
        for (int y = region.top; y < region.bottom; y++) {
            int row = y * width;
            int first = region.left;
            while (first < region.right && !isInk.test(row + first)) first++;
            if (first == region.right) continue;
            l = Math.min(l, first);
            t = Math.min(t, y);
            b = y;
            int last = region.right - 1;
            while (last > r && last > first && !isInk.test(row + last)) last--;
            r = Math.max(r, last);
        }
        return r < l ? region : new OcrText.Box(l, t, r + 1, b + 1);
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
        return List.of(
                new OcrText.Box(box.left, box.top, box.right, middle),
                new OcrText.Box(box.left, middle, box.right, box.bottom));
    }

    private static final int INITIAL_COMPONENT_QUEUE = 4_096;
    private static final int DENSE_COMPONENT_QUEUE = 65_536;

    /** Bounded connected text components from the detector probability map. */
    public static List<OcrText.Box> regions(float[][] map, int width, int height) {
        if (width < 1
                || height < 1
                || map == null
                || map.length == 0
                || map[0] == null
                || map[0].length == 0)
            throw new IllegalArgumentException("Invalid OCR detection map");
        int mh = map.length, mw = map[0].length;
        if ((long) mw * mh > 5_000_000)
            throw new IllegalArgumentException("Oversize detection map");
        long[] mask = new long[(mw * mh + 63) >>> 6];
        int foreground = 0;
        for (int y = 0; y < mh; y++) {
            if (Thread.currentThread().isInterrupted())
                throw new java.util.concurrent.CancellationException();
            float[] row = map[y];
            if (row == null || row.length != mw)
                throw new IllegalArgumentException("Ragged detection map");
            int offset = y * mw;
            for (int x = 0; x < mw; x++) {
                // CPU sigmoid kernels can overshoot an endpoint by one ULP.
                float probability = row[x];
                if (!(probability >= -0.000001f && probability <= 1.000001f))
                    throw new IllegalArgumentException("Invalid detector probability");
                if (probability > .3f) {
                    int at = offset + x;
                    mask[at >>> 6] |= 1L << at;
                    foreground++;
                }
            }
        }
        var result = new ArrayList<OcrText.Box>();
        if (foreground < 3) return result;
        // Each queued pixel is marked when added, so no component can exceed this count.
        int[] queue = new int[Math.min(INITIAL_COMPONENT_QUEUE, foreground)];
        for (int word = 0; word < mask.length;) {
            long bits = mask[word];
            if (bits == 0) {
                word++;
                continue;
            }
            int start = (word << 6) + Long.numberOfTrailingZeros(bits);
            int head = 0, tail = 1;
            queue[0] = start;
            mask[word] = bits & (bits - 1);
            int l = mw, r = 0, t = mh, b = 0;
            double score = 0;
            while (head < tail) {
                int at = queue[head++], x = at % mw, y = at / mw;
                l = Math.min(l, x);
                r = Math.max(r, x);
                t = Math.min(t, y);
                b = Math.max(b, y);
                score += map[y][x];
                for (int yy = Math.max(0, y - 1); yy <= Math.min(mh - 1, y + 1); yy++)
                    for (int xx = Math.max(0, x - 1); xx <= Math.min(mw - 1, x + 1); xx++) {
                        int next = yy * mw + xx;
                        int bucket = next >>> 6;
                            long bit = 1L << next;
                            if ((mask[bucket] & bit) != 0) {
                            mask[bucket] ^= bit;
                            if (tail == queue.length) {
                                int capacity =
                                        tail >= DENSE_COMPONENT_QUEUE
                                                ? foreground
                                                : Math.min(foreground, tail * 2);
                                queue = Arrays.copyOf(queue, capacity);
                            }
                            queue[tail++] = next;
                        }
                    }
            }
            if (tail < 3 || r - l < 2 || b - t < 2 || score / tail < .5) continue;
            double margin = (r - l + 1.0) * (b - t + 1) * 1.5 / (2 * (r - l + b - t + 2));
            int left = Math.max(0, (int) Math.floor((l - margin) * width / mw));
            int right = Math.min(width, (int) Math.ceil((r + 1 + margin) * width / mw));
            int top = Math.max(0, (int) Math.floor((t - margin) * height / mh));
            int bottom = Math.min(height, (int) Math.ceil((b + 1 + margin) * height / mh));
            if (right > left && bottom > top)
                result.add(new OcrText.Box(left, top, right, bottom));
            if (result.size() > 1000)
                throw new IllegalArgumentException("Too many OCR regions");
        }
        return result;
    }

    private static List<OcrText.Element> words(
            OcrCtcDecoder.Result decoded,
            OcrText.Box line,
            int steps,
            int paddedWidth,
            int contentWidth,
            int rasterWidth,
            IntPredicate isInk) {
        var result = new ArrayList<OcrText.Element>();
        var symbols = new ArrayList<OcrText.Symbol>();
        var text = new StringBuilder();
        var tokens = decoded.tokens();
        double unit = (double) paddedWidth / contentWidth * line.width() / steps;
        int wordLeft = 0, wordRight = 0;
        for (int i = 0; i <= tokens.size(); i++) {
            if (i == tokens.size() || tokens.get(i).text().isBlank()) {
                if (!symbols.isEmpty()) {
                    var wordBox = new OcrText.Box(wordLeft, line.top, wordRight, line.bottom);
                    result.add(
                            new OcrText.Element(
                                    text.toString(),
                                    inkBounds(rasterWidth, wordBox, isInk),
                                    symbols));
                    // Element snapshots its symbols, so the next word can reuse the buffer.
                    symbols.clear();
                    text.setLength(0);
                }
                continue;
            }
            var token = tokens.get(i);
            double center = (token.startStep() + token.endStep()) * .5;
            double begin =
                    i == 0
                            ? 0
                            : (tokens.get(i - 1).startStep()
                                            + tokens.get(i - 1).endStep()
                                            + 2 * center)
                                    / 4;
            double end =
                    i + 1 == tokens.size()
                            ? steps
                            : (tokens.get(i + 1).startStep()
                                            + tokens.get(i + 1).endStep()
                                            + 2 * center)
                                    / 4;
            int l =
                    Math.max(
                            line.left,
                            Math.min(line.right - 1, line.left + (int) Math.floor(begin * unit)));
            int r = Math.max(l + 1, Math.min(line.right, line.left + (int) Math.ceil(end * unit)));
            if (symbols.isEmpty()) wordLeft = l;
            wordRight = r;
            var symbolBox = new OcrText.Box(l, line.top, r, line.bottom);
            symbols.add(new OcrText.Symbol(token.text(), inkBounds(rasterWidth, symbolBox, isInk)));
            text.append(token.text());
        }
        return result;
    }
}
