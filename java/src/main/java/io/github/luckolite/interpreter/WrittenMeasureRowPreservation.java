// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Preserves written measure rows and boundaries when the fitted geometry conflicts. */
final class WrittenMeasureRowPreservation {
    private WrittenMeasureRowPreservation() {}

    /** A partial split must not divide one independently complete written bar. */
    static List<MeasureRegion> preservePartialWrittenBars(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests,
            byte[] gray,
            int width,
            int height) {
        if (gray == null || gray.length != (long) width * height) return fitted;
        var result = new ArrayList<>(fitted);
        List<ScoreNoteEvent> clockNotes = null;
        List<ScoreRestEvent> clockRests = null;
        for (var anchor : raw) {
            var original =
                    raw.stream()
                            .filter(r -> sameRow(anchor, r))
                            .sorted(Comparator.comparingDouble(MeasureRegion::left))
                            .toList();
            if (original.size() < 3 || original.get(0) != anchor) continue;
            var proposed =
                    fitted.stream()
                            .filter(r -> sameRow(anchor, r))
                            .sorted(Comparator.comparingDouble(MeasureRegion::left))
                            .toList();
            if (proposed.size() <= original.size()
                    || original.stream().allMatch(r -> fragments(r, proposed).size() >= 2)
                    || Math.abs(proposed.get(0).left() - anchor.left()) > .006f
                    || Math.abs(
                                    proposed.get(proposed.size() - 1).right()
                                            - original.get(original.size() - 1).right())
                            > .006f) continue;
            var row =
                    new MeasureRegion(
                            anchor.left(),
                            original.get(original.size() - 1).right(),
                            anchor.top(),
                            anchor.bottom());
            boolean proved = true;
            for (int i = 1; i < original.size(); i++) {
                var a = original.get(i - 1);
                var b = original.get(i);
                float cut = (a.right() + b.left()) * .5f;
                if (b.left() <= a.right()
                        || b.left() - a.right() > .015f
                        || !PrintedMeasureBoundaryEvidence.printedBarline(row, cut, gray, width, height, true)) {
                    proved = false;
                    break;
                }
                boolean retained = false;
                for (int j = 1; j < proposed.size(); j++)
                    if (Math.abs((proposed.get(j - 1).right() + proposed.get(j).left()) * .5f - cut)
                            < .006f) retained = true;
                if (!retained) {
                    proved = false;
                    break;
                }
            }
            if (!proved) continue;
            // Acquire actual ratios before trusting a literal capacity. This validation
            // snapshot never replaces the caller's note/rest streams.
            if (clockNotes == null) {
                var rhythm =
                        TripletRhythmDetector.withRests(notes, rests, raw, gray, width, height);
                clockNotes = rhythm.notes();
                clockRests = rhythm.rests();
            }
            double capacity = Double.NaN;
            int witnesses = 0;
            for (var bar : original) {
                var pieces = fragments(bar, proposed);
                if (pieces.size() != 1 || !pieces.get(0).equals(bar)) continue;
                int measure = raw.indexOf(bar);
                boolean stableRests = sameLiteralRests(rests, clockRests, measure);
                double written = stableRests
                        ? PrintedMeasureRhythmGuard.literalWrittenCapacity(clockNotes, clockRests, measure) : Double.NaN;
                // A full-measure rest supplies no literal beat count. It neither proves
                // nor contradicts the written capacity established by the other bars.
                if (!Double.isFinite(written) && stableRests
                        && unmeasuredFullRest(clockNotes, clockRests, measure))
                    continue;
                if (!Double.isFinite(written)
                        || (Double.isFinite(capacity) && !PrintedMeasureRhythmGuard.same(capacity, written))) {
                    proved = false;
                    break;
                }
                capacity = written;
                witnesses++;
            }
            if (!proved || witnesses < 2) continue;
            for (var bar : original) {
                var pieces = fragments(bar, proposed);
                if (pieces.size() != 2
                        || Math.abs(pieces.get(0).left() - bar.left()) > .006f
                        || Math.abs(pieces.get(1).right() - bar.right()) > .006f
                        || pieces.get(1).left() <= pieces.get(0).right()
                        || pieces.get(1).left() - pieces.get(0).right() > .015f) continue;
                float cut = (pieces.get(0).right() + pieces.get(1).left()) * .5f;
                int measure = raw.indexOf(bar);
                if (PrintedMeasureBoundaryEvidence.printedBarline(bar, cut, gray, width, height, true)
                        || (PrintedMeasureBoundaryEvidence.printedBarline(bar, cut, gray, width, height)
                                && !cutThroughHead(clockNotes, measure, bar, cut, width, height))
                        || !sameLiteralRests(rests, clockRests, measure)
                        || !PrintedMeasureRhythmGuard.same(capacity, PrintedMeasureRhythmGuard.literalWrittenCapacity(clockNotes, clockRests, measure)))
                    continue;
                int at = result.indexOf(pieces.get(0));
                result.removeAll(pieces);
                result.add(at, bar);
            }
        }
        return List.copyOf(result);
    }

