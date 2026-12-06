// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Joins two complete observed bows across independently proved printed row boundaries. */
final class PrintedSystemSlurJoins {
    record Observed(
            PrintedSlurPageCapture.Frame<? extends PrintedSlurOwners.Location> frame,
            PrintedSlurContours.Bow bow) {}

    private record FrameInfo(
            PrintedSlurPageCapture.Frame<? extends PrintedSlurOwners.Location> frame,
            int firstMeasure,
            int lastMeasure,
            int staff,
            int count,
            float firstX,
            float lastX,
            float gap,
            float row) {}

    private record Half(
            Observed observed, PrintedSlurOwners.Location owner, boolean outgoing, float phase) {}

    private record Pair(Half first, Half last) {}

    private static final class Budget {
        long left;
        boolean exhausted;

        Budget(long n) {
            if (n < 0 || n > 8_000_000)
                throw new IllegalArgumentException("Invalid continuation budget");
            left = n;
        }

        boolean take(long n) {
            if (exhausted || n < 0 || n > left) {
                exhausted = true;
                return false;
            }
            left -= n;
            return true;
        }
    }

    static List<ScoreSlurPages.Span> join(
            int page,
            List<Observed> observed,
            List<? extends PrintedSlurPageCapture.Frame<? extends PrintedSlurOwners.Location>>
                    frames,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int w,
            int h) {
        return join(page, observed, frames, notes, gray, w, h, 8_000_000L);
    }

    static List<ScoreSlurPages.Span> join(
            int page,
            List<Observed> observed,
            List<? extends PrintedSlurPageCapture.Frame<? extends PrintedSlurOwners.Location>>
                    frames,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int w,
            int h,
            long allowance) {
        return join(page, observed, frames, notes, gray, w, h, allowance, null, List.of());
    }

    static List<ScoreSlurPages.Span> join(
            int page, List<Observed> observed,
            List<? extends PrintedSlurPageCapture.Frame<? extends PrintedSlurOwners.Location>> frames,
            List<ScoreNoteEvent> notes, byte[] gray, int w, int h, long allowance,
            List<ScoreExpressiveEvent> pageEdges, List<MeasureRegion> measures) {
        return joinInternal(page, observed, frames, notes, gray, w, h, allowance, pageEdges, measures, false);
    }

    static List<ScoreSlurPages.Span> joinLongTaperedFragments(
            int page, List<Observed> observed,
            List<? extends PrintedSlurPageCapture.Frame<? extends PrintedSlurOwners.Location>> frames,
            List<ScoreNoteEvent> notes, byte[] gray, int w, int h, List<MeasureRegion> measures) {
        return joinInternal(page, observed, frames, notes, gray, w, h, 8_000_000L, null, measures, true);
    }

