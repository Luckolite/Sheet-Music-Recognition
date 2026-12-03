// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Plans exact final pixel ownership for the checksum-pinned v3 decoder. */
final class CroppedTilePlan {
    static final int TILE = 320;
    static final int CORE = 192;
    static final int EDGE = 272;
    static final int CORE_INSET = 16;
    private static final int TIGHT = 224;
    private static final int MIN_CROPPED_JOBS = 32;
    private static final int OWNERSHIP_WORDS = TILE / Long.SIZE;
    private static final int MAX_DISTANCE = TILE / 2;
    private static final int MAX_PAGE_PIXELS = 20_000_000;

    record Box(int top, int bottom, int left, int right) {}

    /** A negative cropTop selects the original graph for this tile. */
    record Job(int row, int column, Box box, int cropTop) {}

    record EdgeCrop(int left, int[] tops) {}

    private record Tile(int row, int column, Box box) {}

    private record Axis(int[] peak, int[][] later, List<Integer> starts) {
        static Axis build(int size, List<Integer> starts) {
            int[] peak = new int[size];
            int[][] later = new int[starts.size()][TILE];
            for (int i = starts.size() - 1; i >= 0; i--) {
                int start = starts.get(i);
                System.arraycopy(peak, start, later[i], 0, TILE);
                for (int p = 0; p < TILE; p++) {
                    peak[start + p] = Math.max(peak[start + p], distance(p));
                }
            }
            return new Axis(peak, later, starts);
        }
    }

    /**
     * At a fixed column, a tile can own any threshold between its last
     * competing tile distance and its own distance. Separately record
     * columns for which this tile owns the maximum horizontal distance.
     */
    private static final class HorizontalOwners {
        private final long[] attainable = new long[(MAX_DISTANCE + 2) * OWNERSHIP_WORDS];
        private final long[] peakOwners = new long[attainable.length];

        HorizontalOwners(Axis axis, int tile) {
            long[] ends = new long[attainable.length];
            int start = axis.starts.get(tile);
            for (int x = 0; x < TILE; x++) {
                int own = distance(x);
                int later = axis.later[tile][x];
                int word = x >>> 6;
                long bit = 1L << (x & 63);
                if (later < own) {
                    attainable[(later + 1) * OWNERSHIP_WORDS + word] |= bit;
                    ends[(own + 1) * OWNERSHIP_WORDS + word] |= bit;
                    if (own == axis.peak[start + x])
                        peakOwners[own * OWNERSHIP_WORDS + word] |= bit;
                }
            }
            for (int i = OWNERSHIP_WORDS; i < attainable.length; i++) {
                attainable[i] = (attainable[i] | attainable[i - OWNERSHIP_WORDS]) & ~ends[i];
                peakOwners[i] |= peakOwners[i - OWNERSHIP_WORDS];
            }
        }

        long owned(int y, int peak, int later, int word) {
            int own = distance(y);
            // Where x's peak is at least y's, the global threshold is y's peak.
            long pixels =
                    own == peak && later < peak ? attainable[peak * OWNERSHIP_WORDS + word] : 0;
            // Else x's peak is the threshold, provided the y tile still owns it.
            int limit = Math.min(own, peak - 1);
            if (limit > later)
                pixels |=
                        peakOwners[limit * OWNERSHIP_WORDS + word]
                                & ~peakOwners[later * OWNERSHIP_WORDS + word];
            return pixels;
        }
    }

    final int window, left, croppedCount;
    final List<Job> jobs;
    private final Axis vertical, horizontal;
    private final int width;
    private final HorizontalOwners[] owners;

    private CroppedTilePlan(
            int window,
            int left,
            int croppedCount,
            List<Job> jobs,
            Axis vertical,
            Axis horizontal,
            int width,
            HorizontalOwners[] owners) {
        this.window = window;
        this.left = left;
        this.croppedCount = croppedCount;
        this.jobs = List.copyOf(jobs);
        this.vertical = vertical;
        this.horizontal = horizontal;
        this.width = width;
        this.owners = owners;
    }

