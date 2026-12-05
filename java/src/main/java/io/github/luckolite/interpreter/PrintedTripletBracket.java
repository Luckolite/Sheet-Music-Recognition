// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.function.Predicate;

/** Identifies a captured contour that is one arm of a visibly numbered triplet bracket. */
final class PrintedTripletBracket {
    private record Arm(float slope, float innerY) {}

    private PrintedTripletBracket() {}

    static PrintedSlurPageCapture.Result exclude(PrintedSlurPageCapture.Result result, int page,
            List<? extends PrintedSlurPageCapture.Frame<?>> frames, byte[] source, byte[] prepared,
            int width, int height) {
        var input = result.source();
        Predicate<ScoreSlurPages.Span> keep = span -> {
            if (span.evidence().size() != 1 || span.lineType() != ScoreSlurSpan.LineType.SOLID
                    || span.placement() != ScoreSlurSpan.Placement.ABOVE) return true;
            var e = span.evidence().get(0);
            if (e.pageIndex() != page || e.startX() >= e.endX()) return true;
            float x0 = e.startX() * width, x1 = e.endX() * width;
            float y0 = e.startY() * height, y1 = e.endY() * height;
            for (var frame : frames) {
                if (x0 < frame.left() || x1 > frame.right() || y0 < frame.top()
                        || y0 > frame.bottom() || y1 < frame.top() || y1 > frame.bottom()
                        || frame.heads().stream().noneMatch(head -> head.owner() == span.start().noteIndex()))
                    continue;
                float gap = frame.track().at((x0 + x1) * .5f)[1];
                return !owns(source, width, height, x0, y0, x1, y1, gap)
                        || !owns(prepared, width, height, x0, y0, x1, y1, gap);
            }
            return true;
        };
        var spans = input.spans().stream().filter(keep).toList();
        var candidates = input.candidates().stream().filter(keep).toList();
        if (spans.size() == input.spans().size() && candidates.size() == input.candidates().size()) return result;
        return new PrintedSlurPageCapture.Result(new ScoreSlurSource(spans, input.noteOrigins(), candidates),
                result.statuses(), result.limitReached(), result.declined(), result.pageEdges());
    }

