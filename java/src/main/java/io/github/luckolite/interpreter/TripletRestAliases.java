// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.TripletRhythmDetector.Glyph;
import static io.github.luckolite.interpreter.TripletRhythmDetector.onsets;
import java.util.ArrayList;
import java.util.List;

/** Disambiguates printed rests and numeral ink around triplet attacks. */
final class TripletRestAliases {
    private TripletRestAliases() {}

    /**
     * The original beam and its printed numeral can disqualify a putative quarter
     * rest when its box is blank or surrounds that same numeral above the staff.
     */
    static java.util.Set<ScoreRestEvent> aboveStaffQuarterRestAliases(
            List<ScoreNoteEvent> slots, List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            byte[] gray, int width, int height) {
        var aliases = new java.util.HashSet<ScoreRestEvent>();
        if (slots.size() < 3 || measures == null || gray == null
                || width < 1 || height < 1 || gray.length != (long) width * height) return aliases;
        for (var rest : rests) {
            int at = rest.measureIndex();
            if (rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != 1
                    || rest.staffIndex() != 0 || rest.staffCount() != 1 || at < 0 || at >= measures.size())
                continue;
            var region = measures.get(at);
            float gap = (region.bottom() - region.top()) * height / 8;
            float y = rest.pageY() * height;
            float restHeight = rest.pageHeight() * height;
            if (gap < 6 || y > region.top() * height + gap * .4f
                    || restHeight > gap * 3.4f) continue;
            float x = (region.left() + rest.positionInMeasure()
                    * (region.right() - region.left())) * width;
            boolean blank = y <= region.top() * height - gap
                    && lacksDarkRestInk(gray, width, height, x, y, gap, restHeight);
            int beamCount = blank ? 1 : 2;
            var local = slots.stream().filter(n -> n.measureIndex() == at).toList();
            var attacks = onsets(local);
            for (int i = 0; i + 2 < attacks.size(); i++) {
                var group = attacks.subList(i, i + 3);
                var a = group.get(0);
                var b = group.get(1);
                var c = group.get(2);
                if (rest.positionInMeasure() <= a.position() || rest.positionInMeasure() >= c.position()
                        || !TupletNumeralOwnership.completePrintedThree(
                                group, local, local.size(), region, gray, width, height, gap, beamCount))
                    continue;
                var first = local.get(a.indices().get(0));
                var middle = local.get(b.indices().get(0));
                var last = local.get(c.indices().get(0));
                if (first.staffCount() != 1 || first.augmentationDots() != 0
                        || middle.augmentationDots() != 0 || last.augmentationDots() != 0
                        || first.tupletDivisor() != 1 || middle.tupletDivisor() != 1
                        || last.tupletDivisor() != 1) continue;
                float x1 = (region.left() + a.position() * (region.right() - region.left())) * width;
                float x3 = (region.left() + c.position() * (region.right() - region.left())) * width;
                float y1 = Math.min(a.top(), Math.min(b.top(), c.top())) * height;
                float y3 = Math.max(a.bottom(), Math.max(b.bottom(), c.bottom())) * height;
                var numeral = TupletNumeralOwnership.findOwnedNumeral(gray, width, height, x1, x3, y1, y3, gap,
                        true, Float.NaN, Float.NaN, 3, blank, false, first, local, region, measures);
                if (numeral == null || TupletNumeralOwnership.insideOtherSystem(numeral, region, measures, width, height)
                        || !TupletNumeralOwnership.beamOwnsNumeral(numeral, first, local, region, gray, width, height, x1, x3, gap)
                        || !blank && !quarterRestOverlapsTripletNumeral(
                                numeral, middle, x, y, restHeight, height, gap))
                    continue;
                slots.set(slots.indexOf(first), first.withTupletRatio(3, 2));
                slots.set(slots.indexOf(middle), middle.withTupletRatio(3, 2));
                slots.set(slots.indexOf(last), last.withTupletRatio(3, 2));
                aliases.add(rest);
                break;
            }
        }
        return aliases;
    }

    /** The rest box surrounds the beam's numeral and lies entirely above the staff. */
    private static boolean quarterRestOverlapsTripletNumeral(
            Glyph numeral, ScoreNoteEvent middle, float x, float y, float restHeight,
            int height, float gap) {
        float staffTop = middle.pageY() * height + (middle.staffStep() * .5f - 4) * gap;
        float top = y - restHeight * .5f;
        float bottom = y + restHeight * .5f;
        float tolerance = gap * .15f;
        return bottom < staffTop - tolerance
                && x >= numeral.left() - tolerance && x <= numeral.right() + tolerance
                && top < numeral.top() && bottom >= numeral.bottom() - tolerance
                && y <= numeral.top();
    }

    private static boolean lacksDarkRestInk(
            byte[] gray, int width, int height, float x, float y, float gap, float restHeight) {
        int left = Math.max(0, Math.round(x - gap * .75f));
        int right = Math.min(width - 1, Math.round(x + gap * .75f));
        int top = Math.max(0, Math.round(y - restHeight * .5f));
        int bottom = Math.min(height - 1, Math.round(y + restHeight * .5f));
        for (int row = top; row <= bottom; row++)
            for (int col = left; col <= right; col++)
                if ((gray[row * width + col] & 255) <= 125) return false;
        return left <= right && top <= bottom;
    }

    static float printedRestTupletGap(
            List<RawStaffLineDetector.StaffLines> printed,
            MeasureRegion bar,
            ScoreNoteEvent note,
            int height,
            float fallback) {
        List<RawStaffLineDetector.StaffLines> inside = new ArrayList<>();
        for (var staff : printed)
            if (staff.center() >= bar.top() * height && staff.center() <= bar.bottom() * height)
                inside.add(staff);
        if (inside.size() != note.staffCount()
                || note.staffIndex() < 0
                || note.staffIndex() >= inside.size()) return fallback;
        float gap = inside.get(note.staffIndex()).gap();
        return gap >= fallback * .65f && gap <= fallback * 1.35f ? gap : fallback;
    }
}