    private static List<ScoreSlurPages.Span> joinInternal(
            int page, List<Observed> observed,
            List<? extends PrintedSlurPageCapture.Frame<? extends PrintedSlurOwners.Location>> frames,
            List<ScoreNoteEvent> notes, byte[] gray, int w, int h, long allowance,
            List<ScoreExpressiveEvent> pageEdges, List<MeasureRegion> measures, boolean allowTaper) {
        Objects.requireNonNull(observed);
        Objects.requireNonNull(frames);
        Objects.requireNonNull(notes);
        if (page < 0 || gray == null || w < 3 || h < 3 || gray.length != (long) w * h)
            throw new IllegalArgumentException("Invalid continuation source");
        if (observed.size() > 4096 || frames.size() > 512) return List.of();
        long headCount = frames.stream().mapToLong(f -> f.heads().size()).sum();
        var budget = new Budget(allowance);
        if (!budget.take(observed.size() * 256L + frames.size() * 64L + headCount * 64))
            return List.of();
        var info = new IdentityHashMap<PrintedSlurPageCapture.Frame<?>, FrameInfo>();
        var seen = new HashSet<Integer>();
        for (var f : frames) {
            int first = Integer.MAX_VALUE, last = -1, staff = -1, count = -1;
            float min = Float.POSITIVE_INFINITY, max = Float.NEGATIVE_INFINITY;
            for (var head : f.heads()) {
                if (head.owner() < 0
                        || head.owner() >= notes.size()
                        || !seen.add(head.owner())
                        || !Float.isFinite(head.x() + head.y())
                        || head.x() < 0
                        || head.x() >= w
                        || head.y() < 0
                        || head.y() >= h) return List.of();
                var n = notes.get(head.owner());
                if (n.staffIndex() != head.staffIndex() || n.staffCount() != head.staffCount())
                    return List.of();
                if (staff >= 0 && (staff != n.staffIndex() || count != n.staffCount()))
                    return List.of();
                staff = n.staffIndex();
                count = n.staffCount();
                first = Math.min(first, n.measureIndex());
                last = Math.max(last, n.measureIndex());
                min = Math.min(min, head.x());
                max = Math.max(max, head.x());
            }
            float[] track = f.track().at((min + max) * .5f);
            if (last < 0 || !Float.isFinite(track[0] + track[1]) || track[1] < 6 || track[1] > 64)
                continue;
            info.put(f, new FrameInfo(f, first, last, staff, count, min, max, track[1], track[0]));
        }
        var halves = new ArrayList<Half>();
        for (var item : observed) {
            var f = item.frame();
            var fi = info.get(f);
            if (fi == null) continue;
            var bow = item.bow();
            if (bow.points().size() < 2 || bow.points().size() > 2048) continue;
            if (bow.end().x() < fi.lastX() + fi.gap() * .5f
                    && bow.start().x() > fi.firstX() - fi.gap() * .5f) continue;
            if (!budget.take(f.heads().size() * 64L + bow.points().size() * 16L)) continue;
            boolean literal = true;
            int previous = -1;
            for (var point : bow.points()) {
                int x = point.x(), y = Math.round(point.y());
                if (!Float.isFinite(point.y())
                        || x <= previous
                        || x < 0
                        || x >= w
                        || y < 0
                        || y >= h
                        || (gray[y * w + x] & 255) > 205) {
                    literal = false;
                    break;
                }
                previous = x;
            }
            if (!literal || !budget.take(capCost(item, fi.gap()))) continue;
            var a =
                    PrintedSlurOwners.capOwner(
                            bow.start(), bow.above(), true, f.heads(), gray, w, h, f.track());
            var b =
                    PrintedSlurOwners.capOwner(
                            bow.end(), bow.above(), false, f.heads(), gray, w, h, f.track());
            if (a.isEmpty() && b.isEmpty() && bow.end().x() - bow.start().x() >= fi.gap() * 5
                    && (bow.end().x() >= fi.lastX() + fi.gap() * .5f
                            || bow.start().x() <= fi.firstX() - fi.gap() * .5f)) {
                if (!budget.take((long) Math.ceil(f.heads().size()
                        * (96 + fi.gap() * fi.gap() * 60)))) continue;
                if (a.isEmpty() && b.isEmpty() && bow.end().x() >= fi.lastX() + fi.gap() * .5f)
                    a = returningOwner(bow.start(), bow.above(), true, fi, notes, gray, w, h);
                if (a.isEmpty() && b.isEmpty() && bow.start().x() <= fi.firstX() - fi.gap() * .5f)
                    b = returningOwner(bow.end(), bow.above(), false, fi, notes, gray, w, h);
            }
            if (a.isPresent() == b.isPresent()) continue;
            boolean outgoing = a.isPresent();
            var owner = outgoing ? a.orElseThrow() : b.orElseThrow();
            var n = notes.get(owner.owner());
            if (n.measureIndex() != (outgoing ? fi.lastMeasure() : fi.firstMeasure())) continue;
            var free = outgoing ? bow.end() : bow.start();
            if (outgoing
                    ? free.x() < fi.lastX() + fi.gap() * .5f
                    : free.x() > fi.firstX() - fi.gap() * .5f) continue;
            if (!PrintedSlurOwners.headBody(gray, w, h, owner, f.track().at(owner.x())[1]))
                continue;
            float[] at = f.track().at(free.x());
            float phase = (at[0] - free.y()) / at[1];
            if (!Float.isFinite(phase)) continue;
            halves.add(new Half(item, owner, outgoing, phase));
        }
        if (budget.exhausted
                || halves.size() > 512
                || !budget.take(halves.size() * (long) halves.size() * 16)) return List.of();
        var edges = new IdentityHashMap<PrintedSlurPageCapture.Frame<?>, int[]>();
        var pairs = new ArrayList<Pair>();
        for (var a : halves)
            if (a.outgoing())
                for (var b : halves)
                    if (!b.outgoing()) {
                        var fa = info.get(a.observed().frame());
                        var fb = info.get(b.observed().frame());
                        if (fa == fb
                                || fa.staff() != fb.staff()
                                || fa.count() != fb.count()
                                || fa.lastMeasure() + 1 != fb.firstMeasure()
                                || fb.row() - fa.row() < Math.max(fa.gap(), fb.gap()) * 4
                                || a.observed().bow().above() != b.observed().bow().above()
                                || !matchingPhase(a, b, fa.gap(), fb.gap())) continue;
                        if (!budget.take(
                                        (fa.frame().heads().size()
                                                        + (long) fb.frame().heads().size())
                                                * 64)
                                || !budget.take(interiorCost(a, b))) continue;
                        if (!interiorHead(a, b, gray, w, h)) continue;
                        if (!edges.containsKey(fa.frame()))
                            edges.put(fa.frame(), boundaries(fa, gray, w, h, budget));
                        if (!edges.containsKey(fb.frame()))
                            edges.put(fb.frame(), boundaries(fb, gray, w, h, budget));
                        int[] ea = edges.get(fa.frame()), eb = edges.get(fb.frame());
                        if (ea == null || eb == null) continue;
                        var end = a.observed().bow().end();
                        var start = b.observed().bow().start();
                        if (ea[1] >= 0) {
                            int taper = allowTaper
                                    && a.observed().bow().end().x() - a.observed().bow().start().x() >= fa.gap() * 18
                                    && b.observed().bow().end().x() - b.observed().bow().start().x() >= fb.gap() * 18
                                    ? Math.min(2, Math.round(fa.gap() * .11f)) : 0;
                            if (end.x() > ea[1] + taper || ea[1] - end.x() > fa.gap() * 2) continue;
                        } else {
                            if (allowTaper) continue;
                            double closing = printedMeasureEdge(fa, info.values(), notes, measures, w, h, true);
                            if (!longFragment(a, fa.gap()) || !longFragment(b, fb.gap())
                                    || !Double.isFinite(closing)
                                    || Math.abs(end.x() - closing) > fa.gap() * 2) continue;
                        }
                        if (eb[0] >= 0) {
                            if (start.x() < eb[0] || start.x() - eb[0] > fb.gap() * 12) continue;
                        } else {
                            double opening = printedMeasureEdge(fb, info.values(), notes, measures, w, h, false);
                            if (!longFragment(a, fa.gap()) || !longFragment(b, fb.gap())
                                    || !Double.isFinite(opening)
                                    || Math.abs(start.x() - opening) > fb.gap() * 2) continue;
                        }
                        pairs.add(new Pair(a, b));
                    }
        // Every competing half and pairing must have been examined before uniqueness
        // can be established. Resource refusal invalidates the entire optional join.
        if (budget.exhausted) return List.of();
        var uses = new IdentityHashMap<Half, Integer>();
        for (var pair : pairs) {
            uses.merge(pair.first(), 1, Integer::sum);
            uses.merge(pair.last(), 1, Integer::sum);
        }
        var result = new ArrayList<ScoreSlurPages.Span>();
        var owners = new HashSet<String>();
        for (var pair : pairs) {
            if (uses.get(pair.first()) != 1 || uses.get(pair.last()) != 1) continue;
            var a = pair.first();
            var b = pair.last();
            String key =
                    a.owner().owner() + ":" + b.owner().owner() + ":" + a.observed().bow().above();
            if (!owners.add(key)) continue;
            result.add(
                    new ScoreSlurPages.Span(
                            "printed-page-" + page + "-system-" + key,
                            new ScoreSlurPages.Anchor(page, a.owner().owner()),
                            new ScoreSlurPages.Anchor(page, b.owner().owner()),
                            a.observed().bow().above()
                                    ? ScoreSlurSpan.Placement.ABOVE
                                    : ScoreSlurSpan.Placement.BELOW,
                            ScoreSlurSpan.LineType.SOLID,
                            List.of(
                                    evidence(page, a.observed().bow(), w, h),
                                    evidence(page, b.observed().bow(), w, h))));
        }
        if (pageEdges != null && !notes.isEmpty()) {
            int lastMeasure = notes.stream().mapToInt(ScoreNoteEvent::measureIndex).max().orElse(-1);
            var retained = new LinkedHashMap<String, ScoreExpressiveEvent>();
            for (var half : halves) {
                var fi = info.get(half.observed().frame());
                if (!longFragment(half, fi.gap())
                        || half.outgoing() && fi.lastMeasure() != lastMeasure
                        || !half.outgoing() && fi.firstMeasure() != 0) continue;
                if (!budget.take(64L + fi.frame().heads().size() * 8L)) break;
                if (!edges.containsKey(fi.frame()))
                    edges.put(fi.frame(), boundaries(fi, gray, w, h, budget));
                var printed = edges.get(fi.frame());
                var bow = half.observed().bow();
                double edge = printed == null ? -1 : printed[half.outgoing() ? 1 : 0];
                if (edge < 0 || !half.outgoing())
                    edge = printedMeasureEdge(fi, info.values(), notes, measures, w, h, half.outgoing());
                var free = half.outgoing() ? bow.end() : bow.start();
                if (!Double.isFinite(edge) || Math.abs(free.x() - edge) > fi.gap() * 2) continue;
                var event = PrintedPageSlurContinuation.evidence(page, half.owner().owner(),
                        fi.staff(), fi.count(), bow.above(), half.outgoing(), half.phase(),
                        evidence(page, bow, w, h));
                var old = retained.putIfAbsent(event.eventId(), event);
                if (old != null && !old.equals(event)) return List.copyOf(result);
            }
            if (!budget.exhausted && retained.size() <= 64) pageEdges.addAll(retained.values());
        }
        return List.copyOf(result);
    }

