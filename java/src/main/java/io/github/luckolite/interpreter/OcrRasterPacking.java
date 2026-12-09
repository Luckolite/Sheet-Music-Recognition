// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Arrays;
import java.util.function.IntPredicate;

import static io.github.luckolite.interpreter.PortableOcr.CACHES_PACKING_GEOMETRY;
import static io.github.luckolite.interpreter.PortableOcr.SKIPS_OPAQUE_ALPHA_BLEND;

/** Raster preparation and tensor packing shared by the portable OCR backends. */
abstract class OcrRasterPacking {
    /** Snapshot only opaque equal-channel input; other rasters retain ARGB. */
    static byte[] opaqueGrayCopy(int[] pixels, int width, int height) {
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

    /** Materialize at a platform boundary that requires opaque ARGB. */
    public static int[] opaqueGrayPixels(byte[] gray) {
        int[] pixels = new int[gray.length];
        for (int i = 0; i < pixels.length; i++) {
            int value = gray[i] & 255;
            pixels[i] = 0xff000000 | (value << 16) | (value << 8) | value;
        }
        return pixels;
    }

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

    /** Materialize an in-bounds grayscale OCR crop with optional white padding. */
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

    /** Half-pixel bilinear resize, white alpha composition, and CHW normalization. */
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
        normalizeArgbRows(pixels, width, left, top, right, bottom,
                outWidth, outHeight, paddedWidth, detector, output, null);
        return output;
    }

    static void normalizeArgbDetectorInto(int[] pixels, int width, int height, int outWidth,
            int outHeight, DetectorInputArena.Lease lease) {
        normalizeArgbRows(pixels, width, 0, 0, width, height,
                outWidth, outHeight, outWidth, true, lease.row(), lease.input());
        lease.input().position(0);
    }

    static void normalizeGrayDetectorInto(GrayView gray, int width, int height, int outWidth,
            int outHeight, DetectorInputArena.Lease lease) {
        normalizeGrayRows(gray, 0, 0, width, height, outWidth, outHeight, outWidth, true,
                lease.row(), lease.input());
        lease.input().position(0);
    }

    private static void normalizeArgbRows(int[] pixels, int width, int left, int top,
            int right, int bottom, int outWidth, int outHeight, int paddedWidth,
            boolean detector, float[] output, FloatBuffer direct) {
        int planeStride = direct == null ? paddedWidth * outHeight : paddedWidth;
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
            int outputRow = direct == null ? y * paddedWidth : 0;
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
                    output[c * planeStride + outputRow + x] =
                            detector ? (value - mean[c]) / std[c] : (value - .5f) / .5f;
                }
            }
            if (direct != null) putDirectRow(direct, output, paddedWidth, outHeight, y);
        }
    }

    /** Use the same resize and normalization for an opaque unsigned gray raster. */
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

    static float[] normalizeGrayView(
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

    static FloatBuffer normalizeGrayDirect(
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

    static void normalizeGrayRows(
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
        byte[] pixels;
        int stride, offset, scale;
        if (CACHES_PACKING_GEOMETRY) {
            pixels = gray.pixels();
            stride = gray.stride();
            offset = gray.offset();
            scale = gray.scale();
        } else {
            pixels = gray.pixels;
            scale = gray.scale;
        }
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
            int row0 = CACHES_PACKING_GEOMETRY ? offset + (y0 / scale) * stride : gray.row(y0);
            int row1 = CACHES_PACKING_GEOMETRY ? offset + (y1 / scale) * stride : gray.row(y1);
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
            if (direct != null) putDirectRow(direct, output, paddedWidth, outHeight, y);
        }
    }

    private static void putDirectRow(FloatBuffer direct, float[] row, int width, int height, int y) {
        for (int plane = 0; plane < 3; plane++) {
            direct.position((plane * height + y) * width);
            direct.put(row, plane * width, width);
        }
    }

    /** One lazily allocated, non-blocking lease per native detector session. */
    static final class DetectorInputArena implements AutoCloseable {
        static final int MAX_WIDTH = 2048;
        static final int MAX_HEIGHT = 192;
        private static final boolean TRACE = Boolean.getBoolean("reader.ocr.detector.input.trace");

        private FloatBuffer storage;
        private float[] row;
        private boolean borrowed;
        private boolean closed;

        synchronized Lease borrow(int width, int height) {
            if (closed || borrowed || width != MAX_WIDTH || height < 64 || height > MAX_HEIGHT
                    || height % 32 != 0) return null;
            if (storage == null) {
                var buffer = ByteBuffer.allocateDirect(3 * MAX_WIDTH * MAX_HEIGHT * Float.BYTES)
                        .order(ByteOrder.nativeOrder()).asFloatBuffer();
                var scratch = new float[3 * MAX_WIDTH];
                storage = buffer;
                row = scratch;
                if (TRACE) System.err.printf("OCR_BULK_INPUT_ALLOC owner=%x bytes=%d rowBytes=%d%n",
                        System.identityHashCode(this), buffer.capacity() * Float.BYTES, scratch.length * Float.BYTES);
            }
            FloatBuffer view = storage.duplicate();
            view.clear().limit(3 * width * height);
            var lease = new Lease(view, row);
            borrowed = true;
            return lease;
        }

        @Override public synchronized void close() {
            closed = true;
            storage = null;
            row = null;
        }

        final class Lease implements AutoCloseable {
            private FloatBuffer input;
            private float[] row;

            private Lease(FloatBuffer input, float[] row) {
                this.input = input;
                this.row = row;
            }

            FloatBuffer input() {
                if (input == null) throw new IllegalStateException("Detector input lease is closed");
                return input;
            }

            float[] row() {
                if (row == null) throw new IllegalStateException("Detector input lease is closed");
                return row;
            }

            void trace(boolean gray, int width, int height) {
                if (TRACE) System.err.printf("OCR_BULK_INPUT_CALL owner=%x raster=%s width=%d height=%d%n",
                        System.identityHashCode(DetectorInputArena.this), gray ? "gray" : "argb", width, height);
            }

            @Override public void close() {
                synchronized (DetectorInputArena.this) {
                    if (input == null) return;
                    input = null;
                    row = null;
                    borrowed = false;
                }
            }
        }
    }

    static float channel(int color, int shift) {
        int alpha = color >>> 24;
        if (SKIPS_OPAQUE_ALPHA_BLEND && alpha == 255) return (color >>> shift) & 255;
        return (((color >>> shift) & 255) * alpha + 255 * (255 - alpha)) / 255f;
    }

    static final class GrayView {
        final byte[] pixels;
        final int stride, offset, scale;

        GrayView(byte[] pixels, int stride, int offset, int scale) {
            this.pixels = pixels;
            this.stride = stride;
            this.offset = offset;
            this.scale = scale;
        }

        byte[] pixels() { return pixels; }
        int stride() { return stride; }
        int offset() { return offset; }
        int scale() { return scale; }

        int row(int y) {
            return offset + (y / scale) * stride;
        }

        IntPredicate ink(int width) {
            if (stride == width && offset == 0 && scale == 1)
                return index -> (pixels[index] & 255) < 190;
            return index -> (pixels[offset + (index / width / scale) * stride
                    + index % width / scale] & 255) < 190;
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
}