    /**
     * The caller must first establish an all-background white prediction on this runtime.
     * Pixels outside the v3 receptive field depend only on white input and can stay zero.
     */
    static CroppedTilePlan create(
            byte[] gray, int width, int height, List<Integer> rows, List<Integer> columns) {
        long pixels = (long) width * height;
        if (width < TILE
                || height < TILE
                || pixels > MAX_PAGE_PIXELS
                || pixels != gray.length
                || (long) rows.size() * columns.size() < MIN_CROPPED_JOBS) return null;
        Axis vertical = Axis.build(height, rows), horizontal = Axis.build(width, columns);
        HorizontalOwners[] owners = new HorizontalOwners[columns.size()];
        List<Tile> tiles = new ArrayList<>();
        for (int row = 0; row < rows.size(); row++) {
            for (int column = 0; column < columns.size(); column++) {
                Box affected = affected(gray, width, rows.get(row), columns.get(column));
                if (affected == null) continue;
                HorizontalOwners columnOwners = owners[column];
                if (columnOwners == null) {
                    columnOwners = new HorizontalOwners(horizontal, column);
                    owners[column] = columnOwners;
                }
                Box owned = ownedBounds(vertical, row, columnOwners, affected);
                if (owned != null) tiles.add(new Tile(row, column, owned));
            }
        }
        Placement tight = place(tiles, TIGHT), core = place(tiles, CORE);
        Placement selected =
                core.count >= MIN_CROPPED_JOBS && 20 * core.count >= 19 * tight.count
                        ? core
                        : tight;
        if (selected.count < MIN_CROPPED_JOBS) return null;
        List<Job> jobs = new ArrayList<>(tiles.size());
        for (int i = 0; i < tiles.size(); i++) {
            Tile tile = tiles.get(i);
            jobs.add(new Job(tile.row, tile.column, tile.box, selected.tops[i]));
        }
        return new CroppedTilePlan(
                selected.window,
                selected.left,
                selected.count,
                jobs,
                vertical,
                horizontal,
                width,
                owners);
    }

    /** Full tiles can stitch directly to their final owners even when cropping is unavailable. */
    static CroppedTilePlan stockOwnership(int width, int height, List<Integer> rows, List<Integer> columns) {
        if (width < TILE || height < TILE || (long) width * height > MAX_PAGE_PIXELS) return null;
        var vertical = Axis.build(height, rows);
        var horizontal = Axis.build(width, columns);
        HorizontalOwners[] owners = new HorizontalOwners[columns.size()];
        for (int i = 0; i < owners.length; i++) owners[i] = new HorizontalOwners(horizontal, i);
        var boxes = new ArrayList<Job>(rows.size() * columns.size());
        var full = new Box(0, TILE, 0, TILE);
        for (int row = 0; row < rows.size(); row++) {
            for (int col = 0; col < columns.size(); col++) boxes.add(new Job(row, col, full, -1));
        }
        return new CroppedTilePlan(TILE, 0, 0, boxes, vertical, horizontal, width, owners);
    }

    int rowStart(Job job) {
        return vertical.starts.get(job.row);
    }

    int columnStart(Job job) {
        return horizontal.starts.get(job.column);
    }

    /** A single wider graph must cover every job currently assigned to the stock phase. */
    EdgeCrop edgeCrop() {
        if (croppedCount == jobs.size()) return null;
        int[] tops = new int[jobs.size()];
        int columns = (1 << ((TILE - EDGE) / 8 + 1)) - 1;
        for (int index = 0; index < jobs.size(); index++) {
            Job job = jobs.get(index);
            if (job.cropTop >= 0) continue;
            Box box = job.box;
            int top = 0;
            while (top <= TILE - EDGE && !fits(top, box.top, box.bottom, EDGE)) top += 8;
            if (top > TILE - EDGE) return null;
            tops[index] = top;

            for (int remaining = columns; remaining != 0; remaining &= remaining - 1) {
                int column = Integer.numberOfTrailingZeros(remaining);
                if (!fits(column * 8, box.left, box.right, EDGE)) columns &= ~(1 << column);
            }
            if (columns == 0) return null;
        }
        return new EdgeCrop(Integer.numberOfTrailingZeros(columns) * 8, tops);
    }

    /** Each output pixel has one final writer, so the graph shapes can run in either order. */
    void copy(Job job, long[] output, byte[] labels) {
        boolean cropped = job.cropTop >= 0;
        int extent = cropped ? window : TILE;
        int inset = cropped && extent == CORE ? CORE_INSET : 0;
        int startY = cropped ? job.cropTop + inset : 0;
        int startX = cropped ? left + inset : 0;
        copyAt(job, output, labels, extent, startY, startX);
    }

    void copyAt(Job job, long[] output, byte[] labels, int extent, int startY, int startX) {
        copyAt(job, output, null, labels, extent, startY, startX);
    }

    void copyAt(Job job, int[] output, byte[] labels, int extent, int startY, int startX) {
        copyAt(job, null, output, labels, extent, startY, startX);
    }

    private void copyAt(Job job, long[] output, int[] narrow, byte[] labels, int extent,
            int startY, int startX) {
        int length = narrow == null ? output.length : narrow.length;
        if (length != extent * extent) {
            throw new IllegalStateException("Unexpected OMR output size: " + length);
        }
        int rowStart = rowStart(job), colStart = columnStart(job);
        Box box = job.box;
        int first = box.left >>> 6, last = (box.right - 1) >>> 6;
        for (int y = box.top; y < box.bottom; y++) {
            int destination = (rowStart + y) * width + colStart;
            int source = (y - startY) * extent - startX;
            int yPeak = vertical.peak[rowStart + y], yLater = vertical.later[job.row][y];
            for (int word = first; word <= last; word++) {
                long pixels =
                        clip(
                                owners[job.column].owned(y, yPeak, yLater, word),
                                box,
                                word,
                                first,
                                last);
                int base = word << 6;
                while (pixels != 0) {
                    int begin = Long.numberOfTrailingZeros(pixels);
                    int end = begin + Long.numberOfTrailingZeros(~(pixels >>> begin));
                    if (narrow == null) {
                        for (int x = base + begin; x < base + end; x++)
                            labels[destination + x] = (byte) output[source + x];
                    } else {
                        for (int x = base + begin; x < base + end; x++)
                            labels[destination + x] = (byte) narrow[source + x];
                    }
                    if (end == Long.SIZE) break;
                    pixels &= -1L << end;
                }
            }
        }
    }