    private static Optional<PrintedSlurOwners.Location> returningOwner(
            PrintedSlurContours.Point cap, boolean above, boolean first, FrameInfo info,
            List<ScoreNoteEvent> notes, byte[] gray, int w, int h) {
        var frame = info.frame();
        var unison = PrintedSlurOwners.displacedUnisonCap(cap, above, frame.heads(),
                frame.heads(), notes, gray, w, h, frame.track().at(cap.x())[1]);
        if (unison.isPresent()) return unison;
        return Optional.ofNullable(PrintedSlurOwners.compactShaftCap(
                cap, above, first, frame.heads(), gray, w, h, frame.track()));
    }
    private static boolean longFragment(Half half, float gap) {
        var bow = half.observed().bow();
        return bow.end().x() - bow.start().x() >= gap * 5;
    }

    private static double printedMeasureEdge(
            FrameInfo owner, Collection<FrameInfo> rows, List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures, int w, int h, boolean right) {
        int index = right ? owner.lastMeasure() : owner.firstMeasure();
        if (index >= 0 && index < measures.size()) {
            var measure = measures.get(index);
            float center = (owner.row() - 2 * owner.gap()) / h;
            if (center >= measure.top() && center <= measure.bottom())
                return (right ? measure.right() : measure.left()) * w;
        }
        double edge = printedMeasureEdge(owner, notes, right);
        if (Double.isFinite(edge)) return edge;
        for (var row : rows) {
            if (row == owner || row.count() != owner.count()
                    || row.firstMeasure() != owner.firstMeasure()
                    || row.lastMeasure() != owner.lastMeasure()) continue;
            double candidate = printedMeasureEdge(row, notes, right);
            if (!Double.isFinite(candidate)) continue;
            if (Double.isFinite(edge) && Math.abs(candidate - edge) > 1) return Double.NaN;
            edge = candidate;
        }
        return edge;
    }

