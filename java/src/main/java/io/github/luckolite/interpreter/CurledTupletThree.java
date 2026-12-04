// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.function.Predicate;

/** Decodes the two recessed bowls in a printed three with curled terminals. */
final class CurledTupletThree {
    private CurledTupletThree() {}

    static RawNumeralComponents.Component find(byte[] pixels, int width, int height,
            float firstX, float lastX, float topHead, float bottomHead, float gap, int stem,
            Predicate<RawNumeralComponents.Component> owns) {
        if (gap < 6 || gap > 32 || stem == 0 || pixels == null
                || pixels.length != (long) width * height) return null;
        float middle = (firstX + lastX) / 2;
        int left = Math.max(0, Math.round(middle - gap * 1.9f));
        int right = Math.min(width - 1, Math.round(middle + gap * 1.9f));
        int top = Math.max(0, Math.round(stem > 0 ? topHead - gap * 6.2f : bottomHead + gap * 2.5f));
        int bottom = Math.min(height - 1,
                Math.round(stem > 0 ? topHead - gap * 2.5f : bottomHead + gap * 6.2f));
        if (left >= right || top >= bottom) return null;
        var components = RawNumeralComponents.captureLongWindow(
                pixels, width, height, left, top, right, bottom, 165).components();
        RawNumeralComponents.Component match = null;
        for (var component : components) {
            int w = component.right - component.left + 1, h = component.bottom - component.top + 1;
            if (component.left <= left || component.right >= right || component.top <= top
                    || component.bottom >= bottom || h < gap * .9f || h > gap * 1.6f
                    || Math.abs((component.left + component.right) / 2f - middle) > gap * 1.15f
                    || !matches(component, width) || !owns.test(component)) continue;
            if (match != null) return null;
            match = component;
        }
        return match;
    }

    static boolean matches(RawNumeralComponents.Component component, int stride) {
        int width = component.right - component.left + 1, height = component.bottom - component.top + 1;
        if (width < 9 || height < 12 || width < height * .65 || width > height * 1.12) return false;
        var ink = new boolean[height][width];
        var first = new int[height];
        var last = new int[height];
        Arrays.fill(first, width);
        Arrays.fill(last, -1);
        for (int i = 0; i < component.size(); i++) {
            int pixel = component.pixel(i);
            int x = pixel % stride - component.left, y = pixel / stride - component.top;
            ink[y][x] = true;
            first[y] = Math.min(x, first[y]);
            last[y] = Math.max(x, last[y]);
        }
        int indentation = Math.max(1, Math.round(width * .07f));
        int waist = extreme(last, .43f, .53f, false);
        int upperWing = extreme(last, 0, .37f, true);
        int lowerWing = extreme(last, .58f, .79f, true);
        if (upperWing - waist < indentation || lowerWing - waist < indentation
                || lowerWing - extreme(last, .91f, 1, true) < indentation
                || extreme(first, 0, .30f, false) - extreme(first, .60f, 1, false) < indentation)
            return false;
        var upper = pockets(ink, first, last, .08f, .38f, .13f);
        var lower = pockets(ink, first, last, .58f, .86f, .18f);
        return upper.length >= 3 && lower.length >= 3
                && upper[upper.length / 2] >= lower[lower.length / 2] + indentation
                && enclosedPaper(ink) <= 2;
    }

    private static int extreme(int[] edge, float start, float end, boolean max) {
        int result = max ? Integer.MIN_VALUE : Integer.MAX_VALUE;
        for (int i = Math.round(start * edge.length); i < Math.round(end * edge.length); i++)
            result = max ? Math.max(edge[i], result) : Math.min(edge[i], result);
        return result;
    }

    private static int[] pockets(boolean[][] ink, int[] first, int[] last,
            float top, float bottom, float fraction) {
        int h = ink.length, w = ink[0].length;
        int[] positions = new int[h];
        int count = 0, minimum = Math.max(2, Math.round(w * fraction));
        for (int y = Math.round(h * top); y < Math.round(h * bottom); y++) {
            for (int x = first[y] + 3; x < last[y]; x++) {
                if (ink[y][x] || !ink[y][x - 1]) continue;
                int end = x + 1;
                while (end < last[y] && !ink[y][end]) end++;
                if (end - x < minimum) continue;
                int rebound = 0;
                for (int i = end; i <= last[y]; i++) if (ink[y][i]) rebound++;
                if (rebound < Math.round(w * .23f)) continue;
                positions[count++] = end;
                break;
            }
        }
        Arrays.sort(positions, 0, count);
        return Arrays.copyOf(positions, count);
    }

    private static int enclosedPaper(boolean[][] ink) {
        int h = ink.length, w = ink[0].length;
        var open = new boolean[h][w];
        int[] queue = new int[h * w];
        int head = 0, tail = 0, paper = 0;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                if (ink[y][x]) continue;
                paper++;
                if (x == 0 || x == w - 1 || y == 0 || y == h - 1) {
                    open[y][x] = true;
                    queue[tail++] = y * w + x;
                }
            }
        int[] dx = {-1, 1, 0, 0}, dy = {0, 0, -1, 1};
        while (head < tail) {
            int cell = queue[head++];
            for (int i = 0; i < dx.length; i++) {
                int x = cell % w + dx[i], y = cell / w + dy[i];
                if (x < 0 || x >= w || y < 0 || y >= h || ink[y][x] || open[y][x]) continue;
                open[y][x] = true;
                queue[tail++] = y * w + x;
            }
        }
        return paper - tail;
    }
}
