// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.Optional;

/** A centered, isolated movement ordinal above a proved opening tempo. */
final class PrintedMovementHeading {
    private static final String EVENT = "printed-movement-heading:0";
    private static final int DARK = 157;

    private PrintedMovementHeading() {}

    static void addOpeningOrdinal(List<ScoreExpressiveEvent> events,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] ink, int width, int height) {
        if (width < 1 || height < 1 || ink == null || ink.length != (long) width * height
                || staffs.isEmpty() || events.stream().anyMatch(e -> e.eventId().equals(EVENT))) return;
        int position = -1;
        for (int i = 0; i < events.size(); i++) {
            var e = events.get(i);
            if (e.eventId().equals("printed-sectional-tempo:0")
                    && e.kind() == ScoreExpressiveEvent.Kind.TEMPO_MARKING
                    && e.start().filter(a -> a.measureIndex() == 0 && a.quarterBeatOffset() == 0).isPresent()) {
                if (position >= 0) return;
                position = i;
            }
        }
        if (position < 0) return;
        var anchor = events.get(position);
        var staff = staffs.stream().filter(s -> s.index() == anchor.staffIndex()
                && s.count() == anchor.staffCount()).min(java.util.Comparator.comparingDouble(
                        PlayingTechniqueDetector.Staff::top)).orElse(null);
        if (staff == null || staff.gap() < 8 || staff.gap() > 48
                || staff.top() > height * .4f || staff.top() < staff.gap() * 8) return;
        var label = ordinalInk(ink, width, height, staff.top(), staff.gap());
        if (label == null) return;
        events.add(position, new ScoreExpressiveEvent(
                EVENT, ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION, anchor.start(), Optional.empty(),
                ScoreExpressiveEvent.Scope.SCORE, anchor.staffIndex(), anchor.staffCount(), Optional.empty(),
                ScoreExpressiveEvent.Strength.UNSPECIFIED, "",
                List.of(new ScoreExpressiveEvent.Evidence("printed-movement-ordinal", 0,
                        (label.left + label.right) * .5f / width,
                        anchor.staffIndex(), anchor.staffCount(), "I."))));
    }

    private static RawNumeralComponents.Component ordinalInk(
            byte[] ink, int width, int height, float staffTop, float gap) {
        int left = Math.round(width * .39f), right = Math.round(width * .61f);
        int top = Math.max(0, Math.round(staffTop - gap * 16));
        int bottom = Math.min(height - 1, Math.round(staffTop - gap * 4.5f));
        if (right <= left || bottom <= top || (long) (right - left + 1) * (bottom - top + 1) > 240_000)
            return null;
        var parts = RawNumeralComponents.captureLongWindow(ink, width, height, left, top, right, bottom, DARK)
                .components();
        RawNumeralComponents.Component found = null;
        for (var body : parts) {
            int h = body.bottom - body.top + 1, w = body.right - body.left + 1;
            if (body.top <= top || body.bottom >= bottom || h < gap * 1.45f || h > gap * 3.4f
                    || w < h * .23f || w > h * .62f
                    || Math.abs((body.left + body.right) * .5f - width * .5f) > width * .06f
                    || !serifI(ink, width, body, h)) continue;
            for (var dot : parts) {
                if (!period(dot, body, h) || !isolated(parts, body, dot, h)) continue;
                if (found != null) return null;
                found = body;
            }
        }
        return found;
    }

    private static boolean serifI(byte[] ink, int width, RawNumeralComponents.Component body, int h) {
        int stemLeft = body.right, stemRight = body.left;
        int leftSum = 0, rightSum = 0, rows = 0;
        for (int y = body.top + h / 4; y <= body.bottom - h / 4; y++) {
            int left = body.right, right = body.left;
            for (int x = body.left; x <= body.right; x++)
                if ((ink[y * width + x] & 255) <= DARK) {
                    left = Math.min(left, x);
                    right = Math.max(right, x);
                }
            if (right - left + 1 < h * .08f || right - left + 1 > h * .32f) return false;
            stemLeft = Math.min(stemLeft, left);
            stemRight = Math.max(stemRight, right);
            leftSum += left;
            rightSum += right;
            rows++;
        }
        int overhang = Math.max(1, Math.round(h * .044f));
        int typicalLeft = Math.round(leftSum / (float) rows), typicalRight = Math.round(rightSum / (float) rows);
        return stemRight - stemLeft + 1 <= h * .36f
                && serif(ink, width, body.top, body.top + h / 5, typicalLeft, typicalRight, overhang)
                && serif(ink, width, body.bottom - h / 5, body.bottom, typicalLeft, typicalRight, overhang);
    }

    private static boolean serif(byte[] ink, int width, int first, int last, int left, int right, int step) {
        if (left - step < 0 || right + step >= width) return false;
        for (int y = first; y <= last; y++)
            if ((ink[y * width + left - step] & 255) <= DARK
                    && (ink[y * width + right + step] & 255) <= DARK) return true;
        return false;
    }

    private static boolean period(RawNumeralComponents.Component dot, RawNumeralComponents.Component body, int h) {
        int w = dot.right - dot.left + 1, height = dot.bottom - dot.top + 1;
        int space = dot.left - body.right;
        return space >= h * .06f && space <= h * .48f
                && w >= h * .07f && w <= h * .28f && height >= h * .07f && height <= h * .28f
                && dot.size() >= w * height * .45f && Math.abs(dot.bottom - body.bottom) <= h * .15f;
    }

    private static boolean isolated(List<RawNumeralComponents.Component> parts,
            RawNumeralComponents.Component body, RawNumeralComponents.Component dot, int h) {
        for (var other : parts)
            if (other != body && other != dot && other.size() >= h * h * .017f
                    && other.right >= body.left - h * 2 && other.left <= dot.right + h * 2
                    && other.bottom >= body.top && other.top <= body.bottom) return false;
        return true;
    }
}
