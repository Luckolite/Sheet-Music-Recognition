// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Recovers a detached phrase only when both scan planes retain the same two-ended stroke. */
final class DetachedPhraseBows {
    private record Stroke(PrintedSlurContours.Bow bow, float error) {}

    private static final int[] LEVELS = {110, 135, 85, 156};
    private static final int[] FAINT_LEVELS = {56};
    private static final int[] SHOULDER_LEVELS = {76, 95, 103};
    private static final int[] FAINT_SHOULDER_LEVELS = {47};
    private static final int[] CHORD_LEVELS = {103};
    private static final int[] CORE_LEVELS = {95, 76, 56};
    private static final int KEEP_SPLIT_COLUMNS = 0;
    private static final int CHORD_SPLIT_COLUMN = 1;
    private static final int LIMIT = 4;
    private DetachedPhraseBows() {}

    private static final int COLUMN_LOOKAHEAD = 4;
    private static final long PIXEL_BUDGET = 192_000_000L;
    private static final long CORE_AGREEMENT_BUDGET = 48_000_000L;
    private record Owners(int first, int last, boolean above) {}

    static PrintedSlurPageCapture.Result add(PrintedSlurPageCapture.Result previous, int page,
            List<? extends PrintedSlurPageCapture.Frame<?>> frames, List<ScoreNoteEvent> notes,
            byte[] raw, byte[] gray, int width, int height) {
        return add(previous, page, frames, notes, raw, gray, width, height, List.of(), Set.of());
    }

    static PrintedSlurPageCapture.Result add(PrintedSlurPageCapture.Result previous, int page,
            List<? extends PrintedSlurPageCapture.Frame<?>> frames, List<ScoreNoteEvent> notes,
            byte[] raw, byte[] gray, int width, int height, List<MeasureRegion> measures) {
        return add(previous, page, frames, notes, raw, gray, width, height, measures, Set.of());
    }

