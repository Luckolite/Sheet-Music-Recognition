// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Reads a closed first ending whose right edge belongs to an independently proved repeat. */
final class ClosedVoltaFirstEnding {
    private record Hook(int x, int roofY) {}
    private record Proof(Hook left, Hook right, RawNumeralComponents.Component digit) {}

    private ClosedVoltaFirstEnding() {}

    static PrintedEndingBrackets.Mark recover(PrintedRepeatGlyphs.Mark repeat, List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, byte[] raw, int width, int height) {
        int last = repeat.boundary() - 1;
        if (!repeat.outgoing() || repeat.staffIndex() != 0 || last < 0 || last >= measures.size()
                || gray == null || raw == null || gray.length != (long) width * height || raw.length != gray.length)
            return null;
        var bar = measures.get(last);
        var staff = staffs.stream().filter(s -> s.index() == 0 && s.count() == repeat.staffCount()
                && s.gap() >= 8 && s.gap() <= 35
                && s.top() >= bar.top() * height - s.gap() * .8f
                && s.bottom() <= bar.bottom() * height + s.gap() * .8f).toList();
        if (staff.size() != 1) return null;
        var owner = staff.get(0);
        int left = Math.round(bar.left() * width), right = Math.round(bar.right() * width);
        Proof a = prove(raw, width, height, owner, left, right);
        Proof b = prove(gray, width, height, owner, left, right);
        if (a == null || b == null || !near(a.left(), b.left(), owner.gap())
                || !near(a.right(), b.right(), owner.gap())
                || Math.abs(a.digit().left - b.digit().left) > .24f * owner.gap()
                || Math.abs(a.digit().top - b.digit().top) > .24f * owner.gap()) return null;
        if (PrintedRepeatGlyphs.boundary(measures, owner, a.left().x(), false, width, height) != last
                || PrintedRepeatGlyphs.boundary(measures, owner, a.right().x(), true, width, height)
                    != repeat.boundary()) return null;
        return new PrintedEndingBrackets.Mark(last, repeat.boundary(), List.of(1), "1.",
                a.left().x() / (float) width, 0, repeat.staffCount(), false, false);
    }

    private static boolean near(Hook a, Hook b, float gap) {
        return Math.abs(a.x() - b.x()) <= .24f * gap && Math.abs(a.roofY() - b.roofY()) <= .24f * gap;
    }

    private static Proof prove(byte[] ink, int width, int height, PlayingTechniqueDetector.Staff staff,
            int left, int right) {
        float gap = staff.gap();
        if (right - left < gap * 8) return null;
        var a = hook(ink, width, height, staff, left, 1);
        var b = hook(ink, width, height, staff, right, -1);
        if (a == null || b == null || !roof(ink, width, height, a, b, gap)) return null;
        var one = selector(ink, width, height, a, gap);
        return one == null ? null : new Proof(a, b, one);
    }

    private static Hook hook(byte[] ink, int width, int height, PlayingTechniqueDetector.Staff staff,
            int nominal, int armDirection) {
        float gap = staff.gap();
        int xInset = Math.round(.9f * gap), arm = Math.round(2.9f * gap), depth = Math.round(1.55f * gap);
        int top = Math.max(2, Math.round(staff.top() - 7f * gap));
        int bottom = Math.min(height - depth - 2, Math.round(staff.top() - 2.12f * gap));
        Hook best = null;
        int most = -1;
        for (int x = nominal - xInset; x <= nominal + xInset; x++) {
            int armEnd = x + armDirection * arm;
            if (x < 1 || x >= width - 1 || armEnd < 0 || armEnd >= width) continue;
            for (int y = top; y <= bottom; y++) {
                if (!darkCenter(ink, width, x, y)) continue;
                int horizontal = 0, vertical = 0;
                for (int k = 3; k <= arm; k++) if (nearRoofInk(ink, width, x + armDirection * k, y)) horizontal++;
                if (horizontal < (arm - 2) * .78f) continue;
                for (int k = 1; k <= depth; k++) if (darkCenter(ink, width, x, y + k)) vertical++;
                if (vertical < .83f * depth || vertical + horizontal <= most) continue;
                most = vertical + horizontal;
                best = new Hook(x, y);
            }
        }
        return best;
    }

    private static boolean darkCenter(byte[] ink, int width, int x, int y) {
        int p = y * width + x;
        return (ink[p] & 255) < 151 || (ink[p - 1] & 255) < 147 || (ink[p + 1] & 255) < 147;
    }

    private static boolean nearRoofInk(byte[] ink, int width, int x, int y) {
        for (int dy = -2; dy <= 2; dy++) if ((ink[(y + dy) * width + x] & 255) < 152) return true;
        return false;
    }

