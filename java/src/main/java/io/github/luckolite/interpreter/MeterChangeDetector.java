// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Bounded crops of stacked signature glyphs, including signatures inside a system. */
public final class MeterChangeDetector {
    public record Crop(int left, int top, int right, int bottom, int firstLine, float gap) {}

    private record SignatureStaff(RawStaffLineDetector.StaffLines lines, float slope) {}

    private record MeterWindow(SignatureStaff geometry, int left, int right) {}

    private static List<MeterWindow> localWindows(
            byte[] gray, int width, int height, List<SignatureStaff> staffs) {
        var out = new ArrayList<MeterWindow>();
        for (var g : staffs) out.add(new MeterWindow(g, 0, width));
        for (var g : staffs)
            for (var w :
                    LocalMeterStaffWindows.detect(
                            gray, width, height, g.lines().rows(), g.lines().gap(), g.slope())) {
                int[] rows = g.lines().rows().clone();
                for (int i = 0; i < 5; i++) rows[i] += w.shift();
                out.add(
                        new MeterWindow(
                                new SignatureStaff(
                                        new RawStaffLineDetector.StaffLines(rows, g.lines().gap()),
                                        g.slope()),
                                w.left(),
                                w.right()));
            }
        return out;
    }

    /** Engraved C / cut-C signs, independent of digit OCR; conflicting staff copies abstain. */
    public static List<ScoreMeterChange> commonTimeReadings(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return uniqueRasterReadings(
                rasterCandidates(labels, gray, width, height, measures, notes, false, null));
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
        return rasterCandidates(labels, gray, width, height, measures, notes, true, null);
    }

    record PageCandidates(List<ScoreMeterChange> readings, List<Crop> crops, Set<Crop> boundarySeeds) {}
    private record RetainedCrops(List<Crop> candidates, Set<Crop> boundarySeeds) {}

