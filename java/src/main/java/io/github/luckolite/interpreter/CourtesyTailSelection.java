// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Selects verified meter and key previews for measure remapping. */
final class CourtesyTailSelection {
    static ScorePageInterpretation trimKeyTails(
            ScorePageInterpretation s, byte[] labels, byte[] gray, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs) {
        for (int cut = s.measures().size() - (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS ? 1 : 2); cut >= 1; cut--) {
            final int index = cut;
            if (s.keyChanges().stream().noneMatch(k -> k.measureIndex() == index)) continue;
            if (s.notes().stream().anyMatch(n -> n.measureIndex() == index)
                    || CourtesyTailOwnership.hasTimedOwners(s, index, false)) continue;
            var r = s.measures().get(cut);
            var prev = s.measures().get(cut - 1);
            var next = VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS
                    ? (cut + 1 < s.measures().size() ? s.measures().get(cut + 1) : null)
                    : s.measures().get(cut + 1);
            float rowTolerance = (r.bottom() - r.top()) * .25f;
            if (Math.abs(r.top() - prev.top()) > rowTolerance || r.left() <= prev.left())
                continue;
            boolean beforeRepeat =
                    (!VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS || next != null) && Math.abs(r.top() - next.top()) <= rowTolerance
                            && r.cadenceQuarterBeats() == 0
                            && prev.right() <= r.left()
                            && next.left() >= r.right()
                            && next.left() - r.right() <= r.right() - r.left()
                            && CourtesyTailOwnership.printedRepeatOpening(s, cut + 1);
            if ((!VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS || next != null) && !beforeRepeat && next.top() <= r.bottom()) continue;
            // A conflicting signature at the receiving bar is not proven to be this courtesy.
            var keys = s.keyChanges();
            boolean conflict = false;
            for (var k : keys)
                if (k.measureIndex() == cut)
                    for (var other : keys)
                        if (other.measureIndex() == cut + 1 && other.fifths() != k.fifths())
                            conflict = true;
            if (conflict) continue;
            int verified = 0, owners = 0;
            for (var staff : staffs) {
                float cy = (staff.top() + staff.bottom()) * .5f / height;
                if (cy < r.top() || cy > r.bottom()) continue;
                owners++;
                int left = Math.round(r.left() * width), right = Math.round(r.right() * width);
                int top = Math.round(staff.top());
                if (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS && next == null) {
                    float[] local = localStaff(gray, width, height, left, staff);
                    if (CourtesyKeyTailInk.matchesTerminal(labels, gray, width, height,
                            left, right, Math.round(local[0] - 4 * local[1]), local[1])) verified++;
                    continue;
                }
                if (beforeRepeat
                        ? CourtesyKeyTailInk.matchesBeforeRepeat(
                                labels, gray, width, height, left, right, top, staff.gap())
                        : CourtesyKeyTailInk.matches(
                                labels, gray, width, height, left, right, top, staff.gap()))
                    verified++;
            }
            if (owners > 0 && verified == owners) s = CourtesyMeasureRemap.remove(s, cut);
        }
        return s;
    }

