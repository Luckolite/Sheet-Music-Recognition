// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Raster and written-note evidence that separates fingering digits from noteheads. */
final class FingeringNumeralEvidence {
    private FingeringNumeralEvidence() {}

    static boolean sampledDigitInk(byte[] plane, int width,
            RawNumeralComponents.Component digit, int col, int row) {
        int x = digit.left + (int) ((col + .5f) * (digit.right - digit.left + 1) / 12);
        int y = digit.top + (int) ((row + .5f) * (digit.bottom - digit.top + 1) / 12);
        return (plane[y * width + x] & 255) < 165;
    }

    static boolean ownsTextCenter(
            RawNumeralComponents.Component glyph, float x, float y, int width) {
        if (!(x >= glyph.left && x <= glyph.right && y >= glyph.top && y <= glyph.bottom))
            return false;
        for (int j = 0; j < glyph.size(); j++) {
            int pixel = glyph.pixel(j);
            if (Math.abs(pixel % width - x) <= 2 && Math.abs(pixel / width - y) <= 2) return true;
        }
        return false;
    }

    static Set<Integer> fingerInkWithoutRule(
            byte[] ink, int width, int height, float x, float[] staff) {
        int cx = Math.round(x), cy = Math.round(staff[0]);
        int radius = Math.round(staff[1] * .87f), outside = Math.round(staff[1] * 1.06f);
        int top = Math.round(staff[1] * .69f), bottom = Math.round(staff[1] * 1.15f);
        if (cx - outside - 3 < 0 || cx + outside + 3 >= width || cy - top < 0 || cy + bottom >= height)
            return Set.of();
        var points = new HashSet<Integer>();
        int ruleRows = 0, completeRules = 0;
        for (int dy = -top; dy <= bottom; dy++) {
            int at = (cy + dy) * width + cx;
            boolean leftRule = (ink[at - outside - 2] & 255) < 155 || (ink[at - radius] & 255) < 155;
            boolean rightRule = (ink[at + outside + 2] & 255) < 155 || (ink[at + radius] & 255) < 155;
            if (Math.abs(dy) <= staff[1] * .3f && (leftRule || rightRule)) {
                ruleRows++;
                if (leftRule && rightRule) completeRules++;
                continue;
            }
            if ((ink[at - radius] & 255) < 155 || (ink[at + radius] & 255) < 155) return Set.of();
            for (int dx = -radius + 1; dx < radius; dx++) {
                if ((ink[at + dx] & 255) < 155) points.add(dy * 64 + dx);
            }
        }
        if (completeRules == 0 || ruleRows > staff[1] * .29f
                || points.size() < staff[1] * staff[1] * .39f) return Set.of();
        return points;
    }

    static float sameFingerGlyph(Set<Integer> first, Set<Integer> second) {
        float best = 0;
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                int shared = 0, shift = dy * 64 + dx;
                for (int pixel : second) if (first.contains(pixel + shift)) shared++;
                best = Math.max(best, shared / (float) (first.size() + second.size() - shared));
            }
        }
        return best;
    }

    static RawNumeralComponents.Component completeNumeralInk(byte[] gray, int width, int height,
            float l, float t, float r, float b, float gap) {
        int left = Math.max(0, Math.round(l)), right = Math.min(width - 1, Math.round(r));
        int top = Math.max(0, Math.round(t)), bottom = Math.min(height - 1, Math.round(b));
        if (left >= right || top >= bottom) return null;
        var source = RawNumeralComponents.capture(
                gray, width, height, left, top, right, bottom, 165, () -> {}, () -> {});
        RawNumeralComponents.Component glyph = null;
        for (var piece : source.components()) {
            if (piece.size() < gap * gap * .05f) continue;
            if (glyph != null) return null;
            glyph = piece;
        }
        return glyph != null && glyph.left > left && glyph.right < right
                && glyph.top > top && glyph.bottom < bottom ? glyph : null;
    }

    static boolean completeTwoCounterNumeral(
            byte[] gray,
            int width,
            int height,
            float x,
            float y,
            float l,
            float t,
            float r,
            float b,
            float gap) {
        var glyph = completeNumeralInk(gray, width, height, l, t, r, b, gap);
        if (glyph == null || x < glyph.left || x > glyph.right || y < glyph.top || y > glyph.bottom)
            return false;
        int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
        return h >= gap
                && h <= gap * 1.6f
                && w >= h * .52f
                && w <= h * .85f
                && OctaveClefDigit.holes(gray, width, glyph.left, glyph.top, w, h) == 2;
    }

    static boolean closedWrittenSixteenths(List<ScoreNoteEvent> music) {
        int count=music.size();
        for (int i=0;i<count;i++) {
            var p=ScoreNoteTiming.writtenPlacement(music.get(i),music,count*.25f).orElse(null);
            if (p==null || p.onsetBeats()!=i*.25f || p.durationBeats()!=.25f) return false;
        }
        return true;
    }

    static boolean chordFingeringHead(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.staffIndex() == 0 && note.staffCount() == 1
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL && note.stemDirection() == -1
                && note.beamCount() >= 2 && note.beamCount() <= 3 && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    static int chordFingeringPartner(List<ScoreNoteEvent> notes, int lower, MeasureRegion bar,
            int width, int height, float gap, float x, float y) {
        int result = -1;
        for (int i = Math.max(0, lower - 3); i <= Math.min(notes.size() - 1, lower + 3); i++) {
            var other = notes.get(i);
            float rise = y - other.pageY() * height;
            if (other.measureIndex() != notes.get(lower).measureIndex() || !chordFingeringHead(other)
                    || Math.abs(FingeringStaffRuleEvidence.fingeringHeadX(bar, other, width) - x) > .22f * gap
                    || rise < .79f * gap || rise > 2.85f * gap) continue;
            if (result >= 0) return -1;
            result = i;
        }
        return result;
    }
}
