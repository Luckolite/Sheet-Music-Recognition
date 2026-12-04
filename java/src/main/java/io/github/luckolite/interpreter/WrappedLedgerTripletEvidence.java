// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.WrappedEighthTriplets.trackedRailCount;
import static io.github.luckolite.interpreter.WrappedEighthTriplets.cutBetweenRecoveredGroups;
import static io.github.luckolite.interpreter.WrappedEighthTriplets.matchesBeamRails;
import java.util.ArrayList;
import java.util.List;

/** Proves printed ledger-triplet shafts and their beam sequence. */
final class WrappedLedgerTripletEvidence {
    private WrappedLedgerTripletEvidence() {}

    /** A closed 4/4 lane can start on the staff and continue into separate high single-rail groups. */
    static boolean provesStaffOverlaidLedgerTriplets(byte[] ink, int width, int height,
            MeasureRegion bar, List<ScoreNoteEvent> notes, List<Integer> owners) {
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        if (owners.size() != 12 || gap < 12 || gap > 24) return false;
        var staff = WrappedMeasureBoundaries.verifiedTripletStaff(ink, width, height, bar);
        if (staff == null) staff = WrappedMeasureBoundaries.verifiedTripletStaff(ink, width, height, bar, true);
        if (staff == null) return false;
        float[] xs = new float[12], ys = new float[12];
        var shafts = new ArrayList<PrintedBeamShafts.Shaft>(12);
        var budget = new PrintedBeamShafts.Budget(800_000);
        for (int i = 0; i < 12; i++) {
            var note = notes.get(owners.get(i));
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float y = note.pageY() * height;
            float[] rules = staff.at(x);
            if (Math.abs(rules[1] - gap) > .14f * gap || y > rules[0] - 3.25f * rules[1]
                    || i > 0 && (x - xs[i - 1] < 1.55f * gap || x - xs[i - 1] > 4.65f * gap)) return false;
            var axes = PrintedBeamShafts.at(ink, width, height, x, y, gap, budget);
            if (axes.size() != 1 || axes.get(0).direction() != 1 || budget.refused()) return false;
            shafts.add(axes.get(0));
            xs[i] = x;
            ys[i] = y;
        }
        if (!WrappedMeasureBoundaries.confirmsClosedTripletBar(ink, width, height, bar, xs[0], xs[11])) return false;
        for (int i = 0; i < 11; i++) {
            var dot = WrappedTripletDotInk.uniqueCore(ink, width, height, xs[i], ys[i], xs[i + 1], gap);
            if (dot != null && (notes.get(owners.get(i + 1)).writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_DOUBLE_SHARP
                    || !ClosedDyadsBeforeHalf.sharpOwnsDotGap(ink, width, height, gap,
                            xs[i], ys[i], xs[i + 1], ys[i + 1]))) return false;
            var a = shafts.get(i);
            var b = shafts.get(i + 1);
            if (i % 3 == 2) {
                if (!cutBetweenRecoveredGroups(ink, width, height, bar, a, b, gap)
                        && !WrappedTripletRailInk.thinStaffRuleBetweenTripletShafts(ink, width, height, staff, a, b, gap)) return false;
            } else if (!trackedRailCount(ink, width, height, staff, a, b, gap, 1)
                    && !matchesBeamRails(ink, width, height, a, b, gap, 1)) return false;
        }
        return true;
    }

    static boolean provesUpperLedgerRailSequence(byte[] gray, int width, int height,
            List<MeasureRegion> bars, int measure, List<ScoreNoteEvent> notes,
            List<Integer> owners, boolean mixed, boolean staffRuleFingerings) {
        var bar = bars.get(measure);
        var track = WrappedMeasureBoundaries.verifiedTripletStaff(gray, width, height, bar);
        if (track == null) return false;
        float gap = (bar.bottom() - bar.top()) * height / 8.2f;
        if (gap < 10 || gap > 25) return false;
        var shafts = new ArrayList<PrintedBeamShafts.Shaft>(owners.size());
        var budget = new PrintedBeamShafts.Budget(800_000);
        float[] xs = new float[owners.size()], ys = new float[owners.size()];
        for (int i = 0; i < owners.size(); i++) {
            var note = notes.get(owners.get(i));
            float x = (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
            float y = note.pageY() * height;
            var staff = track.at(x);
            boolean verified = track.verifiedAt(x)
                    || i == owners.size() - 1 && track.verifiedAt(x - gap * 2);
            if (note.stemDirection() != -1 || !verified
                    || Math.abs(staff[1] - gap) > gap * .14f
                    || y > staff[0] - staff[1] * 4 - gap * .80f
                    || i > 0 && (x - xs[i - 1] < gap * 1.65f || x - xs[i - 1] > gap * 3.7f))
                return false;
            var source = PrintedBeamShafts.at(gray, width, height, x, y, gap, budget);
            if (source.size() != 1 || source.get(0).direction() != 1) return false;
            shafts.add(source.get(0));
            xs[i] = x;
            ys[i] = y;
        }
        float first = xs[0], last = xs[xs.length - 1];
        if (mixed ? !WrappedMeasureBoundaries.confirmsInitialStaffBar(
                            gray, width, height, bars, measure, first, last)
                : !WrappedMeasureBoundaries.confirmsClosedTripletBar(
                            gray, width, height, bar, first, last)) return false;
        for (int i = 0; i + 1 < xs.length; i++) {
            var dot = WrappedTripletDotInk.uniqueCore(gray, width, height, xs[i], ys[i], xs[i + 1], gap);
            if (dot != null && !WrappedTripletDotOwnership.headConnectedLedger(gray, width, height, xs[i], ys[i], dot, gap, .48f)
                    && !(staffRuleFingerings
                            && notes.get(owners.get(i + 1)).writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FLAT
                            && WrappedTripletDotInk.singleFlatOwns(
                                    gray, width, height, dot, xs[i + 1], ys[i + 1], gap))) return false;
            int rails = i < 6 || !mixed ? (i % 3 == 2 ? 0 : 1) : (i == 9 ? 0 : 2);
            var a = shafts.get(i);
            var b = shafts.get(i + 1);
            if (!trackedRailCount(gray, width, height, track, a, b, gap, rails)
                    && !(staffRuleFingerings && rails == 0
                            && WrappedTripletRailInk.thinStaffRuleBetweenTripletShafts(gray, width, height, track, a, b, gap))) return false;
        }
        return !staffRuleFingerings || WrappedTripletRailInk.clearUnnumberedFingeringTriplets(
                gray, width, height, bars, measure, notes, owners, gap, track, xs, ys, shafts);
    }
}
