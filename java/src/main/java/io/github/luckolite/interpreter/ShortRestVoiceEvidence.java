// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SixteenthRestDetector.Staff;
import java.util.List;

/** Checks the neighboring written voices around a short rest. */
final class ShortRestVoiceEvidence {
    private ShortRestVoiceEvidence() {}

    /** A complete rest can interrupt a beam only when both printed shafts support that beam. */
    static boolean beamedVoiceAroundRest(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            Staff staff,
            int left,
            int right,
            int restTop,
            int restBottom) {
        float gap = staff.gap();
        for (boolean above : new boolean[] {true, false}) {
            ScoreNoteEvent before = null, after = null;
            float beforeX = -1, afterX = width;
            for (ScoreNoteEvent note : notes) {
                if (note.measureIndex() != measure
                        || note.staffIndex() != staff.index()
                        || note.staffCount() != staff.count()
                        || note.beamCount() < 1
                        || (above
                                ? note.pageY() * height < restTop + gap * .65f
                                : note.pageY() * height > restBottom - gap * .65f)) continue;
                float x =
                        (region.left()
                                        + note.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                if (x < left - gap && x > beforeX) {
                    before = note;
                    beforeX = x;
                }
                if (x > right + gap && x < afterX) {
                    after = note;
                    afterX = x;
                }
            }
            if (before == null || after == null || afterX - beforeX > gap * 18) continue;
            int a = Math.round(beforeX + (above ? 1 : -1) * gap * .55f),
                    b = Math.round(afterX + (above ? 1 : -1) * gap * .55f);
            if (a < 0 || b >= width) continue;
            int thickness = Math.max(3, Math.round(gap * .18f));
            int top = Math.max(0, Math.round(above ? restTop - gap * 3 : restBottom + gap * .4f));
            int bottom =
                    Math.min(
                            height - thickness - 1,
                            Math.round(above ? restTop - gap * .4f : restBottom + gap * 3));
            for (int y = top; y <= bottom; y++)
                for (int end = Math.max(top, y - Math.round(gap));
                        end <= Math.min(bottom, y + gap);
                        end++) {
                    if (!beamStemReaches(
                                    gray,
                                    width,
                                    height,
                                    a,
                                    Math.min(y, Math.round(before.pageY() * height)),
                                    Math.max(y, Math.round(before.pageY() * height)),
                                    gap)
                            || !beamStemReaches(
                                    gray,
                                    width,
                                    height,
                                    b,
                                    Math.min(end, Math.round(after.pageY() * height)),
                                    Math.max(end, Math.round(after.pageY() * height)),
                                    gap)) continue;
                    int ink = 0;
                    for (int x = a; x <= b; x++) {
                        int row = Math.round(y + (end - y) * (x - a) / (float) (b - a));
                        int rows = 0;
                        for (int dy = 0; dy < thickness; dy++)
                            if ((gray[(row + dy) * width + x] & 255) < 170) rows++;
                        if (rows == thickness) ink++;
                    }
                    if (ink < (b - a + 1) * .95f) continue;
                    return true;
                }
        }
        return false;
    }

    private static boolean beamStemReaches(
            byte[] gray, int width, int height, int x, int top, int bottom, float gap) {
        if (bottom >= height || bottom - top < gap * 2) return false;
        for (int column = Math.max(0, x - 2); column <= Math.min(width - 1, x + 2); column++) {
            int ink = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * width + column] & 255) < 170) ink++;
            if (ink >= (bottom - top + 1) * .9f) return true;
        }
        return false;
    }

    /** A displaced lower rest may accompany a moving, independently up-stemmed voice. */
    static boolean movingVoiceAbove(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap) {
        return movingVoiceStem(gray, width, height, region, note, gap, true);
    }

    /** Printed upper stems connect a moving voice from a held whole note to its raised rest. */
    static boolean raisedQuarterAfterHeldVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            Staff staff,
            int left,
            int right,
            int minY,
            int maxY,
            float gap) {
        for (ScoreNoteEvent held : notes) {
            if (held.measureIndex() != measure
                    || held.staffIndex() != staff.index()
                    || held.staffCount() != staff.count()
                    || held.crossStaffBeam()
                    || held.beamCount() != 0
                    || held.unbeamedDurationBeats() < 4
                    || (held.articulations() & NoteOrnament.GRACE) != 0) continue;
            float
                    hx =
                            (region.left()
                                            + held.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width,
                    hy = held.pageY() * height;
            if (hx > left - gap * 2
                    || left - hx > gap * 36
                    || hy < maxY + gap * .4f
                    || hy > maxY + gap * 4) continue;
            boolean onset = false, tail = false;
            int moving = 0;
            float lastX = -100000;
            for (ScoreNoteEvent n : notes) {
                if (n.measureIndex() != measure
                        || n.staffIndex() != staff.index()
                        || n.staffCount() != staff.count()
                        || n.crossStaffBeam()
                        || n.beamCount() < 1
                        || n.beamCount() > 3
                        || (n.articulations() & NoteOrnament.GRACE) != 0) continue;
                float
                        x =
                                (region.left()
                                                + n.positionInMeasure()
                                                        * (region.right() - region.left()))
                                        * width,
                        y = n.pageY() * height;
                if (x < hx - gap
                        || x >= left - gap * .4f
                        || y > hy - gap * .4f
                        || y < minY - gap
                        || PrintedStemDirection.detect(gray, width, height, x, y, gap) != 1)
                    continue;
                if (Math.abs(x - lastX) < gap * .5f) continue;
                moving++;
                lastX = x;
                onset |= Math.abs(x - hx) <= gap;
                tail |= left - x <= gap * 3;
            }
            if (moving >= 2 && onset && tail) return true;
        }
        return false;
    }

    /** Two real attached down-stemmed heads can follow or precede a complete displaced rest. */
    static boolean adjacentBeamedVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            Staff staff,
            int left,
            int right,
            int restTop) {
        float gap = staff.gap();
        for (ScoreNoteEvent first : notes) {
            if (first.measureIndex() != measure
                    || first.staffIndex() != staff.index()
                    || first.staffCount() != staff.count()
                    || first.crossStaffBeam()
                    || first.beamCount() < 1
                    || first.beamCount() > 2
                    || (first.articulations() & NoteOrnament.GRACE) != 0
                    || first.pageY() * height >= restTop - gap * .65f) continue;
            float x =
                    (region.left() + first.positionInMeasure() * (region.right() - region.left()))
                            * width;
            int side = x > right + gap * .65f ? 1 : x < left - gap * .65f ? -1 : 0;
            if (side == 0 || Math.min(Math.abs(x - left), Math.abs(x - right)) > gap * 26) continue;
            int direction =
                    first.stemDirection() != 0
                            ? first.stemDirection()
                            : PrintedStemDirection.detect(
                                    gray, width, height, x, first.pageY() * height, gap);
            if (direction != -1) continue;
            for (ScoreNoteEvent second : notes) {
                if (second == first
                        || second.measureIndex() != measure
                        || second.staffIndex() != staff.index()
                        || second.staffCount() != staff.count()
                        || second.crossStaffBeam()
                        || second.beamCount() != first.beamCount()
                        || (second.articulations() & NoteOrnament.GRACE) != 0
                        || second.pageY() * height >= restTop - gap * .65f) continue;
                float ox =
                        (region.left()
                                        + second.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                if (side == 1 ? ox <= right + gap * .65f : ox >= left - gap * .65f) continue;
                int otherDirection =
                        second.stemDirection() != 0
                                ? second.stemDirection()
                                : PrintedStemDirection.detect(
                                        gray, width, height, ox, second.pageY() * height, gap);
                if (otherDirection != -1) continue;
                if (PrintedTupletBeamOwner.connectedHeads(
                        gray,
                        width,
                        height,
                        Math.min(x, ox),
                        (x < ox ? first.pageY() : second.pageY()) * height,
                        Math.max(x, ox),
                        (x < ox ? second.pageY() : first.pageY()) * height,
                        gap,
                        -1)) return true;
            }
        }
        return false;
    }

    /** A full attached beam independently identifies a moving voice below a separate rest. */
    static boolean connectedUpStemVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            ScoreNoteEvent note,
            float gap) {
        return connectedUpStemVoice(gray, width, height, region, notes, note, gap, null);
    }

    static boolean connectedUpStemVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            ScoreNoteEvent note,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float nx =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        int direction =
                note.stemDirection() != 0
                        ? note.stemDirection()
                        : PrintedStemDirection.detect(
                                gray, width, height, nx, note.pageY() * height, gap, quarterBudget);
        if (direction != 1
                || note.beamCount() < 1
                || note.beamCount() > 2
                || note.crossStaffBeam()
                || (note.articulations() & NoteOrnament.GRACE) != 0) return false;
        float x =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (var other : notes) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                if (other == note
                        || other.measureIndex() != note.measureIndex()
                        || other.staffIndex() != note.staffIndex()
                        || other.staffCount() != note.staffCount()
                        || other.beamCount() != note.beamCount()
                        || other.crossStaffBeam()
                        || (other.articulations() & NoteOrnament.GRACE) != 0) continue;
                float ox =
                        (region.left()
                                        + other.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                int otherDirection =
                        other.stemDirection() != 0
                                ? other.stemDirection()
                                : PrintedStemDirection.detect(
                                        gray,
                                        width,
                                        height,
                                        ox,
                                        other.pageY() * height,
                                        gap,
                                        quarterBudget);
                if (otherDirection != 1) continue;
                if (Math.abs(ox - x) < gap * .8f || Math.abs(ox - x) > gap * 26) continue;
                if (PrintedTupletBeamOwner.connectedHeads(
                        gray,
                        width,
                        height,
                        Math.min(x, ox),
                        (x < ox ? note.pageY() : other.pageY()) * height,
                        Math.max(x, ox),
                        (x < ox ? other.pageY() : note.pageY()) * height,
                        gap,
                        1,
                        quarterBudget)) return true;
            }
        }

        return false;
    }

    static boolean movingVoiceBelow(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap) {
        return movingVoiceBelow(gray, width, height, region, note, gap, null);
    }

    static boolean movingVoiceBelow(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return movingVoiceStem(gray, width, height, region, note, gap, false, quarterBudget);
    }

    static boolean movingVoiceStem(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap,
            boolean upward) {
        return movingVoiceStem(gray, width, height, region, note, gap, upward, null);
    }

    static boolean movingVoiceStem(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap,
            boolean upward,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float x =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        float y = note.pageY() * height;
        int top = Math.max(0, Math.round(y + gap * (upward ? -2 : .4f))),
                bottom = Math.min(height - 1, Math.round(y + gap * (upward ? -.4f : 2)));
        if (bottom - top < gap * 1.4f) return false;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int col = Math.max(0, Math.round(x + gap * (upward ? .4f : -.85f)));
                    col <= Math.min(width - 1, Math.round(x + gap * (upward ? .85f : -.4f)));
                    col++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int ink = 0, blank = 0, longest = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int row = top; row <= bottom; row++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        if ((gray[row * width + col] & 255) < 170) {
                            ink++;
                            blank = 0;
                        } else longest = Math.max(longest, ++blank);
                    }
                }

                if (ink >= (bottom - top + 1) * .9f
                        && longest <= Math.max(1, Math.round(gap * .15f))) return true;
            }
        }

        return false;
    }
}
