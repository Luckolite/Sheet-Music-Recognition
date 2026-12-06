// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Reads paired thin returning arcs above four downstem attacks when prepared staff tracking fails. */
final class PairedBeamQuartetSlurs {
    private static final int SAMPLES = 19;
    private static final int WINDOW_BUDGET = 24;
    private record Trace(PrintedSlurContours.Bow bow, int strength) {}

    private PairedBeamQuartetSlurs() {}

    static <T extends PrintedSlurOwners.Location> ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<T> heads, List<PlayingTechniqueDetector.Staff> staffs,
            PrintedSlurFrames.Result<?> prior, byte[] original, byte[] prepared, int width, int height,
            Set<PrintedSlurOwners.Tie> ties, boolean geometryOnly) {
        if (original == null || original == prepared || original.length != (long) width * height
                || prepared.length != original.length || prior.unprovedStaffSlots().stream().noneMatch(slot -> {
                    var staff = staffs.get(slot);
                    return staff.count() == 2 && staff.index() == 0;
                })) return source;
        var spans = new ArrayList<>(source.spans());
        var candidates = new ArrayList<>(source.candidates());
        var notes = score.notes();
        int windows = WINDOW_BUDGET, accepted = 0;
        for (var frame : PrintedSlurFrames.prepare(original, width, height, staffs, notes, heads).frames()) {
            var lane = frame.heads().stream().sorted(Comparator.comparingDouble(PrintedSlurOwners.Location::x)).toList();
            for (int i = 0; i + 3 < lane.size(); i++) {
                var group = lane.subList(i, i + 4);
                var a = group.get(0);
                var b = group.get(3);
                float gap = frame.track().at((a.x() + b.x()) * .5f)[1];
                if (!quartet(group, notes, prior, gap)
                        || ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                        || occupied(spans, page, a.owner(), b.owner())
                        || occupied(candidates, page, a.owner(), b.owner())) continue;
                if (windows-- == 0) break;
                var raw = read(original, width, height, a, b, gap);
                Trace ready = raw == null ? null : read(prepared, width, height, a, b, gap);
                if (ready == null || !agrees(raw.bow(), ready.bow(), gap)) continue;
                String id = "printed-page-" + page + "-upper-quartet-" + a.owner() + "-" + b.owner();
                var originalOwner = PrintedSlurOwners.bindPixelCells(
                        id, page, raw.bow(), lane, original, width, height, frame.track());
                var preparedOwner = PrintedSlurOwners.bindPixelCells(
                        id, page, ready.bow(), lane, prepared, width, height, frame.track());
                if (!matches(originalOwner, a, b) || !matches(preparedOwner, a, b)) continue;
                var span = originalOwner.span().orElseThrow();
                (geometryOnly ? candidates : spans).add(span);
                accepted++;
                i += 3;
            }
            if (windows <= 0) break;
        }
        return accepted == 0 ? source
                : ScoreSlurSource.capture(spans, candidates, List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean quartet(List<? extends PrintedSlurOwners.Location> group, List<ScoreNoteEvent> notes,
            PrintedSlurFrames.Result<?> prior, float gap) {
        var first = group.get(0);
        var last = group.get(3);
        float span = last.x() - first.x(), stride = span / 3;
        if (first.staffCount() != 2 || first.staffIndex() != 0 || gap < 10 || gap > 26
                || span < gap * 5.2f || span > gap * 8.1f) return false;
        int measure = notes.get(first.owner()).measureIndex(), down = 0;
        for (int i = 0; i < group.size(); i++) {
            var h = group.get(i);
            var n = notes.get(h.owner());
            if (!prior.unboundOwners().contains(h.owner()) || h.grace()
                    || h.staffIndex() != first.staffIndex() || h.staffCount() != first.staffCount()
                    || n.measureIndex() != measure || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.crossStaffBeam()
                    || n.tiedFromPrevious() || n.stemDirection() > 0 || n.staffStep() < 3
                    || n.beamCount() < 1 || n.beamCount() > 2 || n.augmentationDots() != 0
                    || n.tupletDivisor() != 1 || i > 0 && Math.abs(h.x() - group.get(i - 1).x() - stride) > stride * .23f)
                return false;
            if (n.stemDirection() < 0) down++;
        }
        return down >= 3 && Math.abs(first.y() - last.y()) <= gap * .42f;
    }

    /** Fit each plane to a smooth returning contour using real local contrast on both shoulders. */
    private static Trace read(byte[] ink, int width, int height, PrintedSlurOwners.Location first,
            PrintedSlurOwners.Location last, float gap) {
        int top = Math.round(Math.min(first.y(), last.y()) - gap * 3.8f);
        int bottom = Math.round(Math.max(first.y(), last.y()) - gap * .55f);
        int flank = Math.max(3, Math.round(gap * .23f));
        if (top < flank + 3 || bottom + flank + 3 >= height) return null;
        int count = SAMPLES - 2;
        int[] xs = new int[count];
        int[][] strength = new int[count][bottom - top + 1];
        int[][] rows = new int[count][bottom - top + 1];
        for (int i = 0; i < count; i++) {
            float t = (i + 1f) / (SAMPLES - 1);
            int x = Math.round(first.x() + t * (last.x() - first.x()));
            if (x < 0 || x >= width) return null;
            xs[i] = x;
            for (int y = top; y <= bottom; y++) {
                int best = 0, at = y;
                for (int shift = -2; shift <= 2; shift++) {
                    int row = y + shift;
                    int core = ink[row * width + x] & 255;
                    if (core > 169) continue;
                    int above = ((ink[(row - flank) * width + x] & 255)
                            + (ink[(row - flank - 1) * width + x] & 255)) / 2;
                    int below = ((ink[(row + flank) * width + x] & 255)
                            + (ink[(row + flank + 1) * width + x] & 255)) / 2;
                    int gain = Math.max(above, below) - core;
                    if (gain < 28) continue;
                    int score = Math.min(gain, 86) - Math.max(core - 147, 0) / 2 - Math.abs(shift) * 4;
                    if (score > best) {
                        best = score;
                        at = row;
                    }
                }
                strength[i][y - top] = best;
                rows[i][y - top] = at;
            }
        }
        Trace best = null;
        int[] path = new int[count];
        int step = Math.max(1, Math.round(gap * .10f));
        int low = Math.round(gap * .90f), high = Math.round(gap * 1.9f);
        for (int a = low; a <= high; a += step)
            for (int b = low; b <= high; b += step)
                for (int bend = Math.round(gap * .81f); bend <= gap * 1.66f; bend += step) {
                    int hits = 0, score = 0, squaredError = 0;
                    for (int i = 0; i < count; i++) {
                        path[i] = 0;
                        float t = (i + 1f) / (SAMPLES - 1);
                        int y = Math.round((first.y() - a) * (1 - t) + (last.y() - b) * t - 4 * bend * t * (1 - t));
                        if (y < top || y > bottom) continue;
                        int gain = strength[i][y - top];
                        if (gain >= 25) {
                            hits++;
                            score += gain;
                            path[i] = rows[i][y - top];
                            int error = path[i] - y;
                            squaredError += error * error;
                        }
                    }
                    if (hits < count - 1 || score < 60 * count || path[0] == 0 || path[count - 1] == 0
                            || best != null && score <= best.strength()) continue;
                    var points = new ArrayList<PrintedSlurContours.Point>();
                    for (int i = 0; i < count; i++) if (path[i] != 0)
                        points.add(new PrintedSlurContours.Point(xs[i], path[i]));
                    float residual = (float) Math.sqrt(squaredError / (double) hits) / gap;
                    best = new Trace(new PrintedSlurContours.Bow(points, true, bend / gap, residual), score);
                }
        return best;
    }

    private static boolean agrees(PrintedSlurContours.Bow raw, PrintedSlurContours.Bow ready, float gap) {
        int points = 0;
        for (var a : raw.points())
            for (var b : ready.points())
                if (a.x() == b.x() && Math.abs(a.y() - b.y()) <= gap * .18f) points++;
        return points >= SAMPLES - 4 && Math.abs(raw.start().y() - ready.start().y()) <= gap * .18f
                && Math.abs(raw.end().y() - ready.end().y()) <= gap * .18f;
    }

    private static boolean occupied(List<ScoreSlurPages.Span> spans, int page, int a, int b) {
        return spans.stream().anyMatch(span -> span.start().pageIndex() == page && span.end().pageIndex() == page
                && span.start().noteIndex() == a && span.end().noteIndex() == b
                && span.placement() == ScoreSlurSpan.Placement.ABOVE);
    }

    private static boolean matches(PrintedSlurOwners.Binding bound,
            PrintedSlurOwners.Location first, PrintedSlurOwners.Location last) {
        var span = bound.span().orElse(null);
        return span != null && span.start().noteIndex() == first.owner() && span.end().noteIndex() == last.owner();
    }
}
