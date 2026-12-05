// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.stream.IntStream;

/** Reads two matching engraved triplets whose numerals sit close to the notes of a lower voice. */
final class NearHeadBeamedTriplets {
    private NearHeadBeamedTriplets() {}

    private record Lane(int measure, int staff) {}
    private record Figure(int[] numeral, int rail, List<Integer> notes) {}

    static ScorePageInterpretation recover(
            ScorePageInterpretation score, byte[] raw, byte[] normalized, int width, int height) {
        if (raw == null || normalized == null || raw.length != (long) width * height
                || normalized.length != raw.length || raw == normalized) return score;
        var notes = score.notes();
        var lanes = new HashMap<Lane, List<Integer>>();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.staffCount() == 2 && note.measureIndex() >= 0
                    && note.measureIndex() < score.measures().size())
                lanes.computeIfAbsent(new Lane(note.measureIndex(), note.staffIndex()),
                        ignored -> new ArrayList<>()).add(i);
        }
        ArrayList<ScoreNoteEvent> marked = null;
        for (var entry : lanes.entrySet()) {
            var lane = entry.getKey();
            var bar = score.measures().get(lane.measure());
            // This bounds the search. Printed shafts, beam thickness and glyphs each verify their ink.
            float gap = (bar.bottom() - bar.top()) * height / 17;
            if (gap < 14 || gap > 24) continue;
            var columns = attacks(entry.getValue(), notes);
            var shortTriplet = restLedSixteenths(score, lane, bar, columns, raw, normalized, width, height, gap);
            if (!shortTriplet.isEmpty()) {
                if (marked == null) marked = new ArrayList<>(notes);
                for (int owner : shortTriplet) {
                    var note = notes.get(owner);
                    marked.set(owner, note.withBeamAndStem(2, note.stemDirection()).withTupletRatio(3, 2));
                }
                continue;
            }
            Figure first = null, second = null;
            int after = 0;
            for (int i = 0; i + 2 < columns.size(); i++) {
                var figure = prove(score, lane, bar, columns.subList(i, i + 3), raw, normalized, width, height, gap);
                if (figure == null) continue;
                if (first == null) {
                    first = figure;
                    after = i + 3;
                } else if (second != null || i < after
                        || Math.abs(first.rail() - figure.rail()) > gap * .6f
                        || Math.abs(first.numeral()[1] - figure.numeral()[1]) > gap * .6f) {
                    second = null;
                    break;
                } else second = figure;
            }
            if (second == null) continue;
            if (marked == null) marked = new ArrayList<>(notes);
            for (var figure : List.of(first, second))
                for (int owner : figure.notes())
                    marked.set(owner, notes.get(owner).withStemDirection(-1).withTupletRatio(3, 2));
        }
        return marked == null
                ? score
                : score.withNotes(marked, IntStream.range(0, notes.size()).boxed().toList())
                        .withClockContextSource(score.clockContextSource());
    }

    /** An engraved rest precedes a closed sixteenth triplet and a separate four-note beam. */
    private static List<Integer> restLedSixteenths(ScorePageInterpretation score, Lane lane, MeasureRegion bar,
            List<List<Integer>> columns, byte[] raw, byte[] normalized, int width, int height, float gap) {
        int start = columns.size() - 7;
        if (lane.staff() != 1 || start < 0 || start > 1 || columns.stream().anyMatch(c -> c.size() != 1))
            return List.of();
        var notes = score.notes();
        var first = notes.get(columns.get(start).get(0));
        int direction = first.stemDirection();
        if (direction == 0) return List.of();
        int shortRests = 0;
        for (var rest : score.rests()) {
            if (rest.measureIndex() != lane.measure() || rest.staffIndex() != lane.staff()) continue;
            if (rest.isFullMeasure() || rest.durationBeats() < .25 || rest.durationBeats() > .5
                    || rest.positionInMeasure() >= first.positionInMeasure()
                    || (start == 1 && rest.positionInMeasure()
                            <= notes.get(columns.get(0).get(0)).positionInMeasure())) return List.of();
            shortRests++;
        }
        if (shortRests != 1) return List.of();
        var owners = new ArrayList<Integer>(3);
        for (int i = start; i < columns.size(); i++) {
            int owner = columns.get(i).get(0);
            var note = notes.get(owner);
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || (note.beamCount() != 2 && !(i == start && note.beamCount() == 3))
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0 || note.crossStaffBeam()
                    || (note.articulations() & NoteOrnament.GRACE) != 0) return List.of();
            if (i < start + 3) {
                if (note.stemDirection() != direction) return List.of();
                owners.add(owner);
            }
        }
        var middle = notes.get(owners.get(1));
        var third = notes.get(owners.get(2));
        var next = notes.get(columns.get(start + 3).get(0));
        float x1 = x(first, bar, width), x2 = x(middle, bar, width), x3 = x(third, bar, width);
        float y1 = first.pageY() * height, y2 = middle.pageY() * height, y3 = third.pageY() * height;
        float a = x2 - x1, b = x3 - x2;
        if (Math.min(a, b) < gap * 1.17f || Math.max(a, b) > gap * 1.75f
                || Math.abs(a - b) > gap * .27f || y1 - y2 < gap * .33f || y2 - y3 < gap * .33f
                || y1 - y3 > gap * 1.48f) return List.of();

        var budget = new PrintedBeamShafts.Budget(65_000);
        var left = shaft(raw, width, height, x1, y1, gap, -direction, budget);
        var center = shaft(raw, width, height, x2, y2, gap, -direction, budget);
        var right = shaft(raw, width, height, x3, y3, gap, -direction, budget);
        var following = shaft(raw, width, height, x(next, bar, width), next.pageY() * height,
                gap, -direction, budget);
        if (left == null || center == null || right == null || following == null || budget.refused())
            return List.of();
        float verticalAnchor = direction == 1 ? center.endY() : y3;
        if (!pairedLargeThree(raw, normalized, width, height, (x1 + x3) * .5f, verticalAnchor, gap))
            return List.of();
        for (byte[] plane : new byte[][] {raw, normalized}) {
            if (!WrappedEighthTriplets.matchesBeamRails(plane, width, height, left, center, gap, 2)
                    || !WrappedEighthTriplets.matchesBeamRails(plane, width, height, center, right, gap, 2)
                    || !WrappedEighthTriplets.matchesRailBridge(plane, width, height, right, following, gap, false))
                return List.of();
            if (first.beamCount() == 3) {
                float staffBottom = next.pageY() * height + next.staffStep() * gap * .5f;
                if (next.staffStep() < 0 || next.staffStep() > 8
                        || !WrappedEighthTriplets.matchesExactlyTwoBeamRails(plane, width, height, left,
                                center, gap, StaffPitchTrack.linear(width, staffBottom, gap, 0))) return List.of();
            }
        }
        return owners;
    }

    private static PrintedBeamShafts.Shaft shaft(byte[] raw, int width, int height, float x, float y,
            float gap, int direction, PrintedBeamShafts.Budget budget) {
        var shafts = PrintedBeamShafts.at(raw, width, height, x, y, gap, budget);
        return shafts.size() == 1 && shafts.get(0).direction() == direction ? shafts.get(0) : null;
    }

    private static boolean pairedLargeThree(byte[] raw, byte[] normalized, int width, int height,
            float center, float anchor, float gap) {
        int left = Math.round(center - gap * 1.06f), right = Math.round(center + gap * 1.06f);
        int top = Math.round(anchor - gap * 3.15f), bottom = Math.round(anchor - gap * .43f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        for (int level : new int[] {90, 100, 110, 120, 125, 130}) {
            var original = largeThree(raw, width, height, left, top, right, bottom, center, gap, level);
            if (original == null) continue;
            var prepared = largeThree(normalized, width, height, left, top, right, bottom, center, gap, level);
            if (prepared != null && agrees(original, prepared, gap * 1.3f)) return true;
        }
        return false;
    }

    private static int[] largeThree(byte[] plane, int width, int height, int left, int top,
            int right, int bottom, float center, float gap, int threshold) {
        var scan = RawNumeralComponents.capture(plane, width, height, left, top, right, bottom,
                threshold, () -> {}, () -> {});
        int[] result = null;
        for (var c : scan.components()) {
            int w = c.right - c.left + 1, h = c.bottom - c.top + 1;
            if (c.left <= left || c.right >= right || c.top <= top || c.bottom >= bottom
                    || w < gap * .48f || w > gap * 1.22f || h < gap * 1.14f || h > gap * 1.69f
                    || Math.abs((c.left + c.right) * .5f - center) > gap * .62f
                    || !TripletRhythmDetector.isIsolatedThree(c, width)) continue;
            if (result != null) return null;
            result = new int[] {c.left, c.top, c.right, c.bottom};
        }
        return result;
    }

    private static List<List<Integer>> attacks(List<Integer> indices, List<ScoreNoteEvent> notes) {
        indices.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        var columns = new ArrayList<List<Integer>>();
        for (int index : indices) {
            var column = columns.isEmpty() ? null : columns.get(columns.size() - 1);
            if (column == null || notes.get(index).positionInMeasure()
                    - notes.get(column.get(0)).positionInMeasure() > .012f) {
                column = new ArrayList<>();
                columns.add(column);
            }
            column.add(index);
        }
        return columns;
    }

    private static Figure prove(ScorePageInterpretation score, Lane lane, MeasureRegion bar,
            List<List<Integer>> columns, byte[] raw, byte[] normalized, int width, int height, float gap) {
        var notes = score.notes();
        var first = downOwners(columns.get(0), notes);
        var middle = columns.get(1);
        var last = downOwners(columns.get(2), notes);
        if (first.isEmpty() || last.isEmpty() || middle.size() != 1) return null;
        var inner = notes.get(middle.get(0));
        if (!eligible(inner) || inner.stemDirection() == 1) return null;
        // At a split-stem attack the lowest downstem head is nearest the beam.
        var left = first.stream().map(notes::get).max(Comparator.comparingDouble(ScoreNoteEvent::pageY)).orElseThrow();
        var right = last.stream().map(notes::get).max(Comparator.comparingDouble(ScoreNoteEvent::pageY)).orElseThrow();
        float[] x = {x(left, bar, width), x(inner, bar, width), x(right, bar, width)};
        float[] y = {left.pageY() * height, inner.pageY() * height, right.pageY() * height};
        float a = x[1] - x[0], b = x[2] - x[1], outer = Math.min(y[0], y[2]);
        if (Math.min(a, b) < gap * 1.65f || Math.max(a, b) > gap * 2.56f
                || Math.abs(a - b) > gap * .33f || Math.abs(y[0] - y[2]) > gap * .26f
                || y[1] - Math.max(y[0], y[2]) < gap * .82f || y[1] - outer > gap * 1.45f
                || score.rests().stream().anyMatch(rest -> rest.measureIndex() == lane.measure()
                        && rest.staffIndex() == lane.staff() && rest.positionInMeasure() > left.positionInMeasure()
                        && rest.positionInMeasure() < right.positionInMeasure())) return null;
        int[] numeral = glyph(raw, width, height, x[1], outer, gap);
        int[] normalizedNumeral = glyph(normalized, width, height, x[1], outer, gap);
        if (numeral == null || normalizedNumeral == null || !agrees(numeral, normalizedNumeral, gap)) return null;

        int rail = rail(raw, width, height, x, y, gap, -1);
        if (rail < 0 || rail(normalized, width, height, x, y, gap, rail) < 0) return null;
        var owners = new ArrayList<Integer>(first);
        owners.addAll(middle);
        owners.addAll(last);
        return new Figure(numeral, rail, owners);
    }

    private static List<Integer> downOwners(List<Integer> column, List<ScoreNoteEvent> notes) {
        var down = new ArrayList<Integer>();
        for (int i : column) {
            var note = notes.get(i);
            if (note.stemDirection() != -1) continue;
            if (!eligible(note)) return List.of();
            down.add(i);
        }
        return down;
    }

    private static boolean eligible(ScoreNoteEvent n) {
        return n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.beamCount() == 1 && n.tupletDivisor() == 1 && n.augmentationDots() == 0
                && !n.crossStaffBeam() && n.leadingRestBeats() == 0 && n.followingRestBeats() == 0
                && (n.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static float x(ScoreNoteEvent note, MeasureRegion bar, int width) {
        return (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
    }

    /** There are no noteheads in this bounded window immediately above the lower middle attack. */
    private static int[] glyph(byte[] plane, int width, int height, float center, float head, float gap) {
        int left = Math.round(center - gap * .60f), right = Math.round(center + gap * .60f);
        int top = Math.round(head - gap * 1.43f), bottom = Math.round(head - gap * .10f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return null;
        int cropWidth = right - left + 1, cropHeight = bottom - top + 1;
        byte[] crop = new byte[cropWidth * cropHeight];
        int[] prior = null;
        for (int level = 145; level <= 195; level += 10) {
            Arrays.fill(crop, (byte) 255);
            int l = cropWidth, r = -1, t = cropHeight, b = -1;
            for (int y = 0; y < cropHeight; y++)
                for (int x = 0; x < cropWidth; x++)
                    if ((plane[(y + top) * width + x + left] & 255) < level) {
                        crop[y * cropWidth + x] = 0;
                        l = Math.min(l, x);
                        r = Math.max(r, x);
                        t = Math.min(t, y);
                        b = Math.max(b, y);
                    }
            if (l <= 0 || r >= cropWidth - 1 || t <= 0 || b >= cropHeight - 1
                    || r - l + 1 < gap * .42f || r - l + 1 > gap * .84f
                    || b - t + 1 < gap * .70f || b - t + 1 > gap * 1.12f
                    || !TripletRhythmDetector.looksLikeThree(crop, cropWidth, l, t, r - l + 1, b - t + 1)) {
                prior = null;
                continue;
            }
            int[] current = {left + l, top + t, left + r, top + b};
            if (prior != null && agrees(prior, current, gap)) return current;
            prior = current;
        }
        return null;
    }

    private static boolean agrees(int[] a, int[] b, float gap) {
        for (int i = 0; i < a.length; i++)
            if (Math.abs(a[i] - b[i]) > gap * .20f) return false;
        return true;
    }

    /** Require an isolated thick rail with three independently attached stem columns. */
    private static int rail(byte[] plane, int width, int height, float[] x, float[] y, float gap, int expected) {
        int left = Math.round(x[0] - gap * .50f), right = Math.round(x[2] - gap * .50f);
        int from = Math.round(expected < 0 ? y[1] + gap * 2.15f : expected - gap * .18f);
        int to = Math.round(expected < 0 ? y[1] + gap * 2.85f : expected + gap * .18f);
        if (left < gap || right + gap >= width || from < gap || to + gap >= height) return -1;
        int margin = Math.round(gap * .30f);
        for (int row = from; row <= to; row++) {
            boolean band = true;
            for (int k = 1; k < 8; k++) {
                int at = Math.round(left + (right - left) * k / 8f);
                int size = thickness(plane, width, height, at, row, gap);
                if (size < gap * .32f || size > gap * .83f) {
                    band = false;
                    break;
                }
            }
            if (!band || thickness(plane, width, height, left - margin, row, gap) > gap * .26f
                    || thickness(plane, width, height, right + margin, row, gap) > gap * .26f
                    || !BeamInkConnectivity.connected(plane, width, height, left + margin, row,
                            right - margin, row, gap)) continue;
            if (!shaft(plane, width, x[0], y[0], row, gap) || !shaft(plane, width, x[1], y[1], row, gap)
                    || !shaft(plane, width, x[2], y[2], row, gap)) continue;
            if (expected >= 0 || FiniteRawBeamStrip.prove(plane, (xx, yy) -> false, width, height,
                    left + margin, right - margin, row, row, gap, 1, 0, (int) Math.ceil(gap * .30f)) != null)
                return row;
        }
        return -1;
    }

    private static int thickness(byte[] plane, int width, int height, int x, int y, float gap) {
        if ((plane[y * width + x] & 255) >= 175) return 0;
        int top = y, bottom = y, range = Math.round(gap * .9f);
        while (top > Math.max(0, y - range) && (plane[(top - 1) * width + x] & 255) < 175) top--;
        while (bottom < Math.min(height - 1, y + range) && (plane[(bottom + 1) * width + x] & 255) < 175) bottom++;
        return bottom - top + 1;
    }

    private static boolean shaft(byte[] plane, int width, float headX, float headY, int rail, float gap) {
        int from = Math.round(headY + gap * .35f), to = Math.round(rail - gap * .33f);
        int flank = Math.round(gap * .24f), length = to - from + 1;
        if (length < gap * 1.3f) return false;
        for (int x = Math.round(headX - gap * .72f); x <= Math.round(headX - gap * .29f); x++) {
            int contrast = 0, miss = 0;
            for (int y = from; y <= to; y++) {
                int at = y * width + x, ink = plane[at] & 255;
                int paper = Math.min(plane[at - flank] & 255, plane[at + flank] & 255);
                if (ink < 225 && paper - ink >= 18) {
                    contrast++;
                    miss = 0;
                } else if (++miss > Math.round(gap * .39f)) break;
            }
            if (contrast >= length * .70f && miss <= Math.round(gap * .39f)) return true;
        }
        return false;
    }
}
