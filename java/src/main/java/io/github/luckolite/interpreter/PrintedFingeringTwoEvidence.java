// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ParentheticalFingeringGlyphs.Box;
import java.util.BitSet;
import java.util.List;

/** Matched printed twos that share a staff rule or fingering row. */
final class PrintedFingeringTwoEvidence {
    private PrintedFingeringTwoEvidence() {}

    record StaffCrossedTwo(Box box, float[] shape, BitSet visible) {}

    static void addMark(List<PrintedFingeringDigits.Mark> marks, int owner, int digit,
            PrintedFingeringDigits.Placement placement) {
        var mark = new PrintedFingeringDigits.Mark(owner, digit, placement);
        if (!marks.contains(mark)) marks.add(mark);
    }

    /** Two independently retained same-line samples disambiguate a weaker detached two. */
    static void retainUpperTwo(List<PrintedFingeringDigits.Mark> marks, List<ScoreNoteEvent> notes,
            MeasureRegion bar, int owner, int referenceA, int referenceB,
            byte[] raw, byte[] gray, int width, int height) {
        var above = PrintedFingeringDigits.Placement.ABOVE;
        if (marks.stream().anyMatch(mark -> mark.noteIndex() == owner && mark.placement() == above)
                || !marks.contains(new PrintedFingeringDigits.Mark(referenceA, 2, above))
                || !marks.contains(new PrintedFingeringDigits.Mark(referenceB, 2, above))) return;
        for (byte[] ink : new byte[][] {raw, gray}) {
            var target = upperTwo(ink, width, height, bar, notes.get(owner));
            var first = upperTwo(ink, width, height, bar, notes.get(referenceA));
            var second = upperTwo(ink, width, height, bar, notes.get(referenceB));
            if (target == null || first == null || second == null
                    || !sameTwo(target, first) || !sameTwo(target, second)) return;
        }
        addMark(marks, owner, 2, above);
    }

    private static boolean sameTwo(float[] a, float[] b) {
        float similarity = 0;
        for (int i = 0; i < a.length; i++) similarity += a[i] * b[i];
        return similarity >= .87f;
    }

    static float[] upperTwo(byte[] ink, int width, int height, MeasureRegion bar, ScoreNoteEvent head) {
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        float x = (bar.left() + (bar.right() - bar.left()) * head.positionInMeasure()) * width;
        float y = head.pageY() * height;
        int left = Math.round(x - 1.16f * gap), right = Math.round(x + 1.16f * gap);
        int top = Math.round(y - 2.91f * gap), bottom = Math.round(y - .75f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        float[] found = null;
        for (var glyph : RawNumeralComponents.capture(ink, width, height, left, top, right, bottom,
                165, () -> {}, () -> {}).components()) {
            int w = glyph.right - glyph.left + 1, h = glyph.bottom - glyph.top + 1;
            if (glyph.left <= left || glyph.right >= right || glyph.top <= top || glyph.bottom >= bottom
                    || w < .70f * gap || w > 1.10f * gap || h < 1.00f * gap || h > 1.42f * gap
                    || Math.abs((glyph.left + glyph.right) * .5f - x) > .30f * gap) continue;
            var read = JoinedDigitTemplates.inspect(ink, width, height, new BitSet(),
                    glyph.left, glyph.top, glyph.right, glyph.bottom, () -> {});
            if (read == null || read.scores()[2] != read.best() || read.best() < .55f || read.best() - read.runner() < .012f)
                continue;
            if (found != null) return null;
            found = MatchedDetachedThreeShape.vector(ink, width, glyph.left, glyph.top, glyph.right, glyph.bottom);
        }
        return found;
    }

    static StaffCrossedTwo staffCrossedTwo(byte[] ink, int width, int height,
            MeasureRegion bar, ScoreNoteEvent note) {
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        if (gap < 11 || gap > 24) return null;
        float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
        float y = note.pageY() * height;
        int left = Math.round(x - .78f * gap), right = Math.round(x + .82f * gap);
        int top = Math.round(y - 3f * gap), bottom = Math.round(y - .96f * gap);
        int flank = Math.round(.65f * gap);
        if (left < flank || right + flank >= width || top < 0 || bottom >= height) return null;
        var ruled = new BitSet();
        int l = right, r = left, t = bottom, b = top;
        for (int row = top; row <= bottom; row++) {
            int west = 0, east = 0;
            for (int d = 1; d <= flank; d++) {
                if ((ink[row * width + left - d] & 255) < 165) west++;
                if ((ink[row * width + right + d] & 255) < 165) east++;
            }
            if (west >= .85f * flank && east >= .85f * flank) {
                ruled.set(row);
                continue;
            }
            for (int col = left; col <= right; col++) {
                if ((ink[row * width + col] & 255) >= 165) continue;
                l = Math.min(l, col);
                r = Math.max(r, col);
                t = Math.min(t, row);
                b = Math.max(b, row);
            }
        }
        if (l <= left || r >= right || t <= top || b >= bottom
                || r - l + 1 < .72f * gap || r - l + 1 > 1.13f * gap
                || b - t + 1 < .95f * gap || b - t + 1 > 1.47f * gap) return null;
        int staffStart = ruled.nextSetBit(t);
        if (staffStart <= t || staffStart >= b) return null;
        int staffEnd = ruled.nextClearBit(staffStart);
        int next = ruled.nextSetBit(staffEnd);
        if (staffEnd >= b || staffEnd - staffStart < 2 || staffEnd - staffStart > .30f * gap
                || next >= 0 && next <= b) return null;
        var seen = new BitSet(16 * 24);
        for (int row = 0; row < 24; row++) {
            float rawY = t + (row + .5f) * (b - t + 1) / 24 - .5f;
            if (rawY <= staffStart - 1 || rawY >= staffEnd)
                seen.set(row * 16, (row + 1) * 16);
        }
        if (seen.cardinality() < 16 * 24 * .65f) return null;
        return new StaffCrossedTwo(new Box(l,t,r,b),
                MatchedDetachedThreeShape.vector(ink, width, l, t, r, b), seen);
    }

    static boolean matchesObservedTwo(StaffCrossedTwo proof, float[] other) {
        if (other == null) return false;
        float xy = 0, xx = 0, yy = 0;
        var target = proof.shape();
        for (int i = proof.visible().nextSetBit(0); i >= 0; i = proof.visible().nextSetBit(i + 1)) {
            xy += target[i] * other[i];
            xx += target[i] * target[i];
            yy += other[i] * other[i];
        }
        return xx > 0 && yy > 0 && xy >= .88f * Math.sqrt(xx * yy);
    }
}
