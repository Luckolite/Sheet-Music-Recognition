// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A literal rest and five attached heads may share one engraved cross-staff sextuplet. */
final class CrossStaffSextuplets {
    private static final double SLOT = 1d / 6;

    private CrossStaffSextuplets() {}

    static TripletRhythmDetector.Rhythm read(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            List<ScoreMeterChange> meters, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray, int width, int height) {
        var original = new TripletRhythmDetector.Rhythm(notes, rests);
        if (gray == null || gray.length != (long) width * height || notes.isEmpty()
                || rests.isEmpty() || meters.stream().noneMatch(m -> m.numerator() == 2 && m.denominator() == 4))
            return original;
        var columns = new ArrayList<List<Integer>>(measures.size());
        for (int m = 0; m < measures.size(); m++) columns.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.measureIndex() >= 0 && n.measureIndex() < measures.size() && n.staffCount() == 2)
                columns.get(n.measureIndex()).add(i);
        }
        var numerals = new ArrayList<Group>();
        var accepted = new ArrayList<Group>();
        for (int m = 0; m < columns.size(); m++) {
            final int barIndex = m;
            var meter = meters.stream().filter(x -> x.measureIndex() <= barIndex)
                    .max(Comparator.comparingInt(ScoreMeterChange::measureIndex)).orElse(null);
            if (meter == null || meter.numerator() != 2 || meter.denominator() != 4) continue;
            var ordered = columns.get(m);
            ordered.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var anchors = ordered.stream().filter(i -> bassQuarter(notes.get(i))).toList();
            if (anchors.isEmpty() || anchors.size() > 2
                    || notes.get(anchors.get(0)).positionInMeasure() > .25f) continue;
            var bar = measures.get(m);
            for (int beat = 0; beat < anchors.size(); beat++) {
                float left = notes.get(anchors.get(beat)).positionInMeasure();
                float right = beat + 1 == anchors.size() ? 1
                        : notes.get(anchors.get(beat + 1)).positionInMeasure();
                int rest = openingRest(rests, m, left);
                if (rest < 0) continue;
                var moving = ordered.stream().filter(i -> {
                    var n = notes.get(i);
                    return n.positionInMeasure() > left + .025f
                            && n.positionInMeasure() < right - .014f && plainSixteenth(n);
                }).toList();
                if (moving.size() != 5 || notes.get(moving.get(0)).staffIndex() != 0
                        || notes.get(moving.get(1)).staffIndex() != 0
                        || notes.get(moving.get(3)).staffIndex() != 1
                        || notes.get(moving.get(4)).staffIndex() != 1) continue;
                var staff = staffAt(staffs, bar, notes.get(moving.get(1)).pageY() * height, height);
                if (staff == null) continue;
                var group = new Group(m, beat, rest, moving);
                var heads = new Head[5];
                for (int i = 0; i < heads.length; i++) {
                    var n = notes.get(moving.get(i));
                    heads[i] = new Head((bar.left() + n.positionInMeasure()
                            * (bar.right() - bar.left())) * width, n.pageY() * height);
                }
                float gap = staff.gap();
                if (!printedRails(gray, width, height, heads, gap)) continue;
                if (printedSix(gray, width, height, heads, staff)) numerals.add(group);
                accepted.add(group);
            }
        }
        if (numerals.isEmpty()) return original;
        var qualified = new ArrayList<>(numerals);
        // An unnumbered continuation must close both beats of the adjacent 2/4 bar.
        // Stop at any missing rest, shaft, beam, quarter-pulse anchor, or system boundary.
        if (numerals.size() == 1) {
            var exemplar = numerals.get(0);
            for (int m = exemplar.measure() + 1; m < measures.size(); m++) {
                var prior = measures.get(m - 1);
                var region = measures.get(m);
                if (region.left() <= prior.left() || region.top() >= prior.bottom()
                        || region.bottom() <= prior.top()) break;
                final int candidate = m;
                var closed = accepted.stream().filter(g -> g.measure() == candidate).toList();
                if (closed.size() != 2 || closed.get(0).beat() != 0 || closed.get(1).beat() != 1
                        || notes.get(closed.get(0).moving().get(4)).positionInMeasure() >= .5f
                        || notes.get(closed.get(1).moving().get(0)).positionInMeasure() <= .5f) break;
                qualified.addAll(closed);
            }
        }
        var marked = new ArrayList<>(notes);
        var scaled = new ArrayList<>(rests);
        for (var group : qualified) {
            var rest = rests.get(group.rest());
            scaled.set(group.rest(), new ScoreRestEvent(rest.measureIndex(), rest.positionInMeasure(),
                    rest.pageY(), rest.pageHeight(), rest.staffIndex(), rest.staffCount(), SLOT));
            for (int j = 0; j < 5; j++) {
                int index = group.moving().get(j);
                var note = notes.get(index).withTupletRatio(6, 4).withCrossStaffBeam()
                        .withStemDirection(j < 3 ? -1 : 1);
                if (j == 0) note = note.withLeadingRest((float) SLOT);
                marked.set(index, note);
            }
        }
        return new TripletRhythmDetector.Rhythm(List.copyOf(marked), List.copyOf(scaled));
    }

    private record Group(int measure, int beat, int rest, List<Integer> moving) {}
    private record Head(float x, float y) {}
    private record Shaft(int x, int cap) {}

    private static PlayingTechniqueDetector.Staff staffAt(
            List<PlayingTechniqueDetector.Staff> staffs, MeasureRegion measure, float y, int height) {
        for (var s : staffs)
            if (s.index() == 0 && s.count() == 2 && s.top() > measure.top() * height - s.gap()
                    && s.bottom() < measure.bottom() * height
                    && y >= s.top() - s.gap() * 2 && y <= s.bottom() + s.gap() * 2)
                return s;
        return null;
    }

    private static int openingRest(List<ScoreRestEvent> rests, int bar, float position) {
        int owner = -1;
        for (int i = 0; i < rests.size(); i++) {
            var r = rests.get(i);
            if (r.measureIndex() == bar && r.staffCount() == 2 && r.staffIndex() == 0
                    && r.kind() == ScoreRestEvent.Kind.LITERAL && r.durationBeats() == .25
                    && Math.abs(r.positionInMeasure() - position) <= .025f) {
                if (owner >= 0) return -1;
                owner = i;
            }
        }
        return owner;
    }

    private static boolean bassQuarter(ScoreNoteEvent n) {
        return n.staffIndex() == 1 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.stemDirection() == 1 && n.beamCount() == 0 && n.unbeamedDurationBeats() == 1
                && n.augmentationDots() == 0 && n.tupletDivisor() == 1
                && (n.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean plainSixteenth(ScoreNoteEvent n) {
        return n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.beamCount() == 2 && n.tupletDivisor() == 1 && n.augmentationDots() == 0
                && (n.articulations() & NoteOrnament.GRACE) == 0;
    }

    private static boolean printedRails(byte[] gray, int width, int height, Head[] heads, float gap) {
        if (gap < 6 || gap > 48 || heads[3].y() - heads[2].y() < gap * 4) return false;
        var shafts = new Shaft[5];
        for (int i = 0; i < shafts.length; i++) {
            shafts[i] = shaft(gray, width, height, heads[i], gap, i < 3 ? -1 : 1);
            if (shafts[i] == null || i > 0 && (shafts[i].x() - shafts[i - 1].x() < gap * 1.4
                    || shafts[i].x() - shafts[i - 1].x() > gap * 3.1)) return false;
        }
        float slope = (shafts[2].cap() - shafts[0].cap()) / (float) (shafts[2].x() - shafts[0].x());
        if (Math.abs(slope) < .14 || Math.abs(slope) > .40
                || Math.abs(shafts[1].cap() - cap(shafts[0], shafts[1].x(), slope)) > gap * .23)
            return false;
        for (int i = 3; i <= 4; i++) {
            float separation = cap(shafts[0], shafts[i].x(), slope) - shafts[i].cap();
            if (separation < gap * .93 || separation > gap * 1.57) return false;
        }
        return connectedTwoRails(gray, width, height, shafts, slope, gap);
    }

    /** The paired rails under six same-direction stems must reach both outer stems. */
    static boolean sameStaffRails(byte[] gray, int width, int height, float[] x, float[] y, float gap) {
        if (gap < 6 || gap > 48) return false;
        var shafts = new Shaft[x.length];
        for (int i = 0; i < x.length; i++) {
            shafts[i] = shaft(gray, width, height, new Head(x[i], y[i]), gap, -1);
            if (shafts[i] == null || i > 0 && (shafts[i].x() - shafts[i - 1].x() < gap * 1.1
                    || shafts[i].x() - shafts[i - 1].x() > gap * 4.2)) return false;
        }
        var last = shafts[shafts.length - 1];
        float slope = (last.cap() - shafts[0].cap()) / (float) (last.x() - shafts[0].x());
        if (Math.abs(slope) > .35f) return false;
        for (var shaft : shafts)
            if (Math.abs(shaft.cap() - cap(shafts[0], shaft.x(), slope)) > gap * .30f) return false;
        return connectedTwoRails(gray, width, height, shafts, slope, gap);
    }

    private static boolean connectedTwoRails(byte[] gray, int width, int height, Shaft[] shafts,
            float slope, float gap) {
        for (int i = 1; i < shafts.length; i++) {
            int hits = 0;
            for (int sample = 2; sample <= 8; sample++) {
                int x = Math.round(shafts[i - 1].x()
                        + (shafts[i].x() - shafts[i - 1].x()) * sample / 10f);
                if (twoRails(gray, width, height, x, cap(shafts[0], x, slope) - gap * .26f, gap))
                    hits++;
            }
            if (hits < 5) return false;
        }
        // Both selected bands must have a continuous dark path between the outer shafts.
        int first = shafts[0].x(), last = shafts[4].x();
        return connectedRail(gray, width, height, shafts[0], first, last, slope, gap, .26f)
                && connectedRail(gray, width, height, shafts[0], first, last, slope, gap, .85f);
    }

    private static boolean connectedRail(byte[] gray, int width, int height, Shaft source,
            int first, int last, float slope, float gap, float offset) {
        int y1 = Math.round(cap(source, first, slope) - gap * offset);
        int y2 = Math.round(cap(source, last, slope) - gap * offset);
        return BeamInkConnectivity.connected(gray, width, height, first, y1, last, y2, gap);
    }

    private static float cap(Shaft first, int x, float slope) {
        return first.cap() + slope * (x - first.x());
    }

    private static Shaft shaft(byte[] gray, int width, int height, Head head, float gap, int direction) {
        float edge = head.x() + direction * gap * .6f;
        int bestDistance = 0, bestX = -1, end = -1;
        int start = Math.round(head.y() - direction * gap * .53f);
        for (int x = Math.round(edge - gap * .2f); x <= Math.round(edge + gap * .2f); x++) {
            int missed = 0;
            for (int i = 1; i <= Math.round(gap * 9); i++) {
                int y = start - direction * i;
                if (dark(gray, width, height, x, y)) {
                    missed = 0;
                    if (i > bestDistance) {
                        bestDistance = i;
                        bestX = x;
                        end = y;
                    }
                } else if (++missed > Math.round(gap * .14f)) break;
            }
        }
        return bestDistance < gap * 1.4f ? null : new Shaft(bestX, end);
    }

    private static boolean twoRails(byte[] gray, int width, int height, int x, float lower, float gap) {
        int top = Math.round(lower - gap * 1.30f), bottom = Math.round(lower + gap * .70f);
        int prior = 0, priorEnd = top - 1;
        for (int start = top; start <= bottom;) {
            if (!dark(gray, width, height, x, start)) {
                start++;
                continue;
            }
            int end = start + 1;
            while (end <= bottom && dark(gray, width, height, x, end)) end++;
            if (prior >= gap * .12f && prior <= gap * .83f
                    && end - start >= gap * .16f && end - start <= gap * .88f
                    && start - priorEnd >= gap * .09f && start - priorEnd <= gap * .43f
                    && Math.abs((start + end - 1) * .5f - lower) <= gap * .4f) return true;
            prior = end - start;
            priorEnd = end;
            start = end;
        }
        return false;
    }

    private static boolean dark(byte[] gray, int width, int height, int x, int y) {
        return x >= 0 && x < width && y >= 0 && y < height && (gray[y * width + x] & 255) < 155;
    }

    private static boolean printedSix(byte[] gray, int width, int height, Head[] heads,
            PlayingTechniqueDetector.Staff staff) {
        float gap = staff.gap();
        int left = Math.round(heads[1].x() + gap * .55f);
        int right = Math.round(heads[2].x() + gap * .28f);
        int top = Math.round(heads[0].y() - gap * 1.3f);
        int bottom = Math.round(heads[0].y() + gap * 1.07f);
        int reach = Math.round(gap * .88f);
        if (left - reach < 0 || right + reach >= width || right - left < gap
                || right - left > gap * 2.6f || top < 0 || bottom >= height) return false;
        int w = right - left + 1, h = bottom - top + 1;
        boolean[] staffRows = new boolean[h];
        for (int y = top; y <= bottom; y++) {
            float nearest = staff.bottom() + Math.round((y - staff.bottom()) / gap) * gap;
            if (Math.abs(y - nearest) > gap * .37f) continue;
            int a = 0, b = 0;
            for (int p = 1; p <= reach; p++) {
                if (dark(gray, width, height, left - p, y)) a++;
                if (dark(gray, width, height, right + p, y)) b++;
            }
            staffRows[y - top] = a >= reach * .71f && b >= reach * .71f;
        }
        int cut = -1, ruleRuns = 0;
        byte[] crop = new byte[w * h];
        for (int y = 0; y < h;) {
            if (!staffRows[y]) {
                System.arraycopy(gray, (y + top) * width + left, crop, y * w, w);
                y++;
                continue;
            }
            int end = y + 1;
            while (end < h && staffRows[end]) end++;
            if (y == 0 || end == h || end - y > gap * .26f) return false;
            for (int row = y; row < end; row++)
                for (int x = 0; x < w; x++)
                    crop[row * w + x] = (byte) (ruleRuns > 0
                                    && dark(gray, width, height, left + x, top + y - 1)
                                    && dark(gray, width, height, left + x, top + end) ? 0 : 255);
            if (ruleRuns++ == 0) cut = end;
            y = end;
        }
        if (ruleRuns != 2) return false;
        var pieces = RawNumeralComponents.captureLongWindow(crop, w, h, 0, cut, w - 1, h - 1);
        int found = 0;
        for (var component : pieces.components()) {
            int gw = component.right - component.left + 1;
            int gh = component.bottom - component.top + 1;
            if (component.left == 0 || component.right == w - 1 || component.bottom == h - 1
                    || gw < gap * .65f || gw > gap * 1.45f
                    || gh < gap || gh > gap * 1.75f || component.top > cut + 2
                    || component.bottom + top >= heads[2].y() - gap * .4f) continue;
            if (TupletSixGlyph.crossedItalicSix(crop, w, component.left, component.top, gw, gh))
                found++;
        }
        return found == 1;
    }

    static ParallelTripletClock.Clock clock(ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target.staffCount() != 2 || beats != 2 && beats != 1
                || target.tupletDivisor() != 6 && !bassQuarter(target)
                || notes.stream().noneMatch(n -> n.crossStaffBeam() && n.tupletDivisor() == 6))
            return null;
        var ordered = new ArrayList<>(notes);
        ordered.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        var anchors = ordered.stream().filter(CrossStaffSextuplets::bassQuarter).toList();
        if (anchors.isEmpty() || anchors.size() > 2 || anchors.size() > beats) return null;
        for (int beat = 0; beat < anchors.size(); beat++) {
            var anchor = anchors.get(beat);
            float limit = beat + 1 == anchors.size() ? 1 : anchors.get(beat + 1).positionInMeasure();
            var moving = ordered.stream().filter(n -> n.crossStaffBeam() && n.beamCount() == 2
                    && n.tupletDivisor() == 6 && n.tupletNormalNotes() == 4
                    && n.positionInMeasure() > anchor.positionInMeasure()
                    && n.positionInMeasure() < limit).toList();
            if (moving.size() != 5 || Math.abs(moving.get(0).leadingRestBeats() - SLOT) > .0001
                    || !target.equals(anchor) && !moving.contains(target)) continue;
            var attacks = new ArrayList<ParallelTripletClock.Attack>();
            attacks.add(new ParallelTripletClock.Attack(anchor, beat));
            for (int i = 0; i < moving.size(); i++)
                attacks.add(new ParallelTripletClock.Attack(moving.get(i), beat + (i + 1) * SLOT));
            return new ParallelTripletClock.Clock(List.of(), List.of(), SLOT, beats, attacks);
        }
        return null;
    }
}
