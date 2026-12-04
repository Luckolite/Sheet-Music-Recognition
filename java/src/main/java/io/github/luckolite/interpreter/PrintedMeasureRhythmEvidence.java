// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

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

    /** Number OCR may propose a missing row, but text in a footer is not a staff. */
    static List<MeasureRegion> rejectUnprintedRows(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            Set<Float> rejectedAnchorTops) {
        if (raw.isEmpty()
                || labels == null
                || gray == null
                || labels.length != width * height
                || gray.length != width * height) return fitted;
        List<MeasureRegion> result = new ArrayList<>();
        List<RawStaffLineDetector.StaffLines> printedStaffs = null;
        for (var region : fitted) {
            float top = region.top(), bottom = region.bottom();
            float middle = (top + bottom) * .5f;
            MeasureRegion above = null, below = null;
            boolean overlaps = false, observedRow = false;
            for (var observed : raw) {
                overlaps |= observed.top() <= bottom && observed.bottom() >= top;
                if (observed.top() <= middle && observed.bottom() >= middle) {
                    observedRow = true;
                    break;
                }
                if (observed.bottom() < middle
                        && (above == null || observed.bottom() > above.bottom())) above = observed;
                if (observed.top() > middle && (below == null || observed.top() < below.top()))
                    below = observed;
            }
            if (overlaps) {
                if (observedRow || above == null || below == null) {
                    result.add(region);
                    continue;
                }
                float gapTop = Math.max(top, above.bottom());
                float gapBottom = Math.min(bottom, below.top());
                if (2 * (gapBottom - gapTop) < bottom - top) {
                    result.add(region);
                    continue;
                }
                if (printedStaffs == null)
                    printedStaffs = RawStaffLineDetector.detect(gray, width, height);
                if (!ownsPrintedStaff(above, printedStaffs, height)
                        || !ownsPrintedStaff(below, printedStaffs, height)
                        || ownsPrintedStaff(region, printedStaffs, height)) {
                    result.add(region);
                    continue;
                }
                // An OCR row in the gap cannot borrow staff pixels from a neighboring measure.
                top = gapTop;
                bottom = gapBottom;
            }
            int left = Math.max(0, Math.round(region.left() * width));
            int right = Math.min(width, Math.round(region.right() * width));
            if (hasStaffInk(
                    labels,
                    gray,
                    width,
                    left,
                    right,
                    Math.max(0, Math.round(top * height)),
                    Math.min(height, Math.round(bottom * height)))) {
                result.add(region);
            } else if (PrintedMeasureRhythmGuard.RECORD_REJECTED_OCR_ROW_ANCHORS && overlaps) {
                // MeasureNumberReconciler places a generated row at the anchor's exact top.
                rejectedAnchorTops.add(region.top());
            }
        }
        return List.copyOf(result);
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

    static List<MeasureRegion> collapseRestoredStemCuts(
            List<MeasureRegion> restored, List<MeasureRegion> fitted,
            byte[] labels, byte[] gray, int width, int height) {
        if (restored.size() == fitted.size() || labels == null || labels.length != gray.length)
            return List.copyOf(restored);
        var result = new ArrayList<MeasureRegion>();
        for (int from = 0; from < restored.size();) {
            var first = restored.get(from);
            int end = from + 1;
            while (end < restored.size() && WrittenMeasureRowPreservation.sameRow(first, restored.get(end))) end++;
            long excess = end - from - fitted.stream().filter(region -> WrittenMeasureRowPreservation.sameRow(first, region)).count();
            var left = first;
            for (int i = from + 1; i < end; i++) {
                var right = restored.get(i);
                if (excess > 0 && ownedStemCut(left, right, labels, gray, width, height)) {
                    left = new MeasureRegion(left.left(), right.right(), Math.min(left.top(), right.top()),
                            Math.max(left.bottom(), right.bottom()));
                    excess--;
                } else {
                    result.add(left);
                    left = right;
                }
            }
            result.add(left);
            from = end;
        }
        return List.copyOf(result);
    }

    private static boolean ownedStemCut(MeasureRegion left, MeasureRegion right, byte[] labels,
            byte[] gray, int width, int height) {
        float gap = (left.bottom() - left.top()) * height / 8.2f;
        int first = Math.round(left.right() * width), last = Math.round(right.left() * width);
        int cut = (first + last) / 2;
        if (gap < 8 || gap > 28 || first < 0 || last >= width || last <= first || last - first > gap * 1.4f
                || left.cadenceQuarterBeats() != 0 || right.cadenceQuarterBeats() != 0) return false;
        float hint = left.bottom() * height - 2.05f * gap;
        var rules = PrintedDirectionStaff.printedRules(gray, width, height, cut + 2 * gap, hint, gap);
        if (rules == null) rules = PrintedDirectionStaff.printedRules(gray, width, height, cut - 2 * gap, hint, gap);
        if (rules == null) rules = PrintedDirectionStaff.printedRules(gray, width, height, cut - 4 * gap, hint, gap);
        if (rules == null) return false;

        gap = rules[1];
        int top = Math.round(rules[0] - 4 * gap), bottom = Math.round(rules[0]);
        if (top < 0 || bottom >= height) return false;
        int reach = Math.round(gap * 1.5f);
        int headLeft = width, headRight = -1, headTop = height, headBottom = -1, pixels = 0;
        for (int y = Math.max(0, top - reach); y <= Math.min(height - 1, bottom + reach); y++) {
            for (int x = Math.max(0, cut - reach); x <= Math.min(width - 1, cut + reach); x++) {
                if (labels[y * width + x] != OmrMeasurePostProcessor.NOTEHEAD) continue;
                headLeft = Math.min(headLeft, x);
                headRight = Math.max(headRight, x);
                headTop = Math.min(headTop, y);
                headBottom = Math.max(headBottom, y);
                pixels++;
            }
        }
        if (pixels < .22f * gap * gap || headRight - headLeft + 1 < .65f * gap
                || headRight - headLeft + 1 > 1.65f * gap || headBottom - headTop + 1 > 1.45f * gap)
            return false;
        var shafts = PrintedBeamShafts.at(gray, width, height, (headLeft + headRight) * .5f,
                (headTop + headBottom) * .5f, gap, new PrintedBeamShafts.Budget(100_000));
        if (shafts.size() != 1) return false;
        var shaft = shafts.get(0);
        int tolerance = Math.max(1, Math.round(gap * .16f));
        if (shaft.right() < first || shaft.left() > last || shaft.right() < headLeft - 1
                || shaft.left() > headRight + 1 || shaft.startY() < headTop
                || shaft.startY() > headBottom || Math.abs((shaft.left() + shaft.right()) * .5f - cut)
                        > gap * .45f) return false;
        // A separate, unowned vertical rule still controls the boundary.
        for (int x = first; x <= last; x++) {
            if (x >= shaft.left() - tolerance && x <= shaft.right() + tolerance) continue;
            // The wider rule probe can report the halo of this same shaft.
            int dark = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) < 180) dark++;
            if (dark >= (bottom - top + 1) * .72f
                    && OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap)) return false;
        }
        return true;
    }

    static boolean printedBarlineNearCut(
            MeasureRegion region, float cut, byte[] gray, int width, int height) {
        float estimatedGap = (region.bottom() - region.top()) * height / 8.2f;
        if (estimatedGap < 6) return false;
        float radius = estimatedGap * 8 / width;
        float left = Math.max(region.left(), cut - radius);
        float right = Math.min(region.right(), cut + radius);
        if (left == region.left() && right == region.right()
                || (cut - left) * width < estimatedGap * 5
                || (right - cut) * width < estimatedGap * 5) return false;
        var local = new MeasureRegion(left, right, region.top(), region.bottom());
        return PrintedMeasureBoundaryEvidence.printedBarline(local, cut, gray, width, height, true);
    }

}
