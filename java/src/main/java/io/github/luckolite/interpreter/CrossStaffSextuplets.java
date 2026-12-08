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
        var literal = numberedGroups(notes, rests, measures, meters, staffs, gray, width, height);
        return continueUpperSix(literal, measures, staffs, gray, width, height);
    }

    private static TripletRhythmDetector.Rhythm numberedGroups(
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
        var continued = new ArrayList<Group>();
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
                boolean mayContinue = numerals.size() == 1 && numerals.get(0).measure() < m
                        && sameSystem(measures.get(m - 1), bar);
                if (rest < 0 && !mayContinue) continue;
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
                boolean rails = printedRails(gray, width, height, heads, gap, 3.1f);
                if (rest >= 0 && rails) {
                    if (printedSix(gray, width, height, heads, staff)) numerals.add(group);
                }
                if (!mayContinue) continue;
                if (rest >= 0 && rails) {
                    continued.add(group.withSustain(sharedQuarter(notes, ordered, moving.get(0),
                            gray, width, height, heads[0], gap)));
                    continue;
                }
                if (!sameSystem(measures.get(m - 1), bar)
                        || !rails && !printedRails(gray, width, height, heads, gap, 3.1f, true))
                    continue;
                var exemplar = numerals.get(0);
                var recovered = repeatedRest(gray, width, height, gap, bar, m, left,
                        rests.get(exemplar.rest()), measures.get(exemplar.measure()), heads[0].x());
                if (recovered != null) {
                    int previousRest = nearbyShortRest(rests, m, left);
                    if (previousRest >= -1)
                        continued.add(new Group(m, beat, previousRest, moving,
                                new RestRecovery(recovered, restBulbAlias(notes, ordered, bar,
                                        recovered, gray, width, height, gap)),
                                sharedQuarter(notes, ordered, moving.get(0),
                                        gray, width, height, heads[0], gap)));
                }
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
                var closed = continued.stream().filter(g -> g.measure() == candidate).toList();
                if (closed.size() != 2 || closed.get(0).beat() != 0 || closed.get(1).beat() != 1
                        || notes.get(closed.get(0).moving().get(4)).positionInMeasure() >= .5f
                        || notes.get(closed.get(1).moving().get(0)).positionInMeasure() <= .5f) break;
                qualified.addAll(closed);
            }
        }
        return mark(notes, rests, qualified);
    }

    /**
     * An all-upper printed sextuplet can introduce the next written beat figures.
     * Two adjacent bars must close through separate lower quarter pulses and literal
     * upper rests before any unnumbered sixteenth is assigned the shorter slot.
     */
    private static TripletRhythmDetector.Rhythm continueUpperSix(
            TripletRhythmDetector.Rhythm rhythm, List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        var notes = rhythm.notes();
        var rests = rhythm.rests();
        if (gray == null || gray.length != (long) width * height || measures.size() < 3
                || notes.stream().noneMatch(CrossStaffSextuplets::upperSix)) return rhythm;
        var bars = new ArrayList<List<Integer>>(measures.size());
        for (int i = 0; i < measures.size(); i++) bars.add(new ArrayList<>());
        for (int i = 0; i < notes.size(); i++) {
            int bar = notes.get(i).measureIndex();
            if (bar >= 0 && bar < bars.size()) bars.get(bar).add(i);
        }
        for (var bar : bars)
            bar.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        var accepted = new ArrayList<Group>();
        for (int m = 0; m + 2 < bars.size(); m++) {
            var upper = bars.get(m).stream().map(notes::get).filter(n -> n.staffIndex() == 0).toList();
            if (upper.size() < 6 || upper.stream().filter(CrossStaffSextuplets::upperSix).count() != 6
                    || !upper.subList(upper.size() - 6, upper.size()).stream().allMatch(CrossStaffSextuplets::upperSix)
                    || !sameSystem(measures.get(m), measures.get(m + 1))
                    || !sameSystem(measures.get(m + 1), measures.get(m + 2))) continue;
            var repeated = closedTwoPulses(m + 1, false, bars.get(m + 1), notes, rests,
                    measures.get(m + 1), staffs, gray, width, height);
            if (repeated.size() != 2) continue;
            var ending = closedTwoPulses(m + 2, true, bars.get(m + 2), notes, rests,
                    measures.get(m + 2), staffs, gray, width, height);
            if (ending.size() != 1) continue;
            accepted.addAll(repeated);
            accepted.addAll(ending);
            m += 2;
        }
        return accepted.isEmpty() ? rhythm : mark(notes, rests, accepted);
    }

    private static List<Group> closedTwoPulses(int m, boolean ending, List<Integer> ordered,
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, MeasureRegion bar,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        var bass = ordered.stream().filter(i -> bassQuarter(notes.get(i))).toList();
        if (bass.size() < 2 || bass.size() > (ending ? 3 : 2)) return List.of();
        float first = notes.get(bass.get(0)).positionInMeasure();
        float second = notes.get(bass.get(1)).positionInMeasure();
        if (first > .20f || second < .45f || second > .80f
                || bass.size() == 3 && Math.abs(notes.get(bass.get(2)).positionInMeasure() - second) > .012f)
            return List.of();
        var barRests = rests.stream().filter(r -> r.measureIndex() == m).toList();
        if (barRests.size() != 2 || ending && barRests.stream().noneMatch(r ->
                r.kind() == ScoreRestEvent.Kind.LITERAL && r.staffCount() == 2 && r.staffIndex() == 0
                        && r.durationBeats() == 1 && Math.abs(r.positionInMeasure() - second) <= .025f))
            return List.of();
        if (ordered.size() != bass.size() + (ending ? 5 : 10)) return List.of();
        var groups = new ArrayList<Group>(2);
        for (int beat = 0; beat < (ending ? 1 : 2); beat++) {
            float left = beat == 0 ? first : second, right = beat == 0 ? second : 1f;
            int rest = openingRest(rests, m, left);
            if (rest < 0) return List.of();
            var moving = ordered.stream().filter(i -> {
                var n = notes.get(i);
                return n.positionInMeasure() > left + .025f && n.positionInMeasure() < right - .014f
                        && n.staffCount() == 2 && plainSixteenth(n);
            }).toList();
            if (moving.size() != 5) return List.of();
            var heads = new Head[5];
            for (int i = 0; i < heads.length; i++) {
                var n = notes.get(moving.get(i));
                if (n.staffIndex() != (i < 3 ? 0 : 1) || n.stemDirection() != (i < 3 ? -1 : 1))
                    return List.of();
                heads[i] = new Head((bar.left() + n.positionInMeasure()
                        * (bar.right() - bar.left())) * width, n.pageY() * height);
            }
            var staff = staffAt(staffs, bar, heads[1].y(), height);
            if (staff == null || !printedRails(gray, width, height, heads, staff.gap(), 3.45f))
                return List.of();
            groups.add(new Group(m, beat, rest, moving));
        }
        return groups;
    }

    private static boolean upperSix(ScoreNoteEvent n) {
        return n.staffCount() == 2 && n.staffIndex() == 0 && n.stemDirection() == -1
                && n.kind() == ScoreNoteEvent.Kind.PITCHED && !n.crossStaffBeam()
                && n.beamCount() == 2 && n.tupletDivisor() == 6 && n.tupletNormalNotes() == 4;
    }

    private static boolean sameSystem(MeasureRegion prior, MeasureRegion next) {
        return next.left() > prior.left() && next.top() < prior.bottom()
                && next.bottom() > prior.top() && Math.abs(next.left() - prior.right()) < .035f;
    }

    private static TripletRhythmDetector.Rhythm mark(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, List<Group> qualified) {
        var marked = new ArrayList<>(notes);
        var scaled = new ArrayList<>(rests);
        var restAliases = new java.util.BitSet();
        for (var group : qualified) {
            var recovery = group.recoveredRest();
            var rest = recovery == null ? rests.get(group.rest()) : recovery.rest();
            if (recovery != null && recovery.noteAlias() >= 0) restAliases.set(recovery.noteAlias());
            var sextupletRest = new ScoreRestEvent(rest.measureIndex(), rest.positionInMeasure(),
                    rest.pageY(), rest.pageHeight(), rest.staffIndex(), rest.staffCount(), SLOT);
            if (group.rest() >= 0) scaled.set(group.rest(), sextupletRest);
            else scaled.add(sextupletRest);
            if (group.sustain() >= 0) {
                var sustain = notes.get(group.sustain());
                marked.set(group.sustain(), sustain.withStemDirection(1).withTupletRatio(6, 4)
                        .withLeadingRest((float) SLOT));
            }
            for (int j = 0; j < 5; j++) {
                int index = group.moving().get(j);
                var note = notes.get(index).withTupletRatio(6, 4).withCrossStaffBeam()
                        .withStemDirection(j < 3 ? -1 : 1);
                if (j == 0) note = note.withLeadingRest((float) SLOT);
                marked.set(index, note);
            }
        }
        for (int i = restAliases.length() - 1; i >= 0; i = restAliases.previousSetBit(i - 1))
            marked.remove(i);
        if (scaled.size() != rests.size())
            scaled.sort(Comparator.comparingInt(ScoreRestEvent::measureIndex)
                    .thenComparingDouble(ScoreRestEvent::positionInMeasure)
                    .thenComparingInt(ScoreRestEvent::staffIndex));
        return new TripletRhythmDetector.Rhythm(List.copyOf(marked), List.copyOf(scaled));
    }

    private record Group(
            int measure, int beat, int rest, List<Integer> moving,
            RestRecovery recoveredRest, int sustain) {
        Group(int measure, int beat, int rest, List<Integer> moving) {
            this(measure, beat, rest, moving, null, -1);
        }

        Group withSustain(int index) {
            return new Group(measure, beat, rest, moving, recoveredRest, index);
        }
    }
    private record RestRecovery(ScoreRestEvent rest, int noteAlias) {}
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

    private static int nearbyShortRest(List<ScoreRestEvent> rests, int bar, float position) {
        int owner = -1;
        for (int i = 0; i < rests.size(); i++) {
            var r = rests.get(i);
            if (r.measureIndex() == bar && r.staffCount() == 2 && r.staffIndex() == 0
                    && r.kind() == ScoreRestEvent.Kind.LITERAL
                    && (r.durationBeats() == .25 || r.durationBeats() == .5)
                    && Math.abs(r.positionInMeasure() - position) <= .03f) {
                if (owner >= 0) return -2;
                owner = i;
            }
        }
        return owner;
    }

    /** Match both bulbs and the tail against the already proved same-system numbered rest. */
    static ScoreRestEvent repeatedRest(byte[] gray, int width, int height, float gap,
            MeasureRegion bar, int measure, float pulse, ScoreRestEvent reference,
            MeasureRegion source, float firstHeadX) {
        int radius = Math.round(gap);
        if (radius < 6 || radius > 48) return null;
        int sourceX = Math.round((source.left()
                + reference.positionInMeasure() * (source.right() - source.left())) * width);
        int sourceY = Math.round(reference.pageY() * height);
        int pulseX = Math.round((bar.left() + pulse * (bar.right() - bar.left())) * width);
        int minX = pulseX - Math.round(.65f * gap);
        int maxX = Math.min(pulseX + Math.round(.50f * gap), Math.round(firstHeadX) - radius);
        int reachY = Math.round(.85f * gap);
        if (sourceX - 2 * radius < 0 || sourceX + 2 * radius >= width
                || minX - 2 * radius < 0 || maxX + 2 * radius >= width
                || sourceY - reachY - 2 * radius < 0 || sourceY + reachY + 2 * radius >= height)
            return null;
        var sourceMask = new boolean[4 * radius + 1];
        for (int dy = -2 * radius; dy <= 2 * radius; dy++)
            sourceMask[dy + 2 * radius] = ruleRow(gray, width, height, sourceX, sourceY + dy, radius);
        double best = .84;
        int bestX = -1, bestY = -1;
        for (int y = sourceY - reachY; y <= sourceY + reachY; y++)
            for (int x = minX; x <= maxX; x++) {
                int upperTotal = 0, upperBoth = 0, lowerTotal = 0, lowerBoth = 0;
                for (int dy = -2 * radius; dy <= 2 * radius; dy++) {
                    if (sourceMask[dy + 2 * radius]
                            || ruleRow(gray, width, height, x, y + dy, radius)) continue;
                    for (int dx = -radius; dx <= radius; dx++) {
                        boolean a = dark(gray, width, height, sourceX + dx, sourceY + dy);
                        boolean b = dark(gray, width, height, x + dx, y + dy);
                        int both = a && b ? 2 : 0;
                        int total = (a ? 1 : 0) + (b ? 1 : 0);
                        if (dy < 0) {
                            upperTotal += total;
                            upperBoth += both;
                        } else {
                            lowerTotal += total;
                            lowerBoth += both;
                        }
                    }
                }
                if (upperTotal == 0 || lowerTotal == 0
                        || upperBoth < upperTotal * .76 || lowerBoth < lowerTotal * .76) continue;
                double agreement = (upperBoth + lowerBoth) / (double) (upperTotal + lowerTotal);
                if (agreement > best) {
                    best = agreement;
                    bestX = x;
                    bestY = y;
                }
            }
        if (bestX < 0) return null;
        float position = (bestX / (float) width - bar.left()) / (bar.right() - bar.left());
        return new ScoreRestEvent(measure, position, bestY / (float) height, reference.pageHeight(),
                0, 2, SLOT);
    }

    private static boolean ruleRow(byte[] gray, int width, int height, int x, int y, int radius) {
        int left = 0, right = 0;
        for (int dx = radius + 1; dx <= 2 * radius; dx++) {
            if (dark(gray, width, height, x - dx, y)) left++;
            if (dark(gray, width, height, x + dx, y)) right++;
        }
        return left >= radius * .84f && right >= radius * .84f;
    }

    /** The upper bulb of a proved rest can be segmented as an unstemmed eighth-note head. */
    static int restBulbAlias(List<ScoreNoteEvent> notes, List<Integer> ordered, MeasureRegion bar,
            ScoreRestEvent rest, byte[] gray, int width, int height, float gap) {
        float span = (bar.right() - bar.left()) * width;
        float left = bar.left() * width;
        float rx = left + rest.positionInMeasure() * span;
        float ry = rest.pageY() * height;
        int owner = -1;
        for (int index : ordered) {
            var note = notes.get(index);
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.staffIndex() != rest.staffIndex()
                    || note.staffCount() != rest.staffCount() || note.beamCount() != 1
                    || note.stemDirection() != 0 || note.unbeamedDurationBeats() != 0
                    || note.augmentationDots() != 0 || note.tupletDivisor() != 1
                    || note.crossStaffBeam() || note.tiedFromPrevious() || note.boundaryTies() != 0
                    || note.articulations() != 0) continue;
            float x = left + note.positionInMeasure() * span, y = note.pageY() * height;
            float dx = (x - rx) / gap, dy = (y - ry) / gap;
            if (dx < -.65f || dx > .25f || dy < -1.65f || dy > -.65f
                    || !dark(gray, width, height, Math.round(x), Math.round(y))) continue;
            var head = new Head(x, y);
            if (shaft(gray, width, height, head, gap, -1) != null
                    || shaft(gray, width, height, head, gap, 1) != null) continue;
            if (owner >= 0) return -1;
            owner = index;
        }
        return owner;
    }

    private static int sharedQuarter(List<ScoreNoteEvent> notes, List<Integer> ordered, int first,
            byte[] gray, int width, int height, Head head, float gap) {
        var moving = notes.get(first);
        int owner = -1;
        for (int index : ordered) {
            var n = notes.get(index);
            if (!sameHeadQuarter(n, moving) || n.tupletDivisor() != 1) continue;
            if (owner >= 0) return -1;
            owner = index;
        }
        if (owner < 0) return -1;
        var up = shaft(gray, width, height, head, gap, 1);
        return up != null && (head.y() - up.cap()) / gap >= 1.9f
                && (head.y() - up.cap()) / gap <= 5f ? owner : -1;
    }

    private static boolean sameHeadQuarter(ScoreNoteEvent quarter, ScoreNoteEvent moving) {
        return quarter.kind() == ScoreNoteEvent.Kind.PITCHED && quarter.staffIndex() == 0
                && quarter.staffCount() == 2 && quarter.beamCount() == 0
                && quarter.unbeamedDurationBeats() == 1 && quarter.augmentationDots() == 0
                && !quarter.crossStaffBeam() && (quarter.articulations() & NoteOrnament.GRACE) == 0
                && quarter.positionInMeasure() == moving.positionInMeasure()
                && quarter.pageY() == moving.pageY()
                && quarter.diatonicPitchIdentity() == moving.diatonicPitchIdentity();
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

    private static boolean printedRails(byte[] gray, int width, int height, Head[] heads, float gap, float maximumSpacing) {
        return printedRails(gray, width, height, heads, gap, maximumSpacing, false);
    }

    private static boolean printedRails(byte[] gray, int width, int height, Head[] heads,
            float gap, float maximumSpacing, boolean continuation) {
        if (gap < 6 || gap > 48 || heads[3].y() - heads[2].y() < gap * 4) return false;
        var shafts = new Shaft[5];
        for (int i = 0; i < shafts.length; i++) {
            shafts[i] = shaft(gray, width, height, heads[i], gap, i < 3 ? -1 : 1);
            if (shafts[i] == null || i > 0 && (shafts[i].x() - shafts[i - 1].x() < gap * 1.4
                    || shafts[i].x() - shafts[i - 1].x() > gap * maximumSpacing)) return false;
        }
        float slope = (shafts[2].cap() - shafts[0].cap()) / (float) (shafts[2].x() - shafts[0].x());
        if (Math.abs(slope) < .14 || Math.abs(slope) > .40
                || Math.abs(shafts[1].cap() - cap(shafts[0], shafts[1].x(), slope)) > gap * .23)
            return false;
        for (int i = 3; i <= 4; i++) {
            float separation = cap(shafts[0], shafts[i].x(), slope) - shafts[i].cap();
            if (separation < gap * .93 || separation > gap * 1.57) return false;
        }
        return connectedTwoRails(gray, width, height, shafts, slope, gap, continuation);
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
        return connectedTwoRails(gray, width, height, shafts, slope, gap, false);
    }

    private static boolean connectedTwoRails(byte[] gray, int width, int height, Shaft[] shafts,
            float slope, float gap, boolean continuation) {
        boolean weakSpan = false;
        for (int i = 1; i < shafts.length; i++) {
            int hits = 0;
            for (int sample = 2; sample <= 8; sample++) {
                int x = Math.round(shafts[i - 1].x()
                        + (shafts[i].x() - shafts[i - 1].x()) * sample / 10f);
                if (twoRails(gray, width, height, x, cap(shafts[0], x, slope) - gap * .26f,
                        gap, continuation ? 1 : gap * .09f))
                    hits++;
            }
            if (hits >= 5) continue;
            // One span may have a partially filled white channel. The two complete
            // centerlines are still required through all spans.
            if (!continuation || weakSpan || hits < 3) return false;
            weakSpan = true;
        }
        // Both selected bands must have a continuous dark path between the outer shafts.
        int first = shafts[0].x(), last = shafts[shafts.length - 1].x();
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

    private static boolean twoRails(byte[] gray, int width, int height, int x,
            float lower, float gap, float minimumWhite) {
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
                    && start - priorEnd >= minimumWhite && start - priorEnd <= gap * .43f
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

    /**
     * Unnumbered continuation groups are recorded only after optical two-pulse closure.
     * Apply those local lengths without emitting a time-signature change.
     */
    static void applyWrittenSpans(ScorePageInterpretation score, float[] beats) {
        if (beats.length < 3 || !score.meterChanges().isEmpty()
                || score.notes().stream().noneMatch(CrossStaffSextuplets::upperSix)
                || score.notes().stream().noneMatch(CrossStaffSextuplets::crossedSix)) return;
        var notes = new ArrayList<List<ScoreNoteEvent>>(beats.length);
        var rests = new ArrayList<List<ScoreRestEvent>>(beats.length);
        for (int i = 0; i < beats.length; i++) {
            notes.add(new ArrayList<>());
            rests.add(new ArrayList<>());
        }
        for (var note : score.notes())
            if (note.measureIndex() >= 0 && note.measureIndex() < beats.length)
                notes.get(note.measureIndex()).add(note);
        for (var rest : score.rests())
            if (rest.measureIndex() >= 0 && rest.measureIndex() < beats.length)
                rests.get(rest.measureIndex()).add(rest);
        for (int i = 0; i + 2 < beats.length; i++) {
            if (notes.get(i).stream().filter(CrossStaffSextuplets::upperSix).count() != 6
                    || !sameSystem(score.measures().get(i), score.measures().get(i + 1))
                    || !sameSystem(score.measures().get(i + 1), score.measures().get(i + 2))
                    || !hasWrittenClosure(notes.get(i + 1), rests.get(i + 1), false)
                    || !hasWrittenClosure(notes.get(i + 2), rests.get(i + 2), true)) continue;
            if (beats[i + 1] >= 2) beats[i + 1] = 2;
            if (beats[i + 2] >= 2) beats[i + 2] = 2;
            if (beats[i] >= 2 && openingClock(notes.get(i), 2) != null
                    && rests.get(i).size() == 1 && rests.get(i).get(0).kind() == ScoreRestEvent.Kind.LITERAL)
                beats[i] = 2;
            i += 2;
        }
    }

    private static boolean hasWrittenClosure(List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, boolean ending) {
        int groups = ending ? 1 : 2;
        return rests.size() == 2 && rests.stream().filter(r -> r.kind() == ScoreRestEvent.Kind.LITERAL
                        && r.staffIndex() == 0 && r.staffCount() == 2
                        && Math.abs(r.durationBeats() - SLOT) < .0001).count() == groups
                && (!ending || rests.stream().anyMatch(r -> r.kind() == ScoreRestEvent.Kind.LITERAL
                        && r.staffIndex() == 0 && r.staffCount() == 2 && r.durationBeats() == 1))
                && notes.stream().filter(CrossStaffSextuplets::crossedSix).count() == 5 * groups
                && notes.stream().filter(CrossStaffSextuplets::bassQuarter).count() == notes.size() - 5 * groups;
    }

    private static boolean crossedSix(ScoreNoteEvent n) {
        return n.crossStaffBeam() && n.beamCount() == 2
                && n.tupletDivisor() == 6 && n.tupletNormalNotes() == 4;
    }

    private static ParallelTripletClock.Clock openingClock(List<ScoreNoteEvent> notes, double beats) {
        if (beats != 2 || notes.size() != 12 || notes.stream().noneMatch(CrossStaffSextuplets::upperSix))
            return null;
        var upper = notes.stream().filter(n -> n.staffIndex() == 0)
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        var lower = notes.stream().filter(n -> n.staffIndex() == 1 && n.staffCount() == 2
                        && n.kind() == ScoreNoteEvent.Kind.PITCHED && !n.crossStaffBeam())
                .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).toList();
        if (upper.size() != 9 || lower.size() != 3
                || Math.abs(upper.get(0).leadingRestBeats() - .25f) > .0001f
                || !upper.subList(0, 3).stream().allMatch(CrossStaffSextuplets::plainSixteenth)
                || !upper.subList(3, 9).stream().allMatch(CrossStaffSextuplets::upperSix)
                || lower.get(0).positionInMeasure() > .20f
                || lower.get(1).positionInMeasure() - lower.get(0).positionInMeasure() > .012f
                || lower.get(2).positionInMeasure() < upper.get(4).positionInMeasure()
                || ScoreNoteTiming.writtenDurationBeats(lower.get(0)) != 1.5
                || ScoreNoteTiming.writtenDurationBeats(lower.get(1)) != 1.5
                || ScoreNoteTiming.writtenDurationBeats(lower.get(2)) != .5) return null;
        var attacks = new ArrayList<ParallelTripletClock.Attack>(notes.size());
        for (int i = 0; i < upper.size(); i++)
            attacks.add(new ParallelTripletClock.Attack(upper.get(i), i < 3 ? (i + 1) * .25 : 1 + (i - 3) * SLOT));
        for (int i = 0; i < lower.size(); i++)
            attacks.add(new ParallelTripletClock.Attack(lower.get(i), i < 2 ? 0 : 1.5));
        return new ParallelTripletClock.Clock(List.of(), List.of(), SLOT, beats, attacks);
    }
    static ParallelTripletClock.Clock clock(ScoreNoteEvent target, List<ScoreNoteEvent> notes, double beats) {
        if (target.staffCount() != 2) return null;
        var opening = openingClock(notes, beats);
        if (opening != null) return opening;
        if (beats != 2 && beats != 1
                || target.tupletDivisor() != 6 && !bassQuarter(target)
                || notes.stream().noneMatch(n -> n.crossStaffBeam() && n.tupletDivisor() == 6))
            return null;
        var ordered = new ArrayList<>(notes);
        ordered.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        var anchors = ordered.stream().filter(CrossStaffSextuplets::bassQuarter).toList();
        var lastChordNote = beats == 2 && anchors.size() == 3
                && anchors.get(2).positionInMeasure() - anchors.get(1).positionInMeasure() <= .012f
                ? anchors.get(2) : null;
        if (lastChordNote != null) anchors = anchors.subList(0, 2);
        if (anchors.isEmpty() || anchors.size() > 2 || anchors.size() > beats) return null;
        for (int beat = 0; beat < anchors.size(); beat++) {
            var anchor = anchors.get(beat);
            float limit = beat + 1 == anchors.size() ? 1 : anchors.get(beat + 1).positionInMeasure();
            var moving = ordered.stream().filter(n -> n.crossStaffBeam() && n.beamCount() == 2
                    && n.tupletDivisor() == 6 && n.tupletNormalNotes() == 4
                    && n.positionInMeasure() > anchor.positionInMeasure()
                    && n.positionInMeasure() < limit).toList();
            if (beat == 1 && lastChordNote != null && moving.isEmpty()
                    && (target.equals(anchor) || target.equals(lastChordNote))
                    && ordered.stream().filter(CrossStaffSextuplets::crossedSix).count() == 5) {
                return new ParallelTripletClock.Clock(List.of(), List.of(), SLOT, beats, List.of(
                        new ParallelTripletClock.Attack(anchor, 1),
                        new ParallelTripletClock.Attack(lastChordNote, 1)));
            }
            if (moving.size() != 5 || Math.abs(moving.get(0).leadingRestBeats() - SLOT) > .0001) continue;
            boolean sustainedFirst = target.tupletDivisor() == 6 && target.tupletNormalNotes() == 4
                    && target.stemDirection() == 1
                    && Math.abs(target.leadingRestBeats() - SLOT) < .0001
                    && sameHeadQuarter(target, moving.get(0));
            if (!sustainedFirst && !target.equals(anchor) && !moving.contains(target)) continue;
            var attacks = new ArrayList<ParallelTripletClock.Attack>();
            attacks.add(new ParallelTripletClock.Attack(anchor, beat));
            if (sustainedFirst) attacks.add(new ParallelTripletClock.Attack(target, beat + SLOT));
            for (int i = 0; i < moving.size(); i++)
                attacks.add(new ParallelTripletClock.Attack(moving.get(i), beat + (i + 1) * SLOT));
            return new ParallelTripletClock.Clock(List.of(), List.of(), SLOT, beats, attacks);
        }
        return null;
    }
}