    /** Recover the opening music column from multiple anchors on a verified physical row. */
    private static double printedMeasureEdge(FrameInfo frame, List<ScoreNoteEvent> notes, boolean right) {
        int measure = right ? frame.lastMeasure() : frame.firstMeasure();
        PrintedSlurOwners.Location first = null, last = null;
        for (var head : frame.frame().heads()) {
            if (notes.get(head.owner()).measureIndex() != measure) continue;
            if (first == null || head.x() < first.x()) first = head;
            if (last == null || head.x() > last.x()) last = head;
        }
        if (first == null || last.x() - first.x() < frame.gap() * 3) return Double.NaN;
        double startPosition = notes.get(first.owner()).positionInMeasure();
        double endPosition = notes.get(last.owner()).positionInMeasure();
        if (endPosition - startPosition < .25 || startPosition > .25) return Double.NaN;
        double width = (last.x() - first.x()) / (endPosition - startPosition);
        double start = first.x() - startPosition * width;
        int anchors = 0;
        for (var head : frame.frame().heads()) {
            var note = notes.get(head.owner());
            if (note.measureIndex() != measure) continue;
            if (Math.abs(head.x() - start - note.positionInMeasure() * width) > 1)
                return Double.NaN;
            if (head.x() > first.x() + 1 && head.x() < last.x() - 1) anchors++;
        }
        return anchors == 0 ? Double.NaN : start + (right ? width : 0);
    }
    private static boolean matchingPhase(Half a, Half b, float outgoingGap, float incomingGap) {
        float difference = Math.abs(a.phase() - b.phase());
        if (difference <= .65f) return true;
        // Engravers can lift a longer slur on the next row to clear its opening notes.
        // Short tie-shaped fragments keep the tighter phase check.
        var outgoing = a.observed().bow();
        var incoming = b.observed().bow();
        return difference <= 2.2f && a.phase() * b.phase() > 0
                && outgoing.end().x() - outgoing.start().x() >= outgoingGap * 5
                && incoming.end().x() - incoming.start().x() >= incomingGap * 5;
    }
    private static long capCost(Observed item, float frameGap) {
        var f = item.frame();
        long cost = 64 * 64 * 16L; // The final independently visible owner body.
        for (var cap : List.of(item.bow().start(), item.bow().end())) {
            float gap = f.track().at(cap.x())[1];
            if (!Float.isFinite(gap) || gap < 6 || gap > 64) return Long.MAX_VALUE;
            long unit = (long) Math.ceil(gap * gap * 16 + 64);
            for (var head : f.heads()) {
                double dx = Math.abs(head.x() - cap.x()) / gap,
                        clearance =
                                (item.bow().above() ? head.y() - cap.y() : cap.y() - head.y())
                                        / gap;
                if (dx > 1.1 || clearance < -.6 || clearance > 8.5) continue;
                cost += unit;
                float edge = head.x() + (item.bow().above() ? .6f : -.6f) * gap;
                if (Math.abs(edge - cap.x()) <= gap * .4f && clearance * gap - gap >= gap * .8f)
                    cost += unit * (f.heads().size() + 1L);
            }
        }
        return cost;
    }

