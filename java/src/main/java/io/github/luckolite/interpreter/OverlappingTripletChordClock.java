// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import java.util.stream.IntStream;

/** Closes a written bar when two printed triplet brackets meet at one proved shared stem. */
final class OverlappingTripletChordClock {
    private static final List<Integer> BRIDGES = List.of(1, 3, 3, 3);
    private static final int CORE = 145;

    private OverlappingTripletChordClock() {}

    static ScorePageInterpretation restore(ScorePageInterpretation score, ScoreMeterChange inherited,
            byte[] gray, byte[] raw, int width, int height) {
        if (gray == null || raw == null || gray == raw || gray.length != (long) width * height
                || raw.length != gray.length) return score;
        var notes = score.notes();
        var beams = score.beamSource();
        if (notes.size() != beams.noteOrigins().size()) return score;
        var rows = new ArrayList<List<Integer>>();
        var rests = new ArrayList<List<ScoreRestEvent>>();
        for (int i = 0; i < score.measures().size(); i++) {
            rows.add(new ArrayList<>());
            rests.add(new ArrayList<>());
        }
        for (int i = 0; i < notes.size(); i++) rows.get(notes.get(i).measureIndex()).add(i);
        for (var rest : score.rests()) rests.get(rest.measureIndex()).add(rest);
        var meter = inherited;
        int meterIndex = 0;
        ArrayList<ScoreNoteEvent> repaired = null;
        var supersededObservations = new HashSet<Integer>();
        for (int i = 0; i < rows.size(); i++) {
            while (meterIndex < score.meterChanges().size()
                    && score.meterChanges().get(meterIndex).measureIndex() <= i)
                meter = score.meterChanges().get(meterIndex++);
            var bar = score.measures().get(i);
            if (rows.get(i).size() != 10 || rests.get(i).size() != 3 || bar.cadenceQuarterBeats() != 0
                    || meter != null && (meter.numerator() != 4 || meter.denominator() != 4)) continue;
            var owners = rows.get(i);
            owners.sort(Comparator.comparingDouble(owner -> notes.get(owner).positionInMeasure()));
            var row = owners.stream().map(notes::get).toList();
            if (row.get(4).pageY() < row.get(5).pageY()) {
                Collections.swap(owners, 4, 5);
                row = owners.stream().map(notes::get).toList();
            }
            rests.get(i).sort(Comparator.comparingDouble(ScoreRestEvent::positionInMeasure));
            if (!closesBar(row, rests.get(i))) continue;
            float gap = (bar.bottom() - bar.top()) * height / 8.2f;
            // The measure rectangle and the staff rails can quantize to different rows.
            if (!provesGeometry(raw, gray, width, height, bar, row, gap)
                    && !provesGeometry(raw, gray, width, height, bar, row, gap - .25f)) continue;
            var updated = rejoin(beams, owners.subList(4, 10));
            if (updated == beams || updated.equals(beams)
                    && row.get(5).beamCount() == 1 && row.get(5).tupletDivisor() == 3
                    && row.subList(6, 10).stream().allMatch(n -> n.tupletDivisor() == 1))
                continue;
            beams = updated;
            if (repaired == null) repaired = new ArrayList<>(notes);
            int upper = owners.get(5);
            if (row.get(5).beamCount() != 1) supersededObservations.add(upper);
            repaired.set(upper, row.get(5).withBeamAndStem(1, 1).withTupletRatio(3, 2));
            for (int j = 6; j < 10; j++)
                repaired.set(owners.get(j), row.get(j).withTupletRatio(1, 1));
        }
        return repaired == null ? score : score.withNotes(repaired,
                IntStream.range(0, notes.size()).boxed().toList()).withBeamSource(beams)
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(supersededObservations));
    }

    private static boolean closesBar(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        if (notes.stream().anyMatch(n -> n.kind() != ScoreNoteEvent.Kind.PITCHED
                || n.staffIndex() != 0 || n.staffCount() != 1 || n.stemDirection() != 1
                || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.augmentationDots() != 0
                || n.unbeamedDurationBeats() != 0 || n.leadingRestBeats() != 0
                || n.tiedFromPrevious() || n.boundaryTies() != 0 || n.crossStaffBeam()
                || n.octaveShift() != notes.get(0).octaveShift()
                || (n.articulations() & NoteOrnament.GRACE) != 0)) return false;
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            boolean knownTriplet = i == 0 || i == 1 || i == 3 || i == 4;
            if ((i < 5 && n.beamCount() != 1) || (i >= 6 && n.beamCount() != 2)
                    || i == 5 && (n.beamCount() < 1 || n.beamCount() > 2)
                    || i < 5 && n.tupletDivisor() != (knownTriplet ? 3 : 1)
                    || n.tupletDivisor() == 3 && n.tupletNormalNotes() != 2
                    || n.tupletDivisor() != 1 && n.tupletDivisor() != 3) return false;
        }
        // The first two numbered groups and the intervening straight pair already own three beats.
        int[] between = {0, 2, 3};
        for (int i = 0; i < rests.size(); i++) {
            var r = rests.get(i);
            int index = between[i];
            double duration = i == 1 ? .5 : 1. / 3.;
            if (r.kind() != ScoreRestEvent.Kind.LITERAL || r.staffIndex() != 0 || r.staffCount() != 1
                    || Math.abs(r.durationBeats() - duration) > 1e-5
                    || r.positionInMeasure() <= notes.get(index).positionInMeasure()
                    || r.positionInMeasure() >= notes.get(index + 1).positionInMeasure()
                    || Math.abs(notes.get(index).followingRestBeats() - duration) > 1e-5) return false;
        }
        return notes.subList(4, 10).stream().allMatch(n -> n.followingRestBeats() == 0);
    }

    static boolean provesGeometry(byte[] raw, byte[] gray, int w, int h,
            MeasureRegion bar, List<ScoreNoteEvent> row, float gap) {
        if (gap < 10 || gap > 25) return false;
        var source = proof(raw, w, h, bar, row, gap);
        var prepared = proof(gray, w, h, bar, row, gap);
        return source != null && prepared != null && Arrays.equals(source.secondary(), prepared.secondary())
                && Math.abs(source.axis().y() - prepared.axis().y()) <= gap * .20f
                && Math.abs(source.axis().slope() - prepared.axis().slope()) <= .045f;
    }

    private record Axis(int x, float y, float slope) {
        int at(int col) { return Math.round(y + (col - x) * slope); }
    }

    private record Evidence(Axis axis, int[] secondary) {}

    private static Evidence proof(byte[] ink, int w, int h, MeasureRegion bar,
            List<ScoreNoteEvent> row, float gap) {
        float[] x = new float[6], y = new float[6];
        for (int i = 0; i < 6; i++) {
            var n = row.get(i + 4);
            x[i] = headX(bar, n, w);
            y[i] = n.pageY() * h;
        }
        if (Math.abs(x[1] - x[0]) > gap * .25f || y[0] - y[1] < gap * 1.5f
                || y[0] - y[1] > gap * 3.7f) return null;
        for (int i = 2; i < x.length; i++) {
            float span = x[i] - x[i - 1];
            if (span < gap * 1.4f || span > gap * 3.1f) return null;
        }
        if (bar.right() * w - x[5] < gap * .95f
                || !closingBarline(ink, w, h, bar, gap)) return null;
        var budget = new PrintedBeamShafts.Budget(460_000);
        var shafts = new ArrayList<PrintedBeamShafts.Shaft>();
        for (int i = 0; i < x.length; i++) {
            var found = PrintedBeamShafts.at(ink, w, h, x[i], y[i], gap, budget);
            if (found.size() != 1 || found.get(0).direction() != -1) return null;
            shafts.add(found.get(0));
        }
        var chord = shafts.get(0);
        var upper = shafts.get(1);
        if (budget.refused() || chord.left() > upper.right() || upper.left() > chord.right()
                || Math.abs(chord.endY() - upper.endY()) > gap * .18f
                || !PrintedTripletBracket.witnesses(ink, w, h, headX(bar, row.get(3), w),
                        x[0], chord.endY(), gap)
                || !PrintedTripletBracket.witnesses(ink, w, h, x[0], x[5], chord.endY(), gap))
            return null;

        int[] centers = {mid(chord), mid(shafts.get(2)), mid(shafts.get(3)),
                mid(shafts.get(4)), mid(shafts.get(5))};
        float slope = (shafts.get(2).endY() - chord.endY()) / (float)(centers[1] - centers[0]);
        int inset = Math.max(3, Math.round(gap * .18f));
        Axis best = null;
        int bestCore = 0;
        for (int step = -2; step <= 2; step++) {
            float angle = slope + step * .022f;
            if (Math.abs(angle) > .34f) continue;
            for (int lift = Math.round(gap * .14f); lift <= gap * .44f; lift++) {
                var axis = new Axis(centers[0], chord.endY() + lift, angle);
                int strength = 0;
                for (int c = 0; c < 4; c++) {
                    int first = centers[c] + inset, last = centers[c + 1] - inset;
                    int core = coverage(ink, w, h, axis, first, last, 0, false, gap);
                    if (core < (last - first + 1) * .92f) {
                        strength = 0;
                        break;
                    }
                    strength += core;
                }
                if (strength > bestCore) {
                    best = axis;
                    bestCore = strength;
                }
            }
        }
        if (best == null) return null;
        int[] second = new int[4];
        for (int c = 0; c < second.length; c++) {
            int first = centers[c] + inset, last = centers[c + 1] - inset;
            boolean higher = secondary(ink, w, h, best, first, last, -1, gap);
            boolean lower = secondary(ink, w, h, best, first, last, 1, gap);
            if (!higher && !lower && c + 1 == second.length) {
                // Secondary can cross above the primary at a shaft. Its outside tip then
                // provides a better reference than the narrow seam near the main ribbon.
                var a = shafts.get(4);
                var b = shafts.get(5);
                float floor = bar.bottom() * h - 2.1f * gap;
                var track = StaffPitchTrack.forPrintedSlurs(ink, w, h, floor - 4 * gap, floor, gap);
                higher = track != null && best.at(mid(a)) - a.endY() > gap * .42f
                        && best.at(mid(b)) - b.endY() > gap * .42f
                        && WrappedEighthTriplets.matchesExactlyTwoBeamRails(ink, w, h, a, b, gap, track);
            }
            if (c == 0 ? higher || lower : higher == lower) return null;
            second[c] = higher ? -1 : lower ? 1 : 0;
        }
        return new Evidence(best, second);
    }

    private static boolean closingBarline(byte[] ink, int w, int h, MeasureRegion bar, float gap) {
        int left = Math.round(bar.right() * w - .15f * gap);
        int right = Math.round(bar.right() * w + .95f * gap);
        int bottom = Math.round(bar.bottom() * h - 2.1f * gap);
        int top = Math.round(bottom - 4 * gap);
        if (top < 0 || bottom >= h || left < 0 || right >= w) return false;
        int consecutive = 0;
        for (int x = left; x <= right; x++) {
            int inkRows = 0;
            for (int y = top; y <= bottom; y++) if (dark(ink, w, x, y)) inkRows++;
            consecutive = inkRows >= (bottom - top + 1) * .85f ? consecutive + 1 : 0;
            if (consecutive >= 2) return true;
        }
        return false;
    }

    private static boolean secondary(byte[] ink, int w, int h, Axis primary, int left, int right,
            int side, float gap) {
        for (int d = Math.round(gap * .55f); d <= gap * 1.24f; d++)
            if (coverage(ink, w, h, primary, left, right, d * side, true, gap)
                    >= (right - left + 1) * .73f) return true;
        return false;
    }

    private static int coverage(byte[] ink, int w, int h, Axis line, int left, int right,
            int offset, boolean seam, float gap) {
        int covered = 0;
        int side = Integer.signum(offset);
        int inset = Math.max(2, Math.round(gap * .14f));
        int core = Math.max(1, Math.round(gap * .1f));
        for (int x = left; x <= right; x++) {
            int main = line.at(x), row = main + offset;
            if (row - core < 0 || row + core >= h || !dark(ink, w, x, row)
                    || !dark(ink, w, x, row - core) || !dark(ink, w, x, row + core))
                continue;
            if (seam) {
                boolean paper = false;
                for (int d = inset; d <= Math.abs(offset) - inset; d++)
                    if ((ink[(main + d * side) * w + x] & 255) >= 169) {
                        paper = true;
                        break;
                    }
                if (!paper) continue;
            }
            covered++;
        }
        return covered;
    }

    private static float headX(MeasureRegion bar, ScoreNoteEvent note, int width) {
        return (bar.left() + (bar.right() - bar.left()) * note.positionInMeasure()) * width;
    }

    private static int mid(PrintedBeamShafts.Shaft shaft) { return (shaft.left() + shaft.right()) / 2; }

    private static boolean dark(byte[] ink, int width, int x, int y) {
        return (ink[y * width + x] & 255) < CORE;
    }

    private static ScoreBeamSource rejoin(ScoreBeamSource source, List<Integer> owners) {
        var origins = owners.stream().map(source.noteOrigins()::get).toList();
        if (origins.stream().anyMatch(Optional::isEmpty)) return source;
        var anchors = origins.stream().map(Optional::orElseThrow).toList();
        var set = new HashSet<>(anchors);
        if (set.size() != anchors.size() || anchors.stream().anyMatch(a -> a.pageIndex() != anchors.get(0).pageIndex())
                || source.detachedColumns().stream().anyMatch(c -> c.members().stream().anyMatch(set::contains)))
            return source;
        var columns = new ArrayList<ScoreBeamSource.Column>();
        columns.add(new ScoreBeamSource.Column(anchors.subList(0, 2)));
        for (int i = 2; i < anchors.size(); i++)
            columns.add(new ScoreBeamSource.Column(List.of(anchors.get(i))));
        var groups = new ArrayList<>(source.groups());
        var prior = groups.stream().filter(g -> g.columns().stream()
                .anyMatch(c -> c.members().stream().anyMatch(set::contains))).toList();
        if (prior.isEmpty() || prior.stream().anyMatch(g -> !g.hooks().isEmpty()
                || g.tupletMark() != null || g.columns().stream().anyMatch(c -> !columns.contains(c)))) return source;
        int insert = groups.indexOf(prior.get(0));
        groups.removeAll(prior);
        groups.add(insert, new ScoreBeamSource.Group(prior.get(0).id(), columns, BRIDGES, List.of()));
        return new ScoreBeamSource(groups, source.detachedColumns(), source.noteOrigins());
    }
}
