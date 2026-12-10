// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayDeque;
import java.util.ArrayList;

/** Four-connected dark ink in a bounded raster crop of printed credits. */
final class CreditInkComponents {
    private CreditInkComponents() {}

    record Ink(int left, int top, int right, int bottom, int count) {
        int width() {
            return right - left + 1;
        }

        int height() {
            return bottom - top + 1;
        }
    }

    static ArrayList<Ink> components(int[] pixels, int width, int height) {
        boolean[] seen = new boolean[pixels.length];
        var parts = new ArrayList<Ink>();
        for (int start = 0; start < pixels.length; start++) {
            if (seen[start] || !dark(pixels[start])) continue;
            var pending = new ArrayDeque<Integer>();
            pending.add(start);
            seen[start] = true;
            int left = width, top = height, right = -1, bottom = -1, count = 0;
            while (!pending.isEmpty()) {
                int at = pending.removeFirst(), x = at % width, y = at / width;
                left = Math.min(left, x);
                right = Math.max(right, x);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y);
                count++;
                if (x > 0) visit(at - 1, pixels, seen, pending);
                if (x + 1 < width) visit(at + 1, pixels, seen, pending);
                if (y > 0) visit(at - width, pixels, seen, pending);
                if (y + 1 < height) visit(at + width, pixels, seen, pending);
            }
            if (count >= 3) parts.add(new Ink(left, top, right, bottom, count));
        }
        return parts;
    }

    static void visit(int at, int[] pixels, boolean[] seen, ArrayDeque<Integer> pending) {
        if (!seen[at] && dark(pixels[at])) {
            seen[at] = true;
            pending.add(at);
        }
    }

    static boolean dark(int color) {
        return ((color >> 16 & 255) * 30 + (color >> 8 & 255) * 59 + (color & 255) * 11) / 100
                < 135;
    }
}
