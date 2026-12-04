// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Releases a stemless whole-note alias when a complete meter owns the same pixels. */
final class MeterNumeralWholeNoteAlias {
    private MeterNumeralWholeNoteAlias() {}

    record Capture(List<ScoreNoteEvent> notes, List<ScoreMeterChange> inlineMeters) {}

    @FunctionalInterface
    interface NumericReader {
        String read(byte[] gray, int width, int height, MeterChangeDetector.Crop crop);
    }

    static Capture capture(List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            byte[] labels, byte[] geometryGray, byte[] sourceGray, int width, int height) {
        return capture(notes, measures, labels, geometryGray, sourceGray, width, height, null);
    }

    static Capture capture(List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            byte[] labels, byte[] geometryGray, byte[] sourceGray, int width, int height,
            NumericReader numericReader) {
        var opening = pairedOpening(notes, measures, labels, geometryGray, sourceGray, width, height);
        if (opening != null) notes = opening.notes();
        var openingMeters = opening == null ? List.<ScoreMeterChange>of() : opening.inlineMeters();
        var candidates = new ArrayList<Integer>();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (InlineMeterLowerDigit.candidate(note) || aliasShape(note) || numericReader != null && historicalDenominatorAlias(note)
                    || stemlessQuarterAlias(note)
                    && note.measureIndex() > 0 && beginsStaff(measures, note.measureIndex()))
                candidates.add(i);
        }
        if (candidates.isEmpty()) return new Capture(notes, openingMeters);
        var cropCandidates = MeterChangeDetector.candidates(labels, geometryGray, width, height);
        var removed = new java.util.HashSet<Integer>();
        var inlineMeters = new ArrayList<>(openingMeters);
        for (int i : candidates) {
            var note = notes.get(i);
            int bar = note.measureIndex();
            if (InlineMeterLowerDigit.candidate(note)) {
                var change = InlineMeterLowerDigit.recover(
                        note, notes, measures, labels, geometryGray, sourceGray, width, height);
                if (change != null) {
                    removed.add(i);
                    inlineMeters.add(change);
                }
                continue;
            }
            if (historicalDenominatorAlias(note)) {
                if (numericReader != null && bar > 0 && bar < measures.size()
                        && provesInlineThreeEight(notes, note, bar, measures, labels, geometryGray,
                                sourceGray, width, height, numericReader)) {
                    removed.add(i);
                    inlineMeters.add(new ScoreMeterChange(bar, 3, 8));
                }
                continue;
            }
            var region = measures.get(bar);
            float x = printedX(note, region, width), y = note.pageY() * height;
            var barHeads = notes.stream().filter(n -> n.measureIndex() == bar && n != note).toList();
            if (barHeads.isEmpty()) continue;
            float nextHead = (float) barHeads.stream().mapToDouble(n -> printedX(n, region, width))
                    .min().orElseThrow();
            if (stemlessQuarterAlias(note)) {
                if (openingTwoFour(labels, geometryGray, width, height, measures, barHeads, bar,
                                x, y, nextHead)
                        && openingTwoFour(labels, sourceGray, width, height, measures, barHeads, bar,
                                x, y, nextHead)) {
                    removed.add(i);
                    inlineMeters.add(new ScoreMeterChange(bar, 2, 4));
                }
                continue;
            }
            if (!beginsStaff(measures, bar)) {
                if (provesInlineTriple(cropCandidates, labels, geometryGray, sourceGray, width,
                        height, measures, barHeads, bar, x, y, nextHead)) {
                    removed.add(i);
                    inlineMeters.add(new ScoreMeterChange(bar, 3, 4));
                }
                continue;
            }
            for (var crop : cropCandidates) {
                float gap = crop.gap();
                if (gap < 6 || gap > 32 || crop.right() - crop.left() > gap * 2.35f
                        || Math.abs(x - (crop.left() + crop.right()) * .5f) > gap * .52f
                        || Math.abs(y - (crop.firstLine() + 1.5f * gap)) > gap * .62f
                        || nextHead - crop.right() < gap * 1.65f
                        || MeterChangeDetector.followingMeasure(crop, width, height, measures) != bar
                        || !connectedToNoteheadLabels(labels, geometryGray, width, crop, x, y)
                        || !MeterChangeDetector.precedesNotes(
                                crop, labels, geometryGray, width, height, bar, measures, barHeads)) continue;
                var read = MeterFontMatcher.readCrop(geometryGray, width, height, crop);
                if (!proved(read)) continue;
                var sourceRead = MeterFontMatcher.readCrop(sourceGray, width, height, crop);
                if (!proved(sourceRead) || !sourceRead.text().equals(read.text())) continue;
                removed.add(i);
                break;
            }
        }
        if (removed.isEmpty()) return new Capture(notes, openingMeters);
        var retained = new ArrayList<ScoreNoteEvent>(notes.size() - removed.size());
        for (int i = 0; i < notes.size(); i++) {
            if (removed.contains(i)) continue;
            retained.add(notes.get(i));
        }
        return new Capture(List.copyOf(retained), List.copyOf(inlineMeters));
    }

    /** Two independent opening signature copies can both be mistaken for note heads. */
    private static Capture pairedOpening(List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            byte[] labels, byte[] gray, byte[] source, int width, int height) {
        if (measures.isEmpty() || width <= 0 || height <= 0 || labels == null || gray == null || source == null
                || labels.length != (long) width * height
                || labels.length != gray.length || labels.length != source.length) return null;
        var measure = measures.get(0);
        var opening = new ScoreNoteEvent[2];
        for (var note : notes) {
            if (note.measureIndex() != 0) continue;
            if (note.staffCount() != 2 || !Float.isFinite(note.positionInMeasure() + note.pageY())) return null;
            int staff = note.staffIndex();
            if (staff < 0 || staff > 1) return null;
            if (opening[staff] == null || note.positionInMeasure() < opening[staff].positionInMeasure())
                opening[staff] = note;
        }
        boolean firstAlias = opening[0] != null && opening[0].positionInMeasure() >= 0
                && opening[0].positionInMeasure() <= .13f && headerNumeralHead(opening[0]);
        boolean secondAlias = opening[1] != null && opening[1].positionInMeasure() >= 0
                && opening[1].positionInMeasure() <= .13f && headerNumeralHead(opening[1]);
        if (!firstAlias || !secondAlias) {
            if (opening[0] == null || opening[1] == null || firstAlias == secondAlias) return null;
            return pairedSingleAlias(notes, measures, labels, gray, source, width, height,
                    opening[firstAlias ? 0 : 1]);
        }

        var staffs = RawStaffLineDetector.detect(gray, width, height);
        float center = (printedX(opening[0], measure, width) + printedX(opening[1], measure, width)) * .5f;
        var crops = new MeterChangeDetector.Crop[2];
        String reading = null;
        for (int i = 0; i < 2; i++) {
            var note = opening[i];
            float x = printedX(note, measure, width), y = note.pageY() * height;
            RawStaffLineDetector.StaffLines staff = null;
            for (var lines : staffs) {
                if (lines.top() < measure.top() * height || lines.bottom() > measure.bottom() * height
                        || y < lines.top() || y > lines.bottom()) continue;
                if (staff != null) return null;
                staff = lines;
            }
            if (staff == null) return null;
            float gap = staff.gap();
            float inset = x - measure.left() * width;
            if (gap < 8 || gap > 32 || inset < .3f * gap || inset > 2f * gap
                    || Math.abs(x - center) > .4f * gap) return null;
            int left = Math.round(center - .92f * gap), right = Math.round(center + 1.42f * gap);
            int top = staff.top() - Math.round(.2f * gap), bottom = staff.top() + Math.round(4.25f * gap);
            if (left < 0 || right > width || top < 0 || bottom > height) return null;
            var crop = new MeterChangeDetector.Crop(left, top, right, bottom, staff.top(), gap);
            if (i == 1 && crop.top() < crops[0].bottom()) return null;
            if (!connectedToNoteheadLabels(labels, gray, width, crop, x, y)) return null;
            var detected = MeterFontMatcher.readCrop(gray, width, height, crop);
            var original = MeterFontMatcher.readCrop(source, width, height, crop);
            if (!clearPairedReading(detected) || !clearPairedReading(original)
                    || !detected.text().equals(original.text())
                    || reading != null && !reading.equals(detected.text())) return null;
            reading = detected.text();
            crops[i] = crop;
        }

        var removed = new java.util.HashSet<ScoreNoteEvent>();
        var entries = new float[]{Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY};
        var openingRests = new float[2];
        for (var note : notes) {
            if (note.measureIndex() != 0 || note.staffCount() != 2) continue;
            int i = note.staffIndex();
            var crop = crops[i];
            float x = printedX(note, measure, width), y = note.pageY() * height;
            if (x < crop.left()) return null;
            if (x >= crop.right()) {
                entries[i] = Math.min(entries[i], note.positionInMeasure());
                continue;
            }
            if (y < crop.top() || y >= crop.bottom() || !headerNumeralHead(note)
                    || !connectedToNoteheadLabels(labels, gray, width, crop, x, y)) return null;
            removed.add(note);
            openingRests[i] = Math.max(openingRests[i], note.leadingRestBeats() + note.followingRestBeats());
        }
        float widthOfMeasure = (measure.right() - measure.left()) * width;
        for (int i = 0; i < 2; i++) {
            float next = measure.left() * width + entries[i] * widthOfMeasure;
            if (!removed.contains(opening[i]) || !Float.isFinite(next)
                    || next - crops[i].right() < .75f * crops[i].gap()) return null;
        }
        var retained = new ArrayList<ScoreNoteEvent>(notes.size() - removed.size());
        for (var note : notes) {
            if (removed.contains(note)) continue;
            if (note.measureIndex() == 0 && note.staffCount() == 2
                    && note.positionInMeasure() - entries[note.staffIndex()] <= .015f
                    && openingRests[note.staffIndex()] > note.leadingRestBeats())
                note = note.withLeadingRest(openingRests[note.staffIndex()]);
            retained.add(note);
        }
        String[] digits = reading.split("/");
        var meter = new ScoreMeterChange(0, Integer.parseInt(digits[0]), Integer.parseInt(digits[1]));
        return new Capture(List.copyOf(retained), List.of(meter));
    }


    /**
     * Both staves can print the meter even when only one numeral is segmented as a note.
     * Each copy needs its own five-rule frame and must agree on both source rasters.
     */
    private static Capture pairedSingleAlias(
            List<ScoreNoteEvent> notes, List<MeasureRegion> measures, byte[] labels, byte[] gray,
            byte[] source, int width, int height, ScoreNoteEvent alias) {
        if (alias.leadingRestBeats() != 0 || alias.followingRestBeats() != 0) return null;
        var region = measures.get(0);
        float x = printedX(alias, region, width), y = alias.pageY() * height;
        float inset = x - region.left() * width;
        float systemHeight = (region.bottom() - region.top()) * height;
        if (inset < systemHeight * .01f || inset > systemHeight * .25f) return null;
        var retained = notes.stream().filter(note -> note != alias).toList();
        var seedCrops = MeterCandidateSourcePolicy.pageCandidates(labels, gray, width, height, measures, retained).crops();
        var seeds = new ArrayList<MeterChangeDetector.Crop>();
        for (var crop : seedCrops) {
            float gap = crop.gap();
            if (gap < 8 || gap > 32 || crop.right() - crop.left() < gap
                    || crop.right() - crop.left() > gap * 2.4f
                    || x < crop.left() - gap * .2f || x > crop.right() + gap * .45f
                    || MeterChangeDetector.followingMeasure(crop, width, height, measures) != 0
                    || !MeterChangeDetector.precedesNotes(crop, labels, gray, width, height, 0, measures, retained))
                continue;
            seeds.add(crop);
        }
        String accepted = null;
        for (var owner : seeds) for (var other : seeds) {
            float gap = owner.gap();
            float separation = (other.firstLine() - owner.firstLine()) * (alias.staffIndex() == 0 ? 1 : -1);
            if (separation < gap * 6.5f || separation > gap * 14f
                    || Math.abs(owner.left() - other.left()) > gap * .23f
                    || y < owner.top() - gap * .4f || y > owner.bottom() + gap * .4f) continue;
            int left = Math.max(0, (int) (Math.min(owner.left(), other.left()) - gap * .22f));
            int right = Math.min(width, Math.max(owner.right(), other.right()));
            String a = null;
            if (separation <= gap * 12.5f) {
                a = pairedPhysicallyRead(owner, left, right, labels, gray, source, width, height,
                        measures, retained, x, y);
                if (a != null && !a.equals(pairedPhysicallyRead(other, left, right, labels, gray, source,
                        width, height, measures, retained, Float.NaN, Float.NaN))) a = null;
            }
            if (a == null && y >= owner.firstLine() + 2.1f * gap && y <= owner.firstLine() + 3.3f * gap
                    && connectedToNoteheadLabels(labels, gray, width, owner, x, y)
                    && repeatedEngravedSixEight(gray, width, height, owner, other)
                    && (source == gray || repeatedEngravedSixEight(source, width, height, owner, other)))
                a = "6/8";
            if (a == null) continue;
            if (accepted != null && !a.equals(accepted)) return null;
            accepted = a;
        }
        if (accepted == null) return null;
        String[] digits = accepted.split("/");
        var meter = new ScoreMeterChange(0, Integer.parseInt(digits[0]), Integer.parseInt(digits[1]));
        return new Capture(retained, List.of(meter));
    }

    private static boolean repeatedEngravedSixEight(byte[] gray, int width, int height,
            MeterChangeDetector.Crop a, MeterChangeDetector.Crop b) {
        return MeterChangeDetector.samePrintedMeterPair(gray, width, height, a, b)
                && engravedSixEight(gray, width, a) && engravedSixEight(gray, width, b);
    }

    private static boolean engravedSixEight(byte[] gray, int width, MeterChangeDetector.Crop crop) {
        int cropWidth = crop.right() - crop.left(), cropHeight = crop.bottom() - crop.top();
        int[] pixels = MeterCropRaster.copyGray(gray, width, crop.left(), crop.top(), cropWidth, cropHeight);
        MeterCropRaster.prepare(pixels, cropWidth, cropHeight, crop.top(), crop.firstLine(), crop.gap(), false);
        return RoundedMeterCounters.engravedSixEightTopology(
                pixels, cropWidth, cropHeight, crop.firstLine() - crop.top(), crop.gap());
    }

    private static String pairedPhysicallyRead(
            MeterChangeDetector.Crop seed, int left, int right, byte[] labels, byte[] gray, byte[] source,
            int width, int height, List<MeasureRegion> measures, List<ScoreNoteEvent> notes,
            float aliasX, float aliasY) {
        float hint = seed.firstLine() + 4 * seed.gap();
        float[] rules = null;
        for (float distance : new float[] {2f, 1.75f}) {
            float prefix = seed.left() - distance * seed.gap();
            rules = PrintedDirectionStaff.printedRules(gray, width, height, prefix, hint, seed.gap());
            if (rules == null)
                rules = PrintedDirectionStaff.printedRules(
                        gray, width, height, prefix, hint - seed.gap() * .55f, seed.gap());
            if (rules != null) break;
        }
        if (rules == null || Math.abs(rules[1] - seed.gap()) > seed.gap() * .10f) return null;
        float gap = rules[1];
        int first = Math.round(rules[0] - 4 * gap);
        String accepted = null;
        for (int offset = 0; offset <= Math.round(gap * .12f); offset++) {
            int top = first + offset;
            int bottom = Math.round(top + 4.1f * gap);
            if (top < 0 || bottom > height) continue;
            var crop = new MeterChangeDetector.Crop(left, top, right, bottom, top, gap);
            if (MeterChangeDetector.followingMeasure(crop, width, height, measures) != 0
                    || !MeterChangeDetector.precedesNotes(crop, labels, gray, width, height, 0, measures, notes)
                    || !MeterChangeDetector.precedesNotes(crop, labels, source, width, height, 0, measures, notes))
                continue;
            if (Float.isFinite(aliasX) && (aliasX < left || aliasX >= right || aliasY < top || aliasY >= bottom
                    || !connectedToNoteheadLabels(labels, gray, width, crop, aliasX, aliasY))) continue;
            var a = MeterFontMatcher.readCrop(gray, width, height, crop);
            if (!clearPairedReading(a)) continue;
            var b = MeterFontMatcher.readCrop(source, width, height, crop);
            if (!clearPairedReading(b) || !a.text().equals(b.text())) continue;
            if (accepted != null && !a.text().equals(accepted)) return null;
            accepted = a.text();
        }
        return accepted;
    }

    private static boolean headerNumeralHead(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.stemDirection() == 0 && note.beamCount() == 0 && note.augmentationDots() == 0
                && (note.unbeamedDurationBeats() == 1 || note.unbeamedDurationBeats() == 4)
                && note.tupletDivisor() == 1 && !note.crossStaffBeam() && !note.tiedFromPrevious()
                // A ruled numeral can leave an unconfirmed incoming cue at the bar edge.
                && (note.boundaryTies() & 0b1100) == 0;
    }

    private static boolean clearPairedReading(MeterFontMatcher.Reading reading) {
        return reading.topScore() >= .855f && reading.bottomScore() >= .855f && proved(reading);
    }

    /** A system-opening meter can supply a false stemless quarter on the upper numeral. */
    private static boolean openingTwoFour(
            byte[] labels, byte[] gray, int width, int height, List<MeasureRegion> measures,
            List<ScoreNoteEvent> barHeads, int bar, float x, float y, float nextHead) {
        var region = measures.get(bar);
        float nominal = (region.bottom() - region.top()) * height / 8.2f;
        if (gray == null || gray.length != labels.length || nominal < 10 || nominal > 26) return false;
        var rails = PrintedDirectionStaff.printedRules(gray, width, height, x + nominal * 2.5f,
                region.bottom() * height - 2.1f * nominal, nominal);
        if (rails == null) return false;
        float gap = rails[1];
        int firstLine = Math.round(rails[0] - 4 * gap);
        float inset = x - region.left() * width;
        if (inset < gap * 1.45f || inset > gap * 2.85f
                || Math.abs(y - (firstLine + 1.5f * gap)) > gap * .35f) return false;
        int left = Math.round(x - gap * 1.35f), right = Math.round(x + gap * 1.35f);
        int top = firstLine - Math.round(gap * .20f);
        int bottom = firstLine + Math.round(gap * 4.25f);
        if (left < 0 || right > width || top < 0 || bottom > height
                || nextHead - right < gap * 1.65f) return false;
        var crop = new MeterChangeDetector.Crop(left, top, right, bottom, firstLine, gap);
        if (MeterChangeDetector.followingMeasure(crop, width, height, measures) != bar
                || !connectedToNoteheadLabels(labels, gray, width, crop, x, y)
                || !MeterChangeDetector.precedesNotes(crop, labels, gray, width, height,
                        bar, measures, barHeads)) return false;
        var reading = MeterFontMatcher.readCrop(gray, width, height, crop);
        return reading.text().equals("2/4") && reading.topScore() >= .87f
                && reading.bottomScore() >= .87f;
    }

    private static boolean provesInlineTriple(
            List<MeterChangeDetector.Crop> candidates,
            byte[] labels,
            byte[] geometryGray,
            byte[] sourceGray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> barHeads,
            int bar,
            float x,
            float y,
            float nextHead) {
        var current = measures.get(bar);
        var previous = measures.get(bar - 1);
        float seam = (previous.right() + current.left()) * width * .5f;
        for (var rule : candidates) {
            float gap = rule.gap();
            if (gap < 8 || gap > 32
                    || Math.abs(previous.top() - current.top()) * height > gap * .35f
                    || seam < rule.left() || seam >= rule.right()
                    || rule.right() - rule.left() > gap * 1.25f
                    || rule.right() > x - gap * .35f
                    || rule.right() < x - gap
                    || Math.abs(y - (rule.firstLine() + 1.5f * gap)) > gap * .62f
                    || MeterChangeDetector.followingMeasure(rule, width, height, measures) != bar)
                continue;
            int left = rule.right();
            int right = Math.round(nextHead - gap * 1.4f);
            if (right - left < gap * 1.3f || right - left > gap * 2.75f) continue;
            var crop = new MeterChangeDetector.Crop(
                    left, rule.top(), right, rule.bottom(), rule.firstLine(), gap);
            if (MeterChangeDetector.followingMeasure(crop, width, height, measures) != bar
                    || !connectedToNoteheadLabels(labels, geometryGray, width, crop, x, y)
                    || !MeterChangeDetector.precedesNotes(
                            crop, labels, geometryGray, width, height, bar, measures, barHeads))
                continue;
            var staff = new PlayingTechniqueDetector.Staff(
                    crop.firstLine(), crop.firstLine() + 4 * gap, gap, 0, 1);
            if (staff.top() >= 0 && staff.bottom() < height
                    && InlineTripleMeterNoteAlias.provesPrintedTriple(
                            crop, geometryGray, width, height, staff, seam)
                    && InlineTripleMeterNoteAlias.provesPrintedTriple(
                            crop, sourceGray, width, height, staff, seam)) return true;
        }
        return false;
    }

    private static boolean historicalDenominatorAlias(ScoreNoteEvent note) {
        return note.positionInMeasure() >= .15f && note.positionInMeasure() <= .6f
                && note.unbeamedDurationBeats() == 4 && stemlessHead(note);
    }

    private static boolean provesInlineThreeEight(
            List<ScoreNoteEvent> notes, ScoreNoteEvent alias, int bar, List<MeasureRegion> measures,
            byte[] labels, byte[] gray, byte[] source, int width, int height,
            NumericReader reader) {
        if (bar + 1 >= measures.size()) return false;
        var current = measures.get(bar);
        var previous = measures.get(bar - 1);
        var next = measures.get(bar + 1);
        float gap = (current.bottom() - current.top()) * height / 8.2f;
        float cx = printedX(alias, current, width), cy = alias.pageY() * height;
        float left = current.left() * width;
        if (gap < 8 || gap > 28 || Math.abs(current.top() - previous.top()) * height > gap * .4f
                || Math.abs(current.top() - next.top()) * height > gap * .4f
                || cx - left < gap * 4.5f || cx - left > gap * 8) return false;
        var owners = notes.stream().filter(n -> n.measureIndex() == bar && n != alias).toList();
        var following = notes.stream().filter(n -> n.measureIndex() == bar + 1).toList();
        if (!closedSixteenthBar(owners) || !closedSixteenthBar(following)) return false;
        float first = (float) owners.stream().mapToDouble(n -> printedX(n, current, width)).min().orElseThrow();
        if (first - cx < gap * 1.8f || first - cx > gap * 2.7f) return false;

        float hint = current.bottom() * height - 2.1f * gap;
        float staffX = (left + cx) * .5f;
        var rail = PrintedDirectionStaff.printedRules(gray, width, height, staffX, hint, gap);
        var original = PrintedDirectionStaff.printedRules(source, width, height, staffX, hint, gap);
        if (rail == null || original == null || Math.abs(rail[0] - original[0]) > gap * .25f
                || Math.abs(rail[1] - original[1]) > gap * .10f) return false;
        gap = rail[1];
        int top = Math.round(rail[0] - 4 * gap);
        if (cy < top + gap * 2.2f || cy > top + gap * 3.15f) return false;
        var crop = new MeterChangeDetector.Crop(Math.round(cx - gap * .75f),
                Math.round(top - gap * .20f), Math.round(Math.min(first - gap * .55f, cx + gap * 1.35f)),
                Math.round(rail[0] + gap * .34f), top, gap);
        if (crop.left() < 0 || crop.right() > width || crop.top() < 0 || crop.bottom() > height
                || crop.right() - crop.left() < gap * 1.7f
                || !connectedToNoteheadLabels(labels, gray, width, crop, cx, cy)
                || !connectedToNoteheadLabels(labels, source, width, crop, cx, cy)
                || MeterChangeDetector.followingMeasure(crop, width, height, measures) != bar
                || !MeterChangeDetector.precedesNotes(crop, labels, gray, width, height, bar, measures, owners))
            return false;
        var staff = new PlayingTechniqueDetector.Staff(top, rail[0], gap, 0, 1);
        if (PrintedCadenceDurations.boundaryColumn(gray, width, staff, left, true, false) < 0
                || PrintedCadenceDurations.boundaryColumn(source, width, staff, left, true, false) < 0) return false;
        return "3/8".equals(reader.read(gray, width, height, crop))
                && (gray == source || "3/8".equals(reader.read(source, width, height, crop)));
    }

    private static boolean closedSixteenthBar(List<ScoreNoteEvent> notes) {
        return notes.size() == 6 && notes.stream().allMatch(n -> n.staffIndex() == 0 && n.staffCount() == 1
                && n.kind() == ScoreNoteEvent.Kind.PITCHED && n.beamCount() == 2
                && n.augmentationDots() == 0 && !n.crossStaffBeam()
                && (n.articulations() & NoteOrnament.GRACE) == 0);
    }

    private static boolean aliasShape(ScoreNoteEvent note) {
        return note.positionInMeasure() <= .045f && note.unbeamedDurationBeats() == 4
                && stemlessHead(note);
    }

    private static boolean stemlessQuarterAlias(ScoreNoteEvent note) {
        return note.positionInMeasure() <= .20f && note.unbeamedDurationBeats() == 1
                && note.harmonicSemitones() == 0 && note.octaveShift() == 0
                && stemlessHead(note);
    }

    private static boolean stemlessHead(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED
                && note.staffIndex() == 0 && note.staffCount() == 1
                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.stemDirection() == 0 && note.beamCount() == 0
                && note.augmentationDots() == 0 && note.tupletDivisor() == 1
                && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                && note.leadingRestBeats() == 0 && note.followingRestBeats() == 0
                && !note.tiedFromPrevious() && note.boundaryTies() == 0
                && !note.crossStaffBeam() && note.articulations() == 0;
    }

    private static boolean beginsStaff(List<MeasureRegion> measures, int index) {
        return index == 0 || measures.get(index).top() > measures.get(index - 1).bottom();
    }

    private static float printedX(ScoreNoteEvent head, MeasureRegion measure, int width) {
        return (measure.left() + head.positionInMeasure() * (measure.right() - measure.left())) * width;
    }

    private static boolean proved(MeterFontMatcher.Reading reading) {
        return !MusicalOcrEvidence.fontMeter(reading.text(), reading.topScore(),
                reading.bottomScore(), Set.of(), Set.of()).isBlank();
    }

    static boolean connectedToNoteheadLabels(
            byte[] labels,
            byte[] gray,
            int width,
            MeterChangeDetector.Crop crop,
            float x,
            float y) {
        int radiusX = Math.round(crop.gap() * .5f), radiusY = Math.round(crop.gap() * .4f);
        int ink = 0;
        for (int yy = Math.max(crop.top(), Math.round(y) - radiusY);
                yy < Math.min(crop.bottom(), Math.round(y) + radiusY + 1); yy++) {
            for (int xx = Math.max(crop.left(), Math.round(x) - radiusX);
                    xx < Math.min(crop.right(), Math.round(x) + radiusX + 1); xx++) {
                int at = yy * width + xx;
                if (labels[at] == OmrMeasurePostProcessor.NOTEHEAD && (gray[at] & 255) < 160) ink++;
            }
        }
        return ink >= Math.max(3, Math.round(crop.gap() * .35f));
    }
}
