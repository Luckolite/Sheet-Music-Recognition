// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/**
 * An unjoined upward arc to the right of a bare upward shaft does not own a beam.
 * A real hook must share the shaft root; an ascending beam must still meet it.
 */
final class DetachedRisingSlur {
    static boolean provesInShadow(byte[] gray, int width, int height, int x, int tip, float gap) {
        int from = tip - Math.round(gap * .81f), to = tip + Math.round(gap * 1.31f);
        int left = x - Math.round(gap * 2.3f), right = x - Math.round(gap * 1.36f);
        if (gray == null || gap < 8 || gap > 35 || left < 0 || right >= width || from < 0 || to >= height)
            return false;
        int[] tones = new int[32];
        int count = 0;
        for (int y = from; y <= to; y += 2)
            for (int col = left; col < right; col += 2) {
                tones[(gray[y * width + col] & 255) >>> 3]++;
                count++;
            }
        int target = Math.round(count * .85f), accumulated = 0, bucket = 0;
        while (bucket < tones.length - 1 && (accumulated += tones[bucket]) < target) bucket++;
        int paper = bucket * 8 + 4;
        return paper >= 76 && paper <= 156
                && proves(gray, width, height, x, tip, gap, paper - 24, paper - 21, true);
    }

    static boolean proves(byte[] gray, int width, int height, int x, int tip, float gap) {
        return proves(gray, width, height, x, tip, gap, 157, 180, false);
    }

    private static boolean proves(byte[] gray, int width, int height, int x, int tip, float gap,
            int darkness, int staffDarkness, boolean continuous) {
        if (gray == null) return false;
        int from = tip - Math.round(gap * .81f);
        int to = tip + Math.round(gap * 1.31f);
        int flank = Math.round(gap * 2.3f);
        if (gap < 8 || from < 0 || to >= height || x - flank < 0 || x + flank >= width)
            return false;
        int rootSide = Math.round(gap * .24f);
        int rootTop = tip - Math.round(gap * .25f);
        int rootBottom = tip + Math.round(gap * .31f);
        int rootRows = 0;
        int[] counts = new int[3], sums = new int[3];
        int[] runs = continuous ? new int[3] : null;
        int[] offsets = {
            Math.round(gap * .55f), Math.round(gap * .77f), Math.round(gap * 1.05f)
        };
        for (int y = from; y <= to; y++) {
            int row = y * width;
            boolean staff = staffRule(gray, row, x, gap, flank, staffDarkness);
            if (!staff && y >= rootTop && y <= rootBottom
                    && (dark(gray, row + x - rootSide, darkness) || dark(gray, row + x + rootSide, darkness))
                    && ++rootRows >= 2) return false;
            for (int i = 0; i < offsets.length; i++) {
                boolean ink = !staff && dark(gray, row + x + offsets[i], darkness);
                if (runs == null) {
                    if (ink) {
                        counts[i]++;
                        sums[i] += y - tip;
                    }
                } else if (ink) {
                    if (++runs[i] > counts[i]) {
                        counts[i] = runs[i];
                        sums[i] = runs[i] * (2 * (y - tip) - runs[i] + 1) / 2;
                    }
                } else runs[i] = 0;
            }
        }
        for (int count : counts) if (count < Math.max(2, Math.round(gap * .16f))) return false;
        float near = sums[0] / (float) counts[0];
        float middle = sums[1] / (float) counts[1];
        float far = sums[2] / (float) counts[2];
        return near - middle >= gap * .10f && middle - far >= gap * .10f
                && near - far >= gap * .38f;
    }

    private static boolean staffRule(byte[] gray, int row, int x, float gap, int flank, int darkness) {
        int start = Math.round(gap * 1.36f);
        int left = 0, right = 0;
        for (int d = start; d < flank; d++) {
            if (dark(gray, row + x - d, darkness)) left++;
            if (dark(gray, row + x + d, darkness)) right++;
        }
        return Math.min(left, right) >= (flank - start) * .8f;
    }

    private static boolean dark(byte[] gray, int i, int darkness) {
        return (gray[i] & 255) < darkness;
    }
}