    static boolean owns(byte[] gray, int width, int height, float x0, float y0, float x1, float y1, float gap) {
        float span = x1 - x0;
        if (gap < 7 || gap > 34 || span < 1.8f * gap || span > 4.8f * gap
                || Math.abs(y0 - y1) > 1.7f * gap) return false;
        // Most contours cannot even have the hard corner of a bracket arm.
        if (!hook(gray, width, height, x0, y0, gap) && !hook(gray, width, height, x1, y1, gap))
            return false;
        for (int side : new int[] {-1, 1}) {
            int pad = Math.round(gap * .40f);
            int left = Math.max(0, Math.round(x0) - (side < 0 ? Math.round(span * 1.55f + gap * 2.4f) : pad));
            int right = Math.min(width - 1, Math.round(x1) + (side > 0 ? Math.round(span * 1.55f + gap * 2.4f) : pad));
            int top = Math.max(0, Math.round(Math.min(y0, y1) - gap * 1.6f));
            int bottom = Math.min(height - 1, Math.round(Math.max(y0, y1) + gap * 1.1f));
            if (left >= right || top >= bottom) continue;
            var components = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, 135);
            for (var first : components.components()) {
                if (Math.abs(first.left - x0) > gap * .38f || Math.abs(first.right - x1) > gap * .38f
                        || y0 < first.top - gap * .25f || y0 > first.bottom + gap * .25f
                        || y1 < first.top - gap * .25f || y1 > first.bottom + gap * .25f) continue;
                Arm arm = arm(first, width, side, gap);
                if (arm == null) continue;
                int inner = side > 0 ? first.right : first.left;
                for (var number : components.components()) {
                    int near = side > 0 ? number.left - inner : inner - number.right;
                    if (near < gap * .12f || near > gap * .83f || number.bottom - number.top < gap * .90f
                            || number.bottom - number.top > gap * 1.75f
                            || Math.abs((number.top + number.bottom) * .5f - arm.innerY()) > gap * .65f
                            || !CurledTupletThree.matches(number, width)) continue;
                    for (var far : components.components()) {
                        int distance = side > 0 ? far.left - number.right : number.left - far.right;
                        if (distance < gap * .12f || distance > gap * .83f || far.right - far.left < span * .66f
                                || far.right - far.left > span * 1.50f || far.bottom - far.top > gap * 1.8f)
                            continue;
                        Arm other = arm(far, width, -side, gap);
                        if (other != null && Math.abs(other.slope() - arm.slope()) <= .12f
                                && Math.abs(other.innerY() - (arm.innerY() + (side > 0 ? far.left - inner
                                        : far.right - inner) * arm.slope())) <= gap * .33f)
                            return true;
                    }
                }
            }
        }
        return false;
    }

    /** A numbered bracket ending over the specified first and last attacks. */
    static boolean witnesses(byte[] gray, int width, int height,
            float firstX, float lastX, float closestY, float gap) {
        return witnesses(gray, width, height, firstX, lastX, closestY, gap, 135)
                || witnesses(gray, width, height, firstX, lastX, closestY, gap, 145);
    }

    private static boolean witnesses(byte[] gray, int width, int height,
            float firstX, float lastX, float closestY, float gap, int threshold) {
        float span = lastX - firstX;
        if (gap < 8 || gap > 30 || span < 3.5f * gap || span > 12 * gap) return false;
        int left = Math.max(0, Math.round(firstX - gap * 1.20f));
        int right = Math.min(width - 1, Math.round(lastX + gap * 1.20f));
        int top = Math.max(0, Math.round(closestY - gap * 5.1f));
        int bottom = Math.min(height - 1, Math.round(closestY - gap * .18f));
        if (left >= right || top >= bottom) return false;
        var components = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, threshold)
                .components();
        for (var first : components) {
            if (Math.abs(first.left - firstX) > gap * .95f || !armWidth(first, span)) continue;
            Arm a = arm(first, width, 1, gap);
            if (a == null) continue;
            for (var last : components) {
                if (Math.abs(last.right - lastX) > gap * .95f || !armWidth(last, span)
                        || last.left - first.right < gap * 1.05f || last.left - first.right > gap * 2.7f)
                    continue;
                Arm b = arm(last, width, -1, gap);
                if (b == null || Math.abs(b.slope() - a.slope()) > .12f
                        || Math.abs(b.innerY() - a.innerY() - (last.left - first.right) * a.slope()) > gap * .34f)
                    continue;
                for (var number : components)
                    if (number.left - first.right >= gap * .12f && number.left - first.right <= gap * .88f
                            && last.left - number.right >= gap * .12f && last.left - number.right <= gap * .88f
                            && number.bottom - number.top >= gap * .94f && number.bottom - number.top <= gap * 1.75f
                            && Math.abs((number.top + number.bottom) * .5f - (a.innerY() + b.innerY()) * .5f)
                                    <= gap * .60f && CurledTupletThree.matches(number, width))
                        return true;
            }
        }
        return false;
    }

    private static boolean armWidth(RawNumeralComponents.Component arm, float span) {
        int width = arm.right - arm.left;
        return width >= span * .23f && width <= span * .49f;
    }

    private static boolean hook(byte[] gray, int width, int height, float x, float y, float gap) {
        int top = Math.max(0, Math.round(y - gap)), bottom = Math.min(height - 1, Math.round(y + gap));
        int left = Math.max(0, Math.round(x - gap * .22f));
        int right = Math.min(width - 1, Math.round(x + gap * .22f));
        for (int col = left; col <= right; col++) {
            int run = 0;
            for (int row = top; row <= bottom; row++) {
                run = (gray[row * width + col] & 255) < 145 ? run + 1 : 0;
                if (run >= gap * .53f) return true;
            }
        }
        return false;
    }

    private static Arm arm(RawNumeralComponents.Component component, int width, int side, float gap) {
        int columns = component.right - component.left + 1;
        int[] top = new int[columns], bottom = new int[columns], count = new int[columns];
        java.util.Arrays.fill(top, Integer.MAX_VALUE);
        for (int i = 0; i < component.size(); i++) {
            int at = component.pixel(i), x = at % width - component.left, y = at / width;
            top[x] = Math.min(top[x], y);
            bottom[x] = Math.max(bottom[x], y);
            count[x]++;
        }
        int lo = Math.round(columns * .22f), hi = Math.round(columns * .78f);
        if (count[lo] == 0 || count[hi] == 0) return null;
        float start = (top[lo] + bottom[lo]) * .5f, end = (top[hi] + bottom[hi]) * .5f;
        float slope = (end - start) / (hi - lo);
        if (Math.abs(slope) > .38f) return null;
        int support = 0;
        for (int x = lo; x <= hi; x++)
            if (count[x] > 0 && count[x] <= gap * .43f
                    && Math.abs((top[x] + bottom[x]) * .5f - (start + (x - lo) * slope)) <= gap * .12f)
                support++;
        if (support < (hi - lo + 1) * .90f) return null;
        int inner = side > 0 ? columns - 1 : 0;
        int limit = Math.max(3, Math.round(gap * .20f));
        for (int step = 0; step < limit; step++) {
            int x = side > 0 ? step : columns - 1 - step;
            if (count[x] >= gap * .62f && bottom[x] + 1 - top[x] - count[x] <= 2
                    && bottom[x] - (start + (x - lo) * slope) >= gap * .52f)
                return new Arm(slope, start + (inner - lo) * slope);
        }
        return null;
    }
}