    private static ScoreSlurSpan.ArcEvidence evidence(
            int page, PrintedSlurContours.Bow b, int w, int h) {
        return new ScoreSlurSpan.ArcEvidence(
                page,
                b.start().x() / (float) w,
                b.start().y() / h,
                b.end().x() / (float) w,
                b.end().y() / h);
    }

    private static boolean interiorHead(Half a, Half b, byte[] gray, int w, int h) {
        for (var half : List.of(a, b)) {
            var f = half.observed().frame();
            var bow = half.observed().bow();
            for (var head : f.heads())
                if (head.owner() != half.owner().owner()
                        && head.x() > bow.start().x() + 1
                        && head.x() < bow.end().x() - 1
                        && PrintedSlurOwners.headBody(gray, w, h, head, f.track().at(head.x())[1]))
                    return true;
        }
        return false;
    }

    private static long interiorCost(Half a, Half b) {
        long cost = 0;
        for (var half : List.of(a, b))
            for (var head : half.observed().frame().heads()) {
                float gap = half.observed().frame().track().at(head.x())[1];
                if (!Float.isFinite(gap) || gap < 6 || gap > 64) return Long.MAX_VALUE;
                cost += (long) Math.ceil(gap * gap * 4 + 64);
            }
        return cost;
    }

    private static int[] boundaries(FrameInfo f, byte[] gray, int w, int h, Budget budget) {
        float gap = f.gap();
        if (!budget.take((long) Math.ceil(gap * gap * 128))) return null;
        int left = edge(f, false, gray, w, h, budget), right = edge(f, true, gray, w, h, budget);
        return new int[] {left, right};
    }