    static ScorePageInterpretation trimMeterTails(
            ScorePageInterpretation score, byte[] labels, byte[] gray, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs) {
        if (gray == null) return score;
        for (int cut = score.measures().size() - 1; cut >= 1; cut--) {
            var r = score.measures().get(cut);
            var previous = score.measures().get(cut - 1);
            boolean hasNext = cut + 1 < score.measures().size();
            if (Math.abs(r.top() - previous.top()) > (r.bottom() - r.top()) * .25f
                    || r.left() <= previous.left()
                    || hasNext && score.measures().get(cut + 1).top() <= r.bottom()
                    || CourtesyTailOwnership.hasTimedOwners(score, cut, true)) continue;
            final int index = cut;
            var tailMeter = score.meterChanges().stream()
                    .filter(m -> m.measureIndex() == index).findFirst().orElse(null);
            ScoreMeterChange receivingMeter, confirmedMeter;
            if (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS) {
                receivingMeter = score.meterChanges().stream()
                        .filter(m -> m.measureIndex() == index + 1).findFirst().orElse(null);
                confirmedMeter = tailMeter == null ? receivingMeter : tailMeter;
            }
            if (tailMeter != null && score.meterChanges().stream().anyMatch(m ->
                    m.measureIndex() == index + 1 && (m.numerator() != tailMeter.numerator()
                            || m.denominator() != tailMeter.denominator()))) continue;
            var tailKey = score.keyChanges().stream()
                    .filter(k -> k.measureIndex() == index).findFirst().orElse(null);
            if (tailKey != null && score.keyChanges().stream().anyMatch(k ->
                    k.measureIndex() == index + 1 && k.fifths() != tailKey.fifths())) continue;
            var tailNotes = score.notes().stream().filter(n -> n.measureIndex() == index).toList();
            if (!tailNotes.isEmpty() && (tailNotes.size() != 1
                    || (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS ? confirmedMeter : tailMeter) == null)) continue;
            boolean compoundPreview;
            if (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS) compoundPreview = tailMeter != null && tailMeter.denominator() == 8
                    && tailMeter.numerator() >= 6 && tailMeter.numerator() % 3 == 0;
            int owners = 0;
            boolean noteOwnedByNumeral = tailNotes.isEmpty();
            for (var staff : staffs) {
                float center = (staff.top() + staff.bottom()) * .5f / height;
                if (center < r.top() || center > r.bottom()) continue;
                float gap = staff.gap();
                int left = Math.round(r.left() * width - gap * .55f);
                // Extend past a model barline on the numerator itself to the retained staff ink.
                int right = Math.min(width - 1, Math.round(r.right() * width + gap * 2.8f));
                int top = Math.round(staff.top());
                boolean stacked;
                if (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS) {
                    stacked = MeterOnlyCourtesyTail.matchesStackedSymbols(labels, gray, width, height,
                            left, right, top, Math.round(top + gap * 4), gap, compoundPreview);
                    if (!stacked && confirmedMeter != null && r.left() >= .85f) {
                        float[] local = localStaff(gray, width, height, left, staff);
                        gap = local[1];
                        top = Math.round(local[0] - 4 * gap);
                        stacked = MeterOnlyCourtesyTail.matchesStackedSymbols(labels, gray, width, height,
                                left, right, top, Math.round(local[0]), gap, compoundPreview);
                    }
                } else if (!MeterOnlyCourtesyTail.matchesStackedSymbols(labels, gray, width, height,
                        left, right, top, Math.round(top + gap * 4), gap)) {
                    owners = 0;
                    break;
                }
                if (!noteOwnedByNumeral && (!VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS || !tailNotes.isEmpty())) {
                    var note = tailNotes.get(0);
                    float fraction = r.left() + note.positionInMeasure() * (r.right() - r.left());
                    int x = Math.round(fraction * width);
                    int y = Math.round(note.pageY() * height);
                    noteOwnedByNumeral =
                            y >= top && y <= top + 4 * gap
                                    && CourtesyTailOwnership.hasDigitFragment(labels, gray, width, height, x, y, gap)
                                    && (!VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS || (tailMeter != null && stacked));
                    if (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS && !noteOwnedByNumeral && receivingMeter != null && note.stemDirection() == 0
                            && r.left() >= .85f && staff.index() == note.staffIndex()) {
                        int cropRight = Math.min(width, Math.round(r.right() * width + gap * .6f));
                        noteOwnedByNumeral = matchesConfirmedAlias(
                                labels, gray, width, height, left, cropRight, top, gap, x, y, receivingMeter);
                        stacked |= noteOwnedByNumeral;
                    }
                }
                if (VerifiedCourtesyKeyTail.CHECK_TERMINAL_PREVIEWS && !stacked) {
                    owners = 0;
                    break;
                }
                owners++;
            }
            if (owners == 0 || !noteOwnedByNumeral) continue;
            if (!tailNotes.isEmpty()) {
                var kept = new ArrayList<ScoreNoteEvent>();
                var sourceOwners = new ArrayList<Integer>();
                for (int i = 0; i < score.notes().size(); i++) {
                    var note = score.notes().get(i);
                    if (note.measureIndex() == cut) continue;
                    kept.add(note);
                    sourceOwners.add(i);
                }
                score = score.withNotes(kept, sourceOwners);
            }
            score = CourtesyMeasureRemap.remove(score, cut);
        }
        return score;
    }

    private static float[] localStaff(
            byte[] gray, int width, int height, int x, PlayingTechniqueDetector.Staff staff) {
        var original = new float[] {staff.bottom(), staff.gap()};
        if (gray == null || x < width * .85f) return original;
        float[] local;
        if (CourtesyTailPolicy.CHECK_TRACK_AVAILABILITY) {
            var track = StaffPitchTrack.detectForMeasures(gray, width, height, staff.top(), staff.bottom(), staff.gap());
            if (track == null) return original;
            local = track.at(x);
        } else {
            local = StaffPitchTrack.detectForMeasures(gray, width, height, staff.top(), staff.bottom(), staff.gap()).at(x);
        }
        return Math.abs(local[0] - staff.bottom()) <= 1.6f * staff.gap() ? local : original;
    }

    /** A stemless alias must lie on the denominator of a separately confirmed printed meter. */
    private static boolean matchesConfirmedAlias(
            byte[] labels, byte[] gray, int width, int height,
            int left, int right, int top, float gap, int noteX, int noteY,
            ScoreMeterChange meter) {
        int start = Math.max(0, Math.round(left + gap * .4f));
        int end = Math.min(width, right);
        int upper = Math.max(0, Math.round(top - gap * .25f));
        int bottom = Math.round(top + 4 * gap);
        int lower = Math.min(height, Math.round(bottom + gap * .3f));
        if (noteX < start || noteX >= end || noteY < top + 2 * gap || noteY >= lower
                || end - start > gap * 4.5f || end - start < gap) return false;
        var crop = new MeterChangeDetector.Crop(start, upper, end, lower, top, gap);
        var reading = MeterFontMatcher.readCrop(gray, width, height, crop);
        if (!reading.text().equals(meter.numerator() + "/" + meter.denominator())
                || Math.min(reading.topScore(), reading.bottomScore()) < .85f) return false;
        return MeterOnlyCourtesyTail.matchesStackedSymbols(
                labels, gray, width, height, left, right - 1, top, bottom, gap, false, crop);
    }
}
