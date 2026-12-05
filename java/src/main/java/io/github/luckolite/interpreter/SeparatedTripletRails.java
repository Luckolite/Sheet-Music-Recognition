// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Traces numbered beams with a thickness requirement that excludes staff rules. */
final class SeparatedTripletRails {
    private SeparatedTripletRails() {}

    record Rail(float left, float right, float leftY, float rightY) {
        float y(float x) {
            return leftY + (rightY - leftY) * (x - left) / (right - left);
        }
    }

    private record Tip(int x, int y) {}

    static Rail read(byte[] gray, int width, int height, float[] xs, float[] ys, float gap, int stem) {
        if (gray == null || gray.length != (long) width * height || xs.length < 3 || xs.length != ys.length
                || gap < 8 || gap > 30 || Math.abs(stem) != 1) return null;
        var tips = new Tip[xs.length];
        for (int i = 0; i < xs.length; i++) {
            if (i > 0 && (xs[i] - xs[i - 1] < gap * .85f || xs[i] - xs[i - 1] > gap * 4.5f))
                return null;
            tips[i] = shaftTip(gray, width, height, xs[i], ys[i], gap, stem);
            if (tips[i] == null) return null;
        }
        Tip first = tips[0], last = tips[tips.length - 1];
        float inset = stem * gap * .18f;
        var rail = new Rail(first.x, last.x, first.y + inset, last.y + inset);
        if (Math.abs(rail.rightY - rail.leftY) > (rail.right - rail.left) * .35f) return null;
        for (int i = 1; i < tips.length; i++) {
            Tip previous = tips[i - 1], tip = tips[i];
            if (Math.abs(rail.y(tip.x) - tip.y - inset) > gap * .24f
                    || !bridge(gray, width, height, rail, previous.x, tip.x, gap)) return null;
        }
        return rail;
    }

    private static Tip shaftTip(byte[] gray, int width, int height, float x, float y, float gap, int stem) {
        int left = Math.round(x + Math.min(stem * .75f, stem * .30f) * gap);
        int right = Math.round(x + Math.max(stem * .75f, stem * .30f) * gap);
        int first = Math.round(gap * .60f), last = (int) (gap * 6.6f);
        int maxBlank = (int) Math.ceil(gap * .12f);
        Tip tip = null;
        int longest = 0;
        for (int column = Math.max(0, left); column <= Math.min(width - 1, right); column++) {
            int blank = 0;
            for (int travel = first; travel <= last; travel++) {
                int row = Math.round(y) - travel * stem;
                if (row < 0 || row >= height) break;
                if ((gray[row * width + column] & 255) < 165) {
                    blank = 0;
                    if (travel > longest) {
                        longest = travel;
                        tip = new Tip(column, row);
                    }
                } else if (++blank > maxBlank) break;
            }
        }
        return longest < gap * 1.65f ? null : tip;
    }

    private static boolean bridge(byte[] gray, int width, int height, Rail rail, int from, int to, float gap) {
        int margin = Math.max(2, Math.round(gap * .23f));
        int start = from + margin, end = to - margin;
        int occupied = 0, blank = 0;
        int maxBlank = (int) Math.ceil(gap * .25f);
        for (int x = start; x <= end; x++) {
            if (thick(gray, width, height, x, rail.y(x), gap)) {
                occupied++;
                blank = 0;
            } else if (++blank > maxBlank) return false;
        }
        return end >= start && occupied >= (end - start + 1) * .87f;
    }

    static boolean leadingSecondary(byte[] pixels, int width, int height, Rail rail,
            float[] xs, float gap, int stem) {
        if (xs.length != 4) return true;
        float displacement = rail.left - xs[0];
        int next = Math.round(displacement + (xs[1] + xs[2]) * .5f);
        int low = Math.round(gap * .55f), high = (int) (gap * 1.30f);
        for (int offset = low; offset <= high; offset++) {
            if (thick(pixels, width, height, next, rail.y(next) + offset * stem, gap)) continue;
            int hits = 0;
            for (float fraction : new float[] {.30f, .50f, .70f}) {
                int x = Math.round(rail.left + (xs[1] - xs[0]) * fraction);
                if (thick(pixels, width, height, x, rail.y(x) + offset * stem, gap)) hits++;
            }
            if (hits == 3) return true;
        }
        return false;
    }

    static boolean separated(byte[] pixels, int width, int height, Rail first, Rail next, float gap) {
        int margin = Math.round(gap * .25f);
        int start = Math.round(first.right) + margin, end = Math.round(next.left) - margin;
        if (end - start < gap * .35f) return false;
        var boundary = new Rail(first.right, next.left, first.rightY, next.leftY);
        int clear = 0;
        for (int x = start; x <= end; x++)
            if (!thick(pixels, width, height, x, boundary.y(x), gap)) clear++;
        return clear >= (end - start + 1) * .80f;
    }

    static boolean clearBefore(byte[] pixels, int width, int height, Rail next, float priorX, float gap) {
        int start = Math.round(priorX + gap * .45f), end = Math.round(next.left - gap * .32f);
        if (end - start < gap * .30f) return false;
        int clear = 0;
        for (int x = start; x <= end; x++)
            if (!thick(pixels, width, height, x, next.y(x), gap)) clear++;
        return clear >= (end - start + 1) * .85f;
    }

    private static boolean thick(byte[] gray, int width, int height, int x, float y, float gap) {
        int radius = Math.max(2, Math.round(gap * .13f)), center = Math.round(y);
        if (x < 0 || x >= width || center - radius < 0 || center + radius >= height) return false;
        int consecutive = 0;
        for (int row = center - radius; row <= center + radius; row++) {
            consecutive = (gray[row * width + x] & 255) < 155 ? consecutive + 1 : 0;
            if (consecutive >= 2 * radius) return true;
        }
        return false;
    }

    static RawNumeralComponents.Component numeral(byte[] gray, int width, int height,
            Rail rail, float gap, int stem) {
        int left = Math.max(0, Math.round(rail.left - gap * .15f));
        int right = Math.min(width - 1, Math.round(rail.right + gap * .15f));
        float high = Math.min(rail.leftY, rail.rightY), low = Math.max(rail.leftY, rail.rightY);
        int top = Math.max(0, Math.round(stem > 0 ? high - gap * 4.5f : high + gap * .35f));
        int bottom = Math.min(height - 1, Math.round(stem > 0 ? low - gap * .35f : low + gap * 4.5f));
        for (int level : new int[] {165, 145}) {
            RawNumeralComponents.Component match = null;
            var components = RawNumeralComponents.captureLongWindow(
                    gray, width, height, left, top, right, bottom, level).components();
            for (var c : components) {
                float mid = (c.left + c.right) / 2f, range = (mid - rail.left) / (rail.right - rail.left);
                float distance = stem > 0 ? rail.y(mid) - c.bottom : c.top - rail.y(mid);
                int glyphHeight = c.bottom - c.top + 1;
                if (c.left <= left || c.right >= right || c.top <= top || c.bottom >= bottom
                        || range < .17f || range > .83f || glyphHeight < gap * .82f || glyphHeight > gap * 1.62f
                        || distance < gap * .45f || distance > gap * 3.20f
                        || !TripletRhythmDetector.isIsolatedThree(c, width) && !CurledTupletThree.matches(c, width))
                    continue;
                if (match != null) return null;
                match = c;
            }
            if (match != null) return match;
        }
        return null;
    }
}
