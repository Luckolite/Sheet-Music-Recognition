// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.github.luckolite.interpreter.OctaveMarkDetector.DottedRibbon;
import io.github.luckolite.interpreter.OctaveMarkDetector.InkBox;

/** Finds the literal dots and crossings that bound a printed octave line. */
final class OctaveDottedRibbonInk {
    private OctaveDottedRibbonInk() {}

    /** A slur can cross at the first dots of an otherwise complete short dotted octave line. */
    static float earlySlurRibbonEnd(byte[] gray, int width, int height,
            int numeralRight, int numeralTop, float gap) {
        if (gray == null || gray.length != (long) width * height || !Float.isFinite(gap)
                || gap < 10 || gap > 24) return -1;
        int left = numeralRight + 1, top = numeralTop - Math.round(gap * .86f);
        int right = left + Math.round(gap * 10), bottom = numeralTop + Math.round(gap * 2.45f);
        if (left < 0 || top < 0 || right >= width || bottom >= height
                || (long) (right - left + 1) * (bottom - top + 1) > 16_384) return -1;
        var ink = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom,
                () -> {}, () -> {});
        RawNumeralComponents.Component prefix = null, last = null;
        int tail = 0;
        for (var dot : dottedComponents(ink, gap, .69f)) {
            float y = dotY(dot);
            if (y < numeralTop + gap * .13f || y > numeralTop + gap * .62f) continue;
            if (prefix == null) {
                if (dot.left - left > gap * .44f) return -1;
                prefix = dot;
                continue;
            }
            if (Math.abs(y - dotY(prefix)) > gap * .20f) continue;
            if (last == null) {
                float step = dotX(dot) - dotX(prefix);
                if (step < gap * 1.32f || step > gap * 2.42f
                        || !slurCrossesInitialDots(ink, prefix, dot, width, gap)) return -1;
            } else {
                float step = dotX(dot) - dotX(last);
                if (step < gap * .38f || step > gap * .74f) return -1;
            }
            last = dot;
            tail++;
        }
        if (tail < 8 || last == null || OctaveDashInk.dottedHookDirection(
                gray, width, height, last.right, last.top, last.bottom, gap) != 1)
            return -1;
        return last.right + gap * .55f;
    }

    private static boolean slurCrossesInitialDots(RawNumeralComponents ink,
            RawNumeralComponents.Component prefix, RawNumeralComponents.Component resume,
            int width, float gap) {
        int center = Math.round(dotY(prefix));
        int above = center - Math.round(gap * .49f), below = center + Math.round(gap * .25f);
        for (var component : ink.components()) {
            if (component.top > above || component.bottom < center + gap * .30f
                    || component.bottom > center + gap * .51f
                    || component.left > prefix.left + gap * .23f
                    || component.right < resume.left - gap * .42f
                    || component.right > resume.left + gap * .17f) continue;
            int upperInk = 0, centerInk = 0, lowerInk = 0, upperX = 0, lowerX = 0;
            for (int i = 0; i < component.size(); i++) {
                int pixel = component.pixel(i), row = pixel / width;
                if (row == above) {
                    upperInk++;
                    upperX += pixel % width;
                } else if (row == center) {
                    centerInk++;
                } else if (row == below) {
                    lowerInk++;
                    lowerX += pixel % width;
                }
            }
            if (upperInk == 0 || lowerInk == 0 || lowerInk > upperInk * .72f
                    || centerInk < gap * .56f || centerInk > gap * 1.40f) continue;
            float slope = lowerX / (float) lowerInk - upperX / (float) upperInk;
            if (slope >= gap * .65f && slope <= gap * 2.15f) return true;
        }
        return false;
    }

    /** Follow a short rising dash line until its own downward dotted hook. */
    static float shortRisingOctaveEnd(
            byte[] gray, int width, int height, InkBox numeral, PlayingTechniqueDetector.Staff staff) {
        float gap = staff.gap();
        if (gap < 10 || gap > 24) return -1;
        int left = numeral.right(), top = numeral.top() - Math.round(gap);
        int right = Math.min(width - 1, left + Math.round(gap * 9));
        int bottom = numeral.top() + Math.round(gap * 1.45f);
        if (top < 0 || bottom >= height || right - left < gap * 6) return -1;
        // Defining dash cores at a lower threshold keeps adjacent dashes separate.
        var frame = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, 145);
        RawNumeralComponents.Component first = null, last = null;
        int count = 0;
        for (var dash : dottedComponents(frame, gap, .64f)) {
            float x = dotX(dash), y = dotY(dash);
            if (first == null) {
                if (x - left > gap * .70f) break;
                if (y < numeral.top() + gap * .12f || y > numeral.top() + gap * .65f) continue;
                first = dash;
            } else {
                float step = x - dotX(last);
                float rise = dotY(last) - y;
                if (step > gap * .76f) break;
                if (step < gap * .38f || rise < -gap * .10f || rise > gap * .23f) continue;
            }
            last = dash;
            count++;
        }
        if (count < 9) return -1;
        float x = dotX(last), y = dotY(last);
        float rise = dotY(first) - y;
        if (rise < gap * .48f || rise > gap * 1.15f) return -1;
        var dots = dottedComponents(frame, gap, .38f);
        for (var middle : dots) {
            float middleY = dotY(middle);
            if (Math.abs(dotX(middle) - x) > gap * .16f
                    || middleY - y < gap * .45f || middleY - y > gap * .78f) continue;
            for (var end : dots) {
                float endY = dotY(end);
                if (Math.abs(dotX(end) - x) <= gap * .16f
                        && endY - middleY >= gap * .45f && endY - middleY <= gap * .78f)
                    return last.right;
            }
        }
        return -1;
    }

    static List<RawNumeralComponents.Component> dottedComponents(
            RawNumeralComponents field, float gap, float maxWidth) {
        return field.components().stream()
                .filter(
                        dot -> {
                            int w = dot.right - dot.left + 1, h = dot.bottom - dot.top + 1;
                            return dot.left > field.left
                                    && dot.top > field.top
                                    && dot.right < field.right
                                    && dot.bottom < field.bottom
                                    && w >= gap * .16f
                                    && w <= gap * maxWidth
                                    && h >= gap * .13f
                                    && h <= gap * .50f
                                    && dot.size() >= w * h * .46f;
                        })
                .sorted(Comparator.comparingInt(dot -> dot.left))
                .toList();
    }

    static float dotX(RawNumeralComponents.Component dot) {
        return (dot.left + dot.right) * .5f;
    }

    static float dotY(RawNumeralComponents.Component dot) {
        return (dot.top + dot.bottom) * .5f;
    }

    static boolean crossesDottedLine(
            byte[] gray, int width, int height, RawNumeralComponents.Component before,
            RawNumeralComponents.Component after, float gap) {
        int left = before.right, right = after.left;
        int middle = Math.round((dotY(before) + dotY(after)) * .5f);
        int top = Math.max(0, Math.round(middle - gap));
        int bottom = Math.min(height - 1, Math.round(middle + gap));
        if (left >= right || top >= bottom) return false;
        var ink = RawNumeralComponents.capture(gray, width, height, left, top, right, bottom,
                () -> {}, () -> {});
        for (var component : ink.components())
            if (component.left <= (left + right) * .5f && component.right >= (left + right) * .5f
                    && component.top <= middle + gap * .16f && component.bottom >= middle - gap * .16f
                    && component.bottom - component.top >= gap * .46f) return true;
        return false;
    }

    static boolean dottedDownTurn(byte[] gray, int width, int height, int x, int y, float gap) {
        // Require two compact runs below the corner in adjacent columns, beyond the last horizontal dot.
        if (x + 1 >= width || y + gap * 1.85f >= height) return false;
        for (int column = x; column <= x + 1; column++) {
            int row = y;
            int limit = Math.round(y + gap * 1.85f);
            while (row < limit && (gray[row * width + column] & 255) < 165) row++;
            if (row - y > gap * .57f) return false;
            for (int run = 0; run < 2; run++) {
                int start = row;
                while (row < limit && (gray[row * width + column] & 255) >= 165) row++;
                if (row == limit || row - start < 2 || row - start > gap * .55f) return false;
                start = row;
                while (row < limit && (gray[row * width + column] & 255) < 165) row++;
                if (row == limit || row - start < 2 || row - start > gap * .57f) return false;
            }
        }
        return true;
    }

    static boolean crossesSlur(
            RawNumeralComponents ink,
            List<RawNumeralComponents.Component> prefix,
            RawNumeralComponents.Component resume,
            int width,
            float gap,
            boolean slurEndsAfterCrossing) {
        float priorX = dotX(prefix.get(prefix.size() - 1)), nextX = dotX(resume);
        int center =
                Math.round(
                        (float)
                                prefix.stream()
                                        .mapToDouble(OctaveDottedRibbonInk::dotY)
                                        .average()
                                        .orElseThrow());
        int top = center - Math.round(gap * .51f);
        int bottom = center + Math.round(gap * (slurEndsAfterCrossing ? .23f : .52f));
        for (var component : ink.components()) {
            if (component.top > top || component.bottom < bottom) continue;
            if (slurEndsAfterCrossing
                    && (component.bottom < center + gap * .28f
                            || component.bottom > center + gap * .45f
                            || component.right > nextX - gap * .22f)) continue;
            int topCount = 0, middleCount = 0, bottomCount = 0, topX = 0, bottomX = 0;
            for (int i = 0; i < component.size(); i++) {
                int pixel = component.pixel(i), row = pixel / width;
                if (row == top) {
                    topCount++;
                    topX += pixel % width;
                } else if (row == center) {
                    middleCount++;
                } else if (row == bottom) {
                    bottomCount++;
                    bottomX += pixel % width;
                }
            }
            if (topCount == 0
                    || bottomCount == 0
                    || topCount > gap * .92f
                    || bottomCount > gap * .92f) continue;
            // An ending slur must join a broad run of dots and taper below the rail.
            if (slurEndsAfterCrossing
                    && (middleCount < gap * .9f
                            || middleCount > gap * 2.1f
                            || bottomCount > topCount * .75f)) continue;
            float upper = topX / (float) topCount, lower = bottomX / (float) bottomCount;
            if (upper >= priorX - gap * 1.5f
                    && lower <= nextX + gap * .68f
                    && lower - upper >= gap * .68f
                    && lower - upper <= gap * 3.05f) return true;
        }
        return false;
    }

    static List<RawNumeralComponents.Component> wideDottedComponents(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            float gap) {
        var dots = new java.util.HashMap<InkBox, RawNumeralComponents.Component>();
        int band = 16384 / (bottom - top + 1), overlap = Math.round(gap * 2.4f);
        for (int start = left; start < right; start += band - overlap) {
            int end = Math.min(start + band - 1, right);
            var frame =
                    RawNumeralComponents.capture(
                            gray, width, height, start, top, end, bottom, 164, () -> {}, () -> {});
            for (var dot : dottedComponents(frame, gap, 1.78f))
                dots.putIfAbsent(
                        new InkBox(dot.left, dot.top, dot.right, dot.bottom, dot.size()), dot);
            if (end == right) break;
        }
        return dots.values().stream()
                .sorted(
                        Comparator.comparingInt((RawNumeralComponents.Component d) -> d.left)
                                .thenComparingInt(d -> d.top))
                .toList();
    }

    static DottedRibbon finishCrossedRibbon(
            byte[] gray,
            int width,
            int height,
            List<RawNumeralComponents.Component> prefix,
            RawNumeralComponents.Component resume,
            float gap,
            int minimumTailDots,
            boolean shallowCrossing) {
        float y = dotY(resume);
        int left = resume.left - 1,
                top = Math.round(y - .59f * gap),
                right = Math.min(width - 1, resume.left + Math.round(gap * 15)),
                bottom = Math.round(y + .58f * gap);
        if (left < 0 || left >= right || top < 0 || bottom >= height) return null;
        var ink =
                RawNumeralComponents.capture(
                        gray, width, height, left, top, right, bottom, 164, () -> {}, () -> {});
        var tail = new ArrayList<RawNumeralComponents.Component>();
        for (var dot : dottedComponents(ink, gap, 1.08f)) {
            if (Math.abs(dotY(dot) - y) > gap * .55f) continue;
            if (tail.isEmpty()) {
                if (dot.left != resume.left || dot.right != resume.right) return null;
            } else {
                var preceding = tail.get(tail.size() - 1);
                int space = dot.left - preceding.right - 1;
                if (Math.abs(dotY(dot) - dotY(preceding)) > gap * .23f || space < gap * .06f)
                    continue;
                if (space > gap * .44f) break;
            }
            tail.add(dot);
        }
        if (tail.size() < minimumTailDots) return null;
        var last = tail.get(tail.size() - 1);
        float edge = last.right + gap * .55f;
        boolean fragment = shallowCrossing;
        if (OctaveDashInk.hookDirection(gray, width, height, edge, last.top, last.bottom, gap) <= 0) {
            int terminal = joinedDottedTail(gray, width, height, last, gap);
            if (terminal < 0) return null;
            edge = Math.max(last.right, terminal) + gap * .55f;
            fragment = true;
        }
        var dots = new ArrayList<>(prefix);
        dots.addAll(tail);
        return new DottedRibbon(edge, dots, fragment);
    }

    static int joinedDottedTail(byte[] gray, int width, int height,
            RawNumeralComponents.Component last, float gap) {
        int end = Math.min(width - 2, last.right + Math.round(gap * .72f));
        for (int x = end; x >= Math.max(last.left, last.right - 3); x--) {
            int top = last.top, bottom = Math.min(last.bottom, top + Math.round(gap * .34f));
            for (int y = top; y <= bottom; y++) {
                if (!OctaveDashInk.endsHorizontalDashes(gray, width, x, y, gap)) continue;
                if (OctaveDashInk.hasJoinedDashHook(gray, width, height, x, y, 1, gap, .72f)
                        && OctaveDashInk.hasJoinedDashHook(gray, width, height, x + 1, y, 1, gap, .72f)
                        && !OctaveDashInk.hasJoinedDashHook(gray, width, height, x, y, -1, gap, .72f)) return x;
            }
        }
        return -1;
    }

    static boolean shallowDescendingSlur(RawNumeralComponents ink,
            RawNumeralComponents.Component before, RawNumeralComponents.Component after,
            int width, float gap) {
        float first = dotX(before), next = dotX(after);
        int center = Math.round((dotY(before) + dotY(after)) * .5f);
        int high = center - Math.round(gap * .44f), low = center + Math.round(gap * .28f);
        float left = first - gap * .80f, right = next + gap * .85f;
        for (var component : ink.components()) {
            if (component.top > high || component.bottom < low
                    || component.left > first || component.right < next - gap * .3f) continue;
            int upperInk = 0, lowerInk = 0, centerInk = 0, upperX = 0, lowerX = 0;
            for (int i = 0; i < component.size(); i++) {
                int pixel = component.pixel(i);
                int row = pixel / width, column = pixel % width;
                if (column < left || column > right) continue;
                if (row == high) {
                    upperInk++;
                    upperX += column;
                } else if (row == low) {
                    lowerInk++;
                    lowerX += column;
                } else if (row == center) {
                    centerInk++;
                }
            }
            if (upperInk < gap * .38f || upperInk > gap * 1.2f
                    || centerInk < gap * .82f || centerInk > gap * 1.65f
                    || lowerInk < gap * .14f || lowerInk > gap * .48f
                    || lowerInk > upperInk * .65f) continue;
            float upper = (float) upperX / upperInk, lower = (float) lowerX / lowerInk;
            if (Math.abs(upper - first) <= gap * .52f && Math.abs(lower - next) <= gap * .55f
                    && lower - upper >= gap * 1.2f && lower - upper <= gap * 2.65f) return true;
        }
        return false;
    }

    static boolean compactDottedRibbonHasClosedEnd(
            byte[] gray,
            int width,
            int height,
            List<RawNumeralComponents.Component> dots,
            float gap) {
        var first = dots.get(0);
        var last = dots.get(dots.size() - 1);
        float span = last.right - first.left;
        if (dots.size() < 12 || span < gap * 6.5f) return false;
        int turns = dots.size() < 24 || span < gap * 12 ? 2 : 3;
        var prior = first;
        for (var dot : dots) {
            if (dot.right - dot.left + 1 > gap * .62f
                    || dot.bottom - dot.top + 1 > gap * .43f
                    || Math.abs(dotY(dot) - dotY(first)) > gap * .36f
                    || (dot != first && dot.left - prior.right - 1 > gap * .32f)) return false;
            prior = dot;
        }
        int terminal = -1, columns = 0;
        for (int x = last.left; x <= last.right; x++) {
            boolean down = false;
            for (int y = last.top; y <= last.bottom; y++) {
                if (!OctaveDashInk.endsHorizontalDashes(gray, width, x, y, gap)) continue;
                if (OctaveDashInk.hasDottedHook(gray, width, height, x, y, -1, gap, turns)) return false;
                down |= OctaveDashInk.hasDottedHook(gray, width, height, x, y, 1, gap, turns);
            }
            if (!down) continue;
            if (terminal >= 0 && x != terminal + 1) return false;
            terminal = x;
            columns++;
        }
        return columns >= 2;
    }

    static boolean denseRibbonHasOffsetReturn(
            byte[] gray, int width, int height, List<RawNumeralComponents.Component> dots, float gap) {
        var first = dots.get(0);
        var last = dots.get(dots.size() - 1);
        if (dots.size() < 30 || last.right - first.left < gap * 16) return false;
        int fused = 0;
        var prior = first;
        for (int i = 0; i < dots.size(); i++) {
            var dot = dots.get(i);
            int wide = dot.right - dot.left + 1;
            if (wide > gap * .62f
                    && (i < 4 || i + 4 >= dots.size() || wide > gap * 1.12f || ++fused > 1)) return false;
            if (dot.bottom - dot.top + 1 > gap * .43f
                    || Math.abs(dotY(dot) - dotY(first)) > gap * .30f
                    || (i > 0 && dot.left - prior.right - 1 > gap * .35f)) return false;
            prior = dot;
        }
        if (fused != 1 || last.right + gap * 1.2f >= width) return false;
        for (int y = last.top; y <= last.bottom; y++) {
            if (!OctaveDashInk.endsHorizontalDashes(gray, width, last.right, y, gap)) continue;
            boolean open = true;
            for (int x = last.right + 1; x <= last.right + Math.round(gap); x++)
                open &= (gray[y * width + x] & 255) >= 165;
            if (open && OctaveDashInk.joinedDashHookDirection(gray, width, height, last.right, y, y, gap) == 1) return true;
        }
        return false;
    }
}
