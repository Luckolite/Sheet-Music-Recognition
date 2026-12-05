// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Reads both hooked arms and the isolated numeral of a printed quarter-eighth pair. */
final class HookedQuarterEighth {
    private HookedQuarterEighth() {}

    record Mark(int left, int top, int right, int bottom) {}
    private record Arm(RawNumeralComponents.Component ink, int outerX, int innerY) {}

    static Mark find(byte[] gray, int width, int height, float x1, float x2,
            float y1, float y2, float gap, int stem) {
        return find(gray, width, height, x1, x2, y1, y2, gap, stem, false);
    }

    static Mark findRestBracket(byte[] gray, int width, int height, float x1, float x2,
            float y1, float y2, float gap, int side) {
        return find(gray, width, height, x1, x2, y1, y2, gap, side, true);
    }

    private static Mark find(byte[] gray, int width, int height, float x1, float x2,
            float y1, float y2, float gap, int stem, boolean allowSharedHook) {
        if (gap < 8 || gap > 30 || Math.abs(stem) != 1 || x2 - x1 < gap * 1.35f
                || x2 - x1 > gap * 5.5f || gray.length != (long) width * height) return null;
        int left = Math.max(0, Math.round(x1 - gap * 1.8f));
        int right = Math.min(width - 1, Math.round(x2 + gap * 1.6f));
        int top = Math.max(0, Math.round(stem > 0 ? y1 - gap * 8.0f : y2 + gap * 1.4f));
        int bottom = Math.min(height - 1, Math.round(stem > 0 ? y1 - gap * 1.4f : y2 + gap * 8.0f));
        if (left >= right || top >= bottom) return null;
        var components = RawNumeralComponents.captureLongWindow(
                gray, width, height, left, top, right, bottom, 155).components();
        Mark mark = null;
        for (var digit : components) {
            int h = digit.bottom - digit.top + 1, w = digit.right - digit.left + 1;
            if (h < gap * .85f || h > gap * 1.6f || w < gap * .60f || w > gap * 1.40f
                    || !TripletRhythmDetector.isIsolatedThree(digit, width)
                            && !CurledTupletThree.matches(digit, width)) continue;
            var a = arm(components, digit, width, x1, gap, stem, true);
            var b = arm(components, digit, width, x2, gap, stem, false);
            if (allowSharedHook && a == null)
                a = sharedArm(components, digit, gray, width, x1, gap, stem, true);
            if (allowSharedHook && b == null)
                b = sharedArm(components, digit, gray, width, x2, gap, stem, false);
            if (a == null || b == null
                    || Math.abs((digit.left + digit.right) - (a.outerX + b.outerX)) > gap * 1.10f
                    || Math.abs((digit.top + digit.bottom) - (a.innerY + b.innerY)) > gap * .70f)
                continue;
            if (mark != null) return null;
            mark = new Mark(a.outerX, Math.min(a.ink.top, b.ink.top),
                    b.outerX, Math.max(a.ink.bottom, b.ink.bottom));
        }
        return mark;
    }

    private static boolean alignedRail(int[] edge, float gap) {
        int a = edge.length / 6, b = edge.length - 1 - a;
        if (edge[a] == Integer.MIN_VALUE || edge[b] == Integer.MIN_VALUE) return false;
        float slope = (edge[b] - edge[a]) / (float) (b - a);
        if (Math.abs(slope) > .48f) return false;
        int matches = 0;
        for (int i = 0; i < edge.length; i++)
            if (Math.abs(edge[i] - (edge[a] + (i - a) * slope)) <= gap * .16f) matches++;
        return matches >= edge.length * .82f;
    }

    private static Arm arm(List<RawNumeralComponents.Component> candidates,
            RawNumeralComponents.Component digit, int stride, float head, float gap, int stem, boolean left) {
        for (var arm : candidates) {
            int w = arm.right - arm.left + 1, h = arm.bottom - arm.top + 1;
            int inner = left ? arm.right : arm.left, outer = left ? arm.left : arm.right;
            int space = left ? digit.left - inner : inner - digit.right;
            if (w < gap * .44f || w > gap * 3.8f || h < gap * .40f || h > gap * 1.65f
                    || Math.abs(outer - head) > gap * 1.45f || space < 1 || space > gap * .60f
                    || Math.abs((arm.top + arm.bottom) / 2f - (digit.top + digit.bottom) / 2f)
                            > gap * 1.10f) continue;
            int inside = Math.max(2, Math.round(gap * .28f));
            int[] away = new int[w];
            java.util.Arrays.fill(away, Integer.MIN_VALUE);
            var hookRows = new java.util.BitSet(h);
            for (int i = 0; i < arm.size(); i++) {
                int at = arm.pixel(i), x = at % stride, y = at / stride;
                int offset = x - arm.left;
                away[offset] = Math.max(away[offset], -stem * (y - arm.top));
                if (Math.abs(x - outer) <= inside) hookRows.set(y - arm.top);
            }
            if (hookRows.cardinality() >= Math.round(h * .74f) && alignedRail(away, gap)) {
                int innerEdge = left ? w - 2 : 1;
                if (away[innerEdge] == Integer.MIN_VALUE) continue;
                return new Arm(arm, outer, arm.top - stem * away[innerEdge]);
            }
        }
        return null;
    }

    /** Neighboring rest brackets can share one prong, joining the outer component. */
    private static Arm sharedArm(List<RawNumeralComponents.Component> components,
            RawNumeralComponents.Component digit, byte[] gray, int width, float head, float gap,
            int side, boolean left) {
        for (var arm : components) {
            int inner = left ? arm.right : arm.left;
            int space = left ? digit.left - inner : inner - digit.right;
            if (arm == digit || space < 1 || space > gap * .60f
                    || arm.bottom - arm.top > gap * 1.7f) continue;
            int start = Math.max(arm.left + 1, Math.round(head - gap * 1.45f));
            int end = Math.min(arm.right - 1, Math.round(head + gap * 1.45f));
            for (int x = start; x <= end; x++) {
                int length = Math.abs(inner - x);
                if (length < gap * .55f || length > gap * 3.8f) continue;
                for (int y = arm.top; y <= arm.bottom; y++) {
                    int prongEnd = y + side * Math.round(gap * .65f);
                    if (prongEnd < arm.top || prongEnd > arm.bottom
                            || !vertical(gray, width, x, y, prongEnd)) continue;
                    int ink = 0;
                    for (int c = Math.min(x, inner); c <= Math.max(x, inner); c++)
                        if (dark(gray, width, c, y - 1) || dark(gray, width, c, y)
                                || dark(gray, width, c, y + 1)) ink++;
                    if (ink >= (length + 1) * .89f) return new Arm(arm, x, y);
                }
            }
        }
        return null;
    }

    private static boolean vertical(byte[] gray, int width, int x, int from, int to) {
        int dark = 0;
        for (int y = Math.min(from, to); y <= Math.max(from, to); y++)
            if (dark(gray, width, x, y)) dark++;
        return dark >= (Math.abs(to - from) + 1) * .90f;
    }

    private static boolean dark(byte[] gray, int width, int x, int y) {
        return y >= 0 && y < gray.length / width && (gray[y * width + x] & 255) < 155;
    }
}
