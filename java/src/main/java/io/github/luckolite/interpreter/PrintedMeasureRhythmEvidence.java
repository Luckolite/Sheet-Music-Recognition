// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Matches literal written timing and staff ink used to preserve measure boundaries. */
abstract class PrintedMeasureRhythmEvidence {
    static final class Span {
        final double beats;
        final int groups;
        final boolean allBeamed;

        Span(double beats, int groups, boolean allBeamed) {
            this.beats = beats;
            this.groups = groups;
            this.allBeamed = allBeamed;
        }
    }

    /** Literal evidence only: no meter fill, multi-rest placeholders or mixed clocks. */
    static double literalWrittenCapacity(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, int measure) {
        var all = notes.stream().filter(n -> n.measureIndex() == measure).toList();
        var metrical =
                all.stream()
                        .filter(n -> (n.articulations() & NoteOrnament.GRACE) == 0)
                        .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                        .toList();
        if (metrical.isEmpty()) return Double.NaN;
        var first = metrical.get(0);
        int direction = first.stemDirection();
        boolean whole = metrical.size() == 1 && first.beamCount() == 0
                && first.unbeamedDurationBeats() == ScoreNoteEvent.DURATION_WHOLE
                && first.augmentationDots() == 0 && first.visualSize() == ScoreNoteEvent.VisualSize.FULL;
        boolean mixedDirections = false;
        for (var n : all) {
            if (n.staffCount() != 1
                    || n.staffIndex() != 0
                    || n.crossStaffBeam()
                    || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.tupletDivisor() != 1
                    || n.tupletNormalNotes() != 1
                    || !Float.isFinite(n.positionInMeasure())) return Double.NaN;
            if ((n.articulations() & NoteOrnament.GRACE) != 0) {
                if (n.leadingRestBeats() != 0 || n.followingRestBeats() != 0) return Double.NaN;
            } else {
                if ((!whole && n.stemDirection() == 0)
                        || n.beamCount() < 0
                        || (n.beamCount() == 0 && !(n.unbeamedDurationBeats() > 0))) return Double.NaN;
                mixedDirections |= n.stemDirection() != direction;
            }
        }
        var spans = spans(metrical, measure);
        if (spans.size() != 1 || !Double.isFinite(spans.get(0).beats)) return Double.NaN;
        double pitched = 0;
        for (int start = 0; start < metrical.size(); ) {
            double duration = ScoreNoteTiming.writtenDurationBeats(metrical.get(start));
            if (!Double.isFinite(duration) || duration <= 0) return Double.NaN;
            int end = start + 1;
            while (end < metrical.size()
                    && metrical.get(end).positionInMeasure()
                                    - metrical.get(start).positionInMeasure()
                            <= .018f) {
                if (!same(duration, ScoreNoteTiming.writtenDurationBeats(metrical.get(end))))
                    return Double.NaN;
                end++;
            }
            // Opposed directions across separate attacks still describe one written line.
            // Simultaneous opposed voices do not establish a single measure capacity.
            if (mixedDirections && end - start > 1) return Double.NaN;
            pitched += duration;
            start = end;
        }
        double literal = 0;
        int restGroups = 0;
        for (var rest : rests)
            if (rest.measureIndex() == measure) {
                if (rest.isFullMeasure()
                        || rest.staffCount() != 1
                        || rest.staffIndex() != 0
                        || !Double.isFinite(rest.durationBeats())
                        || rest.durationBeats() <= 0
                        || !Float.isFinite(rest.positionInMeasure())) return Double.NaN;
                literal += rest.durationBeats();
                restGroups++;
            }
        var span = spans.get(0);
        if (mixedDirections && restGroups != 0) return Double.NaN;
        return (span.groups + restGroups >= 2 || (whole && restGroups == 0))
                && same(span.beats, pitched + literal) ? span.beats : Double.NaN;
    }

    static boolean ownsPrintedStaff(
            MeasureRegion region, List<RawStaffLineDetector.StaffLines> staffs, int height) {
        for (var staff : staffs) {
            float middle = (staff.top() + staff.bottom()) * .5f;
            if (middle >= region.top() * height && middle <= region.bottom() * height) return true;
        }
        return false;
    }

    static boolean hasStaffInk(
            byte[] labels, byte[] gray, int width, int left, int right, int top, int bottom) {
        int w = right - left, h = bottom - top, staff = 0;
        if (w <= 0 || h <= 0) return false;
        byte[] crop = new byte[w * h];
        for (int y = top; y < bottom; y++)
            for (int x = left; x < right; x++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.STAFF) staff++;
                crop[(y - top) * w + x - left] = gray[at];
            }
        return staff >= w * 2 || !RawStaffLineDetector.detect(crop, w, h).isEmpty();
    }

    static boolean same(double a, double b) {
        return Math.abs(a - b) < .01;
    }

    static List<Span> spans(List<ScoreNoteEvent> notes, int measure) {
        List<Span> result = new ArrayList<>();
        var lanes =
                notes.stream()
                        .filter(n -> n.measureIndex() == measure)
                        .map(n -> n.staffCount() * 16 + n.staffIndex())
                        .distinct()
                        .collect(java.util.stream.Collectors.toList());
        for (int lane : lanes) {
            var voice =
                    notes.stream()
                            .filter(
                                    n ->
                                            n.measureIndex() == measure
                                                    && n.staffCount() * 16 + n.staffIndex() == lane)
                            .sorted(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure))
                            .collect(java.util.stream.Collectors.toList());
            double beats = 0;
            int groups = 0;
            boolean beamed = true, valid = true;
            for (int start = 0; start < voice.size(); ) {
                int end = start;
                double duration = 0, rest = 0, leading = 0;
                while (end < voice.size()
                        && voice.get(end).positionInMeasure() - voice.get(start).positionInMeasure()
                                <= .018f) {
                    var note = voice.get(end++);
                    double written = ScoreNoteTiming.writtenDurationBeats(note);
                    if (!Double.isFinite(written)
                            || (note.articulations() & NoteOrnament.GRACE) != 0) valid = false;
                    duration = Math.max(duration, written);
                    rest = Math.max(rest, note.followingRestBeats());
                    leading = Math.max(leading, note.leadingRestBeats());
                    beamed &= note.beamCount() > 0 && rest == 0 && leading == 0;
                }
                beats += duration + rest + (groups == 0 ? leading : 0);
                groups++;
                start = end;
            }
            if (valid) result.add(new Span(beats, groups, beamed));
        }
        return result;
    }
}