    static PrintedSlurPageCapture.Result add(PrintedSlurPageCapture.Result previous, int page,
            List<? extends PrintedSlurPageCapture.Frame<?>> frames, List<ScoreNoteEvent> notes,
            byte[] raw, byte[] gray, int width, int height, List<MeasureRegion> measures,
            Set<PrintedSlurOwners.Tie> ties) {
        if (previous.limitReached() || raw == null || raw == gray || raw.length != gray.length)
            return previous;
        var current = previous.source();
        var occupied = new HashSet<Owners>();
        for (var spans : List.of(current.spans(), current.candidates()))
            for (var span : spans)
                if (span.start().pageIndex() == page && span.end().pageIndex() == page)
                    occupied.add(new Owners(span.start().noteIndex(), span.end().noteIndex(),
                            span.placement() == ScoreSlurSpan.Placement.ABOVE));
        var spans = new ArrayList<>(current.spans());
        var candidates = new ArrayList<>(current.candidates());
        var statuses = new EnumMap<PrintedSlurOwners.Status, Integer>(PrintedSlurOwners.Status.class);
        statuses.putAll(previous.statuses());
        long budget = PIXEL_BUDGET, coreBudget = CORE_AGREEMENT_BUDGET;
        long[] crossBarBudget = {CrossBarPhraseBows.PIXEL_BUDGET};
        for (var frame : frames) {
            if (!measures.isEmpty() && crossBarBudget[0] > 0) {
                for (var binding : CrossBarPhraseBows.find(page, frame, notes, measures,
                        raw, gray, width, height, crossBarBudget)) {
                    var span = binding.span().orElseThrow();
                    var owners = new Owners(span.start().noteIndex(), span.end().noteIndex(),
                            span.placement() == ScoreSlurSpan.Placement.ABOVE);
                    if (occupied.add(owners)) {
                        candidates.add(span);
                        statuses.merge(binding.status(), 1, Integer::sum);
                    }
                }
            }
            var heads = frame.heads().stream()
                    .sorted(Comparator.comparingDouble(PrintedSlurOwners.Location::x)).toList();
            for (int i = 0; i + 1 < heads.size(); i++) {
                var first = heads.get(i);
                var a = notes.get(first.owner());
                if (a.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
                for (int j = i + 1; j < heads.size() && j <= i + COLUMN_LOOKAHEAD + 1; j++) {
                    boolean wideChordBow = j > i + COLUMN_LOOKAHEAD;
                    boolean clippedShoulder = j == i + 1 || j == i + 2;
                    if (wideChordBow && !chordAtFirst(heads, i, frame.track())) break;
                    var last = heads.get(j);
                    var b = notes.get(last.owner());
                    if (b.kind() != ScoreNoteEvent.Kind.PITCHED || first.staffIndex() != last.staffIndex()
                            || first.staffCount() != last.staffCount() || first.owner() >= last.owner()
                            || a.measureIndex() != b.measureIndex()
                            || j == i + 1 && b.tiedFromPrevious()
                                    && a.diatonicPitchIdentity() == b.diatonicPitchIdentity()) continue;
                    float gap = frame.track().at((first.x() + last.x()) * .5f)[1];
                    float separation = last.x() - first.x();
                    if (gap < 7 || gap > 36 || separation <= gap * 1.25f || separation >= gap * 9) continue;
                    for (int side = -1; side <= 1; side += 2) {
                        var owners = new Owners(first.owner(), last.owner(), side < 0);
                        if (occupied.contains(owners)) continue;
                        long pixels = (long) Math.ceil(separation + 1.7f * gap + 2)
                                * (long) Math.ceil(Math.abs(first.y() - last.y()) + 4 * gap + 2);
                        budget -= pixels * (LEVELS.length + FAINT_LEVELS.length) * 2;
                        if (budget < 0) return previous;
                        var bow = wideChordBow
                                ? agreeChordCore(raw, gray, width, height, frame.track(), first, last, gap, side)
                                : agree(raw, gray, width, height, frame.track(), first, last, gap, side, LEVELS);
                        boolean isolatedBow = bow != null && !wideChordBow;
                        // Faint components can fragment a clear arc. Use them only after the regular fit fails.
                        if (bow == null && !wideChordBow)
                            bow = agree(raw, gray, width, height, frame.track(), first, last, gap, side, FAINT_LEVELS);
                        if (bow == null && clippedShoulder) {
                            boolean gracePair = first.grace() && !last.grace() && j == i + 2
                                    && heads.get(i + 1).grace();
                            if (!first.grace() || gracePair) {
                                bow = agreeShoulders(raw, gray, width, height, frame.track(),
                                        first, last, gap, side, gracePair, SHOULDER_LEVELS);
                                if (bow == null)
                                    bow = agreeShoulders(raw, gray, width, height, frame.track(),
                                            first, last, gap, side, gracePair, FAINT_SHOULDER_LEVELS);
                            }
                        }
                        if (bow == null && (j >= i + 2 || separation >= gap * 4)
                                && !wideChordBow && !first.grace() && !last.grace()
                                && (separation >= gap * 4.5f || Math.abs(first.y() - last.y()) >= gap * .80f)
                                && coreBudget >= pixels * CORE_LEVELS.length * 2) {
                            coreBudget -= pixels * CORE_LEVELS.length * 2;
                            bow = agreeOnCurveCore(raw, gray, width, height, frame.track(),
                                    first, last, gap, side, clippedShoulder ? 3 : 0);
                        }
                        if (bow == null) continue;
                        var binding = PrintedSlurOwners.bindPixelCells(
                                "printed-page-" + page + "-detached-" + first.owner() + "-"
                                        + last.owner() + (side < 0 ? "-above" : "-below"),
                                page, bow, frame.heads(), gray, width, height, frame.track());
                        if (binding.span().isEmpty()) continue;
                        var span = binding.span().orElseThrow();
                        if (span.start().noteIndex() != first.owner() || span.end().noteIndex() != last.owner())
                            continue;
                        var resolved = isolatedBow && j == i + 1
                                && first instanceof PrintedSlurOwners.Head start
                                && last instanceof PrintedSlurOwners.Head end
                                && ownsDescendingBow(bow, start, end, a, b, gap)
                                ? PrintedSlurOwners.resolveBinding(binding, List.of(start, end), ties).span()
                                : Optional.<ScoreSlurPages.Span>empty();
                        if (resolved.isPresent()) {
                            spans.add(resolved.orElseThrow());
                            statuses.merge(PrintedSlurOwners.Status.RESOLVED, 1, Integer::sum);
                        } else {
                            candidates.add(span);
                            statuses.merge(binding.status(), 1, Integer::sum);
                        }
                        occupied.add(owners);
                    }
                }
            }
        }
        if (spans.size() == current.spans().size() && candidates.size() == current.candidates().size())
            return previous;
        var origins = current.noteOrigins();
        if (origins.stream().allMatch(Optional::isEmpty)) {
            var retained = new ArrayList<Optional<ScoreSlurPages.Anchor>>(notes.size());
            for (int owner = 0; owner < notes.size(); owner++)
                retained.add(Optional.of(new ScoreSlurPages.Anchor(page, owner)));
            origins = retained;
        }
        var source = new ScoreSlurSource(spans, origins, candidates);
        return new PrintedSlurPageCapture.Result(source, statuses, false, previous.declined(), previous.pageEdges());
    }

    /** An isolated arch over two adjacent upper heads can own both attacks on this page. */
    private static boolean ownsDescendingBow(PrintedSlurContours.Bow bow,
            PrintedSlurOwners.Head start, PrintedSlurOwners.Head end,
            ScoreNoteEvent first, ScoreNoteEvent last, float gap) {
        int descent = first.staffStep() - last.staffStep();
        if (!bow.above() || bow.asymmetric() || bow.rmsInGaps() > .055f
                || bow.bendInGaps() < .55f || bow.bendInGaps() > .95f
                || start.grace() || end.grace() || start.voice() != end.voice()
                || first.beamCount() != 1 || last.beamCount() != 1
                || first.stemDirection() != -1 || last.stemDirection() != -1
                || first.staffStep() < 8 || last.staffStep() < 6 || descent < 1 || descent > 4
                || last.tiedFromPrevious()) return false;
        float span = (end.x() - start.x()) / gap;
        return span >= 3 && span <= 4.8f
                && centeredAbove(bow.start(), start, gap)
                && centeredAbove(bow.end(), end, gap);
    }

    private static boolean centeredAbove(PrintedSlurContours.Point tip, PrintedSlurOwners.Head head, float gap) {
        float rise = (head.y() - tip.y()) / gap;
        return Math.abs(tip.x() - head.x()) <= gap * .22f && rise >= .70f && rise <= 1.30f;
    }

    private static PrintedSlurContours.Bow agree(byte[] raw, byte[] gray, int width, int height,
            StaffPitchTrack track, PrintedSlurOwners.Location first, PrintedSlurOwners.Location last,
            float gap, int side, int[] levels) {
        var original = read(raw, width, height, track, first, last, gap, side, levels, KEEP_SPLIT_COLUMNS);
        if (original.isEmpty()) return null;
        var prepared = read(gray, width, height, track, first, last, gap, side, levels, KEEP_SPLIT_COLUMNS);
        var ordinary = agreedStroke(original, prepared, gap, false);
        return ordinary != null ? ordinary : agreedStroke(original, prepared, gap, true);
    }

    private static PrintedSlurContours.Bow agreedStroke(List<Stroke> original, List<Stroke> prepared,
            float gap, boolean compareCenterline) {
        Stroke chosen = null;
        for (var hit : prepared) {
            if (original.stream().noneMatch(other ->
                    compareCenterline ? matches(other, hit, gap) : ordinaryMatch(other, hit, gap)))
                continue;
            if (chosen != null && !sameStroke(chosen.bow(), hit.bow(), gap)) return null;
            if (chosen == null || hit.error() < chosen.error()) chosen = hit;
        }
        return chosen == null ? null : chosen.bow();
    }

    /** Corrected paper may join a tip to a rule while leaving the curved interior unchanged. */
    private static PrintedSlurContours.Bow agreeOnCurveCore(byte[] raw, byte[] gray, int width, int height,
            StaffPitchTrack track, PrintedSlurOwners.Location first, PrintedSlurOwners.Location last,
            float gap, int side, int trim) {
        float cropGap = (float) Math.ceil(gap * 2) * .5f;
        for (int level : CORE_LEVELS) {
            int[] cutoff = {level};
            var original = read(raw, width, height, track, first, last, cropGap, side, cutoff, trim);
            var prepared = read(gray, width, height, track, first, last, cropGap, side, cutoff, trim);
            if (original.size() != 1 || prepared.size() != 1
                    || original.get(0).error() > .057f || prepared.get(0).error() > .057f) continue;
            var a = original.get(0).bow();
            var b = prepared.get(0).bow();
            if (singleCore(a, b, gap)) return a;
        }
        return null;
    }

    private static boolean singleCore(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b, float gap) {
        if (a.above() != b.above() || Math.abs(a.start().x() - b.start().x()) > gap * .40f
                || Math.abs(a.end().x() - b.end().x()) > gap * .40f
                || Math.abs(a.start().y() - b.start().y()) > gap * .49f
                || Math.abs(a.end().y() - b.end().y()) > gap * .49f) return false;
        int left = Math.max(a.start().x(), b.start().x()), right = Math.min(a.end().x(), b.end().x());
        if (right - left < gap * 1.5f) return false;
        for (int i = 2; i <= 6; i++) {
            int x = left + (right - left) * i / 8;
            if (Math.abs(yAt(a, x) - yAt(b, x)) > gap * .13f) return false;
        }
        return true;
    }

    private static boolean chordAtFirst(List<? extends PrintedSlurOwners.Location> heads,
            int index, StaffPitchTrack track) {
        var a = heads.get(index);
        float gap = track.at(a.x())[1];
        for (int j = Math.max(0, index - 1); j < Math.min(heads.size(), index + 2); j++) {
            if (j == index) continue;
            var b = heads.get(j);
            if (a.staffIndex() == b.staffIndex() && a.staffCount() == b.staffCount()
                    && Math.abs(a.x() - b.x()) <= gap * .28f && Math.abs(a.y() - b.y()) >= gap * 1.55f)
                return true;
        }
        return false;
    }

    /** A bright staff crossing can join a wide chord bow to a rule at the ordinary thresholds. */
    private static PrintedSlurContours.Bow agreeChordCore(byte[] raw, byte[] gray, int width, int height,
            StaffPitchTrack track, PrintedSlurOwners.Location first, PrintedSlurOwners.Location last,
            float gap, int side) {
        var a = read(raw, width, height, track, first, last, gap, side, CHORD_LEVELS, CHORD_SPLIT_COLUMN);
        if (a.size() != 1 || a.get(0).error() > .065f) return null;
        var b = read(gray, width, height, track, first, last, gap, side, CHORD_LEVELS, CHORD_SPLIT_COLUMN);
        if (b.size() != 1 || b.get(0).error() > .065f || !matches(a.get(0), b.get(0), gap)) return null;
        return b.get(0).bow();
    }

    /** A sloped tip can span tall columns or touch an independently drawn staff rule. */
    private static PrintedSlurContours.Bow agreeShoulders(byte[] raw, byte[] gray, int width, int height,
            StaffPitchTrack track, PrintedSlurOwners.Location first, PrintedSlurOwners.Location last,
            float gap, int side, boolean gracePair, int[] levels) {
        if (last.x() - first.x() > gap * 4.2f
                || !gracePair && Math.abs(first.y() - last.y()) < gap * .80f) return null;
        int trim = gracePair ? 6 : 3;
        var a = read(raw, width, height, track, first, last, gap, side, levels, trim);
        if (a.isEmpty()) return null;
        var b = read(gray, width, height, track, first, last, gap, side, levels, trim);
        Stroke found = null;
        for (var stroke : b) {
            if (stroke.error() > .057f || a.stream().noneMatch(other ->
                    other.error() <= .057f && matches(other, stroke, gap))) continue;
            if (found != null && !sameStroke(found.bow(), stroke.bow(), gap)) return null;
            if (found == null || stroke.error() < found.error()) found = stroke;
        }
        return found == null ? null : found.bow();
    }

    private static List<Stroke> read(byte[] gray, int width, int height, StaffPitchTrack track,
            PrintedSlurOwners.Location first, PrintedSlurOwners.Location last, float gap, int side,
            int[] levels, int omittedLimit) {
        float x0 = first.x(), y0 = first.y(), x1 = last.x(), y1 = last.y();
        float hi = Math.min(y0, y1), lo = Math.max(y0, y1);
        int l = Math.max(0, Math.round(x0 - .85f * gap)), r = Math.min(width - 1, Math.round(x1 + .85f * gap));
        int t = Math.max(0, Math.round(side < 0 ? hi - 4 * gap : hi + .12f * gap));
        int b = Math.min(height - 1, Math.round(side < 0 ? lo - .12f * gap : lo + 4 * gap));
        if (r - l < 12 || b <= t || r - l > 340 || b - t > 195) return List.of();
        var found = new ArrayList<Stroke>();
        var batch = RawNumeralComponents.batchLongWindow(gray, width, height, l, t, r, b, levels);
        for (int threshold : levels) {
            var ink = batch == null
                    ? RawNumeralComponents.captureLongWindow(gray, width, height, l, t, r, b, threshold)
                    : batch.captureNext();
            for (var c : ink.components()) {
                int span = c.right - c.left + 1;
                if (span < Math.max(12, 1.23f * gap) || c.left == l || c.right == r
                        || c.top == t || c.bottom == b || Math.abs(c.left - x0) > (omittedLimit > 1 ? .92f : .72f) * gap
                        || Math.abs(c.right - x1) > .72f * gap) continue;
                int[] min = new int[span], max = new int[span], count = new int[span];
                Arrays.fill(min, height);
                for (int i = 0; i < c.size(); i++) {
                    int pixel = c.pixel(i), x = pixel % width - c.left, y = pixel / width;
                    min[x] = Math.min(min[x], y);
                    max[x] = Math.max(max[x], y);
                    count[x]++;
                }
                var cols = new ArrayList<PrintedSlurContours.ForeignRun>(span);
                int interruptions = 0;
                for (int x = 0; x < span; x++) {
                    boolean thick = count[x] == 0 || count[x] > .62f * gap;
                    boolean split = max[x] - min[x] + 1 != count[x];
                    if (omittedLimit > 1 && (thick || split)) {
                        if (++interruptions > omittedLimit) break;
                        continue;
                    }
                    if (thick) break;
                    if (split) {
                        if (++interruptions > (omittedLimit == 1 ? 1 : 2)) break;
                        if (omittedLimit == 1 && x > 0 && x + 1 < span) continue;
                    }
                    cols.add(new PrintedSlurContours.ForeignRun(c.left + x,
                            List.of(new PrintedSlurContours.RawBand(min[x], max[x]))));
                }
                int omitted = omittedLimit > 0 ? interruptions : 0;
                if (omitted > omittedLimit || cols.size() + omitted != span
                        || omittedLimit > 1 && cols.size() < span * .88f) continue;
                var bow = PrintedSlurContours.fitPixelCells(cols, track);
                if (bow == null || bow.above() != (side < 0)) continue;
                float startClear = side * (bow.start().y() - y0) / gap;
                float endClear = side * (bow.end().y() - y1) / gap;
                if (Math.min(startClear, endClear) < .15f || Math.max(startClear, endClear) > 2.65f)
                    continue;
                var stroke = new Stroke(bow, bow.rmsInGaps());
                boolean duplicate = false;
                for (int i = 0; i < found.size(); i++) {
                    var prior = found.get(i);
                    if (sameStroke(prior.bow(), stroke.bow(), gap)) {
                        if (stroke.error() < prior.error()) found.set(i, stroke);
                        duplicate = true;
                        break;
                    }
                }
                if (!duplicate) {
                    found.add(stroke);
                    if (found.size() >= LIMIT) return List.of();
                }
            }
        }
        return found;
    }

    /** Different intensity cuts can trim tips of the same trace. Compare their common ink. */
    private static boolean sameStroke(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b, float gap) {
        if (a.above() != b.above()
                || Math.abs(a.start().x() - b.start().x()) > gap * .52f
                || Math.abs(a.end().x() - b.end().x()) > gap * .52f
                || Math.abs(a.start().y() - b.start().y()) > gap * .52f
                || Math.abs(a.end().y() - b.end().y()) > gap * .52f) return false;
        int left = Math.max(a.start().x(), b.start().x());
        int right = Math.min(a.end().x(), b.end().x());
        if (right - left < gap) return false;
        for (int fraction = 1; fraction <= 3; fraction++) {
            int x = left + (right - left) * fraction / 4;
            if (Math.abs(yAt(a, x) - yAt(b, x)) > gap * .30f) return false;
        }
        return true;
    }

    private static float yAt(PrintedSlurContours.Bow bow, int x) {
        var points = bow.points();
        for (int i = 1; i < points.size(); i++) {
            var right = points.get(i);
            if (right.x() < x) continue;
            var left = points.get(i - 1);
            return right.x() == left.x() ? right.y()
                    : left.y() + (right.y() - left.y()) * (x - left.x()) / (right.x() - left.x());
        }
        return bow.end().y();
    }

    private static boolean matches(Stroke a, Stroke b, float gap) {
        // A quadratic and an ellipse can fit the same printed stroke with different bend values.
        return tipsAgree(a.bow(), b.bow(), gap) && centerlinesAgree(a.bow(), b.bow(), gap);
    }

    private static boolean ordinaryMatch(Stroke a, Stroke b, float gap) {
        return tipsAgree(a.bow(), b.bow(), gap)
                && Math.abs(a.bow().bendInGaps() - b.bow().bendInGaps()) <= .20f;
    }

    private static boolean tipsAgree(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b, float gap) {
        return a.above() == b.above()
                && Math.abs(a.start().x() - b.start().x()) <= gap * .34f
                && Math.abs(a.end().x() - b.end().x()) <= gap * .34f
                && Math.abs(a.start().y() - b.start().y()) <= gap * .32f
                && Math.abs(a.end().y() - b.end().y()) <= gap * .32f;
    }

    private static boolean centerlinesAgree(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b, float gap) {
        int left = Math.max(a.start().x(), b.start().x());
        int right = Math.min(a.end().x(), b.end().x());
        if (right - left < gap) return false;
        for (int n = 1; n < 8; n++) {
            int x = left + (right - left) * n / 8;
            if (Math.abs(yAt(a, x) - yAt(b, x)) > gap * .20f) return false;
        }
        return true;
    }

}