    private static int edge(FrameInfo f, boolean right, byte[] gray, int w, int h, Budget budget) {
        int
                from =
                        right
                                ? (int) Math.ceil(f.lastX() + f.gap() * .5)
                                : (int) Math.floor(f.firstX() - f.gap() * 12),
                to =
                        right
                                ? (int) Math.ceil(f.lastX() + f.gap() * 6)
                                : (int) Math.floor(f.firstX() - f.gap() * .5);
        int first = -1, last = -1;
        for (int x = Math.max(1, from); x <= Math.min(w - 2, to); x++) {
            float[] track = f.frame().track().at(x);
            int top = Math.round(track[0] - 4 * track[1]), bottom = Math.round(track[0]);
            if (top < 1 || bottom >= h - 1) continue;
            if (!budget.take((bottom - top + 1L) * 4 + 64)) return -1;
            int dark = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * w + x] & 255) < 165) dark++;
            if (dark < (bottom - top + 1) * .95f) continue;
            if (!budget.take((long) Math.ceil(f.gap() * f.gap() * 16))) return -1;
            boolean rules = true;
            for (int dx = (int) Math.ceil(f.gap() * .5); dx <= Math.ceil(f.gap() * 2); dx++) {
                int xx = x + (right ? -dx : dx);
                if (xx < 0 || xx >= w) {
                    rules = false;
                    break;
                }
                float[] inside = f.frame().track().at(xx);
                for (int rule = 0; rule < 5; rule++) {
                    int center = Math.round(inside[0] - rule * inside[1]),
                            radius = (int) Math.ceil(f.gap() * .2);
                    boolean ink = false;
                    for (int y = center - radius; y <= center + radius; y++)
                        if (y >= 0 && y < h && (gray[y * w + xx] & 255) < 165) ink = true;
                    if (!ink) rules = false;
                }
            }
            if (!rules) continue;
            boolean paper = true;
            for (int dx = (int) Math.ceil(f.gap() * .5); dx <= Math.ceil(f.gap()); dx++) {
                int xx = x + (right ? dx : -dx);
                if (xx < 0 || xx >= w) {
                    paper = false;
                    break;
                }
                for (int rule = 0; rule < 5; rule++) {
                    int center = Math.round(track[0] - rule * track[1]),
                            radius = (int) Math.ceil(f.gap() * .2);
                    for (int y = center - radius; y <= center + radius; y++)
                        if (y < 0 || y >= h || (gray[y * w + xx] & 255) < 230) paper = false;
                }
            }
            if (!paper) continue;
            if (first < 0) first = x;
            last = x;
        }
        if (first < 0 || last - first > f.gap()) return -1;
        return right ? last : first;
    }

    private record DotRow(int first, int last, float x, float y, float x2, float y2, float gap) {}
    private record FadedArch(int left, int startY, int right, int endY, int hits, int drift) {}

    /** Portato quarters can have one faint phrase arch on each side of a printed system break. */
    static ScoreSlurSource appendSeparatedPortato(
            ScoreSlurSource source, ScorePageInterpretation score, int page,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] prepared, byte[] raw,
            int w, int h, Set<PrintedSlurOwners.Tie> tieOwners) {
        if (raw == null || prepared == null || raw == prepared || raw.length != (long) w * h
                || prepared.length != raw.length || score.measures().size() > 256) return source;
        var spans = new ArrayList<>(source.spans());
        var notes = score.notes();
        var bars = score.measures();
        for (int i = 0; i + 1 < bars.size(); i++) {
            var a = bars.get(i);
            var b = bars.get(i + 1);
            if (a.left() - b.left() < .28f || b.top() <= a.bottom()) continue;
            var before = portatoRow(i, a, notes, staffs, prepared, raw, w, h, tieOwners);
            var after = portatoRow(i + 1, b, notes, staffs, prepared, raw, w, h, tieOwners);
            if (before == null || after == null || Math.abs(before.gap - after.gap) > before.gap * .13f
                    || notes.get(before.first).staffStep() != notes.get(after.first).staffStep()
                    || notes.get(before.first).writtenAccidental() != notes.get(after.first).writtenAccidental()
                    || notes.get(before.first).clefBottomDiatonic() >= 0
                            && notes.get(after.first).clefBottomDiatonic() >= 0
                            && notes.get(before.first).clefBottomDiatonic() != notes.get(after.first).clefBottomDiatonic()
                    || after.y - before.y < before.gap * 14
                    || spans.stream().anyMatch(s -> s.start().pageIndex() == page && s.end().pageIndex() == page
                            && s.start().noteIndex() == before.first && s.end().noteIndex() == after.last))
                continue;
            int divider = portatoDivider(a, before, notes.get(before.last).staffStep(), raw, prepared, w, h);
            if (divider < 0) continue;
            float g = before.gap, next = after.gap;
            var tail = fitPortatoArch(prepared, raw, w, h,
                    Math.round(before.x + g * .56f), divider,
                    Math.round(before.y - g * 2.22f), Math.round(before.y2 - g * 2.62f),
                    g, true);
            var lead = fitPortatoArch(prepared, raw, w, h,
                    Math.round(b.left() * w - next * 2.45f), Math.round(after.x2 - next * .09f),
                    Math.round(after.y - next * 2.45f), Math.round(after.y2 - next * 2.54f),
                    next, false);
            if (tail == null || lead == null
                    || Math.abs((before.y2 - tail.endY) / g - (after.y - lead.startY) / next) > .50f)
                continue;
            spans.add(new ScoreSlurPages.Span("printed-page-" + page + "-portato-" + before.first + "-" + after.last,
                    new ScoreSlurPages.Anchor(page, before.first), new ScoreSlurPages.Anchor(page, after.last),
                    ScoreSlurSpan.Placement.ABOVE, ScoreSlurSpan.LineType.SOLID,
                    List.of(portatoArc(page, tail, w, h), portatoArc(page, lead, w, h))));
        }
        return spans.size() == source.spans().size() ? source
                : ScoreSlurSource.capture(spans, source.candidates(), List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static DotRow portatoRow(int bar, MeasureRegion region, List<ScoreNoteEvent> notes,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] prepared, byte[] raw,
            int w, int h, Set<PrintedSlurOwners.Tie> ties) {
        int a = -1, b = -1;
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.measureIndex() != bar || n.staffIndex() != 0) continue;
            if (b >= 0 || n.staffCount() != 2 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.visualSize() != ScoreNoteEvent.VisualSize.FULL
                    || n.stemDirection() >= 0 || n.beamCount() != 0 || n.unbeamedDurationBeats() != 1
                    || n.augmentationDots() != 0 || n.tupletDivisor() != 1
                    || n.tiedFromPrevious() || n.boundaryTies() != 0
                    || n.articulations() != NoteArticulation.STACCATO) return null;
            if (a < 0) a = i; else b = i;
        }
        if (b < 0) return null;
        for (var tie : ties)
            if (tie.startOwner() == a || tie.endOwner() == a || tie.startOwner() == b || tie.endOwner() == b)
                return null;
        var first = notes.get(a);
        var last = notes.get(b);
        if (first.positionInMeasure() > last.positionInMeasure()) {
            int index = a; a = b; b = index;
            var n = first; first = last; last = n;
        }
        if (first.staffStep() != last.staffStep() || first.writtenAccidental() != last.writtenAccidental()
                || first.clefBottomDiatonic() != last.clefBottomDiatonic()) return null;
        float x = (region.left() + (region.right() - region.left()) * first.positionInMeasure()) * w,
                x2 = (region.left() + (region.right() - region.left()) * last.positionInMeasure()) * w;
        float y = first.pageY() * h, y2 = last.pageY() * h, g = 0;
        for (var staff : staffs) {
            if (staff.index() != 0 || staff.count() != 2 || staff.gap() < 13 || staff.gap() > 28) continue;
            float gap = staff.gap();
            if (Math.abs(y + first.staffStep() * gap * .5f - staff.bottom()) > gap * 1.5f
                    || Math.abs(y2 - y) > gap * .36f) continue;
            if (g != 0) return null;
            g = gap;
        }
        if (g == 0 || x2 - x < g * 4 || x2 - x > g * 6.8f
                || !portatoHead(prepared, raw, w, h, a, x, y, first.staffStep(), g)
                || !portatoHead(prepared, raw, w, h, b, x2, y2, last.staffStep(), g)) return null;
        return new DotRow(a, b, x, y, x2, y2, g);
    }

    private static boolean portatoHead(byte[] prepared, byte[] raw, int w, int h,
            int slot, float x, float y, int step, float gap) {
        var head = new PrintedSlurOwners.GeometryHead(slot, x, y, 0, 2, false);
        if (!PrintedSlurOwners.headBody(prepared, w, h, head, gap)
                || !PrintedSlurOwners.headBody(raw, w, h, head, gap)
                || !portatoDot(prepared, raw, w, h, x, y, gap)) return false;
        float floor = y + step * gap * .5f;
        for (float where : new float[] {x - gap * .53f, x, x + gap * .53f}) {
            var a = PrintedDirectionStaff.printedRules(prepared, w, h, where, floor, gap);
            var b = PrintedDirectionStaff.printedRules(raw, w, h, where, floor, gap);
            if (a != null && b != null && Math.abs(a[0] - b[0]) < gap * .16f
                    && Math.abs(floor - a[0]) < gap * .22f && Math.abs(a[1] - b[1]) < gap * .06f)
                return true;
        }
        return false;
    }

    private static boolean portatoDot(byte[] prepared, byte[] raw, int w, int h,
            float headX, float headY, float gap) {
        int left = Math.round(headX - gap * .12f), right = Math.round(headX + gap * .48f);
        int top = Math.round(headY - gap * 1.91f), bottom = Math.round(headY - gap * 1.47f);
        int flank = Math.round(gap * .25f);
        if (left < 1 || right + 1 >= w || top - flank - 1 < 0 || bottom + flank + 1 >= h)
            return false;
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                int count = 0;
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++)
                        if (portatoContrast(raw, w, x + dx, y + dy, flank) >= 24
                                && portatoContrast(prepared, w, x + dx, y + dy, flank) >= 36) count++;
                if (count >= 6) return true;
            }
        }
        return false;
    }

    private static int portatoDivider(MeasureRegion bar, DotRow row, int step,
            byte[] raw, byte[] prepared, int w, int h) {
        int x0 = Math.round(bar.right()*w), center = Math.round(row.y2 + step * row.gap * .5f);
        int top = center - Math.round(row.gap * 3.94f), bottom = center;
        int radius = Math.round(row.gap * .52f), found = -1, best = 0;
        if (top < 0 || bottom >= h || x0 - radius < 0 || x0 + radius >= w) return -1;
        for (int x = x0 - radius; x <= x0 + radius; x++) {
            int hits = 0;
            for (int y = top; y <= bottom; y++)
                if ((raw[y*w+x] & 255) < 180 && (prepared[y*w+x] & 255) < 150) hits++;
            if (hits > best && hits >= (bottom - top + 1) * .82f) {
                best = hits;
                found = x;
            }
        }
        return found;
    }

    private static FadedArch fitPortatoArch(byte[] prepared, byte[] raw, int w, int h,
            int baseLeft, int baseRight, int baseStart, int baseEnd, float g, boolean outgoing) {
        if (baseRight - baseLeft < g * 7 || baseRight - baseLeft > g * 11.3f) return null;
        int yRange = Math.round(g * .23f), side = Math.round(g * .24f), step = Math.max(3,Math.round(g * .16f));
        int flank = Math.round(g * .24f), yRadius = Math.max(2,Math.round(g * .14f));
        int maxLift = Math.round(g * 1.51f), minLift = Math.round(g * .85f);
        if (baseLeft - side < 0 || baseRight + side >= w
                || Math.min(baseStart,baseEnd) - yRange - maxLift - flank - yRadius < 0
                || Math.max(baseStart,baseEnd) + yRange + flank + yRadius >= h) return null;
        FadedArch best = null;
        for (int delta = -side; delta <= side; delta += Math.max(1,side)) {
            int left = outgoing ? baseLeft + delta : baseLeft;
            int right = outgoing ? baseRight : baseRight + delta;
            int sampleCount = (right - left) / step + 1;
            for (int a = baseStart - yRange; a <= baseStart + yRange; a += 2)
                for (int b = baseEnd - yRange; b <= baseEnd + yRange; b += 2)
                    for (int lift = minLift; lift <= maxLift; lift += 2) {
                        int hits = 0, drift = 0, first = -1, last = -1, firstY = 0, lastY = 0, darkMiddle = 0;
                        for (int i = 0; i < sampleCount; i++) {
                            int x = left+i*step;
                            float f = (x-left)/(float)(right-left);
                            int line = Math.round(a+(b-a)*f-4*lift*f*(1-f));
                            int miss = yRadius + 1, power = 0, witnessedY = 0;
                            for(int dy = -yRadius; dy <= yRadius; dy++) {
                                int y=line+dy;
                                int q=portatoContrast(prepared,w,x,y,flank), r=portatoContrast(raw,w,x,y,flank);
                                if (q < 23 || r < 12) continue;
                                if (Math.abs(dy) < miss) {
                                    miss = Math.abs(dy);
                                    power = r;
                                    witnessedY = y;
                                }
                            }
                            if (miss > yRadius) continue;
                            if (first < 0) {
                                first = i;
                                firstY = witnessedY;
                            }
                            last = i;
                            lastY = witnessedY;
                            hits++;
                            drift+=miss;
                            if (f > .26f && f < .72f && power >= 36) darkMiddle++;
                        }
                        if (hits < sampleCount*.68f || darkMiddle < sampleCount*.25f
                                || first*step > g * (outgoing ? 1.75f : .65f)
                                || (sampleCount-1-last)*step > g * (outgoing ? .66f : .60f)) continue;
                        if (best == null || hits > best.hits || hits == best.hits && drift < best.drift)
                            best = new FadedArch(left + first * step, firstY, left + last * step, lastY, hits, drift);
                    }
        }
        return best;
    }

    private static int portatoContrast(byte[] ink,int w,int x,int y,int flank) {
        int at = y*w+x, core = ink[at] & 255;
        if (core > 216) return 0;
        return Math.min(ink[at - flank * w] & 255, ink[at + flank * w] & 255) - core;
    }

    private static ScoreSlurSpan.ArcEvidence portatoArc(int page,FadedArch a,int w,int h) {
        return new ScoreSlurSpan.ArcEvidence(page,a.left/(float)w,a.startY/(float)h,a.right/(float)w,a.endY/(float)h);
    }



}
