// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** One immutable raw-core graph per source window. No frame, glyph or musical authority is created. */
final class RawNumeralComponents {
    static final class Component {
        private final int[] pixels;
        final int left, top, right, bottom;

        Component(int[] queue, int size, int left, int top, int right, int bottom) {
            pixels = Arrays.copyOf(queue, size);
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        int size() {
            return pixels.length;
        }

        int pixel(int i) {
            return pixels[i];
        }
    }

    private final List<Component> components;
    final int left, top, right, bottom;

    private RawNumeralComponents(
            List<Component> components, int left, int top, int right, int bottom) {
        this.components = List.copyOf(components);
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    List<Component> components() {
        return components;
    }

    static RawNumeralComponents capture(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            ObservedFringeContinuation.Charge charge,
            Runnable newComponent) {
        return capture(gray, width, height, left, top, right, bottom, 165, charge, newComponent);
    }

    static RawNumeralComponents capture(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            int threshold,
            ObservedFringeContinuation.Charge charge,
            Runnable newComponent) {
        return capture(gray, width, height, left, top, right, bottom,
                threshold, charge, newComponent, 16_384);
    }

    static RawNumeralComponents captureLongWindow(
            byte[] gray, int width, int height, int left, int top, int right, int bottom) {
        return captureLongWindow(gray, width, height, left, top, right, bottom, 154);
    }

    static RawNumeralComponents captureLongWindow(
            byte[] gray, int width, int height, int left, int top, int right, int bottom,
            int threshold) {
        return capture(gray, width, height, left, top, right, bottom, threshold,
                RawNumeralScanPolicy.ALWAYS_CHARGE ? () -> {} : null, () -> {}, 650_000);
    }

    /** Builds independent pending masks for one bounded, multi-threshold phrase-bow read. */
    static LongWindowBatch batchLongWindow(
            byte[] gray, int width, int height, int left, int top, int right, int bottom, int[] levels) {
        int w = right - left + 1, h = bottom - top + 1;
        if (levels.length < 2 || levels.length > 4 || gray == null || width < 1 || height < 1
                || gray.length != (long) width * height || left < 0 || top < 0
                || right >= width || bottom >= height || left > right || top > bottom
                || w < 1 || w > 341 || h < 1 || h > 196)
            return null;
        int maxThreshold = 0;
        for (int level : levels) {
            if (level < 0 || level > 255) return null;
            maxThreshold = Math.max(maxThreshold, level);
        }
        int cells = w * h;
        BitSet[] pending = new BitSet[levels.length];
        for (int y = top, index = 0; y <= bottom; y++) {
            int source = y * width + left;
            for (int x = left; x <= right; x++, source++, index++) {
                int tone = gray[source] & 255;
                if (tone > maxThreshold) continue;
                for (int i = 0; i < levels.length; i++) {
                    if (tone > levels[i]) continue;
                    BitSet bits = pending[i];
                    if (bits == null) pending[i] = bits = new BitSet(cells);
                    bits.set(index);
                }
            }
        }
        return new LongWindowBatch(pending, width, height, left, top, right, bottom, w, cells);
    }

    static final class LongWindowBatch {
        private final BitSet[] pending;
        private final int width, height, left, top, right, bottom, w, cells;
        private int next;

        private LongWindowBatch(BitSet[] pending, int width, int height,
                int left, int top, int right, int bottom, int w, int cells) {
            this.pending = pending;
            this.width = width;
            this.height = height;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.w = w;
            this.cells = cells;
        }

        RawNumeralComponents captureNext() {
            BitSet bits = pending[next];
            pending[next++] = null;
            return capturePending(bits, width, height, left, top, right, bottom, w, cells);
        }
    }


    private static RawNumeralComponents capture(
            byte[] gray, int width, int height, int left, int top, int right, int bottom,
            int threshold, ObservedFringeContinuation.Charge charge, Runnable newComponent,
            int maxCells) {
        if ((RawNumeralScanPolicy.VALIDATE_THRESHOLD && (threshold < 0 || threshold > 255))
                || left > right || top > bottom)
            throw new IllegalArgumentException("raw core graph bounds");
        int w = right - left + 1, h = bottom - top + 1;
        if (gray == null
                || width < 1
                || height < 1
                || gray.length != (long) width * height
                || left < 0
                || top < 0
                || right >= width
                || bottom >= height
                || w < 1
                || h < 1
                || (long) w * h > maxCells)
            throw new IllegalArgumentException("raw core graph bounds");
        int cells = w * h;
        // Long captures install no-op budget and component callbacks.
        if (maxCells != 16_384)
            return captureUnseenDark(gray, width, height, left, top, right, bottom, threshold, w, cells);
        BitSet seen = null;
        int[] queue = null;
        var components = new ArrayList<Component>();
        for (int y = top, seed = 0; y <= bottom; y++) {
            int position = y * width + left;
            for (int x = left; x <= right; x++, position++, seed++) {
                if (RawNumeralScanPolicy.ALWAYS_CHARGE || maxCells == 16_384) charge.tick();
                if ((gray[position] & 255) > threshold || seen != null && seen.get(seed)) continue;
                newComponent.run();
                if (seen == null) {
                    seen = new BitSet(cells);
                    queue = new int[Math.min(64, cells)];
                }
                int take = 0, size = 1, l = width, r = -1, t = height, b = -1;
                queue[0] = position;
                seen.set(seed);
                while (take < size) {
                    if (RawNumeralScanPolicy.ALWAYS_CHARGE || maxCells == 16_384) charge.tick();
                    int pixel = queue[take++], yy = pixel / width, xx = pixel - yy * width;
                    l = Math.min(l, xx);
                    r = Math.max(r, xx);
                    t = Math.min(t, yy);
                    b = Math.max(b, yy);
                    int minX = Math.max(left, xx - 1), maxX = Math.min(right, xx + 1);
                    int lastY = Math.min(bottom, yy + 1);
                    for (int ny = Math.max(top, yy - 1); ny <= lastY; ny++) {
                        int next = (ny - top) * w + minX - left;
                        int neighbor = ny * width + minX;
                        for (int nx = minX; nx <= maxX; nx++, next++, neighbor++) {
                            if (RawNumeralScanPolicy.ALWAYS_CHARGE || maxCells == 16_384) charge.tick();
                            if (!seen.get(next) && (gray[neighbor] & 255) <= threshold) {
                                seen.set(next);
                                if (size == queue.length) {
                                    int capacity;
                                    if (RawNumeralScanPolicy.ALWAYS_CHARGE)
                                        capacity = size >= Math.min(8192, cells / 4) ? cells : size * 2;
                                    else capacity = size >= Math.min(maxCells == 16_384 ? 8192 : 4096, cells / 4)
                                            ? cells : size * (maxCells == 16_384 ? 2 : 4);
                                    queue = Arrays.copyOf(queue, capacity);
                                }
                                queue[size++] = neighbor;
                            }
                        }
                    }
                }
                // Keep the coordinate-freezing budget even though the queue already holds raw coordinates.
                if (RawNumeralScanPolicy.ALWAYS_CHARGE || maxCells == 16_384)
                    for (int i = 0; i < size; i++) charge.tick();
                components.add(new Component(queue, size, l, t, r, b));
            }
        }
        return new RawNumeralComponents(components, left, top, right, bottom);
    }


    /**
     * Uses an unseen-dark bitmap for the uncharged long-window path. Removing a bit on enqueue
     * preserves the original row-major seeds and FIFO order with the same neighbor traversal.
     */
    private static RawNumeralComponents captureUnseenDark(
            byte[] gray, int width, int height, int left, int top, int right, int bottom,
            int threshold, int w, int cells) {
        BitSet pending = null;
        for (int y = top, index = 0; y <= bottom; y++) {
            int source = y * width + left;
            for (int x = left; x <= right; x++, source++, index++) {
                if ((gray[source] & 255) > threshold) continue;
                if (pending == null) pending = new BitSet(cells);
                pending.set(index);
            }
        }
        return capturePending(pending, width, height, left, top, right, bottom, w, cells);
    }

    private static RawNumeralComponents capturePending(
            BitSet pending, int width, int height, int left, int top, int right, int bottom, int w, int cells) {
        if (pending == null)
            return new RawNumeralComponents(List.of(), left, top, right, bottom);

        var components = new ArrayList<Component>();
        int[] queue = new int[Math.min(64, cells)];
        for (int seed = pending.nextSetBit(0); seed >= 0; seed = pending.nextSetBit(seed + 1)) {
            int seedRow = seed / w;
            queue[0] = (top + seedRow) * width + left + seed - seedRow * w;
            pending.clear(seed);
            int take = 0, size = 1, l = width, r = -1, t = height, b = -1;
            while (take < size) {
                int pixel = queue[take++], y = pixel / width, x = pixel - y * width;
                l = Math.min(l, x);
                r = Math.max(r, x);
                t = Math.min(t, y);
                b = Math.max(b, y);
                int minX = Math.max(left, x - 1), maxX = Math.min(right, x + 1);
                int lastY = Math.min(bottom, y + 1);
                for (int ny = Math.max(top, y - 1); ny <= lastY; ny++) {
                    int next = (ny - top) * w + minX - left;
                    int neighbor = ny * width + minX;
                    for (int nx = minX; nx <= maxX; nx++, next++, neighbor++) {
                        if (!pending.get(next)) continue;
                        pending.clear(next);
                        if (size == queue.length) {
                            int capacity = RawNumeralScanPolicy.ALWAYS_CHARGE
                                    ? (size >= Math.min(8192, cells / 4) ? cells : size * 2)
                                    : (size >= Math.min(4096, cells / 4) ? cells : size * 4);
                            queue = Arrays.copyOf(queue, capacity);
                        }
                        queue[size++] = neighbor;
                    }
                }
            }
            components.add(new Component(queue, size, l, t, r, b));
        }
        return new RawNumeralComponents(components, left, top, right, bottom);
    }
}