    static PageCandidates pageCandidates(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        var retained = new RetainedCrops(new ArrayList<>(), new java.util.HashSet<>());
        var readings = rasterCandidates(labels, gray, width, height, measures, notes, true, retained);
        if (readings.stream().noneMatch(m -> m.measureIndex() == 0)
                && pairedOpeningSixEight(retained.candidates(), labels, gray, width, height, measures, notes)) {
            var paired = new ArrayList<>(readings);
            paired.add(0, new ScoreMeterChange(0, 6, 8));
            readings = List.copyOf(paired);
        }
        return new PageCandidates(
                readings, List.copyOf(retained.candidates()), Set.copyOf(retained.boundarySeeds()));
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
        return compound.meter() != null ? compound
                : captureOpeningDupleAlias(labels, gray, source, width, height, measures, notes);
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
                            || !MeterNumeralWholeNoteAlias.connectedToNoteheadLabels(labels, gray, width, owner, headX, headY)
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
        if (source == null || source.length != (long) width * height || measures.isEmpty()) return null;
        var openingNotes = notes.stream().filter(note -> note.measureIndex() == 0 && note.staffCount() == 2
                && note.kind() == ScoreNoteEvent.Kind.PITCHED).toList();
        if (openingNotes.stream().noneMatch(note -> note.staffIndex() == 0)
                || openingNotes.stream().noneMatch(note -> note.staffIndex() == 1)) return null;
        var opening = List.of(measures.get(0));
        float edge = opening.get(0).left() * width;
        var copies = new ArrayList<Crop>();
        for (var crop : candidates(labels, gray, width, height, opening, openingNotes)) {
            float gap = crop.gap(), center = (crop.left() + crop.right()) * .5f;
            float span = crop.right() - crop.left();
            if (gap < 9 || gap > 28 || span < gap * 1.25f || span > gap * 2.1f
                    || center < edge - gap * .4f || center > edge + gap * 1.4f
                    || followingMeasure(crop, width, height, opening) != 0
                    || !precedesNotes(crop, labels, gray, width, height, 0, opening, openingNotes)
                    || !detachedEngravedTwoFour(labels, source, width, height, crop)) continue;
            for (var prior : copies) {
                float separation = Math.abs(crop.firstLine() - prior.firstLine());
                if (separation >= gap * 6 && separation <= gap * 15
                        && Math.abs(gap - prior.gap()) <= gap * .11f
                        && Math.abs(center - (prior.left() + prior.right()) * .5f) <= gap * .35f)
                    return new ScoreMeterChange(0, 2, 4);
            }
            copies.add(crop);
        }
        return null;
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
        int first = -1, last = -1, firstEnd = -1, second = -1, runs = 0, ink = 0, symbols = 0;
        for (int x = left; x <= right; x++) {
            int at = y * width + x;
            if ((gray[at] & 255) >= 155) continue;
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
            if (OmrMeasurePostProcessor.threeOverFourCounters(gray, width, height, x, top, bottom, gap)) {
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
    private static boolean pairedOpeningSixEight(
            List<Crop> crops, byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        if (measures.isEmpty() || crops.size() < 2
                || notes.stream().noneMatch(n -> n.measureIndex() == 0 && n.staffCount() == 2 && n.staffIndex() == 0)
                || notes.stream().noneMatch(n -> n.measureIndex() == 0 && n.staffCount() == 2 && n.staffIndex() == 1))
            return false;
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
        int[] pixels = MeterCropRaster.copyGray(gray, width, crop.left(), crop.top(), w, h);
        MeterCropRaster.prepare(pixels, w, h, crop.top(), crop.firstLine(), gap, false);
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
        return candidates.stream()
                .filter(candidate -> counts.get(candidate.measureIndex()) == 1)
                .toList();
    }

    private static List<ScoreMeterChange> rasterCandidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            boolean numeric, RetainedCrops retained) {
        if (labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height) return List.of();
        var readings = new java.util.TreeMap<Integer, java.util.Set<ScoreMeterChange>>();
        var openingCut = new ScoreMeterChange(0, 2, 2);
        boolean keyOwnedCut = false, separateCut = false;
        var staffs = signatureStaffs(labels, gray, width, height);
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
                }
                readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                        .add(new ScoreMeterChange(measure, reading.numerator(), reading.numerator()));
            }
        for (var proof : PairedInlineCommonTime.prove(labels, gray, width, height, measures)) {
            boolean precedes = true;
            for (var crop : proof.copies())
                if (!precedesNotes(crop, width, height, proof.measureIndex(), measures, notes))
                    precedes = false;
            if (precedes)
                readings.computeIfAbsent(proof.measureIndex(), ignored -> new java.util.HashSet<>())
                        .add(new ScoreMeterChange(proof.measureIndex(), 4, 4));
        }
        if (numeric) {
            var crops = eligibleCrops(labels, gray, width, height, measures, notes, staffs,
                    retained == null ? null : retained.boundarySeeds());
            if (retained != null) retained.candidates().addAll(crops);
            var openingTwoFour = new ArrayList<Crop>();
            for (var crop : crops) {
                int measure = followingMeasure(crop, width, height, measures);
                if (measure < 0) continue;
                if (measure == 0 && !readings.containsKey(0)
                        && openFourMeterCopy(crop, labels, gray, width, height))
                    openingTwoFour.add(crop);
                int lastLine = Math.round(crop.firstLine() + 4 * crop.gap());
                boolean four = false;
                for (int x = crop.left(); x < crop.right() && !four; x++)
                    four =
                            OmrMeasurePostProcessor.stackedFourMeterCounters(
                                    gray,
                                    width,
                                    height,
                                    x,
                                    crop.firstLine(),
                                    lastLine,
                                    crop.gap());
                if (four)
                    readings.computeIfAbsent(measure, ignored -> new java.util.HashSet<>())
                            .add(new ScoreMeterChange(measure, 4, 4));
                int middle = (crop.left() + crop.right()) / 2;
                int end = Math.min(crop.right(), Math.round(middle + crop.gap() * .65f));
                for (int x = middle; x < end; x++) {
                    if (!OmrMeasurePostProcessor.twoOverFourCounters(
                            gray, width, height, x, crop.firstLine(),
                            lastLine, crop.gap())) continue;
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
            if (OmrMeasurePostProcessor.twoOverOpenFour(labels, gray, width, height, x,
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
            List<Double> totals = reliableLaneTotals(notes, bar);
            if (totals.stream().anyMatch(total -> closeDuration(total, choice.quarterBeats())))
                return false;
            for (double total : totals) {
                if (total <= 0) continue;
                int supportingBars = 1;
                for (int later = bar + 1;
                        later < Math.min(nextChange, choice.measureIndex() + 3);
                        later++)
                    if (reliableLaneTotals(notes, later).stream()
                            .anyMatch(other -> closeDuration(other, total))) supportingBars++;
                if (supportingBars >= 2) alternatives.add(total);
            }
        }
        return !alternatives.isEmpty();
    }

    private static List<Double> reliableLaneTotals(List<ScoreNoteEvent> notes, int bar) {
        java.util.Map<Integer, List<ScoreNoteEvent>> lanes = new java.util.HashMap<>();
        for (var note : notes)
            if (note.measureIndex() == bar)
                lanes.computeIfAbsent(
                                note.staffCount() * 16 + note.staffIndex(),
                                ignored -> new ArrayList<>())
                        .add(note);
        var totals = new ArrayList<Double>();
        for (var lane : lanes.values()) {
            lane.sort(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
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
            if (reliable && position >= 0) totals.add(total + duration);
        }
        return totals;
    }

    static boolean supportsWrittenBar(ScoreMeterChange meter, List<ScoreNoteEvent> notes) {
        return reliableLaneTotals(notes, meter.measureIndex()).stream()
                .anyMatch(total -> closeDuration(total, meter.quarterBeats()));
    }

    private static boolean closeDuration(double left, double right) {
        return Math.abs(left - right) < .04;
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
        var sorted =
                readings.stream()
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
        return candidates(labels, gray, width, height, crop -> true, null, List.of(), null);
    }

    /** Apply note ownership before the bounded OCR budget, so body ink cannot starve later headers. */
    public static List<Crop> candidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return eligibleCrops(labels, gray, width, height, measures, notes, null, null);
    }

    private static List<Crop> eligibleCrops(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            List<SignatureStaff> staffs, Set<Crop> boundarySeeds) {
        java.util.function.Predicate<Crop> eligible = crop -> {
            int measure = followingMeasure(crop, width, height, measures);
            return measure >= 0
                    && precedesNotes(crop, labels, gray, width, height, measure, measures, notes);
        };
        var candidates = candidates(labels, gray, width, height, eligible, staffs, measures, boundarySeeds);
        if (candidates.size() >= 48 || labels == null || gray == null
                || labels.length != (long) width * height || gray.length != labels.length) return candidates;
        var result = new ArrayList<>(candidates);
        for (var crop : restartedStaffCrops(labels, gray, width, height, measures, notes)) {
            addCandidate(result, crop, eligible);
            if (result.size() >= 48) break;
        }
        return MeterDoubleRuleCrop.supplement(result, labels, gray, width, height, measures, notes);
    }

    /** A new clef and meter can restart the staff after an inline double bar and blank strip. */
    private static List<Crop> restartedStaffCrops(
            byte[] labels, byte[] gray, int width, int height,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes) {
        var first = new float[measures.size()];
        java.util.Arrays.fill(first, Float.POSITIVE_INFINITY);
        for (var note : notes) {
            int i = note.measureIndex();
            if (i < 0 || i >= measures.size() || note.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
            var bar = measures.get(i);
            float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            first[i] = Math.min(first[i], x);
        }
        var found = new ArrayList<Crop>();
        for (int i = 1; i < measures.size(); i++) {
            var bar = measures.get(i);
            var prior = measures.get(i - 1);
            float left = bar.left() * width;
            float priorEdge = prior.right() * width;
            float gap = (bar.bottom() - bar.top()) * height / 8.2f;
            if (gap < 10 || gap > 26 || Math.abs(bar.top() - prior.top()) * height > .35f * gap
                    || first[i] - left < 14 * gap || first[i] - left > 25 * gap
                    || left - priorEdge < .65f * gap || left - priorEdge > 1.6f * gap) continue;
            float hint = bar.bottom() * height - 2.1f * gap;
            var reopened = PrintedDirectionStaff.printedRules(
                    gray, width, height, first[i] - 3.4f * gap, hint, gap);
            var closed = PrintedDirectionStaff.printedRules(
                    gray, width, height, priorEdge - 2.55f * gap, hint, gap);
            if (reopened == null || closed == null || Math.abs(reopened[0] - closed[0]) > .4f * gap)
                continue;
            var oldStaff = new PlayingTechniqueDetector.Staff(
                    closed[0] - 4 * closed[1], closed[0], closed[1], 0, 1);
            int edge = PrintedCadenceDurations.boundaryColumn(
                    gray, width, oldStaff, priorEdge + .35f * gap, false, true);
            if (edge < 0 || !missingStaffBand(gray, width, height, edge, oldStaff)) continue;
            int start = Math.max(0, Math.round(first[i] - 4.6f * gap));
            int end = Math.min(width - 1, Math.round(first[i] - 1.6f * gap));
            int top = Math.round(reopened[0] - 4 * reopened[1]);
            int bottom = Math.round(reopened[0]);
            for (var glyph : stackedSymbolMeterCrops(
                    labels, width, height, start, end, top, bottom, reopened[1], 0, true)) {
                // Restore the clipped left shoulder of the upper numeral from the same glyph strip.
                var crop = new Crop(Math.max(start, glyph.left() - Math.round(.55f * gap)),
                        glyph.top(), glyph.right(), glyph.bottom(), glyph.firstLine(), glyph.gap());
                var meter = MeterFontMatcher.readCrop(gray, width, height, crop);
                if (meter.text().equals("2/4") && meter.topScore() >= .85f && meter.bottomScore() >= .85f)
                    found.add(crop);
            }
        }
        return found;
    }

    private static boolean missingStaffBand(
            byte[] gray, int width, int height, int doubleRule, PlayingTechniqueDetector.Staff staff) {
        int first = doubleRule + Math.round(staff.gap() * 1.2f);
        int last = Math.min(width - 1, doubleRule + Math.round(staff.gap() * 3.8f));
        if (first >= last || staff.top() < 1 || staff.bottom() >= height - 1) return false;
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        int clear = 0;
        for (int x = first; x <= last; x++) {
            // Exercise numbers can occupy the central spaces. Neither outer staff rule
            // continues across the gap before the new clef.
            boolean outer = false;
            for (int dy = -1; dy <= 1; dy++) {
                if ((gray[(top + dy) * width + x] & 255) < 155
                        || (gray[(bottom + dy) * width + x] & 255) < 155) {
                    outer = true;
                    break;
                }
            }
            if (!outer) clear++;
        }
        return clear >= (last - first + 1) * .90f;
    }

    private static List<Crop> candidates(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            java.util.function.Predicate<Crop> eligible, List<SignatureStaff> staffs,
            List<MeasureRegion> measures, Set<Crop> boundarySeeds) {
        List<Crop> result = new ArrayList<>();
        if (labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height) return result;
        if (staffs == null) staffs = signatureStaffs(labels, gray, width, height);
        var windows = localWindows(gray, width, height, staffs);
        for (var window : windows) {
            var geometry = window.geometry();
            var staff = geometry.lines();
            float slope = geometry.slope();
            float gap = staff.gap();
            int top = Math.max(0, staff.top()), bottom = Math.min(height - 1, staff.bottom());
            int radius = Math.max(1, Math.round(gap * .12f));
            int gapPixels = Math.round(gap);
            int headTop = Math.max(0, top - gapPixels),
                    headBottom = Math.min(height - 1, bottom + gapPixels);
            int minimumHeads = Math.max(7, Math.round(gap * .48f));
            int firstHead = width, firstSemanticHead = width;
            for (int xx = 0; xx < width; xx++) {
                int heads = 0;
                for (int yy = headTop; yy <= headBottom; yy++) {
                    if (labels[yy * width + xx] == OmrMeasurePostProcessor.NOTEHEAD
                            && ++heads == minimumHeads) break;
                }
                if (heads >= minimumHeads) {
                    if (firstHead == width) firstHead = xx;
                    int key = 0;
                    float keyLimit = gap * gap * .35f;
                    int lastKeyColumn = Math.min(width - 1, xx + gapPixels);
                    for (int x = Math.max(0, xx - gapPixels);
                            x <= lastKeyColumn && key < keyLimit; x++) {
                        for (int y = headTop; y <= headBottom && key < keyLimit; y++) {
                            if (labels[y * width + x] == OmrMeasurePostProcessor.CLEF_OR_KEY) key++;
                        }
                    }
                    if (key < keyLimit) {
                        firstSemanticHead = xx;
                        break;
                    }
                }
            }
            int[] columnShift = new int[window.right() - window.left()];
            for (int x = window.left(); x < window.right(); x++)
                columnShift[x - window.left()] = Math.round(slope * (x - width * .5f));
            boolean[] railRows = new boolean[Math.max(0, bottom - top + 1)];
            for (int row : staff.rows()) {
                int from = Math.max(top, row - radius);
                int to = Math.min(bottom, row + radius);
                for (int y = from; y <= to; y++) railRows[y - top] = true;
            }
            int[] ink = new int[width];
            for (int y = top; y <= bottom; y++) {
                if (railRows[y - top]) continue;
                for (int x = window.left(); x < window.right(); x++) {
                    int yy = y + columnShift[x - window.left()];
                    if (yy >= 0 && yy < height && (gray[yy * width + x] & 255) < 155) ink[x]++;
                }
            }
            int maxBlank = Math.max(1, Math.round(gap * .22f));
            for (int x = window.left(); x < window.right(); x++) {
                if (ink[x] < 2) continue;
                int left = x, last = x, blanks = 0;
                for (; x < window.right(); x++) {
                    if (ink[x] >= 2) {
                        last = x;
                        blanks = 0;
                    } else if (++blanks > maxBlank) break;
                }
                int span = last - left + 1;
                // Misaligned or curved rules can join digits to neighboring ink.
                // Recover a bounded crop only from two aligned triangular counters;
                // the OCR and note-position checks still decide its meaning.
                if (span > gap * 3.2f) {
                    addCandidates(
                            result,
                            stackedSymbolMeterCrops(
                                    labels, width, height, left, last, top, bottom, gap, slope,
                                    false, true, gray),
                            eligible);

                    for (int xx = left; xx <= last; xx++) {
                        if (ink[xx] < gap * 1.4f) continue;
                        int shift = columnShift[xx - window.left()];
                        if (!OmrMeasurePostProcessor.stackedFourCounters(
                                gray, width, height, xx, top + shift, bottom + shift, gap))
                            continue;
                        int end = xx, counterRight = Math.min(last, xx + Math.round(gap * .8f));
                        for (int next = xx + 1; next <= counterRight; next++) {
                            int offset = columnShift[next - window.left()];
                            if (OmrMeasurePostProcessor.stackedFourCounters(
                                    gray, width, height, next, top + offset, bottom + offset, gap))
                                end = next;
                        }
                        int center = (xx + end) / 2,
                                localTop = top + Math.round(slope * (center - width * .5f));
                        int pad = Math.max(2, Math.round(gap * .18f));
                        addCandidate(
                                result,
                                new Crop(
                                        Math.max(0, Math.round(center - gap * 1.6f)),
                                        Math.max(0, localTop - pad),
                                        Math.min(width, Math.round(center + gap)),
                                        Math.min(height, localTop + bottom - top + pad + 1),
                                        localTop,
                                        gap),
                                eligible);
                        if (result.size() >= 48) return List.copyOf(result);
                        xx = end + gapPixels;
                    }
                    if (left < firstHead - gap * .35f)
                        addCandidates(
                                result,
                                stackedSymbolMeterCrops(
                                        labels,
                                        width,
                                        height,
                                        left,
                                        Math.min(
                                                last,
                                                firstHead - Math.max(1, Math.round(gap * .35f))),
                                        top,
                                        bottom,
                                        gap,
                                        slope,
                                        false),
                                eligible);
                    if (firstSemanticHead != firstHead && left < firstSemanticHead - gap * .35f)
                        for (var crop :
                                stackedSymbolMeterCrops(
                                        labels,
                                        width,
                                        height,
                                        left,
                                        Math.min(
                                                last,
                                                firstSemanticHead
                                                        - Math.max(1, Math.round(gap * .35f))),
                                        top,
                                        bottom,
                                        gap,
                                        slope,
                                        true))
                            if (!result.contains(crop)
                                    && pairedStackedSymbols(labels, width, height, crop)
                                    && eligible.test(crop)) result.add(crop);
                    if (result.size() >= 48) return List.copyOf(result.subList(0, 48));
                }
                if (span < gap * .5f || span > gap * 3.2f) continue;
                int key = 0,
                        head = 0,
                        upperHead = 0,
                        upper = 0,
                        lower = 0,
                        symbols = 0,
                        upperSymbols = 0,
                        lowerSymbols = 0;
                int[] stemRows = new int[span];
                long upperX = 0, lowerX = 0;
                int minY = height, maxY = 0;
                for (int y = top; y <= bottom; y++)
                    for (int xx = left; xx <= last; xx++) {
                        int yy = y + columnShift[xx - window.left()];
                        if (yy < 0 || yy >= height) continue;
                        byte label = labels[yy * width + xx];
                        if (label == OmrMeasurePostProcessor.CLEF_OR_KEY) key++;
                        if (label == OmrMeasurePostProcessor.NOTEHEAD) {
                            head++;
                            if (y < top + gap * 1.8f) upperHead++;
                        }
                        if (label == OmrMeasurePostProcessor.STEM_OR_REST) stemRows[xx - left]++;
                        if (label == OmrMeasurePostProcessor.SYMBOL) {
                            symbols++;
                            if (y < top + gap * 1.8f) upperSymbols++;
                            if (y > top + gap * 2.2f) lowerSymbols++;
                        }
                        if (!railRows[y - top] && (gray[yy * width + xx] & 255) < 155) {
                            minY = Math.min(minY, y);
                            maxY = Math.max(maxY, y);
                            if (y < top + gap * 1.8f) {
                                upper++;
                                upperX += xx - left;
                            }
                            if (y > top + gap * 2.2f) {
                                lower++;
                                lowerX += xx - left;
                            }
                        }
                    }
                // The segmentation mask can leave signature digits as background/rest and sometimes
                // labels a tiny part of an "8" as a head. Use raw stacked-glyph evidence; the
                // full-sized semantic head veto still excludes actual notes/chords.
                // A bottom 8 may be labelled as one or two noteheads while the
                // numerator remains ordinary meter ink. A complete preceding
                // barline allows OCR to judge this bounded signature crop.
                boolean lowerEightAfterBarline =
                        head > gap * gap * .20f
                                && upperHead < head * .1f
                                && completeBarlineBefore(
                                        gray, width, height, left, top, bottom, gap);
                if ((head > gap * gap * .20f && !lowerEightAfterBarline)
                        || upper < gap * 2
                        || lower < gap * 2
                        || maxY - minY + 1 < gap * 3.1f) continue;
                // Staggered key-signature flats form two apparent digits after staff removal.
                // Require both key evidence and staggered glyph centres; real stacked digits
                // can also be labelled as key ink, and must survive that model error.
                if (key > gap * gap * .5f
                        && key > symbols * 2
                        && Math.abs(upperX / (float) upper - lowerX / (float) lower) > gap * .5f)
                    continue;
                // A rhythmic slash has one stem through the whole staff, not two digits.
                // Require a visible slash label as well: a barline beside unknown-label
                // digits is not rhythmic slash notation.
                boolean continuousStem = false;
                if (symbols >= gap * 2 && Math.min(upperSymbols, lowerSymbols) < gap)
                    for (int count : stemRows)
                        if (count > (bottom - top + 1) * .75f) {
                            continuousStem = true;
                            break;
                        }
                if (continuousStem) continue;
                int pad = Math.max(2, Math.round(gap * .18f));
                int shiftLeft = Math.round(slope * (left - width * .5f));
                int shiftRight = Math.round(slope * (last - width * .5f));
                int firstLine =
                        staff.top() + Math.round(slope * ((left + last) * .5f - width * .5f));
                addCandidate(
                        result,
                        new Crop(
                                Math.max(0, left - pad),
                                Math.max(0, top + Math.min(shiftLeft, shiftRight) - pad),
                                Math.min(width, last + pad + 1),
                                Math.min(
                                        height, bottom + Math.max(shiftLeft, shiftRight) + pad + 1),
                                firstLine,
                                gap),
                        eligible);
                if (result.size() >= 48) return List.copyOf(result);
            }
        }
        // Component seeds do not inherit the global raw-projection grouping. The existing
        // owner predicate still runs BEFORE the unchanged bounded OCR crop budget.
        var hints = new ArrayList<MeterComponentSeeds.Hint>();
        for (var window : windows) {
            var geometry = window.geometry();
            var hint =
                    new MeterComponentSeeds.Hint(
                            geometry.lines().top(), geometry.lines().gap(), geometry.slope());
            if (!hints.contains(hint)) hints.add(hint);
        }
        for (var crop : MeterComponentSeeds.crops(labels, gray, width, height, hints)) {
            if (!result.contains(crop) && eligible.test(crop)) result.add(crop);
            if (result.size() >= 48) return List.copyOf(result.subList(0, 48));
        }
        for (var crop : MeterComponentSeeds.boundaryCrops(labels, gray, width, height, hints, measures)) {
            boolean seen = result.contains(crop);
            if (seen || eligible.test(crop)) {
                if (!seen) result.add(crop);
                if (boundarySeeds != null) boundarySeeds.add(crop);
            }
            if (result.size() >= 48) return List.copyOf(result.subList(0, 48));
        }
        return List.copyOf(result);
    }

    private static void addCandidate(
            List<Crop> result, Crop crop, java.util.function.Predicate<Crop> eligible) {
        if (eligible.test(crop)) result.add(crop);
    }

    private static void addCandidates(
            List<Crop> result, List<Crop> crops, java.util.function.Predicate<Crop> eligible) {
        for (var crop : crops) addCandidate(result, crop, eligible);
    }

    private static boolean completeBarlineBefore(
            byte[] gray, int width, int height, int left, int top, int bottom, float gap) {
        int first = Math.max(0, top), last = Math.min(height - 1, bottom);
        int total = Math.max(0, last - first + 1);
        if (total < gap * 3.8f) return false;
        int allowedLight = total - (int) Math.ceil(total * .94f);
        for (int x = Math.max(0, Math.round(left - gap * 3f)); x < left - gap * .5f; x++) {
            int light = 0;
            for (int y = first, pixel = first * width + x; y <= last; y++, pixel += width) {
                if ((gray[pixel] & 255) >= 155 && ++light > allowedLight) break;
            }
            if (light <= allowedLight) return true;
        }
        return false;
    }

    /** Recover stacked meter digits when a clef or nearby stem joins their ink projection.
     * The note-position and OCR checks still decide whether a crop is a signature. */
    private static boolean pairedStackedSymbols(byte[] labels, int width, int height, Crop crop) {
        int gap = Math.round(crop.gap()),
                shift = gap * 2,
                upper = 0,
                lower = 0,
                shared = 0,
                combined = 0;
        int margin = Math.max(1, Math.round(crop.gap() * .12f));
        for (int y = crop.firstLine() + 3; y < crop.firstLine() + shift - 3; y++) {
            if (y < 0 || y + shift >= height) continue;
            if (Math.abs(y - crop.firstLine() - gap) <= margin) continue;
            for (int x = crop.left(); x < crop.right(); x++) {
                boolean a = labels[y * width + x] == OmrMeasurePostProcessor.SYMBOL;
                boolean b = labels[(y + shift) * width + x] == OmrMeasurePostProcessor.SYMBOL;
                if (a) upper++;
                if (b) lower++;
                if (a && b) shared++;
                if (a || b) combined++;
            }
        }
        return Math.min(upper, lower) >= crop.gap() * crop.gap() * .8f
                && combined > 0
                && shared >= combined * .38f;
    }

    private static List<Crop> stackedSymbolMeterCrops(
            byte[] labels,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            float gap,
            float slope,
            boolean tolerateGlyphHead) {
        return stackedSymbolMeterCrops(
                labels,
                width,
                height,
                left,
                right,
                top,
                bottom,
                gap,
                slope,
                tolerateGlyphHead,
                false,
                null);
    }

    private static List<Crop> stackedSymbolMeterCrops(
            byte[] labels,
            int width,
            int height,
            int left,
            int right,
            int top,
            int bottom,
            float gap,
            float slope,
            boolean tolerateGlyphHead,
            boolean internal,
            byte[] gray) {
        var result = new ArrayList<Crop>();
        int start = -1, last = -1, blanks = 0;
        int minSymbol = Math.max(3, Math.round(gap * .25f));
        int maximumBlanks = internal ? Math.max(2, Math.round(gap * .3f)) : 2;
        float upperLimit = top + gap * 1.8f, lowerLimit = top + gap * 2.2f;
        for (int x = left; x <= right + maximumBlanks + 1; x++) {
            boolean paired = false;
            if (x <= right) {
                int shift = Math.round(slope * (x - width * .5f));
                int first = Math.max(top, -shift), end = Math.min(bottom, height - 1 - shift);
                int upper = 0, lower = 0;
                for (int y = first, at = (first + shift) * width + x;
                        y <= end && y < upperLimit && upper < minSymbol; y++, at += width) {
                    if (labels[at] == OmrMeasurePostProcessor.SYMBOL) upper++;
                }
                if (upper >= minSymbol) {
                    for (int y = end, at = (end + shift) * width + x;
                            y >= first && y > lowerLimit && lower < minSymbol; y--, at -= width) {
                        if (labels[at] == OmrMeasurePostProcessor.SYMBOL) lower++;
                    }
                    paired = lower >= minSymbol;
                }
            }
            if (paired) {
                if (start < 0) start = x;
                last = x;
                blanks = 0;
            } else if (start >= 0 && ++blanks > maximumBlanks) {
                int glyphWidth = last - start + 1;
                if (glyphWidth >= gap * .55f && glyphWidth <= gap * 2.6f) {
                    int head = 0, middleHead = 0, header = 0, upperHead = 0;
                    for (int xx = start; xx <= last; xx++) {
                        int shift = Math.round(slope * (xx - width * .5f));
                        for (int y = Math.max(top, -shift); y <= Math.min(bottom, height - 1 - shift); y++) {
                            if (labels[(y + shift) * width + xx] != OmrMeasurePostProcessor.NOTEHEAD)
                                continue;
                            head++;
                            if (y < upperLimit) upperHead++;
                            if (Math.abs(y - top - gap * 2) < gap * .4f) middleHead++;
                        }
                    }
                    if (!internal) {
                        for (int xx = Math.max(0, start - Math.round(gap * 6));
                                xx < start - Math.round(gap * .5f);
                                xx++) {
                            int shift = Math.round(slope * (xx - width * .5f));
                            for (int y = Math.max(top, -shift);
                                    y <= Math.min(bottom, height - 1 - shift); y++) {
                                if (labels[(y + shift) * width + xx] == OmrMeasurePostProcessor.CLEF_OR_KEY)
                                    header++;
                            }
                        }
                    }
                    boolean smallGlyphFragment =
                            tolerateGlyphHead
                                    && head < gap * gap * .2f
                                    && middleHead < gap * gap * .05f;
                    boolean barline =
                            internal
                                    && completeBarlineBefore(
                                            gray, width, height, start, top, bottom, gap);
                    if ((head < gap * gap * .12f
                                    || smallGlyphFragment
                                    || barline && upperHead < head * .1f)
                            && (internal ? barline : header >= gap * gap * .35f)) {
                        int cropLeft = start, cropRight = last;
                        if (internal && barline) {
                            for (int xx = Math.max(left, Math.round(start - gap * .8f));
                                    xx <= Math.min(right, Math.round(last + gap * .8f));
                                    xx++) {
                                int count = 0;
                                for (int y = top; y <= bottom; y++) {
                                    int yy = y + Math.round(slope * (xx - width * .5f));
                                    if (yy >= 0
                                            && yy < height
                                            && labels[yy * width + xx]
                                                    == OmrMeasurePostProcessor.SYMBOL) count++;
                                }
                                if (count >= gap * .5f) {
                                    cropLeft = Math.min(cropLeft, xx);
                                    cropRight = Math.max(cropRight, xx);
                                }
                            }
                            if (cropRight - cropLeft + 1 > gap * 3.2f) {
                                start = -1;
                                last = -1;
                                blanks = 0;
                                continue;
                            }
                        }
                        int center = (cropLeft + cropRight) / 2,
                                pad = Math.max(2, Math.round(gap * .2f));
                        int localTop = top + Math.round(slope * (center - width * .5f));
                        result.add(
                                new Crop(
                                        Math.max(0, cropLeft - pad),
                                        Math.max(0, localTop - pad),
                                        Math.min(width, cropRight + pad + 1),
                                        Math.min(height, localTop + bottom - top + pad + 1),
                                        localTop,
                                        gap));
                    }
                }
                start = -1;
                last = -1;
                blanks = 0;
            }
        }
        return result;
    }

    /** Faded rules can retain semantic staff evidence while falling below the raw ink cutoff. */
    private static List<SignatureStaff> signatureStaffs(
            byte[] labels, byte[] gray, int width, int height) {
        var staffs = new ArrayList<SignatureStaff>();
        for (var raw : RawStaffLineDetector.detect(gray, width, height))
            staffs.add(new SignatureStaff(raw, 0));
        float slope = OmrMeasurePostProcessor.estimateStaffSlope(labels, width, height);
        int[] strength = new int[height];
        float halfWidth = width * .5f;
        float[] offsets = new float[width];
        int[] shifts = slope == 0 ? null : new int[width];
        if (shifts != null) {
            for (int x = 0; x < width; x++) {
                offsets[x] = slope * (x - halfWidth);
                shifts[x] = Math.round(offsets[x]);
            }
        }
        for (int y = 0, pageRow = 0; y < height; y++, pageRow += width) {
            for (int x = 0; x < width; x++) {
                if (labels[pageRow + x] != OmrMeasurePostProcessor.STAFF) continue;
                int row = Math.round(y - offsets[x]);
                if (row >= 0 && row < height) strength[row]++;
            }
        }
        for (var candidate :
                RawStaffLineDetector.detectFromStrength(
                        strength, Math.max(10, width / 80), height)) {
            int match = -1;
            float distance = Float.POSITIVE_INFINITY;
            for (int index = 0; index < staffs.size(); index++) {
                var existing = staffs.get(index).lines();
                float delta = Math.abs(existing.center() - candidate.center());
                if (delta < Math.max(existing.gap(), candidate.gap()) * 2 && delta < distance) {
                    match = index;
                    distance = delta;
                }
            }
            if (match >= 0 && Math.abs(slope) * width < candidate.gap()) continue;
            int support = printedStaffSupport(gray, width, height, candidate, shifts);
            if (support == 0) continue;
            if (match < 0) {
                staffs.add(new SignatureStaff(candidate, slope));
            } else {
                var existing = staffs.get(match);
                // A horizontal projection can select the wrong rail phase on a slanted scan.
                // Use one frame for that staff, and require substantially stronger printed rails.
                if (support > printedStaffSupport(gray, width, height, existing.lines(),
                        existing.slope() == 0 ? null : shifts) + width * .6f)
                    staffs.set(match, new SignatureStaff(candidate, slope));
            }
        }
        staffs.sort(java.util.Comparator.comparingInt(item -> item.lines().top()));
        return List.copyOf(staffs);
    }

    /** Require long thin printed rules; model labels alone cannot turn text or artwork into a staff. */
    private static int printedStaffSupport(
            byte[] gray,
            int width,
            int height,
            RawStaffLineDetector.StaffLines staff,
            int[] shifts) {
        int radius = Math.max(1, Math.round(staff.gap() * .15f));
        int flank = Math.max(2, Math.round(staff.gap() * .35f)), supported = 0;
        int supportBottom = height - 1 - flank,
                minimumSupport = Math.max(24, Math.round(width * .2f));
        int total = 0;
        int flankStride = flank * width;
        int remaining = staff.rows().length;
        for (int row : staff.rows()) {
            int hits = 0;
            for (int x = 0; x < width; x++) {
                int center = shifts == null ? row : row + shifts[x];
                int first = Math.max(flank, center - radius);
                int last = Math.min(supportBottom, center + radius);
                if (first > last) continue;
                for (int at = first * width + x, end = last * width + x;
                        at <= end; at += width) {
                    int ink = gray[at] & 255;
                    if (ink <= 225
                            && (gray[at - flankStride] & 255) >= ink + 12
                            && (gray[at + flankStride] & 255) >= ink + 12) {
                        hits++;
                        break;
                    }
                }
            }
            if (hits >= minimumSupport) {
                supported++;
                total += hits;
            }
            if (supported + --remaining < 3) return 0;
        }
        return supported >= 3 ? total : 0;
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
                && !overlapsRecognizedNote(crop, width, height, measure, measures, notes)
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
                        || printedOpeningPrefix(crop, labels, gray, width, height, measures.get(0)));
    }

    /** An opening cue can precede the first playable bar after a printed repeat. */
    private static boolean printedOpeningPrefix(
            Crop crop, byte[] labels, byte[] gray, int width, int height, MeasureRegion opening) {
        if (labels == null || gray == null || labels.length != gray.length
                || gray.length != (long) width * height) return false;
        int from = Math.max(0, Math.round(crop.left() - crop.gap() * 7));
        int top = Math.max(0, Math.round(crop.firstLine() - crop.gap()));
        int bottom = Math.min(height - 1, Math.round(crop.firstLine() + 5 * crop.gap()));
        int header = 0;
        for (int y = top; y <= bottom; y++)
            for (int x = from; x < crop.left(); x++)
                if (labels[y * width + x] == OmrMeasurePostProcessor.CLEF_OR_KEY
                        && (gray[y * width + x] & 255) < 180) header++;
        if (header < crop.gap() * crop.gap()) return false;
        var repeat = PrintedRepeatGlyphs.provedColumns(
                gray, width, height, crop.firstLine(), Math.round(crop.firstLine() + 4 * crop.gap()),
                crop.gap());
        int column = repeat.nextSetBit(crop.right());
        return column >= 0 && column < opening.left() * width;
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

    /** A pair of chord heads and their shared stem can resemble an open C. */
    static boolean overlapsRecognizedNote(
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
            if (y < crop.top() - crop.gap() * .2f || y > crop.bottom() + crop.gap() * .2f) continue;
            float x =
                    (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                            * width;
            if (x >= crop.left() - crop.gap() * .2f && x <= crop.right() + crop.gap() * .2f)
                return true;
        }
        return false;
    }
}
