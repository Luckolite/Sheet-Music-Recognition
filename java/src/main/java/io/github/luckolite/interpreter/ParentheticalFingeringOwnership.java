// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ParentheticalFingeringGlyphs.Box;
import io.github.luckolite.interpreter.ParentheticalFingeringGlyphs.Glyph;
import java.util.List;

/** Shared glyph agreement, shaft ownership and note eligibility for parenthetical fingerings. */
final class ParentheticalFingeringOwnership {
    private ParentheticalFingeringOwnership() {}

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