    private static boolean unmeasuredFullRest(
            List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests, int measure) {
        var here = rests.stream().filter(r -> r.measureIndex() == measure).toList();
        return here.size() == 1 && here.get(0).isFullMeasure()
                && notes.stream().noneMatch(n -> n.measureIndex() == measure);
    }

    private static boolean cutThroughHead(
            List<ScoreNoteEvent> notes, int measure, MeasureRegion bar, float cut, int width, int height) {
        float span = bar.right() - bar.left();
        float radius = Math.max(1f, (bar.bottom() - bar.top()) * height * (.2f / 8.2f)) / width;
        return notes.stream().anyMatch(n -> n.measureIndex() == measure
                && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && (n.articulations() & NoteOrnament.GRACE) == 0
                && Math.abs(bar.left() + n.positionInMeasure() * span - cut) <= radius);
    }

    private static boolean sameLiteralRests(
            List<ScoreRestEvent> source, List<ScoreRestEvent> clock, int measure) {
        return source.stream()
                .filter(r -> r.measureIndex() == measure)
                .toList()
                .equals(clock.stream().filter(r -> r.measureIndex() == measure).toList());
    }

    /** Count fitting cannot replace a fully proved printed row with unsupported interior cuts. */
    static List<MeasureRegion> preserveCountNeutralRows(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] gray,
            int width,
            int height) {
        if (gray == null || gray.length != (long) width * height) return fitted;
        var result = new ArrayList<>(fitted);
        for (var anchor : raw) {
            var original =
                    raw.stream()
                            .filter(r -> sameRow(anchor, r))
                            .sorted(Comparator.comparingDouble(MeasureRegion::left))
                            .toList();
            if (original.size() < 2 || original.get(0) != anchor) continue;
            var proposed =
                    result.stream()
                            .filter(r -> sameRow(anchor, r))
                            .sorted(Comparator.comparingDouble(MeasureRegion::left))
                            .toList();
            if (proposed.size() < original.size()
                    || Math.abs(proposed.get(0).left() - anchor.left()) > .006f
                    || Math.abs(
                                    proposed.get(proposed.size() - 1).right()
                                            - original.get(original.size() - 1).right())
                            > .006f) continue;
            // A row-wide count inflation must subdivide every original bar. One extra cut
            // may repair a genuinely missed separator and requires stronger evidence.
            if (proposed.size() > original.size()
                    && original.stream().anyMatch(r -> fragments(r, proposed).size() < 2)) continue;
            var row =
                    new MeasureRegion(
                            anchor.left(),
                            original.get(original.size() - 1).right(),
                            anchor.top(),
                            anchor.bottom());
            var cuts = new ArrayList<Float>();
            boolean verified = true;
            for (int i = 1; i < original.size(); i++) {
                var a = original.get(i - 1);
                var b = original.get(i);
                float cut = (a.right() + b.left()) * .5f;
                if (b.left() <= a.right()
                        || b.left() - a.right() > .015f
                        || !PrintedMeasureBoundaryEvidence.printedBarline(row, cut, gray, width, height, true)) {
                    verified = false;
                    break;
                }
                cuts.add(cut);
            }
            if (!verified) continue;
            boolean inferred = false;
            for (int i = 1; i < proposed.size(); i++) {
                var a = proposed.get(i - 1);
                var b = proposed.get(i);
                float cut = (a.right() + b.left()) * .5f;
                if (b.left() <= a.right() || b.left() - a.right() > .015f) {
                    verified = false;
                    break;
                }
                if (cuts.stream().noneMatch(c -> Math.abs(c - cut) < .006f)) {
                    if (PrintedMeasureBoundaryEvidence.printedBarline(row, cut, gray, width, height, true)) {
                        verified = false;
                        break;
                    }
                    inferred = true;
                }
            }
            if (!verified || !inferred) continue;
            int at = result.indexOf(proposed.get(0));
            result.removeAll(proposed);
            result.addAll(at, original);
        }
        return List.copyOf(result);
    }

    /** Keep a proven printed separator when count fitting only shifted a two-bar division. */
    static List<MeasureRegion> preserveShiftedBoundary(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] gray,
            int width,
            int height) {
        if (gray == null || gray.length != (long) width * height) return fitted;
        var result = new ArrayList<>(fitted);
        for (int i = 0; i + 1 < raw.size(); i++) {
            var a = raw.get(i);
            var b = raw.get(i + 1);
            if (!sameRow(a, b) || b.left() <= a.right() || b.left() - a.right() > .015f) continue;
            float cut = (a.right() + b.left()) * .5f;
            var joined = new MeasureRegion(a.left(), b.right(), a.top(), a.bottom());
            for (int j = 0; j + 1 < result.size(); j++) {
                var x = result.get(j);
                var y = result.get(j + 1);
                if (!sameRow(a, x)
                        || !sameRow(a, y)
                        || Math.abs(x.left() - a.left()) > .002f
                        || Math.abs(y.right() - b.right()) > .002f
                        || y.left() <= x.right()
                        || y.left() - x.right() > .015f) continue;
                float inferred = (x.right() + y.left()) * .5f;
                if (Math.abs(inferred - cut) < .012f
                        || !PrintedMeasureBoundaryEvidence.printedBarline(joined, cut, gray, width, height, true)
                        || PrintedMeasureBoundaryEvidence.printedBarline(joined, inferred, gray, width, height, true)) continue;
                result.set(j, a);
                result.set(j + 1, b);
            }
        }
        return List.copyOf(result);
    }

    /** A sole printed full-measure rest contradicts density-inferred final-row subdivisions. */
    static List<MeasureRegion> preserveFinalRestRow(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            byte[] labels,
            byte[] gray,
            int width,
            int height) {
        if (raw.isEmpty()
                || gray == null
                || labels == null
                || gray.length != (long) width * height
                || labels.length != gray.length) return fitted;
        MeasureRegion last = raw.get(raw.size() - 1);
        if (raw.stream().filter(r -> sameRow(last, r)).count() != 1) return fitted;
        var pieces = fragments(last, fitted);
        if (pieces.size() < 2
                || Math.abs(pieces.get(0).left() - last.left()) > .006f
                || Math.abs(pieces.get(pieces.size() - 1).right() - last.right()) > .006f)
            return fitted;
        for (int i = 1; i < pieces.size(); i++) {
            var a = pieces.get(i - 1);
            var b = pieces.get(i);
            // Expanded multi-rests repeat geometry and must retain every logical bar.
            if (b.left() < a.right()
                    || b.left() - a.right() > .015f
                    || PrintedMeasureBoundaryEvidence.printedBarline(last, (a.right() + b.left()) * .5f, gray, width, height))
                return fitted;
        }
        var score = OmrScoreInterpreter.analyze(labels, gray, width, height, List.of(last));
        if (!score.notes().isEmpty() || score.rests().size() != 1) return fitted;
        var rest = score.rests().get(0);
        if (!rest.isFullMeasure()
                || rest.staffCount() != 1
                || rest.positionInMeasure() < .25f
                || rest.positionInMeasure() > .75f) return fitted;
        List<MeasureRegion> result = new ArrayList<>();
        boolean added = false;
        for (var region : fitted) {
            if (!pieces.contains(region)) result.add(region);
            else if (!added) {
                result.add(last);
                added = true;
            }
        }
        return List.copyOf(result);
    }

    /** Ledger lines below a staff can resemble a short, overlapping second system. */
    static List<MeasureRegion> rejectOverlappingRows(List<MeasureRegion> regions) {
        return regions.stream()
                .filter(
                        candidate -> {
                            float height = candidate.bottom() - candidate.top();
                            if (height <= 0) return true;
                            var upper =
                                    regions.stream()
                                            .filter(
                                                    other ->
                                                            other.top() < candidate.top() - .01f
                                                                    && Math.min(
                                                                                            other
                                                                                                    .bottom(),
                                                                                            candidate
                                                                                                    .bottom())
                                                                                    - candidate
                                                                                            .top()
                                                                            > .2f
                                                                                    * Math.min(
                                                                                            height,
                                                                                            other
                                                                                                            .bottom()
                                                                                                    - other
                                                                                                            .top()))
                                            .toList();
                            long crossedSeparators =
                                    upper.stream()
                                            .filter(
                                                    other ->
                                                            other.right() > candidate.left() + .01f
                                                                    && other.right()
                                                                            < candidate.right()
                                                                                    - .01f)
                                            .map(MeasureRegion::right)
                                            .distinct()
                                            .count();
                            return crossedSeparators < 2;
                        })
                .toList();
    }

    /** A short, note-bearing opening bar must not be merged to match later row counts. */
    static List<MeasureRegion> preserveWrittenOpening(
            List<MeasureRegion> raw, List<MeasureRegion> fitted, List<ScoreNoteEvent> notes) {
        var pieces = mergedOpening(raw, fitted);
        if (pieces.isEmpty()
                || notes.stream().noneMatch(n -> n.measureIndex() == 0 && n.compactOpening()))
            return fitted;
        List<MeasureRegion> result = new ArrayList<>(pieces);
        result.addAll(fitted.subList(1, fitted.size()));
        return List.copyOf(result);
    }

    static List<MeasureRegion> mergedOpening(
            List<MeasureRegion> raw, List<MeasureRegion> fitted) {
        if (raw.size() < 2 || fitted.isEmpty()) return List.of();
        var combined = fitted.get(0);
        if (!sameRow(raw.get(0), combined)
                || combined.left() > raw.get(0).left() + .006f
                || combined.left() < raw.get(0).left() - .02f) return List.of();
        List<MeasureRegion> pieces = new ArrayList<>();
        for (var region : raw) {
            if (!sameRow(region, combined) || region.right() > combined.right() + .006f) break;
            pieces.add(region);
        }
        if (pieces.size() < 2
                || Math.abs(pieces.get(pieces.size() - 1).right() - combined.right()) > .006f)
            return List.of();
        return pieces;
    }

    static List<MeasureRegion> alignPrintedSeparators(
            List<MeasureRegion> raw,
            List<MeasureRegion> fitted,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height) {
        if (gray == null || gray.length != width * height) return fitted;
        List<MeasureRegion> result = new ArrayList<>(fitted);
        for (int index = 0; index < raw.size(); index++) {
            final int measure = index;
            // On a grand staff, a barline crosses the empty space between staves.
            // A single-staff note stem can be just as tall as its measure region.
            boolean singleStaff =
                    notes.stream()
                                    .filter(n -> n.measureIndex() == measure)
                                    .map(ScoreNoteEvent::staffIndex)
                                    .distinct()
                                    .count()
                            < 2;
            var region = raw.get(index);
            var pieces = fragments(region, result);
            if (pieces.size() != 2
                    || Math.abs(pieces.get(0).left() - region.left()) > .006f
                    || Math.abs(pieces.get(1).right() - region.right()) > .006f) continue;
            if (singleStaff) {
                Float verified =
                        PrintedVoiceMeasureCut.resolve(region, notes, measure, gray, width, height);
                if (verified != null) {
                    float spacing = Math.min(.004f, (region.right() - region.left()) * .04f);
                    int at = result.indexOf(pieces.get(0));
                    result.set(
                            at,
                            new MeasureRegion(
                                    region.left(),
                                    verified - spacing * .5f,
                                    region.top(),
                                    region.bottom()));
                    result.set(
                            at + 1,
                            new MeasureRegion(
                                    verified + spacing * .5f,
                                    region.right(),
                                    region.top(),
                                    region.bottom()));
                }
                continue;
            }
            int top = Math.max(0, Math.round(region.top() * height));
            int bottom = Math.min(height - 1, Math.round(region.bottom() * height));
            float span = region.right() - region.left();
            int left = Math.max(0, Math.round((region.left() + span * .15f) * width));
            int right = Math.min(width - 1, Math.round((region.right() - span * .15f) * width));
            float inferred = (pieces.get(0).right() + pieces.get(1).left()) * .5f * width;
            int best = -1;
            double bestScore = 0;
            for (int x = left; x <= right; x++) {
                int ink = 0;
                for (int y = top; y <= bottom; y++) if ((gray[y * width + x] & 255) < 180) ink++;
                if (ink <= (bottom - top + 1) * .55f) continue;
                double score = ink - Math.abs(x - inferred) * .02;
                if (score > bestScore) {
                    best = x;
                    bestScore = score;
                }
            }
            if (best < 0) continue;
            float cut = best / (float) width, gap = Math.min(.004f, span * .04f);
            int at = result.indexOf(pieces.get(0));
            result.set(
                    at,
                    new MeasureRegion(region.left(), cut - gap / 2, region.top(), region.bottom()));
            result.set(
                    at + 1,
                    new MeasureRegion(
                            cut + gap / 2, region.right(), region.top(), region.bottom()));
        }
        return List.copyOf(result);
    }

    static boolean sameRow(MeasureRegion a, MeasureRegion b) {
        return Math.abs(a.top() - b.top()) < .006f && Math.abs(a.bottom() - b.bottom()) < .006f;
    }

    static List<MeasureRegion> fragments(MeasureRegion region, List<MeasureRegion> fitted) {
        return fitted.stream()
                .filter(
                        part ->
                                sameRow(region, part)
                                        && part.left() >= region.left() - .006f
                                        && part.right() <= region.right() + .006f)
                .sorted(Comparator.comparingDouble(MeasureRegion::left))
                .collect(java.util.stream.Collectors.toList());
    }
}
