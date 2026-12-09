// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.MeterSignatureGeometry.SignatureStaff;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Bounded crops of stacked signature glyphs, including signatures inside a system. */
public final class MeterChangeDetector {
    public record Crop(int left, int top, int right, int bottom, int firstLine, float gap) {}

    /** Engraved C / cut-C signs, independent of digit OCR; conflicting staff copies abstain. */
    public static List<ScoreMeterChange> commonTimeReadings(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return uniqueRasterReadings(
                rasterCandidates(labels, gray, width, height, measures, notes, false, null, null));
    }

    /** Raster C, cut-C and complete stacked fours share one conflict decision per measure. */
    public static List<ScoreMeterChange> rasterMeterReadings(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return uniqueRasterReadings(
                rasterMeterCandidates(labels, gray, width, height, measures, notes));
    }

    /** Preserve competing raster choices until the caller has merged its OCR evidence. */
    public static List<ScoreMeterChange> rasterMeterCandidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return rasterCandidates(labels, gray, width, height, measures, notes, true, null, null);
    }

    /** Retry the opening on the prepared plane after all existing meter choices have run. */
    static ScoreMeterChange preparedOpeningSixEight(byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (measures.isEmpty() || !hasOpeningPair(notes)) return null;
        var bar = measures.get(0);
        float lead = (bar.bottom() - bar.top()) * height * .09f;
        if (notes.stream().anyMatch(note -> note.measureIndex() == 0
                && note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.positionInMeasure() * (bar.right() - bar.left()) * width < lead)) return null;
        var crops = candidates(labels, gray, width, height, measures, notes);
        return pairedOpeningSixEight(crops, labels, gray, width, height, measures, notes)
                ? new ScoreMeterChange(0, 6, 8) : null;
    }

    private static boolean hasOpeningPair(List<ScoreNoteEvent> notes) {
        return notes.stream().anyMatch(n -> n.measureIndex() == 0 && n.staffCount() == 2 && n.staffIndex() == 0)
                && notes.stream().anyMatch(n -> n.measureIndex() == 0 && n.staffCount() == 2 && n.staffIndex() == 1);
    }
    /** Independent printed copies can corroborate a weak or unusually engraved meter. */
    private static int pairedOpeningEngravedMeter(
            List<Crop> candidates, byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (measures.isEmpty() || candidates.size() < 2
                || notes.stream().noneMatch(n -> n.staffCount() == 2 && n.staffIndex() == 0)
                || notes.stream().noneMatch(n -> n.staffCount() == 2 && n.staffIndex() == 1))
            return 0;
        float opening = measures.get(0).left() * width;
        var copies = new ArrayList<EngravedMeterCopy>();
        for (var candidate : candidates) {
            float gap = candidate.gap(), center = (candidate.left() + candidate.right()) * .5f;
            float span = candidate.right() - candidate.left();
            if (gap < 9 || gap > 28 || span < gap * 1.35f || span > gap * 2.8f
                    || center < opening - gap * 3.5f || center > opening + gap * .65f
                    || followingMeasure(candidate, width, height, measures) != 0)
                continue;
            float hint = candidate.firstLine() + 4 * gap;
            var rules = PrintedDirectionStaff.printedRules(gray, width, height, center, hint, gap);
            if (rules == null) {
                // An opening on a curved staff can retain a crop from the global line phase.
                var above = PrintedDirectionStaff.printedRules(gray, width, height, center, hint - .7f * gap, gap);
                var below = PrintedDirectionStaff.printedRules(gray, width, height, center, hint + .7f * gap, gap);
                if ((above == null) == (below == null)) continue;
                rules = above == null ? below : above;
            }
            int first = Math.round(rules[0] - 4 * rules[1]);
            int pad = Math.max(2, Math.round(gap * .2f));
            if (Math.abs(first - candidate.firstLine()) > gap * .9f
                    || Math.abs(rules[1] - gap) > gap * .10f) continue;
            var crop = new Crop(candidate.left(), Math.max(0, first - pad), candidate.right(),
                    Math.min(height, Math.round(rules[0]) + pad + 1), first, rules[1]);
            if (precedesNotes(crop, labels, gray, width, height, 0, measures, notes))
                copies.add(new EngravedMeterCopy(crop, hasThreeFourCounters(gray, width, height, crop),
                        engravedTwoOverFour(labels, gray, width, height, crop)));
        }
        int reading = 0;
        for (int i = 0; i < copies.size(); i++) {
            var firstCopy = copies.get(i);
            var a = firstCopy.crop();
            for (int j = i + 1; j < copies.size(); j++) {
                var secondCopy = copies.get(j);
                var b = secondCopy.crop();
                float gap = (a.gap() + b.gap()) * .5f;
                float separation = Math.abs(a.firstLine() - b.firstLine());
                if (separation < gap * 6 || separation > gap * 15
                        || Math.abs(a.gap() - b.gap()) > gap * .11f
                        || Math.abs(a.left() + a.right() - b.left() - b.right()) > gap * 1.0f)
                    continue;
                boolean two = firstCopy.twoFour() && secondCopy.twoFour();
                boolean three = firstCopy.threeFour() || secondCopy.threeFour();
                if ((!two && !three) || !samePrintedMeterPair(gray, width, height, a, b)) continue;
                if (two && three) return 0;
                int readingForPair = two ? 2 : 3;
                if (reading != 0 && reading != readingForPair) return 0;
                reading = readingForPair;
            }
        }
        return reading;
    }

    record OpeningMeterOwnership(List<ScoreNoteEvent> notes, ScoreMeterChange meter) {
        List<ScoreMeterChange> supplement(List<ScoreMeterChange> meters) {
            if (meter == null || meters.stream().anyMatch(existing -> existing.measureIndex() == 0))
                return meters;
            var result = new ArrayList<ScoreMeterChange>(meters.size() + 1);
            result.add(meter);
            result.addAll(meters);
            return result;
        }
    }

    static OpeningMeterOwnership captureOpeningMeterAlias(byte[] labels, byte[] gray, byte[] source,
            int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests) {
        var compound = captureOpeningRestMeter(labels, gray, source, width, height, measures, notes, rests);
        if (compound.meter() != null) return compound;
        var duple = captureOpeningDupleAlias(labels, gray, source, width, height, measures, notes);
        if (duple.meter() != null) return duple;
        var common = captureCompactOpeningCommonTime(labels, gray, source, width, height, measures, notes, rests);
        if (common.meter() != null || measures.size() < 2 || measures.get(0) != measures.get(1)
                || notes.stream().anyMatch(note -> note.measureIndex() < 2)) return common;
        var first = rests.stream().filter(rest -> rest.measureIndex() == 0 && rest.isFullMeasure()
                && rest.staffIndex() == 0 && rest.staffCount() == 1).findFirst().orElse(null);
        if (first == null || rests.stream().noneMatch(rest -> rest.measureIndex() == 1
                && rest.isFullMeasure() && rest.staffCount() == 1 && rest.staffIndex() == 0)) return common;
        return CommonTimeMeter.countedOpeningCut(labels, gray, source, width, height, measures.get(0), first)
                ? new OpeningMeterOwnership(notes, new ScoreMeterChange(0, 2, 2)) : common;
    }

    /**
     * A compact open C can masquerade as a stemless half note when staff-line
     * exclusion separates its arc from its terminals. Keep the following
     * independently printed rest and the first actual attack. Note decoding
     * can already have removed the head alias before meter recognition runs.
     */
    private static OpeningMeterOwnership captureCompactOpeningCommonTime(
            byte[] labels, byte[] gray, byte[] source, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        var unchanged = new OpeningMeterOwnership(notes, null);
        if (measures.isEmpty() || gray == null || source == null || gray == source
                || labels == null || labels.length != (long) width * height
                || gray.length != labels.length || source.length != labels.length) return unchanged;
        var first = notes.stream().filter(n -> n.measureIndex() == 0)
                .sorted(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                .limit(2).toList();
        if (first.isEmpty()) return unchanged;
        var openingHead = first.get(0);
        boolean hasAlias = first.size() == 2 && compactCommonTimeHeadAlias(openingHead, first.get(1));
        var attack = hasAlias ? first.get(1) : openingHead;
        if (attack.staffCount() != 1 || attack.staffIndex() != 0
                || attack.kind() != ScoreNoteEvent.Kind.PITCHED
                || attack.clefBottomDiatonic() == ScoreNoteEvent.CLEF_UNKNOWN
                || !hasAlias && attack.leadingRestBeats() != 1) return unchanged;
        var opening = measures.get(0);
        float span = (opening.right() - opening.left()) * width, left = opening.left() * width;
        float attackX = left + attack.positionInMeasure() * span;
        var silence = rests.stream().filter(r -> r.measureIndex() == 0 && r.staffIndex() == 0
                && r.staffCount() == 1 && (!hasAlias || r.positionInMeasure() > openingHead.positionInMeasure())
                && r.positionInMeasure() < attack.positionInMeasure()
                && r.durationBeats() == 1 && !r.isFullMeasure()).limit(2).toList();
        if (silence.size() != 1) return unchanged;
        float restX = left + silence.get(0).positionInMeasure() * span;
        var music = hasAlias ? notes.stream().filter(n -> n != openingHead).toList() : notes;
        var rawStaffs = RawStaffLineDetector.detect(gray, width, height);
        for (var geometry : MeterSignatureGeometry.signatureStaffs(labels, gray, width, height, rawStaffs)) {
            var staff = geometry.lines();
            float center = staff.center() / height, gap = staff.gap();
            float x = hasAlias ? left + openingHead.positionInMeasure() * span : left + gap * .8f;
            if (center < opening.top() || center > opening.bottom()
                    || gap < 9 || gap > 29 || restX - x < gap * 1.65f
                    || restX - x > gap * 4 || attackX - restX < gap * 1.35f) continue;
            var normalRules = PrintedDirectionStaff.printedRules(gray, width, height, x, staff.bottom(), gap);
            var rawRules = PrintedDirectionStaff.printedRules(source, width, height, x, staff.bottom(), gap);
            if (normalRules == null || rawRules == null || Math.abs(normalRules[0] - rawRules[0]) > gap * .20f
                    || Math.abs(normalRules[1] - rawRules[1]) > gap * .10f) continue;
            gap = Math.round((normalRules[1] + rawRules[1]) * .5f);
            int top = Math.round((normalRules[0] + rawRules[0]) * .5f - 4 * gap);
            int from = Math.max(0, Math.round(hasAlias ? x - gap * 5 : left - gap * .4f));
            int to = Math.min(width, Math.round(restX - gap * .55f));
            var prepared = CommonTimeMeter.darkOpeningSign(labels, gray, width, height, top, gap, from, to, 4);
            var original = CommonTimeMeter.darkOpeningSign(labels, source, width, height, top, gap, from, to, 4);
            if (prepared == null || original == null || Math.abs(prepared.left() - original.left()) > gap * .20f
                    || Math.abs(prepared.right() - original.right()) > gap * .20f
                    || Math.abs(prepared.firstLine() - original.firstLine()) > gap * .20f
                    || Math.abs(x - (original.left() + original.right()) * .5f) > gap * .40f
                    || hasAlias && (Math.abs((openingHead.pageY() * height - top) / gap - 2.85f) > .4f)
                    || followingMeasure(prepared, width, height, measures) != 0
                    || !precedesNotes(prepared, labels, gray, width, height, 0, measures, music)
                    || !PrintedQuarterRestBoundary.owns(gray, width, height, restX, top, top + 4 * gap, gap)
                    || !PrintedQuarterRestBoundary.owns(source, width, height, restX, top, top + 4 * gap, gap))
                continue;
            return new OpeningMeterOwnership(music, new ScoreMeterChange(0, 4, 4));
        }
        return unchanged;
    }


    private static boolean compactCommonTimeHeadAlias(ScoreNoteEvent head, ScoreNoteEvent next) {
        return head.staffIndex() == 0 && head.staffCount() == 1 && head.kind() == ScoreNoteEvent.Kind.PITCHED
                && head.clefBottomDiatonic() == next.clefBottomDiatonic()
                && head.positionInMeasure() <= .20f && head.unbeamedDurationBeats() == 2
                && head.stemDirection() == 0 && head.beamCount() == 0 && head.augmentationDots() == 0
                && head.followingRestBeats() == 1 && !head.tiedFromPrevious() && !head.crossStaffBeam()
                && head.articulations() == 0 && head.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY;
    }

    /** Recover an open-crown compound signature before a paired rest-only pickup. */
    static OpeningMeterOwnership captureOpeningRestMeter(byte[] labels, byte[] gray, byte[] source,
            int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests) {
        var unchanged = new OpeningMeterOwnership(notes, null);
        if (measures.isEmpty() || gray == null || source == null || labels == null
                || source.length != (long) width * height || gray.length != source.length
                || labels.length != source.length) return unchanged;
        var head = notes.stream().filter(note -> note.measureIndex() == 0).limit(2).toList();
        var silence = rests.stream().filter(rest -> rest.measureIndex() == 0).limit(3).toList();
        if (head.size() != 1 || silence.size() != 2) return unchanged;
        var alias = head.get(0);
        if (alias.staffCount() != 2 || alias.staffIndex() < 0 || alias.staffIndex() > 1
                || alias.kind() != ScoreNoteEvent.Kind.PITCHED || alias.positionInMeasure() < 0
                || alias.positionInMeasure() > .13f || alias.beamCount() != 0 || alias.augmentationDots() != 0
                || alias.unbeamedDurationBeats() != 1 || alias.followingRestBeats() != .5
                || alias.tiedFromPrevious() || alias.crossStaffBeam()) return unchanged;
        var a = silence.get(0);
        var b = silence.get(1);
        if (a.staffCount() != 2 || b.staffCount() != 2 || Math.min(a.staffIndex(), b.staffIndex()) != 0
                || Math.max(a.staffIndex(), b.staffIndex()) != 1 || a.isFullMeasure() || b.isFullMeasure()
                || a.durationBeats() != .5 || b.durationBeats() != .5) return unchanged;
        var measure = measures.get(0);
        float span = (measure.right() - measure.left()) * width;
        float edge = measure.left() * width;
        float headX = edge + alias.positionInMeasure() * span, headY = alias.pageY() * height;
        float restX = edge + Math.min(a.positionInMeasure(), b.positionInMeasure()) * span;
        var staffs = RawStaffLineDetector.detect(gray, width, height);
        var music = notes.stream().filter(note -> note != alias).toList();
        for (var seed : candidates(labels, gray, width, height)) {
            float gap = seed.gap(), center = (seed.left() + seed.right()) * .5f;
            if (gap < 8 || gap > 32 || seed.right() - seed.left() < gap * 1.65f
                    || seed.right() - seed.left() > gap * 2.35f || center < edge - gap * .5f
                    || center > edge + gap * 1.5f || headX < center - gap * .7f || headX > center
                    || restX - seed.right() < gap || Math.abs(a.positionInMeasure() - b.positionInMeasure())
                            * span > gap * .45f) continue;
            for (var first : staffs) {
                if (Math.abs(first.top() - seed.firstLine()) > gap * .24f
                        || Math.abs(first.gap() - gap) > gap * .12f) continue;
                for (var second : staffs) {
                    float separation = (second.top() - first.top()) * (alias.staffIndex() == 0 ? -1 : 1);
                    if (separation < gap * 6.5f || separation > gap * 11.5f
                            || Math.abs(second.gap() - gap) > gap * .12f) continue;
                    int firstLine = seed.firstLine() + second.top() - first.top();
                    float phase = (headY - firstLine) / second.gap();
                    if (phase < 2.15f || phase > 2.85f || firstLine < measure.top() * height
                            || firstLine + 4 * second.gap() > measure.bottom() * height) continue;
                    int left = seed.left() - Math.round(gap * .1f);
                    int right = seed.right() + Math.round(gap * .1f);
                    var clean = openingCompoundCrop(left, right, seed.firstLine(), gap, width, height);
                    var owner = openingCompoundCrop(left, right, firstLine, second.gap(), width, height);
                    if (clean == null || owner == null
                            || followingMeasure(clean, width, height, measures) != 0
                            || followingMeasure(owner, width, height, measures) != 0
                            || !precedesNotes(clean, labels, gray, width, height, 0, measures, music)
                            || !precedesNotes(owner, labels, gray, width, height, 0, measures, music)
                            || !MeterSignatureGeometry.noteheadInk(labels, gray, width, owner, headX, headY)
                            || !provesOpenCrownSixEight(labels, gray, width, height, owner, clean, headX, headY)
                            || source != gray && !provesOpenCrownSixEight(labels, source, width, height, owner, clean, headX, headY))
                        continue;
                    return new OpeningMeterOwnership(music, new ScoreMeterChange(0, 6, 8));
                }
            }
        }
        return unchanged;
    }

    private static Crop openingCompoundCrop(int left, int right, int first, float gap,
            int width, int height) {
        int top = Math.round(first - gap * .2f), bottom = Math.round(first + gap * 4.2f);
        return left >= 0 && right <= width && top >= 0 && bottom <= height
                ? new Crop(left, top, right, bottom, first, gap) : null;
    }

    private static boolean provesOpenCrownSixEight(byte[] labels, byte[] gray, int width, int height,
            Crop owner, Crop clean, float headX, float headY) {
        if (!samePrintedMeterPair(gray, width, height, owner, clean, headX, headY)) return false;
        for (var crop : List.of(clean, owner)) {
            var font = MeterFontMatcher.readCrop(gray, width, height, crop);
            if ((!font.text().isBlank() && !font.text().equals("6/8"))
                    || font.topScore() < .79f || font.bottomScore() < .74f) return false;
            if (!hasBowlWalls(labels, gray, width, crop, .68f, .91f, true)
                    || !hasBowlWalls(labels, gray, width, crop, 1.22f, 1.72f, false)
                    || !hasBowlWalls(labels, gray, width, crop, 2.27f, 2.76f, false)
                    || !hasBowlWalls(labels, gray, width, crop, 3.24f, 3.79f, false)) return false;
        }
        return true;
    }

    private static boolean hasBowlWalls(byte[] labels, byte[] gray, int width, Crop crop,
            float top, float bottom, boolean open) {
        float gap = crop.gap(), center = (crop.left() + crop.right()) * .5f;
        int rows = 0;
        int[] ink = new int[2];
        for (int y = Math.round(crop.firstLine() + top * gap);
                y < Math.round(crop.firstLine() + bottom * gap); y++) {
            var row = engravedMeterRow(labels, gray, width, y, crop.left(), crop.right() - 1, ink);
            if (row == null) continue;
            if (open ? row.inkRuns() == 1 && row.last() <= center - gap * .12f
                            && row.width() >= gap * .32f
                    : row.inkRuns() == 2 && row.leftWidth() >= gap * .24f
                            && row.rightWidth() >= gap * .26f && row.space() >= gap * .27f
                            && row.space() <= gap * .65f) rows++;
        }
        return rows >= Math.ceil(gap * (open ? .12f : .24f)) && ink[1] >= ink[0] * .40f;
    }




    private record DupleNumeratorAlias(ScoreNoteEvent owner, Crop upper, Crop lower, float x, float y) {}

    /** Keep the decoded 2/4 with the note ownership decision that would otherwise erase its seed. */
    private static OpeningMeterOwnership captureOpeningDupleAlias(byte[] labels, byte[] gray, byte[] source,
            int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (source == null || source.length != (long) width * height
                || !possibleOpeningDupleAlias(width, height, measures, notes))
            return new OpeningMeterOwnership(notes, null);
        var crops = candidates(labels, gray, width, height, measures, notes);
        var claim = openingDupleAlias(crops, labels, gray, width, height, measures, notes, true);
        if (claim == null || (source != gray && !samePrintedMeterPair(source, width, height,
                        claim.upper(), claim.lower(), claim.x(), claim.y())))
            return new OpeningMeterOwnership(notes, null);
        return new OpeningMeterOwnership(notes.stream().filter(note -> note != claim.owner()).toList(),
                new ScoreMeterChange(0, 2, 4));
    }

    private static boolean possibleOpeningDupleAlias(int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (measures.isEmpty()) return false;
        var opening = measures.get(0);
        float approximateGap = (opening.bottom() - opening.top()) * height / 18;
        float span = (opening.right() - opening.left()) * width;
        ScoreNoteEvent firstUpper = null, firstLower = null;
        for (var note : notes) {
            if (note.measureIndex() != 0 || note.staffCount() != 2
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
            if (note.staffIndex() == 0
                    && (firstUpper == null || note.positionInMeasure() < firstUpper.positionInMeasure()))
                firstUpper = note;
            if (note.staffIndex() == 1
                    && (firstLower == null || note.positionInMeasure() < firstLower.positionInMeasure()))
                firstLower = note;
        }
        return firstUpper != null && firstLower != null && firstUpper.staffStep() >= 4
                && firstUpper.staffStep() <= 8 && firstUpper.positionInMeasure() * span < approximateGap * 2
                && (firstLower.positionInMeasure() - firstUpper.positionInMeasure()) * span > approximateGap;
    }

    /** The upper numerator can survive as a false note and lose its ordinary meter crop. */
    private static boolean pairedOpeningDupleWithAliasedHead(List<Crop> crops, byte[] labels,
            byte[] gray, int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        return openingDupleAlias(crops, labels, gray, width, height, measures, notes, false) != null;
    }

    private static DupleNumeratorAlias openingDupleAlias(List<Crop> crops, byte[] labels,
            byte[] gray, int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            boolean requireLocalInk) {
        if (measures.isEmpty() || notes.stream().noneMatch(n -> n.measureIndex() == 0
                && n.staffCount() == 2 && n.staffIndex() == 1)) return null;
        var opening = measures.get(0);
        float edge = opening.left() * width;
        DupleNumeratorAlias claim = null;
        for (var lower : crops) {
            float gap = lower.gap(), center = (lower.left() + lower.right()) * .5f;
            if (gap < 9 || gap > 28 || lower.right() - lower.left() < gap * 1.5f
                    || lower.right() - lower.left() > gap * 2.5f
                    || Math.abs(center - edge) > gap * 2
                    || followingMeasure(lower, width, height, measures) != 0
                    || !precedesNotes(lower, labels, gray, width, height, 0, measures, notes)) continue;
            for (var note : notes) {
                if (note.measureIndex() != 0 || note.staffCount() != 2 || note.staffIndex() != 0
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
                float x = (opening.left() + note.positionInMeasure() * (opening.right() - opening.left())) * width;
                if (Math.abs(x - center) > gap * .42f) continue;
                float y = note.pageY() * height;
                float bottom = y + note.staffStep() * gap * .5f;
                float separation = lower.firstLine() + 4 * gap - bottom;
                if (separation < gap * 6 || separation > gap * 15) continue;
                var rails = PrintedDirectionStaff.printedRules(gray, width, height,
                        lower.right() + gap * .75f, bottom, gap);
                if (rails == null || Math.abs(rails[0] - bottom) > gap * .65f
                        || Math.abs(rails[1] - gap) > gap * .11f) continue;
                float upperGap = rails[1], first = rails[0] - 4 * upperGap;
                if (y < first || y > first + 2 * upperGap) continue;
                var upper = new Crop(Math.round(x - upperGap), Math.round(first - .2f * upperGap),
                        Math.round(x + upperGap), Math.round(rails[0] + .25f * upperGap),
                        Math.round(first), upperGap);
                // Only overlap with the duplicate numerator is allowed. An earlier attack,
                // a clef owner, or a conflicting silhouette still excludes this crop.
                if (followingMeasure(upper, width, height, measures) == 0
                        && precedesNotes(upper, width, height, 0, measures, notes)
                        && !MeterHeaderInkGuard.owns(upper, labels, gray, width, height)
                        && samePrintedMeterPair(gray, width, height, upper, lower,
                                requireLocalInk ? x : Float.NaN, y)
                        && MeterFontMatcher.provesPairedDuple(gray, width, height, lower)) {
                    if (claim != null && claim.owner() != note) return null;
                    claim = new DupleNumeratorAlias(note, upper, lower, x, y);
                    if (!requireLocalInk) return claim;
                }
            }
        }
        return claim;
    }

    private record EngravedMeterCopy(Crop crop, boolean threeFour, boolean twoFour) {}

    /** Repeated bulb-topped twos and oblique fours can sit below the upright font matcher. */
    static boolean engravedTwoOverFour(
            byte[] labels, byte[] gray, int width, int height, Crop crop) {
        float gap = crop.gap(), center = (crop.left() + crop.right()) * .5f;
        int left = Math.round(center - gap * .96f), right = Math.round(center + gap * .96f);
        if (left < 0 || right >= width || crop.firstLine() < 0
                || crop.firstLine() + 4 * gap >= height) return false;

        int bowl = 0, diagonal = 0, foot = 0, pocket = 0, crossbar = 0, shaft = 0;
        int armTop = 0, armBottom = 0, topRows = 0, bottomRows = 0;
        int firstFoot = right, firstDiagonal = right;
        for (int y = crop.firstLine(); y < crop.firstLine() + 4 * gap; y++) {
            float phase = (y - crop.firstLine()) / gap;
            if (Math.abs(phase - Math.round(phase)) < .14f) continue;
            var row = engravedMeterRow(labels, gray, width, y, left, right);
            if (row == null) continue;
            if (phase > .14f && phase < .9f && row.inkRuns() == 2
                    && row.leftWidth() >= gap * .27f && row.rightWidth() >= gap * .27f
                    && row.space() >= gap * .15f && row.space() <= gap * .52f)
                bowl++;
            if (phase > 1.10f && phase < 1.41f && row.inkRuns() == 1
                    && row.width() >= gap * .23f && row.width() <= gap * .64f
                    && row.first() + row.width() * .5f >= center - gap * .04f) {
                diagonal++;
                firstDiagonal = Math.min(firstDiagonal, row.first());
            }
            if (phase > 1.43f && phase < 1.91f && row.inkRuns() == 1 && row.width() >= gap * .95f) {
                foot++;
                firstFoot = Math.min(firstFoot, row.first());
            }
            if (phase > 2.14f && phase < 2.90f && row.inkRuns() == 1
                    && row.width() >= gap * .30f && row.width() <= gap * .90f) {
                if (phase < 2.40f) {
                    armTop += row.first();
                    topRows++;
                } else if (phase > 2.63f) {
                    armBottom += row.first();
                    bottomRows++;
                }
            }
            if (phase > 3.22f && phase < 3.57f && row.inkRuns() == 2
                    && row.leftWidth() >= gap * .12f && row.leftWidth() <= gap * .36f
                    && row.rightWidth() >= gap * .42f && row.rightWidth() <= gap * .90f
                    && row.space() >= gap * .09f && row.space() <= gap * .38f)
                pocket++;
            if (phase > 3.50f && phase < 3.73f && row.width() >= gap * 1.05f
                    && engravedMeterCrossbar(gray, width, y, row, gap)) crossbar++;
            if (phase > 3.72f && phase < 3.88f && row.inkRuns() == 1
                    && row.width() >= gap * .43f && row.width() <= gap * .84f
                    && row.first() >= center - gap * .28f) shaft++;
        }
        return bowl >= gap * .34f && diagonal >= Math.max(2, Math.round(gap * .12f)) && foot >= gap * .27f
                && firstDiagonal - firstFoot >= gap * .25f
                && topRows >= 2 && bottomRows >= 2
                && armTop / (float) topRows - armBottom / (float) bottomRows >= gap * .12f
                && pocket >= gap * .16f && crossbar >= gap * .10f && shaft > 0;
    }

    private static boolean engravedMeterCrossbar(byte[] gray, int width, int y, EngravedMeterRow row, float gap) {
        if (row.inkRuns() == 1) return true;
        if (row.space() > gap * .14f) return false;
        for (int x = row.firstEnd() + 1; x < row.second(); x++)
            if ((gray[y * width + x] & 255) >= 175) return false;
        return true;
    }

    private record EngravedMeterRow(int first, int last, int firstEnd, int second, int inkRuns) {
        int width() { return last - first + 1; }
        int leftWidth() { return firstEnd - first + 1; }
        int rightWidth() { return last - second + 1; }
        int space() { return second - firstEnd - 1; }
    }

    static ScoreMeterChange pairedOpeningDetachedDuple(byte[] labels, byte[] gray, byte[] source,
            int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        return pairedOpeningDetachedDupleInk(labels, gray, source, width, height, measures, notes) == null
                ? null : new ScoreMeterChange(0, 2, 4);
    }

    record OpeningDupleInk(Crop upper, Crop lower) {}

    static OpeningDupleInk pairedOpeningDetachedDupleInk(byte[] labels, byte[] gray, byte[] source,
            int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (source == null || source.length != (long) width * height || measures.isEmpty()) return null;
        var openingNotes = notes.stream().filter(note -> note.measureIndex() == 0 && note.staffCount() == 2
                && note.kind() == ScoreNoteEvent.Kind.PITCHED).toList();
        if (openingNotes.stream().noneMatch(note -> note.staffIndex() == 0)
                || openingNotes.stream().noneMatch(note -> note.staffIndex() == 1)) return null;
        var opening = List.of(measures.get(0));
        float edge = opening.get(0).left() * width;
        var copies = new ArrayList<DetachedDupleCopy>();
        for (var crop : candidates(labels, gray, width, height, opening, openingNotes)) {
            float gap = crop.gap(), center = (crop.left() + crop.right()) * .5f;
            float span = crop.right() - crop.left();
            if (gap < 9 || gap > 28 || span < gap * 1.25f || span > gap * 2.1f
                    || center < edge - gap * .4f || center > edge + gap * 1.4f
                    || followingMeasure(crop, width, height, opening) != 0
                    || !precedesNotes(crop, labels, gray, width, height, 0, opening, openingNotes)) continue;
            boolean detached = detachedEngravedTwoFour(labels, source, width, height, crop);
            boolean highCrossbar = source != gray
                    && highCrossbarTwoFour(labels, source, width, height, crop)
                    && highCrossbarTwoFour(labels, gray, width, height, crop);
            if (!detached && !highCrossbar) continue;
            for (var copy : copies) {
                var prior = copy.crop();
                float separation = Math.abs(crop.firstLine() - prior.firstLine());
                if (separation < gap * 6 || separation > gap * 15
                        || Math.abs(gap - prior.gap()) > gap * .11f
                        || Math.abs(center - (prior.left() + prior.right()) * .5f) > gap * .35f) continue;
                if (detached && copy.detached() || highCrossbar && copy.highCrossbar()
                        && samePrintedMeterPair(gray, width, height, prior, crop)
                        && samePrintedMeterPair(source, width, height, prior, crop))
                    return prior.firstLine() < crop.firstLine()
                            ? new OpeningDupleInk(prior, crop) : new OpeningDupleInk(crop, prior);
            }
            copies.add(new DetachedDupleCopy(crop, detached, highCrossbar));
        }
        return null;
    }

    private record DetachedDupleCopy(Crop crop, boolean detached, boolean highCrossbar) {}

    /** A bulb-topped 2 can be printed above a 4 whose crossbar sits high on the stem. */
    private static boolean highCrossbarTwoFour(byte[] labels, byte[] ink, int width, int height, Crop crop) {
        float gap = crop.gap(), center = (crop.left() + crop.right()) * .5f;
        int left = Math.round(center - gap * .96f), right = Math.round(center + gap * .96f);
        if (left < 0 || right >= width || crop.firstLine() < 0 || crop.firstLine() + 4 * gap >= height)
            return false;
        var bowl = new StrokeRows();
        var waist = new StrokeRows();
        var foot = new StrokeRows();
        var cap = new StrokeRows();
        var crossbar = new StrokeRows();
        var tail = new StrokeRows();
        int[] upper = new int[2], lower = new int[2];
        for (int y = crop.firstLine(); y < crop.firstLine() + 4 * gap; y++) {
            float phase = (y - crop.firstLine()) / gap;
            if (Math.abs(phase - Math.round(phase)) < .14f) continue;
            var row = engravedMeterRow(labels, ink, width, y, left, right, phase < 2 ? upper : lower, true);
            if (row == null) continue;
            if (phase > .48f && phase < .90f && row.inkRuns() == 2
                    && Math.min(row.leftWidth(), row.rightWidth()) >= gap * .19f && row.space() >= gap * .13f)
                bowl.add((row.second() + row.last()) * .5f);
            if (row.inkRuns() != 1) continue;
            float middle = (row.first() + row.last()) * .5f, span = row.width() / gap;
            if (phase > 1.18f && phase < 1.44f && span >= .09f && span <= .48f) waist.add(middle);
            if (phase > 1.48f && phase < 1.76f && span >= .72f) foot.add(row.first());
            if (phase > 2.19f && phase < 2.53f && span >= .14f && span <= .45f) cap.add(middle);
            if (phase > 3.20f && phase < 3.44f && span >= .88f) crossbar.add(row.first());
            if (phase > 3.50f && phase < 3.81f && span >= .19f && span <= .58f) tail.add(middle);
        }
        return ownDigitInk(upper, gap) && ownDigitInk(lower, gap)
                && bowl.count >= gap * .24f && waist.count >= gap * .08f && foot.count >= gap * .14f
                && cap.count >= gap * .17f && crossbar.count >= gap * .11f && tail.count >= gap * .13f
                && bowl.center() - waist.center() >= gap * .22f && waist.center() - foot.center() >= gap * .13f
                && tail.center() - cap.center() >= gap * -.10f && tail.center() - crossbar.center() >= gap * .39f;
    }

    /** A detached numeral 2 and a left-capped 4 found in older printed scores. */
    static boolean detachedEngravedTwoFour(byte[] labels, byte[] source, int width, int height, Crop crop) {
        float gap = crop.gap(), center = (crop.left() + crop.right()) * .5f;
        int left = Math.round(center - gap * .96f), right = Math.round(center + gap * .96f);
        if (left < 0 || right >= width || crop.firstLine() < 0
                || crop.firstLine() + 4 * gap >= height) return false;
        var bowl = new StrokeRows();
        var waist = new StrokeRows();
        var foot = new StrokeRows();
        var cap = new StrokeRows();
        var crossbar = new StrokeRows();
        var tail = new StrokeRows();
        var tailLeft = new StrokeRows();
        int[] numeratorInk = new int[2], denominatorInk = new int[2];
        for (int y = crop.firstLine(); y < crop.firstLine() + 4 * gap; y++) {
            float phase = (y - crop.firstLine()) / gap;
            if (Math.abs(phase - Math.round(phase)) < .14f) continue;
            var r = engravedMeterRow(labels, source, width, y, left, right,
                    phase < 2 ? numeratorInk : denominatorInk);
            if (r == null) continue;
            float middle = (r.first() + r.last()) * .5f;
            if (phase > .50f && phase < .89f && r.inkRuns() == 2
                    && Math.min(r.leftWidth(), r.rightWidth()) >= gap * .16f && r.space() >= gap * .10f)
                bowl.add((r.second() + r.last()) * .5f);
            if (r.inkRuns() != 1) continue;
            float span = r.width() / gap;
            if (phase > 1.15f && phase < 1.43f && span >= .09f && span <= .44f) waist.add(middle);
            if (phase > 1.55f && phase < 1.89f && span >= .65f) foot.add(r.first());
            if (phase > 2.30f && phase < 2.63f && span >= .13f && span <= .34f) cap.add(middle);
            if (phase > 3.30f && phase < 3.53f && span >= .82f) crossbar.add(r.first());
            if (phase > 3.55f && phase < 3.85f && span >= .24f && span <= .63f) {
                tail.add(middle);
                tailLeft.add(r.first());
            }
        }
        return ownDigitInk(numeratorInk, gap) && ownDigitInk(denominatorInk, gap)
                && bowl.count >= gap * .18f && waist.count >= gap * .09f && foot.count >= gap * .13f
                && cap.count >= gap * .13f && crossbar.count >= gap * .08f && tail.count >= gap * .18f
                && bowl.center() - waist.center() >= gap * .15f && waist.center() - foot.center() >= gap * .15f
                && tail.center() - cap.center() >= gap * .18f && tailLeft.center() - crossbar.center() >= gap * .22f;
    }

    private static boolean ownDigitInk(int[] ink, float gap) {
        return ink[0] >= gap * 3 && ink[1] >= ink[0] * .70f;
    }

    private static final class StrokeRows {
        int count;
        float sum;
        void add(float position) {
            count++;
            sum += position;
        }
        float center() { return sum / count; }
    }

    private static EngravedMeterRow engravedMeterRow(
            byte[] labels, byte[] gray, int width, int y, int left, int right) {
        return engravedMeterRow(labels, gray, width, y, left, right, null);
    }

    private static EngravedMeterRow engravedMeterRow(
            byte[] labels, byte[] gray, int width, int y, int left, int right, int[] digitInk) {
        return engravedMeterRow(labels, gray, width, y, left, right, digitInk, false);
    }

    private static EngravedMeterRow engravedMeterRow(byte[] labels, byte[] gray, int width, int y,
            int left, int right, int[] digitInk, boolean ownedContour) {
        int first = -1, last = -1, firstEnd = -1, second = -1, runs = 0, ink = 0, symbols = 0;
        for (int x = left; x <= right; x++) {
            int at = y * width + x;
            if ((gray[at] & 255) >= (ownedContour ? 185 : 155)
                    || ownedContour && labels[at] != OmrMeasurePostProcessor.SYMBOL) continue;
            if (x == left || x == right) return null;
            if (first < 0) {
                first = x;
                runs = 1;
            } else if (x > last + 1) {
                if (++runs > 2) return null;
                firstEnd = last;
                second = x;
            }
            last = x;
            ink++;
            if (labels[at] == OmrMeasurePostProcessor.SYMBOL) symbols++;
        }
        if (digitInk != null) {
            digitInk[0] += ink;
            digitInk[1] += symbols;
        }
        return ink == 0 || digitInk == null && symbols < ink * .65f ? null
                : new EngravedMeterRow(first, last, firstEnd, second, runs);
    }

    private static boolean hasThreeFourCounters(byte[] gray, int width, int height, Crop crop) {
        float gap = crop.gap();
        int top = crop.firstLine(), bottom = Math.round(top + 4 * gap);
        int run = 0, margin = Math.max(1, Math.round(gap * .15f));
        for (int x = crop.left() + margin; x < crop.right() - margin; x++) {
            if (StaffMeterCounterInk.threeOverFourCounters(gray, width, height, x, top, bottom, gap)) {
                if (++run >= Math.max(2, Math.round(gap * .18f))) return true;
            } else run = 0;
        }
        return false;
    }

    static boolean samePrintedMeterPair(byte[] gray, int width, int height, Crop a, Crop b) {
        return samePrintedMeterPair(gray, width, height, a, b, Float.NaN, Float.NaN);
    }

    private static boolean samePrintedMeterPair(byte[] gray, int width, int height, Crop a, Crop b,
            float headX, float headY) {
        final int samples = 20;
        float centerA = (a.left() + a.right()) * .5f, centerB = (b.left() + b.right()) * .5f;
        if (centerA < a.gap() * 1.4f || centerA >= width - a.gap() * 1.4f
                || centerB < b.gap() * 1.4f || centerB >= width - b.gap() * 1.4f
                || a.firstLine() < 0 || b.firstLine() < b.gap() * .2f
                || a.firstLine() + 4.1f * a.gap() >= height || b.firstLine() + 4.2f * b.gap() >= height)
            return false;
        for (int shiftX = -2; shiftX <= 2; shiftX++)
            for (int shiftY = -2; shiftY <= 2; shiftY++) {
                int proved = 0;
                for (int digit = 0; digit < 2; digit++) {
                    int first = 0, second = 0, shared = 0;
                    for (int row = 0; row < 2 * samples; row++) {
                        float y = 2 * digit + (row + .5f) / samples;
                        // Horizontal staff rules cannot supply either digit's resemblance.
                        if (Math.abs(y - Math.round(y)) < .14f) continue;
                        int posA = Math.round(a.firstLine() + y * a.gap()) * width;
                        int posB = Math.round(b.firstLine() + (y + shiftY / (float) samples) * b.gap()) * width;
                        for (int column = -23; column < 23; column++) {
                            float x = (column + .5f) / samples;
                            boolean inkA = (gray[posA + Math.round(centerA + x * a.gap())] & 255) < 155;
                            boolean inkB = (gray[posB + Math.round(centerB + (x + shiftX / (float) samples)
                                    * b.gap())] & 255) < 155;
                            if (inkA) first++;
                            if (inkB) second++;
                            if (inkA && inkB) shared++;
                        }
                    }
                    if (Math.min(first, second) >= 80 && 2 * shared >= (first + second) * .82f) proved++;
                    else break;
                }
                if (proved == 2 && (Float.isNaN(headX)
                        || sameDigitHeadInk(gray, width, a, b, centerA, centerB,
                                headX, headY, shiftX, shiftY, samples))) return true;
            }
        return false;
    }

    /** The ink around the putative head must recur within the corresponding independently printed digit. */
    private static boolean sameDigitHeadInk(byte[] gray, int width, Crop a, Crop b,
            float centerA, float centerB, float x, float y, int shiftX, int shiftY, int samples) {
        float localX = (x - centerA) / a.gap();
        float localY = (y - a.firstLine()) / a.gap();
        int digitTop = localY < 2 ? 0 : 2;
        int ink = 0, shared = 0;
        for (int row = -6; row <= 6; row++) {
            float dy = localY + row / (float) samples;
            if (dy <= digitTop || dy >= digitTop + 2 || Math.abs(dy - Math.round(dy)) < .14f) continue;
            int rowA = Math.round(a.firstLine() + dy * a.gap()) * width;
            int rowB = Math.round(b.firstLine() + (dy + shiftY / (float) samples) * b.gap()) * width;
            for (int col = -9; col <= 9; col++) {
                if (4 * col * col + 9 * row * row >= 324) continue;
                float dx = localX + col / (float) samples;
                if ((gray[rowA + Math.round(centerA + dx * a.gap())] & 255) >= 155) continue;
                ink++;
                if ((gray[rowB + Math.round(centerB + (dx + shiftX / (float) samples) * b.gap())]
                        & 255) < 155) shared++;
            }
        }
        return ink >= 46 && shared >= ink * .85f;
    }

    /** A second staff copy can corroborate a six shared with a different engraving font. */
    static boolean pairedOpeningSixEight(
            List<Crop> crops, byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (MeterCandidateSourcePolicy.PREPARED_OPENING_SIX_EIGHT_RETRY) {
            if (measures.isEmpty() || crops.size() < 2 || !hasOpeningPair(notes))
                return false;
        } else {
            if (measures.isEmpty() || crops.size() < 2
                    || notes.stream().noneMatch(n -> n.measureIndex() == 0 && n.staffCount() == 2 && n.staffIndex() == 0)
                    || notes.stream().noneMatch(n -> n.measureIndex() == 0 && n.staffCount() == 2 && n.staffIndex() == 1))
                return false;
        }
        var copies = new ArrayList<Crop>(2);
        for (var crop : crops) {
            if (followingMeasure(crop, width, height, measures) != 0
                    || !sixEightCopy(gray, width, crop, measures.get(0))
                    || !precedesNotes(crop, labels, gray, width, height, 0, measures, notes))
                continue;
            var font = MeterFontMatcher.readCrop(gray, width, height, crop);
            if (font.text().isBlank() && font.topScore() >= .78f && font.bottomScore() >= .72f)
                copies.add(crop);
        }
        for (var top : copies)
            for (var bottom : copies) {
                float gap = (top.gap() + bottom.gap()) * .5f;
                float vertical = bottom.firstLine() - top.firstLine();
                if (vertical >= gap * 6.5f && vertical <= gap * 11.5f
                        && Math.abs(top.gap() - bottom.gap()) <= gap * .16f
                        && Math.abs(top.left() + top.right() - bottom.left() - bottom.right()) <= gap * .8f)
                    return true;
            }
        return false;
    }

    private static boolean sixEightCopy(byte[] gray, int width,
            Crop crop, MeasureRegion opening) {
        float gap = crop.gap();
        float center = (crop.left() + crop.right()) * .5f;
        if (Math.abs(center - opening.left() * width) > gap * .85f
                || crop.right() - crop.left() > gap * 2.7f) return false;
        int w = crop.right() - crop.left(), h = crop.bottom() - crop.top();
        int[] pixels = MeterCropRaster.copyPreparedGray(gray, width, crop, w, h);
        int first = crop.firstLine() - crop.top();
        if (!RoundedMeterCounters.sixEightTopology(pixels, w, h, first, gap)) return false;
        // The six curls to the right, then narrows to a left shoulder above its bowl.
        float crown = RoundedMeterCounters.sixEightInkCenter(pixels, w, h, first, first + gap * .34f);
        float shoulder = RoundedMeterCounters.sixEightInkCenter(pixels, w, h, first + gap * .41f, first + gap * .69f);
        return crown - shoulder >= gap * .10f;
    }

    private static List<ScoreMeterChange> uniqueRasterReadings(List<ScoreMeterChange> candidates) {
        var counts = new java.util.HashMap<Integer, Integer>();
        for (var candidate : candidates) counts.merge(candidate.measureIndex(), 1, Integer::sum);
        if (MeterCandidateSourcePolicy.MUTABLE_OCR_LISTS)
            return candidates.stream()
                    .filter(candidate -> counts.get(candidate.measureIndex()) == 1)
                    .collect(java.util.stream.Collectors.toList());
        return candidates.stream()
                .filter(candidate -> counts.get(candidate.measureIndex()) == 1)
                .toList();
    }

    static List<ScoreMeterChange> rasterCandidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            boolean numeric, List<Crop> retained, Set<Crop> boundarySeeds) {
        if (labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height) return List.of();
        var readings = new java.util.TreeMap<Integer, java.util.Set<ScoreMeterChange>>();
        var openingCut = new ScoreMeterChange(0, 2, 2);
        boolean keyOwnedCut = false, separateCut = false;
        var rawStaffs = RawStaffLineDetector.detectPrepared(gray, width, height);
        var staffs = MeterSignatureGeometry.signatureStaffs(labels, gray, width, height, rawStaffs);
        for (var geometry : staffs)
            for (var reading :
                    CommonTimeMeter.candidates(
                            labels,
                            gray,
                            width,
                            height,
                            geometry.lines().top(),
                            geometry.lines().gap(),
                            geometry.slope())) {
                var crop = reading.crop();
                int measure = followingMeasure(crop, width, height, measures);
                if (measure < 0
                        || !precedesNotes(
                                crop, labels, gray, width, height, measure, measures, notes))
                    continue;
                if (reading.numerator() == 2) {
                    boolean keyOwned = CommonTimeMeter.keyOwnsCut(labels, gray, width, height, crop);
                    if (measure == 0) {
                        if (keyOwned) keyOwnedCut = true;
                        else separateCut = true;
                    } else if (keyOwned && CommonTimeMeter.hasCenteredSharp(gray, width, height, crop)) {
                        // A repeated key sharp can imitate the shoulders and cut of a C.
                        continue;
                    }
                } else if (CommonTimeMeter.keyFlatOwnsCommon(labels, gray, width, height, crop)) {
                    continue;
                }
                readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                        .add(new ScoreMeterChange(measure, reading.numerator(), reading.numerator()));
            }
        for (var proof : PairedInlineCommonTime.prove(labels, gray, width, height, measures, rawStaffs)) {
            boolean precedes = true;
            for (var crop : proof.copies())
                if (!precedesNotes(crop, width, height, proof.measureIndex(), measures, notes))
                    precedes = false;
            if (precedes)
                readings.computeIfAbsent(proof.measureIndex(), ignored -> new java.util.HashSet<>())
                        .add(new ScoreMeterChange(proof.measureIndex(), 4, 4));
        }
        if (numeric) {
            var crops = eligibleCrops(labels, gray, width, height, measures, notes, rawStaffs, staffs, boundarySeeds);
            if (retained != null) retained.addAll(crops);
            var openingTwoFour = new ArrayList<Crop>();
            for (var crop : crops) {
                int measure = followingMeasure(crop, width, height, measures);
                if (measure < 0) continue;
                if (measure == 0 && !readings.containsKey(0)
                        && openFourMeterCopy(crop, labels, gray, width, height))
                    openingTwoFour.add(crop);
                int lastLine;
                if (MeterCandidateSourcePolicy.HOIST_NUMERIC_LAST_LINE)
                    lastLine = Math.round(crop.firstLine() + 4 * crop.gap());
                boolean four = false;
                for (int x = crop.left(); x < crop.right() && !four; x++)
                    four =
                            OmrMeasurePostProcessor.stackedFourMeterCounters(
                                    gray,
                                    width,
                                    height,
                                    x,
                                    crop.firstLine(),
                                    MeterCandidateSourcePolicy.HOIST_NUMERIC_LAST_LINE
                                            ? lastLine : Math.round(crop.firstLine() + 4 * crop.gap()),
                                    crop.gap());
                if (four)
                    readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                            .add(new ScoreMeterChange(measure, 4, 4));
                int middle = (crop.left() + crop.right()) / 2;
                int end = Math.min(crop.right(), Math.round(middle + crop.gap() * .65f));
                for (int x = middle; x < end; x++) {
                    if (!StaffMeterCounterInk.twoOverFourCounters(
                            gray, width, height, x, crop.firstLine(),
                            MeterCandidateSourcePolicy.HOIST_NUMERIC_LAST_LINE
                                    ? lastLine : Math.round(crop.firstLine() + 4 * crop.gap()),
                            crop.gap())) continue;
                    readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                            .add(new ScoreMeterChange(measure, 2, 4));
                    break;
                }
            }
            if (!readings.containsKey(0) && pairedOpeningMeter(openingTwoFour))
                readings.put(0, java.util.Set.of(new ScoreMeterChange(0, 2, 4)));
            // Key-signature flats can supply the apparent cut and shoulders of a C.
            // Replace that reading only when the two staves prove a separate numeric meter.
            boolean replaceCut = keyOwnedCut && !separateCut;
            if (!readings.containsKey(0) || replaceCut) {
                int numerator = pairedOpeningEngravedMeter(crops, labels, gray, width, height, measures, notes);
                if (numerator == 0 && !replaceCut
                        && pairedOpeningDupleWithAliasedHead(crops, labels, gray, width, height, measures, notes))
                    numerator = 2;
                if (numerator != 0) {
                    if (replaceCut) readings.get(0).remove(openingCut);
                    readings.computeIfAbsent(0, ignored -> new java.util.HashSet<>())
                            .add(new ScoreMeterChange(0, numerator, 4));
                }
            }
            if (MeterCandidateSourcePolicy.READS_PAIRED_COMPOUND_CROPS) {
                var pairedCompounds = new java.util.TreeMap<Integer, java.util.Set<ScoreMeterChange>>();
                for (var crop : crops) {
                    int measure = followingMeasure(crop, width, height, measures);
                    if (measure < 0 || readings.containsKey(measure)) continue;
                    var paired = PairedCompoundMeter.read(crop, labels, gray, width, height, measure, measures, notes);
                    if (paired != null)
                        pairedCompounds.computeIfAbsent(measure, ignored -> new java.util.HashSet<>()).add(paired);
                }
                pairedCompounds.forEach(readings::putIfAbsent);
            }
        }
        if (MeterCandidateSourcePolicy.OPENING_CUT_RAIL_PHASE
                && !measures.isEmpty() && !readings.containsKey(0)
                && MeterSignatureGeometry.openingCutAtAdjacentRailPhase(
                        labels, gray, width, height, measures, notes, staffs))
            readings.put(0, java.util.Set.of(new ScoreMeterChange(0, 2, 2)));
        if (!readings.containsKey(0) && !measures.isEmpty()) {
            var opening = measures.get(0);
            int start = Math.round(opening.left() * width);
            for (var geometry : staffs) {
                float gap = geometry.lines().gap();
                int top = geometry.lines().top();
                float center = (top + gap * 2) / height;
                if (geometry.slope() != 0 || gap < 8 || gap > 40
                        || center < opening.top() || center > opening.bottom()) continue;
                int from = Math.max(0, start - Math.round(gap * 5));
                int to = Math.min(width, start + Math.round(gap * 1.3f));
                var cut = CommonTimeMeter.darkOpeningCut(labels, gray, width, height, top, gap, from, to);
                if (cut != null && followingMeasure(cut, width, height, measures) == 0
                        && precedesNotes(cut, labels, gray, width, height, 0, measures, notes)) {
                    readings.put(0, java.util.Set.of(openingCut));
                    break;
                }
            }
        }

        var result = new ArrayList<ScoreMeterChange>();
        var meterOrder = java.util.Comparator.comparingInt(ScoreMeterChange::numerator)
                .thenComparingInt(ScoreMeterChange::denominator);
        for (var values : readings.values())
            values.stream().sorted(meterOrder).forEach(result::add);
        return List.copyOf(result);
    }

    private static boolean openFourMeterCopy(Crop crop, byte[] labels, byte[] gray,
            int width, int height) {
        float gap = crop.gap();
        int middle = (crop.left() + crop.right()) / 2;
        int end = Math.min(crop.right(), Math.round(middle + .55f * gap));
        for (int x = middle; x < end; x++)
            if (StaffMeterCounterInk.twoOverOpenFour(labels, gray, width, height, x,
                    crop.firstLine(), gap)) return true;
        return false;
    }

    private static boolean pairedOpeningMeter(List<Crop> confirmed) {
        for (int i = 0; i < confirmed.size(); i++) {
            var a = confirmed.get(i);
            for (int j = i + 1; j < confirmed.size(); j++) {
                var b = confirmed.get(j);
                float gap = Math.min(a.gap(), b.gap());
                float distance = Math.abs(a.firstLine() - b.firstLine());
                if (distance >= 5 * gap && distance <= 16 * gap
                        && Math.abs(a.gap() - b.gap()) <= gap * .08f
                        && Math.abs(a.left() + a.right() - b.left() - b.right()) <= gap * .7f)
                    return true;
            }
        }
        return false;
    }

    /** Resolve contradictory staff copies only when two complete written bars support one reading. */
    static ScoreMeterChange resolveConflict(
            java.util.Set<ScoreMeterChange> choices, List<ScoreNoteEvent> notes, int nextChange) {
        ScoreMeterChange winner = null;
        for (var choice : choices) {
            int supportedBars = 0;
            for (int bar = choice.measureIndex();
                    bar < Math.min(nextChange, choice.measureIndex() + 3);
                    bar++) {
                java.util.Map<Integer, List<ScoreNoteEvent>> lanes = new java.util.HashMap<>();
                for (var note : notes)
                    if (note.measureIndex() == bar)
                        lanes.computeIfAbsent(
                                        note.staffCount() * 16 + note.staffIndex(),
                                        ignored -> new ArrayList<>())
                                .add(note);
                boolean supported = false;
                for (var lane : lanes.values()) {
                    lane.sort(
                            java.util.Comparator.comparingDouble(
                                    ScoreNoteEvent::positionInMeasure));
                    double total = 0, duration = 0;
                    float position = -1;
                    boolean reliable = true;
                    for (var note : lane) {
                        if (note.crossStaffBeam()
                                || (note.beamCount() == 0 && note.unbeamedDurationBeats() == 0)) {
                            reliable = false;
                            break;
                        }
                        if (position < 0 || note.positionInMeasure() - position > .018f) {
                            total += duration;
                            duration = 0;
                            position = note.positionInMeasure();
                        }
                        duration =
                                Math.max(
                                        duration,
                                        ScoreNoteTiming.writtenDurationBeats(note)
                                                + note.followingRestBeats()
                                                + note.leadingRestBeats());
                    }
                    if (reliable && Math.abs(total + duration - choice.quarterBeats()) < .01)
                        supported = true;
                }
                if (supported) supportedBars++;
            }
            if (supportedBars >= 2) {
                if (winner != null)
                    return null; // Equal-duration alternatives such as 3/4 and 6/8 stay ambiguous.
                winner = choice;
            }
        }
        return winner;
    }

    /**
     * Reject a lone OCR meter reading only when two later printed bars independently agree on
     * the same different duration. Sparse or partly unreadable passages remain inconclusive.
     */
    public static boolean contradictedByWrittenBars(
            ScoreMeterChange choice, List<ScoreNoteEvent> notes, int nextChange) {
        var alternatives = new ArrayList<Double>();
        for (int bar = choice.measureIndex();
                bar < Math.min(nextChange, choice.measureIndex() + 3);
                bar++) {
            List<Double> totals = WrittenMeterLaneEvidence.reliableLaneTotals(notes, bar);
            if (totals.stream().anyMatch(total -> WrittenMeterLaneEvidence.closeDuration(total, choice.quarterBeats())))
                return false;
            for (double total : totals) {
                if (total <= 0) continue;
                int supportingBars = 1;
                for (int later = bar + 1;
                        later < Math.min(nextChange, choice.measureIndex() + 3);
                        later++)
                    if (WrittenMeterLaneEvidence.reliableLaneTotals(notes, later).stream()
                            .anyMatch(other -> WrittenMeterLaneEvidence.closeDuration(other, total))) supportingBars++;
                if (supportingBars >= 2) alternatives.add(total);
            }
        }
        return !alternatives.isEmpty();
    }

    /** An OCR-only change can be a clef or other stacked ink in the same header slot. */
    public static List<ScoreMeterChange> filterContradictedOcrMeters(
            List<ScoreMeterChange> readings,
            java.util.Set<Integer> rasterMeasures,
            List<ScoreNoteEvent> notes,
            int measureCount) {
        var accepted = new ArrayList<ScoreMeterChange>(readings.size());
        for (int i = 0; i < readings.size(); i++) {
            var choice = readings.get(i);
            int next = i + 1 < readings.size() ? readings.get(i + 1).measureIndex() : measureCount;
            if (choice.measureIndex() == 0 || choice.denominator() != 2
                    || rasterMeasures.contains(choice.measureIndex())
                    || !contradictedByWrittenBars(choice, notes, next)) {
                accepted.add(choice);
            }
        }
        return List.copyOf(accepted);
    }

    /** Tiny stem/rest crops can OCR as 1/1, 2/1, 1/2 or 1/4. Reject those readings only
     * when multiple complete written bars contradict them. Other readings remain
     * unchanged: missed beams can make even genuine compound bars disagree. */
    public static List<ScoreMeterChange> filterWholeNoteOcrReadings(
            List<ScoreMeterChange> readings, List<ScoreNoteEvent> notes, int measureCount) {
        var sorted = MeterCandidateSourcePolicy.MUTABLE_OCR_LISTS
                ? readings.stream()
                        .sorted(java.util.Comparator.comparingInt(ScoreMeterChange::measureIndex))
                        .collect(java.util.stream.Collectors.toList())
                : readings.stream()
                        .sorted(java.util.Comparator.comparingInt(ScoreMeterChange::measureIndex))
                        .toList();
        var result = new ArrayList<ScoreMeterChange>();
        for (int i = 0; i < sorted.size(); i++) {
            var choice = sorted.get(i);
            int next = i + 1 < sorted.size() ? sorted.get(i + 1).measureIndex() : measureCount;
            boolean suspicious =
                    choice.denominator() == 1
                            || choice.numerator() == 1
                                    && (choice.denominator() == 2 || choice.denominator() == 4);
            if (!suspicious || !contradictedByWrittenBars(choice, notes, next)) result.add(choice);
        }
        return List.copyOf(result);
    }

    /** Reapply written-bar evidence to old sources which predate captured timing.
     * Explicit timing is authoritative, even when optical durations disagree. */
    public static ScorePageInterpretation repairLegacyInterpretation(
            ScorePageInterpretation score, boolean hasRetainedTiming) {
        if (hasRetainedTiming) return score;
        var meters =
                filterWholeNoteOcrReadings(
                        score.meterChanges(), score.notes(), score.measures().size());
        if (meters.equals(score.meterChanges())) return score;
        return new ScorePageInterpretation(
                        score.measures(),
                        score.notes(),
                        score.firstMeasureNumber(),
                        score.keyChanges(),
                        score.tempoChanges(),
                        meters,
                        score.rests(),
                        score.techniqueChanges(),
                        score.dynamicChanges(),
                        score.playbackDirections(),
                        score.expressiveEvents(),
                        score.slurSource(),
                        score.openingPickup(),
                        score.tremoloSource()).withBeamSource(score.beamSource())
                .carryMultiRestGroupsFrom(score);
    }

    public static List<Crop> candidates(byte[] labels, byte[] gray, int width, int height) {
        return MeterCandidateSearch.candidates(labels, gray, width, height, crop -> true, null, List.of(), null);
    }

    /** Apply note ownership before the bounded OCR budget, so body ink cannot starve later headers. */
    public static List<Crop> candidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return eligibleCrops(labels, gray, width, height, measures, notes, null, null, null);
    }

    private static List<Crop> eligibleCrops(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            List<RawStaffLineDetector.StaffLines> rawStaffs, List<SignatureStaff> staffs,
            Set<Crop> boundarySeeds) {
        if (labels == null || gray == null
                || labels.length != width * height || gray.length != width * height) return new ArrayList<>();
        if (rawStaffs == null) rawStaffs = RawStaffLineDetector.detect(gray, width, height);
        if (staffs == null) staffs = MeterSignatureGeometry.signatureStaffs(labels, gray, width, height, rawStaffs);
        java.util.function.Predicate<Crop> eligible = crop -> {
            int measure = followingMeasure(crop, width, height, measures);
            return measure >= 0
                    && precedesNotes(crop, labels, gray, width, height, measure, measures, notes);
        };
        var candidates = MeterCandidateSearch.candidates(
                labels, gray, width, height, eligible, staffs, measures, boundarySeeds);
        if (!MeterCandidateSourcePolicy.RESTART_INLINE_STAFF) {
            if (candidates.size() >= 48) return candidates;
            return MeterDoubleRuleCrop.supplement(
                    candidates, labels, gray, width, height, measures, notes, rawStaffs);
        }
        if (candidates.size() >= 48 || labels == null || gray == null
                || labels.length != (long) width * height || gray.length != labels.length) return candidates;
        var result = new ArrayList<>(candidates);
        for (var crop : MeterSignatureGeometry.restartedStaffCrops(labels, gray, width, height, measures, notes)) {
            MeterCandidateSearch.addCandidate(result, crop, eligible);
            if (result.size() >= 48) break;
        }
        return MeterDoubleRuleCrop.supplement(result, labels, gray, width, height, measures, notes, rawStaffs);
    }

    /** Signature precedes the first note of its bar; repeated multi-rest rectangles use the first. */
    public static int followingMeasure(
            Crop crop, int width, int height, List<MeasureRegion> measures) {
        float center = (crop.left() + crop.right()) * .5f / width;
        float y = (crop.top() + crop.bottom()) * .5f / height;
        int best = -1;
        float distance = Float.MAX_VALUE;
        for (int i = 0; i < measures.size(); i++) {
            MeasureRegion region = measures.get(i);
            if (y < region.top() || y > region.bottom() || center > region.right()) continue;
            float delta = Math.abs(center - region.left());
            if (center >= region.left() && center <= region.right()) delta = 0;
            if (delta > crop.gap() * 7 / width || delta >= distance) continue;
            best = i;
            distance = delta;
        }
        if (best < 0 && !measures.isEmpty()) {
            var opening = measures.get(0);
            if (y >= opening.top() && y <= opening.bottom() && center < opening.left()
                    && (opening.left() - center) * width <= crop.gap() * 21) return 0;
        }
        return best;
    }

    public static boolean precedesNotes(
            Crop crop,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        MeasureRegion region = measures.get(measure);
        for (var note : notes) {
            if (note.measureIndex() != measure) continue;
            float y = note.pageY() * height;
            if (y < crop.top() - crop.gap() * 2 || y > crop.bottom() + crop.gap() * 2) continue;
            float x =
                    (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (x < crop.left() - crop.gap() * .2f) return false;
        }
        return true;
    }

    /** A signature crop must precede the music and cannot reuse decoded head/accidental ink. */
    public static boolean precedesNotes(
            Crop crop,
            byte[] gray,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return measure >= 0
                && measure < measures.size()
                && precedesNotes(crop, width, height, measure, measures, notes)
                && !MeterSignatureGeometry.overlapsRecognizedNote(crop, width, height, measure, measures, notes)
                && !belongsToNoteAccidental(crop, gray, width, height, measure, measures, notes);
    }

    /** The numeric crop cannot reuse a complete printed clef or grand-staff brace. */
    public static boolean precedesNotes(
            Crop crop,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return crop != null
                && precedesNotes(crop, gray, width, height, measure, measures, notes)
                && !MeterHeaderInkGuard.owns(crop, labels, gray, width, height)
                && (measure != 0
                        || measures.get(0).left() * width - (crop.left() + crop.right()) * .5f
                                <= crop.gap() * 7
                        || MeterSignatureGeometry.printedOpeningPrefix(crop, labels, gray, width, height, measures.get(0)));
    }

    enum HeaderPlacement {
        ELIGIBLE, BEFORE_NOTES_IN_ANOTHER_MEASURE, INELIGIBLE;

        boolean precedesNotes() {
            return this != INELIGIBLE;
        }
    }

    /**
     * The proposed crop has already passed the same ownership checks. A reader that
     * retains it can reuse that result. Check a changed crop at most once.
     */
    static HeaderPlacement placeAcceptedHeader(
            Crop proposed, Crop accepted, byte[] labels, byte[] gray, int width, int height,
            int measure, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            boolean checkFont, boolean checkHeader) {
        if (accepted == proposed) return HeaderPlacement.ELIGIBLE;
        boolean sameMeasure = !checkFont || followingMeasure(accepted, width, height, measures) == measure;
        if ((sameMeasure || checkHeader)
                && precedesNotes(accepted, labels, gray, width, height, measure, measures, notes))
            return sameMeasure ? HeaderPlacement.ELIGIBLE : HeaderPlacement.BEFORE_NOTES_IN_ANOTHER_MEASURE;
        return HeaderPlacement.INELIGIBLE;
    }

    /** A decoded natural beside a chord owns its narrow glyph, even when OCR reads two digits. */
    public static boolean belongsToNoteAccidental(
            Crop crop,
            byte[] gray,
            int width,
            int height,
            int measure,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        if (measure < 0 || measure >= measures.size() || crop == null) return false;
        MeasureRegion region = measures.get(measure);
        for (var note : notes) {
            if (note.measureIndex() != measure
                    || note.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_NATURAL) continue;
            float y = note.pageY() * height;
            if (y < crop.top() - crop.gap() || y > crop.bottom() + crop.gap()) continue;
            float x =
                    (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (crop.right() >= x || x - crop.right() > crop.gap() * 2f) continue;
            if (OmrScoreInterpreter.provesNaturalMeterInk(
                    gray,
                    width,
                    height,
                    crop.left(),
                    crop.right(),
                    y,
                    crop.gap(),
                    crop.firstLine())) return true;
        }
        return false;
    }

}