    private static boolean roof(byte[] ink, int width, int height, Hook a, Hook b, float gap) {
        int dx = b.x() - a.x(), dy = b.roofY() - a.roofY();
        if (dx <= 0 || Math.abs(dy) > dx * .035f) return false;
        int inset = Math.round(gap * .45f), gapLimit = Math.round(gap * .58f);
        int hits = 0, misses = 0;
        for (int dxFromStart = inset; dxFromStart < dx - inset; dxFromStart++) {
            int x = a.x() + dxFromStart;
            int y = Math.round(a.roofY() + dy * dxFromStart / (float) dx);
            if (y < 5 || y + 5 >= height) return false;
            if (nearRoofInk(ink, width, x, y) && ((ink[(y - 5) * width + x] & 255) >= 148
                    || (ink[(y + 5) * width + x] & 255) >= 148)) {
                hits++;
                misses = 0;
            } else if (++misses > gapLimit) return false;
        }
        return hits >= (dx - 2 * inset) * .88f;
    }

    private static RawNumeralComponents.Component selector(byte[] ink, int width, int height,
            Hook hook, float gap) {
        int x0 = hook.x() + Math.round(.34f * gap), x1 = hook.x() + Math.round(3.16f * gap);
        int y0 = hook.roofY() + Math.round(.29f * gap), y1 = hook.roofY() + Math.round(2.42f * gap);
        if (x0 < 0 || x1 >= width || y0 < 0 || y1 >= height) return null;
        var components = RawNumeralComponents.capture(ink, width, height, x0, y0, x1, y1, () -> {}, () -> {})
                .components();
        RawNumeralComponents.Component result = null;
        for (var digit : components) {
            int glyphHeight = digit.bottom - digit.top + 1, glyphWidth = digit.right - digit.left + 1;
            if (digit.left == x0 || digit.left - hook.x() > gap * 1.4f
                    || digit.top == y0 || digit.bottom == y1 || digit.top - hook.roofY() > gap * 1.05f
                    || glyphHeight < gap * .9f || glyphHeight > gap * 1.97f
                    || glyphWidth < gap * .24f || glyphWidth > glyphHeight * .68f
                    || !serifOne(digit, width)) continue;
            var reading = JoinedDigitTemplates.inspect(ink, width, height, new java.util.BitSet(),
                    digit.left, digit.top, digit.right, digit.bottom, () -> {}, true);
            if (reading == null || reading.digit() != 1 || reading.best() < .58f
                    || reading.best() - reading.runner() < .07f) continue;
            for (var dot : components) {
                if (!period(dot, digit, gap) || hasFollowingSelector(ink, width, height, components, dot, y1, gap))
                    continue;
                if (result != null) return null;
                result = digit;
            }
        }
        return result;
    }

    private static boolean serifOne(RawNumeralComponents.Component digit, int width) {
        int height = digit.bottom - digit.top + 1;
        int[] columns = new int[digit.right - digit.left + 1];
        for (int i = 0; i < digit.size(); i++) columns[digit.pixel(i) % width - digit.left]++;
        int left = columns.length, right = -1;
        for (int x = 0; x < columns.length; x++) if (columns[x] >= .79f * height) {
            left = Math.min(left, x);
            right = x;
        }
        if (left == 0 || right - left < 1 || right == columns.length - 1) return false;
        int cap = 0, footLeft = 0, footRight = 0;
        for (int i = 0; i < digit.size(); i++) {
            int p = digit.pixel(i), x = p % width - digit.left, y = p / width - digit.top;
            if (x < left && y < .52f * height) cap++;
            if (x < left && y >= .75f * height) footLeft++;
            if (x > right && y >= .75f * height) footRight++;
        }
        return cap >= 3 && footLeft >= 3 && footRight >= 3;
    }

    private static boolean period(RawNumeralComponents.Component dot, RawNumeralComponents.Component digit, float gap) {
        int distance = dot.left - digit.right;
        int w = dot.right - dot.left + 1, h = dot.bottom - dot.top + 1;
        return distance > 0 && distance <= .68f * gap && h >= .16f * gap && w >= .16f * gap
                && w <= .49f * gap && h <= .49f * gap && Math.abs(dot.bottom - digit.bottom) <= .23f * gap;
    }

    private static boolean hasFollowingSelector(byte[] ink, int width, int height,
            List<RawNumeralComponents.Component> components, RawNumeralComponents.Component period,
            int bottom, float gap) {
        for (var part : components) {
            if (part.left <= period.right || part.left - period.right > gap
                    || part.bottom - part.top + 1 < .68f * gap) continue;
            if (part.bottom != bottom || !shaftContinues(ink, width, height, part, bottom, gap)) return true;
        }
        return false;
    }

    private static boolean shaftContinues(byte[] ink, int width, int height,
            RawNumeralComponents.Component part, int start, float gap) {
        int needed = Math.round(gap * 1.1f);
        if (part.left < 1 || part.right >= width - 1 || start + needed >= height) return false;
        for (int x = part.left; x <= part.right; x++) {
            if (!darkCenter(ink, width, x, start)) continue;
            int inkRows = 0;
            for (int y = start + 1; y <= start + needed; y++) if (darkCenter(ink, width, x, y)) inkRows++;
            if (inkRows >= .83f * needed) return true;
        }
        return false;
    }
}