    private record Placement(int window, int left, int count, int[] tops) {}

    private static Placement place(List<Tile> tiles, int window) {
        int[] tops = new int[tiles.size()];
        int[] counts = new int[(TILE - TIGHT) / 8 + 1];
        for (int i = 0; i < tiles.size(); i++) {
            Box b = tiles.get(i).box;
            tops[i] = -1;
            for (int offset = 0; offset <= TILE - TIGHT; offset += 8) {
                if (fits(offset, b.top, b.bottom, window)) {
                    tops[i] = offset;
                    break;
                }
            }
            if (tops[i] < 0) continue;
            for (int c = 0; c < counts.length; c++) {
                if (fits(c * 8, b.left, b.right, window)) counts[c]++;
            }
        }
        int best = 0;
        for (int c = 1; c < counts.length; c++) {
            if (counts[c] > counts[best]) best = c;
        }
        int left = best * 8;
        for (int i = 0; i < tiles.size(); i++) {
            Box b = tiles.get(i).box;
            if (!fits(left, b.left, b.right, window)) tops[i] = -1;
        }
        return new Placement(window, left, counts[best], tops);
    }

    private static boolean fits(int offset, int first, int end, int window) {
        if (window == CORE) {
            int coreStart = offset + CORE_INSET;
            return first >= coreStart && end <= coreStart + CORE;
        }
        int limit = offset + window;
        return first >= (offset == 0 ? 0 : offset + CORE_INSET)
                && end <= (limit == TILE ? TILE : limit - CORE_INSET);
    }

    private static Box affected(byte[] gray, int width, int top, int left) {
        int firstY = TILE, lastY = -1, firstX = TILE, lastX = -1;
        for (int y = 0; y < TILE; y++) {
            int base = (top + y) * width + left;
            int x = 0;
            while (x < TILE && gray[base + x] == (byte) 255) x++;
            if (x == TILE) continue;
            firstY = Math.min(firstY, y);
            lastY = y;
            firstX = Math.min(firstX, x);
            // Find ink beyond the maximum already proved by another row.
            int bound = Math.max(x, lastX), right = TILE - 1;
            while (right > bound && gray[base + right] == (byte) 255) right--;
            lastX = right;
        }
        if (lastY < 0) return null;
        // The three v3 pooling levels align to eight. An output group starting
        // at p reads at most input positions p-78 through p+85 on either axis.
        return new Box(
                affectedStart(firstY),
                affectedEnd(lastY),
                affectedStart(firstX),
                affectedEnd(lastX));
    }

    private static int affectedStart(int firstInk) {
        return 8 * Math.max(0, (firstInk - 85 + 7) / 8);
    }

    private static int affectedEnd(int lastInk) {
        return Math.min(TILE, 8 * ((lastInk + 78) / 8 + 1));
    }

    private static Box ownedBounds(Axis vertical, int row, HorizontalOwners owners, Box box) {
        int top = TILE, bottom = 0, left = TILE, right = 0;
        int rowStart = vertical.starts.get(row);
        int first = box.left >>> 6, last = (box.right - 1) >>> 6;
        for (int y = box.top; y < box.bottom; y++) {
            int yPeak = vertical.peak[rowStart + y], yLater = vertical.later[row][y];
            for (int word = first; word <= last; word++) {
                long pixels = clip(owners.owned(y, yPeak, yLater, word), box, word, first, last);
                if (pixels == 0) continue;
                top = Math.min(top, y);
                bottom = y + 1;
                int base = word << 6;
                left = Math.min(left, base + Long.numberOfTrailingZeros(pixels));
                right = Math.max(right, base + Long.SIZE - Long.numberOfLeadingZeros(pixels));
            }
        }
        return bottom == 0 ? null : new Box(top, bottom, left, right);
    }

    private static long clip(long pixels, Box box, int word, int first, int last) {
        if (word == first) pixels &= -1L << (box.left & 63);
        if (word == last) pixels &= -1L >>> (-box.right & 63);
        return pixels;
    }

    static boolean owns(int y, int x, int yPeak, int yLater, int xPeak, int xLater) {
        int threshold = Math.min(yPeak, xPeak);
        // With >= in the row-major stitch, the last remaining row and column
        // win independently among tiles that can attain this threshold.
        return Math.min(distance(y), distance(x)) >= threshold
                && yLater < threshold
                && xLater < threshold;
    }

    private static int distance(int position) {
        return 1 + Math.min(position, TILE - 1 - position);
    }
}
