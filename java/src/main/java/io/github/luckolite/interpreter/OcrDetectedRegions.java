// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CancellationException;

import static io.github.luckolite.interpreter.PortableOcr.PACKS_DETECTOR_MASK;

/** Detects region bounds and groups completed OCR lines in reading order. */
final class OcrDetectedRegions {
    private OcrDetectedRegions() {}

    private static final int INITIAL_COMPONENT_QUEUE = 4_096;
    private static final int DENSE_COMPONENT_QUEUE = 65_536;

    static final class UncertainDetectorMap extends RuntimeException {}

    /** Floods detector components in source-pixel order. */
    static List<OcrText.Box> regions(float[][] map, int width, int height, boolean guard) {
        if (width < 1 || height < 1 || map == null || map.length == 0
                || map[0] == null || map[0].length == 0)
            throw new IllegalArgumentException("Invalid OCR detection map");
        int mh = map.length, mw = map[0].length;
        if ((long) mw * mh > 5_000_000)
            throw new IllegalArgumentException("Oversize detection map");
        int cells = mw * mh;
        BitSet sparse;
        long[] packed;
        int foreground;
        int[] queue;
        if (PACKS_DETECTOR_MASK) {
            packed = new long[(cells + 63) >>> 6];
            foreground = 0;
        } else {
            sparse = new BitSet(cells);
            queue = new int[Math.min(INITIAL_COMPONENT_QUEUE, cells)];
        }
        for (int y = 0; y < mh; y++) {
            if (Thread.currentThread().isInterrupted()) throw new CancellationException();
            if (PACKS_DETECTOR_MASK) {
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
                        packed[at >>> 6] |= 1L << at;
                        foreground++;
                    }
                }
            } else {
                if (map[y] == null || map[y].length != mw)
                    throw new IllegalArgumentException("Ragged detection map");
                for (int x = 0; x < mw; x++) {
                    // The preferred detector map needs a reference retry near either decision threshold.
                    if (!Float.isFinite(map[y][x]) || map[y][x] < -0.000001f || map[y][x] > 1.000001f) {
                        if (guard) throw new UncertainDetectorMap();
                        throw new IllegalArgumentException("Invalid detector probability");
                    }
                    if (guard && Math.abs(map[y][x] - .3f) <= .0003f) throw new UncertainDetectorMap();
                    if (map[y][x] > .3f) sparse.set(y * mw + x);
                }
            }
        }
        var result = new ArrayList<OcrText.Box>();
        if (PACKS_DETECTOR_MASK) {
            if (foreground < 3) return result;
            // Each queued pixel is marked when added, so no component can exceed this count.
            queue = new int[Math.min(INITIAL_COMPONENT_QUEUE, foreground)];
        }
        int cursor = PACKS_DETECTOR_MASK ? 0 : sparse.nextSetBit(0);
        while (PACKS_DETECTOR_MASK ? cursor < packed.length : cursor >= 0) {
            int start;
            long bits;
            if (PACKS_DETECTOR_MASK) {
                bits = packed[cursor];
                if (bits == 0) {
                    cursor++;
                    continue;
                }
                start = (cursor << 6) + Long.numberOfTrailingZeros(bits);
            } else {
                start = cursor;
            }
            int head = 0, tail = 1;
            queue[0] = start;
            if (PACKS_DETECTOR_MASK) packed[cursor] = bits & (bits - 1);
            else sparse.clear(start);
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
                        int bucket;
                        long bit;
                        if (PACKS_DETECTOR_MASK) {
                            bucket = next >>> 6;
                            bit = 1L << next;
                        }
                        if (PACKS_DETECTOR_MASK ? (packed[bucket] & bit) != 0 : sparse.get(next)) {
                            if (PACKS_DETECTOR_MASK) packed[bucket] ^= bit;
                            else sparse.clear(next);
                            if (tail == queue.length) {
                                int capacity = tail >= DENSE_COMPONENT_QUEUE
                                        ? (PACKS_DETECTOR_MASK ? foreground : cells)
                                        : Math.min(PACKS_DETECTOR_MASK ? foreground : cells, tail * 2);
                                queue = Arrays.copyOf(queue, capacity);
                            }
                            queue[tail++] = next;
                        }
                    }
            }
            if (tail >= 3 && r - l >= 2 && b - t >= 2) {
                double confidence = score / tail;
                if (!PACKS_DETECTOR_MASK && guard && Math.abs(confidence - .5) <= .0003)
                    throw new UncertainDetectorMap();
                if (!(confidence < .5)) {
                    var box = detectorBox(l, t, r, b, width, height, mw, mh);
                    if (box != null) result.add(box);
                    if (result.size() > 1000)
                        throw new IllegalArgumentException("Too many OCR regions");
                }
            }
            if (!PACKS_DETECTOR_MASK) cursor = sparse.nextSetBit(start + 1);
        }
        return result;
    }

    static OcrText.Box detectorBox(
            int l, int t, int r, int b, int width, int height, int mw, int mh) {
        double margin = (r - l + 1.0) * (b - t + 1) * 1.5 / (2 * (r - l + b - t + 2));
        int left = Math.max(0, (int) Math.floor((l - margin) * width / mw));
        int right = Math.min(width, (int) Math.ceil((r + 1 + margin) * width / mw));
        int top = Math.max(0, (int) Math.floor((t - margin) * height / mh));
        int bottom = Math.min(height, (int) Math.ceil((b + 1 + margin) * height / mh));
        return right > left && bottom > top ? new OcrText.Box(left, top, right, bottom) : null;
    }

    static List<OcrText.Box> splitStackedBox(OcrText.Box box, int middle) {
        return List.of(
                new OcrText.Box(box.left, box.top, box.right, middle),
                new OcrText.Box(box.left, middle, box.right, box.bottom));
    }

    static OcrText groupLines(ArrayList<OcrText.Line> lines) {
        lines.sort(
                Comparator.comparingInt((OcrText.Line l) -> l.box().top)
                        .thenComparingInt(l -> l.box().left));
        var blocks = PortableOcr.PRESIZES_DETECTED_BLOCKS
                ? new ArrayList<OcrText.Block>(lines.size()) : new ArrayList<OcrText.Block>();
        var text = new StringBuilder();
        for (var line : lines) {
            if (text.length() > 0) text.append('\n');
            text.append(line.text());
            blocks.add(new OcrText.Block(line.text(), line.box(), List.of(line)));
        }
        return new OcrText(text.toString(), blocks, OcrText.Grouping.DETECTED_LINES);
    }
}
