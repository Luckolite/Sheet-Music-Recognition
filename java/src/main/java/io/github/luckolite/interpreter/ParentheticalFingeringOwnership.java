// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ParentheticalFingeringGlyphs.Box;
import io.github.luckolite.interpreter.ParentheticalFingeringGlyphs.Glyph;
import io.github.luckolite.interpreter.ParentheticalFingerings.Group;
import io.github.luckolite.interpreter.ParentheticalFingerings.Result;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Shared glyph agreement, shaft ownership and note eligibility for parenthetical fingerings. */
final class ParentheticalFingeringOwnership {
    private ParentheticalFingeringOwnership() {}

    record Owner(
            int index, int measure, float x, float gap, Glyph glyph,
            PrintedFingeringDigits.Placement side) {}

    /** Pair adjacent owned endpoints while keeping already proved groups and marks. */
    static Result pairOwned(
            ArrayList<Owner> owners, List<PrintedFingeringDigits.Mark> existing, Result ruled,
            Result unchanged) {
        owners.sort(Comparator.comparingInt(Owner::measure).thenComparing(Owner::side).thenComparingDouble(Owner::x));
        var marks = new ArrayList<>(existing);
        var groups = new ArrayList<>(ruled.groups());
        var used = new HashSet<Integer>();
        for (var group : ruled.groups()) {
            used.add(group.startNoteIndex());
            used.add(group.endNoteIndex());
        }
        var retainedMarks = existing;
        for (int i = 1; i < owners.size(); i++) {
            var start = owners.get(i - 1);
            var stop = owners.get(i);
            if (!start.glyph().opening() || stop.glyph().opening() || start.measure() != stop.measure()
                    || start.side() != stop.side()
                    || start.side() == PrintedFingeringDigits.Placement.ABOVE
                            && Math.abs(start.glyph().digit().top() - stop.glyph().digit().top()) > .45f * start.gap()
                    || stop.x() - start.x() < 1.4f * start.gap()
                    || stop.x() - start.x() > 24 * start.gap()
                    || used.contains(start.index()) || used.contains(stop.index())
                    || retainedMarks.stream().anyMatch(mark -> (mark.noteIndex() == start.index() || mark.noteIndex() == stop.index())
                            && mark.placement() == start.side() && mark.digit() != 3)) continue;
            for (var owner : List.of(start, stop)) {
                var mark = new PrintedFingeringDigits.Mark(owner.index(), 3, owner.side());
                if (!marks.contains(mark)) marks.add(mark);
                used.add(owner.index());
            }
            groups.add(new Group(start.index(), stop.index(), start.side()));
        }
        if (groups.isEmpty()) return unchanged;
        marks.sort(Comparator.comparingInt(PrintedFingeringDigits.Mark::noteIndex)
                .thenComparing(PrintedFingeringDigits.Mark::placement));
        return new Result(List.copyOf(marks), List.copyOf(groups));
    }

    static boolean conflict(List<PrintedFingeringDigits.Mark> existing, int owner) {
        return existing.stream().anyMatch(m -> m.noteIndex() == owner
                && m.placement() == PrintedFingeringDigits.Placement.BELOW && m.digit() != 3);
    }

    static boolean agreeAbove(Glyph a, Glyph b) {
        return b != null && a.opening() == b.opening() && !a.ruleClipped() && !b.ruleClipped()
                && sameBox(a.digit(), b.digit()) && sameBox(a.curve(), b.curve());
    }

    static boolean sameBox(Box a, Box b) {
        return Math.abs(a.left() - b.left()) <= 2 && Math.abs(a.top() - b.top()) <= 2
                && Math.abs(a.right() - b.right()) <= 2 && Math.abs(a.bottom() - b.bottom()) <= 2;
    }

    static boolean aboveShaftOwns(byte[] raw, byte[] normalized, int width, int height,
            PrintedSlurOwners.Location head, ScoreNoteEvent note, float gap) {
        if (note.beamCount() == 0 || note.stemDirection() == 0) return false;
        var a = PairedTremoloInk.stem(raw, width, height, head.x(), head.y(), gap, note.stemDirection());
        var b = PairedTremoloInk.stem(normalized, width, height, head.x(), head.y(), gap, note.stemDirection());
        return a != null && b != null && Math.abs(a.x() - b.x()) <= 1 && Math.abs(a.endY() - b.endY()) <= 2;
    }

    static boolean shaftOwns(byte[] raw, byte[] normalized, int width, int height,
            PrintedSlurOwners.Location head, ScoreNoteEvent note, Box digit, float gap) {
        var a = PairedTremoloInk.stem(raw, width, height, head.x(), head.y(), gap, note.stemDirection());
        var b = PairedTremoloInk.stem(normalized, width, height, head.x(), head.y(), gap, note.stemDirection());
        if (a == null || b == null || Math.abs(a.x() - b.x()) > 1 || Math.abs(a.endY() - b.endY()) > 2)
            return false;
        float center = (digit.left() + digit.right()) * .5f;
        return note.stemDirection() > 0 || digit.top() - a.endY() >= .1f * gap
                && Math.abs(a.x() - center) <= .55f * gap;
    }

    static int orientation(String text) {
        var compact = text.replace(" ", "");
        return compact.equals("(3") || compact.equals("(8") ? 1
                : compact.equals("3)") || compact.equals("8)") ? -1 : 0;
    }

    static boolean eligible(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.staffIndex() == 0 && note.staffCount() == 1
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL && Math.abs(note.stemDirection()) == 1
                && note.beamCount() == 2 && note.tupletDivisor() == 1 && !note.crossStaffBeam()
                && note.openStringTouch() == null && note.harmonicSemitones() == 0;
    }
}
