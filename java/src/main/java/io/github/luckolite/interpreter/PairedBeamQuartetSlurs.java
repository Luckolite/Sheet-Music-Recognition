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

    private record RaisedBeam(int left, int right, int firstY, int lastY) {
        float y(float x) {
            return firstY + (lastY - firstY) * (x - left) / (right - left);
        }
    }

    /** Read a detached arc much closer to an upstem double beam than to the written heads. */
    static <T extends PrintedSlurOwners.Location> ScoreSlurSource appendAboveDoubleBeams(
            ScoreSlurSource source, ScorePageInterpretation score, int page, List<T> heads,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] original, byte[] prepared,
            byte[] labels, int width, int height, Set<PrintedSlurOwners.Tie> ties, boolean geometryOnly) {
        if (original == null || original == prepared || labels == null
                || original.length != (long) width * height || prepared.length != original.length
                || labels.length != original.length) return source;
        var spans = new ArrayList<>(source.spans());
        var pending = new ArrayList<>(source.candidates());
        var notes = score.notes();
        var lane = heads.stream().filter(h -> h.staffIndex() == 0 && h.staffCount() == 2)
                .sorted(Comparator.comparingInt((T h) -> notes.get(h.owner()).measureIndex())
                        .thenComparingDouble(PrintedSlurOwners.Location::x)).toList();
        int windows = WINDOW_BUDGET, accepted = 0;
        for (int i = 0; i + 3 < lane.size(); i++) {
            var group = lane.subList(i, i + 4);
            var a = group.get(0);
            var b = group.get(3);
            var first = notes.get(a.owner());
            var bar = score.measures().get(first.measureIndex());
            if (ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                    || occupied(spans, page, a.owner(), b.owner())
                    || occupied(pending, page, a.owner(), b.owner())) continue;
            for (var staff : staffs) {
                float gap = staff.gap();
                if (staff.index() != 0 || staff.count() != 2 || gap < 11 || gap > 25
                        || (staff.top() + staff.bottom()) * .5f < bar.top() * height
                        || staff.top() > bar.bottom() * height
                        || a.y() < staff.top() - gap * 1.6f || a.y() > staff.bottom() + gap * .5f
                        || !raisedQuartet(group, notes, gap)) continue;
                if (windows-- <= 0) break;
                var beam = raisedDoubleBeam(original, prepared, width, height, a, b, gap);
                if (beam == null) continue;
                var arc = aboveBeamArc(original, prepared, labels, width, height, beam, gap, page);
                if (arc == null) continue;
                String id = "printed-page-" + page + "-upstem-quartet-" + a.owner() + "-" + b.owner();
                var span = new ScoreSlurPages.Span(id, new ScoreSlurPages.Anchor(page, a.owner()),
                        new ScoreSlurPages.Anchor(page, b.owner()), ScoreSlurSpan.Placement.ABOVE,
                        ScoreSlurSpan.LineType.SOLID, List.of(arc));
                (geometryOnly ? pending : spans).add(span);
                accepted++;
                i += 3;
                break;
            }
            if (windows <= 0) break;
        }
        return accepted == 0 ? source
                : ScoreSlurSource.capture(spans, pending, List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean raisedQuartet(List<? extends PrintedSlurOwners.Location> group,
            List<ScoreNoteEvent> notes, float gap) {
        var a = group.get(0);
        float span = group.get(3).x() - a.x();
        if (span < 4.3f * gap || span > 7.1f * gap) return false;
        int measure = notes.get(a.owner()).measureIndex(), up = 0, doubleBeam = 0, unresolved = 0;
        for (int i = 0; i < group.size(); i++) {
            var h = group.get(i);
            var n = notes.get(h.owner());
            if (n.measureIndex() != measure || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL || n.crossStaffBeam() || h.grace()
                    || n.tiedFromPrevious() || n.stemDirection() < 0 || n.augmentationDots() != 0
                    || n.tupletDivisor() != 1 || n.beamCount() > 2
                    || n.beamCount() == 0 && n.unbeamedDurationBeats() != .25f
                            && n.unbeamedDurationBeats() != 1) return false;
            if (i > 0) {
                float distance = h.x() - group.get(i - 1).x();
                if (distance < gap * 1.2f || distance > gap * 3.0f) return false;
            }
            if (n.stemDirection() > 0) up++;
            if (n.beamCount() == 2) doubleBeam++;
            if (n.beamCount() == 0) unresolved++;
        }
        return up >= 3 && doubleBeam >= 1 && unresolved <= 1;
    }

    private static RaisedBeam raisedDoubleBeam(byte[] original, byte[] prepared, int width, int height,
            PrintedSlurOwners.Location a, PrintedSlurOwners.Location b, float gap) {
        int left = Math.round(a.x() + .46f * gap), right = Math.round(b.x() + .46f * gap);
        int flank = Math.round(.6f * gap), inset = Math.round(.30f * gap);
        int firstMin = Math.round(a.y() - gap * 5.15f), firstMax = Math.round(a.y() - gap * 2.4f);
        if (left - flank < 0 || right + flank >= width || firstMin - gap * 2.2f < 0
                || Math.max(a.y(), b.y()) + 2 >= height) return null;
        RaisedBeam best = null;
        float peak = 0;
        for (int first = firstMin; first <= firstMax; first++) {
            int incline = Math.round(.25f * (right - left));
            for (int last = first - incline; last <= first + incline; last++) {
                if (last < gap * 2.4f || b.y() - last < gap * 2.2f || b.y() - last > gap * 7.3f) continue;
                var beam = new RaisedBeam(left, right, first, last);
                float primary = railPixels(original, prepared, width, beam, left + inset, right - inset, 0);
                if (primary < .90f) continue;
                if (railPixels(original, prepared, width, beam, left - flank, left - inset, 0) > .45f
                        || railPixels(original, prepared, width, beam, right + inset, right + flank, 0) > .45f)
                    continue;
                for (int offset = Math.round(gap * .68f); offset <= Math.round(gap * 1.06f); offset++) {
                    float between = railPixels(original, prepared, width, beam,
                            left + inset, right - inset, offset / 2);
                    if (between > .60f) continue;
                    float secondary = railPixels(original, prepared, width, beam,
                            left + inset, right - inset, offset);
                    float strength = primary + secondary - .25f * between;
                    if (secondary < .86f || strength <= peak) continue;
                    best = beam;
                    peak = strength;
                }
            }
        }
        return best;
    }

    private static float railPixels(byte[] original, byte[] prepared, int width, RaisedBeam beam,
            int left, int right, int offset) {
        int supported = 0;
        for (int x = left; x <= right; x++) {
            int at = (Math.round(beam.y(x)) + offset) * width + x;
            if ((original[at - 2 * width] & 255) < 155 && (original[at + 2 * width] & 255) < 155
                    && (prepared[at - 2 * width] & 255) < 155 && (prepared[at + 2 * width] & 255) < 155) supported++;
        }
        return supported / (float) (right - left + 1);
    }

    private static ScoreSlurSpan.ArcEvidence aboveBeamArc(byte[] original, byte[] prepared, byte[] labels,
            int width, int height, RaisedBeam beam, float gap, int page) {
        int left = beam.left - Math.round(gap * .38f);
        int right = beam.right + Math.round(gap * .45f);
        int top = Math.round(Math.min(beam.y(left), beam.y(right)) - gap * 2.2f);
        int bottom = Math.round(Math.max(beam.y(left), beam.y(right)) + gap * .22f);
        int contrast = Math.round(gap * .36f);
        if (left < 0 || right >= width || top <= contrast || bottom + contrast + 1 >= height) return null;
        int w = right - left + 1, h = bottom - top + 1;
        var graph = OuterRuleSlurInk.symbolComponents(prepared, labels, width, left, top, w, h);
        ScoreSlurSpan.ArcEvidence match = null;
        for (var part : graph.components()) {
            int a = left + part.left, b = left + part.right, run = b - a + 1;
            if (part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1
                    || a < beam.left - gap * .18f || a > beam.left + gap * .94f
                    || b < beam.right - gap * .88f || b > beam.right + gap * .24f
                    || run < (beam.right - beam.left) * .77f) continue;
            var columns = DetachedLedgerSlurComponents.columns(part, w, gap * 1.32f, left, top);
            if (columns.size() != run) continue;
            float[] rise = new float[7];
            int support = 0, missing = 0;
            boolean clear = true;
            for (int i = 0; i < run; i++) {
                var col = columns.get(i);
                var band = col.members().get(0);
                float distance = beam.y(col.x()) - (band.first() + band.last()) * .5f;
                if (beam.y(col.x()) - band.last() < gap * .16f || distance > gap * 2.15f) {
                    clear = false;
                    break;
                }
                int bin = Math.min(6, i * 7 / run);
                rise[bin] += distance * 7 / run;
                boolean found = false;
                for (int y = band.first() - 1; y <= band.last() + 1; y++) {
                    int at = y * width + col.x(), flank = contrast * width;
                    int core = original[at] & 255;
                    if (core < 186 && Math.min(original[at - flank] & 255, original[at + flank] & 255)
                            - core >= 17) {
                        found = true;
                        break;
                    }
                }
                if (found) {
                    support++;
                    missing = 0;
                } else if (++missing > gap * .52f) {
                    clear = false;
                    break;
                }
            }
            float crest = Math.max(rise[3], Math.max(rise[2], rise[4]));
            if (!clear || support < run * .88f || crest - Math.max(rise[0], rise[6]) < gap * .32f
                    || rise[1] < rise[0] || rise[2] < rise[1] || rise[4] < rise[5] || rise[5] < rise[6]
                    || Math.max(rise[2], rise[4]) - rise[3] > gap * .13f) continue;
            if (match != null) return null;
            var first = columns.get(0).members().get(0);
            var last = columns.get(run - 1).members().get(0);
            match = new ScoreSlurSpan.ArcEvidence(page, a / (float) width,
                    (first.first() + first.last()) * .5f / height, b / (float) width,
                    (last.first() + last.last()) * .5f / height);
        }
        return match;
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
