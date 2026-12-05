// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Additive recognition of isolated grace-to-principal bows in an exact staff contrast field.
 * This derived feature view never erases source ink, changes a head, or grants background ownership. */
final class CalibratedGraceSlurs {
    record Observed(
            PrintedSlurPageCapture.Frame<?> frame,
            PrintedSlurContours.Bow bow,
            int graceOwner,
            int principalOwner) {}

    private record Band(int x, int top, int bottom) {}

    private final List<ScoreNoteEvent> notes;
    private final byte[] gray;
    private final int width, height;
    private final LiteralStaffContrast.Budget budget;

    CalibratedGraceSlurs(List<ScoreNoteEvent> notes, byte[] gray, int width, int height) {
        this(notes, gray, width, height, 8000000);
    }

    CalibratedGraceSlurs(
            List<ScoreNoteEvent> notes, byte[] gray, int width, int height, long allowance) {
        if (notes == null
                || gray == null
                || width < 3
                || height < 3
                || gray.length != (long) width * height)
            throw new IllegalArgumentException("Invalid grace source");
        this.notes = notes;
        this.gray = gray;
        this.width = width;
        this.height = height;
        budget = new LiteralStaffContrast.Budget(allowance);
    }

    List<Observed> discover(List<? extends PrintedSlurPageCapture.Frame<?>> frames) {
        var out = new ArrayList<Observed>();
        for (var frame : frames) {
            if (!budget.take(frame.heads().size() * 64L)) return List.of();
            for (var grace : frame.heads()) {
                if (!validNote(grace) || !grace.grace()) continue;
                float gap = frame.track().at(grace.x())[1];
                var gn = notes.get(grace.owner());
                int graceStem = gn.stemDirection();
                if ((gn.articulations() & NoteOrnament.GRACE) == 0)
                    continue;
                boolean clustered = false;
                for (var other : frame.heads())
                    if (other.owner() != grace.owner()
                            && other.grace()
                            && Math.abs(other.x() - grace.x()) < 3 * gap) clustered = true;
                if (clustered) {
                    var pair = discoverPair(frame, grace, gap);
                    if (pair != null) out.add(pair);
                    continue;
                }
                var possible = new ArrayList<PrintedSlurOwners.Location>();
                for (var other : frame.heads())
                    if (validNote(other)
                            && !other.grace()
                            && other.staffIndex() == grace.staffIndex()
                            && other.staffCount() == grace.staffCount()
                            && other.x() > grace.x()
                            && other.x() - grace.x() <= 3 * gap
                            && notes.get(other.owner()).measureIndex() == gn.measureIndex())
                        possible.add(other);
                possible.sort(Comparator.comparingDouble(PrintedSlurOwners.Location::x));
                if (possible.isEmpty()
                        || possible.size() > 1
                                && possible.get(1).x() - possible.get(0).x() <= gap * .3f) continue;
                var principal = possible.get(0);
                var pn = notes.get(principal.owner());
                if (graceStem <= 0 && pn.stemDirection() == -1 && pn.beamCount() == 0
                        && budget.take((long) Math.ceil(gap * gap * 256 + 1024))
                        && PrintedSlurOwners.headBody(gray, width, height, grace, gap)
                        && PrintedSlurOwners.headBody(gray, width, height, principal, gap)
                        && ShortDownstemGrace.proves(gray, width, height, grace.x(), grace.y(), gap)) {
                    var bow = DetachedPrintedBow.aboveShortGrace(gray, width, height, frame.track(),
                            grace.x(), grace.y(), principal.x(), principal.y(), gap);
                    if (bow != null) out.add(new Observed(frame, bow, grace.owner(), principal.owner()));
                    continue;
                }
                if (Math.abs(graceStem) != 1 || pn.stemDirection() != -graceStem) continue;
                if (!budget.take((long) Math.ceil(gap * gap * 64 + 1024))) return List.of();
                if (!PrintedSlurOwners.headBody(gray, width, height, grace, gap)
                        || !PrintedSlurOwners.headBody(gray, width, height, principal, gap))
                    continue;
                if (PrintedStemDirection.detect(
                                gray, width, height, principal.x(), principal.y(), gap)
                        != -graceStem) continue;
                int left = Math.max(frame.left(), Math.round(grace.x() - 2 * gap)),
                        right = Math.min(frame.right(), Math.round(grace.x() + 3 * gap));
                float top = frame.track().at(grace.x())[0] - 4 * gap;
                var reference =
                        LiteralStaffContrast.observe(
                                gray, width, height, left, right, top, gap, budget);
                if (budget.exhausted()) return List.of();
                if (reference.field().isEmpty()) continue;
                var bows =
                        recognize(
                                reference.field().orElseThrow(),
                                frame,
                                grace,
                                principal,
                                graceStem,
                                gap);
                if (budget.exhausted()) return List.of();
                if (bows.size() == 1)
                    out.add(new Observed(frame, bows.get(0), grace.owner(), principal.owner()));
            }
        }
        return budget.exhausted() ? List.of() : List.copyOf(out);
    }

    private Observed discoverPair(PrintedSlurPageCapture.Frame<?> frame,
            PrintedSlurOwners.Location first, float gap) {
        if (first.owner() + 2 >= notes.size()) return null;
        var opening = notes.get(first.owner());
        var middle = notes.get(first.owner() + 1);
        var principal = notes.get(first.owner() + 2);
        int stem = middle.stemDirection();
        if (opening.beamCount() < 1 || middle.beamCount() < 1 || Math.abs(stem) != 1
                || opening.stemDirection() == -stem || principal.stemDirection() != stem
                || (middle.articulations() & NoteOrnament.GRACE) == 0
                || (principal.articulations() & NoteOrnament.GRACE) != 0
                || opening.measureIndex() != middle.measureIndex()
                || opening.measureIndex() != principal.measureIndex()) return null;
        PrintedSlurOwners.Location second = null, end = null;
        for (var head : frame.heads()) {
            if (head.staffIndex() != first.staffIndex() || head.staffCount() != first.staffCount()
                    || !validNote(head)) continue;
            if (head.owner() == first.owner() + 1) second = head;
            if (head.owner() == first.owner() + 2) end = head;
            if (head.grace() && head.owner() != first.owner() && head.owner() != first.owner() + 1
                    && Math.abs(head.x() - first.x()) < 3 * gap) return null;
        }
        if (second == null || end == null || !second.grace() || end.grace()
                || second.x() - first.x() < .65f * gap || second.x() - first.x() > 2 * gap
                || end.x() - second.x() < .65f * gap || end.x() - first.x() > 4.5f * gap
                || !budget.take((long) Math.ceil(gap * gap * 96 + 1024))
                || !PrintedSlurOwners.headBody(gray, width, height, first, gap)
                || !PrintedSlurOwners.headBody(gray, width, height, second, gap)
                || !PrintedSlurOwners.headBody(gray, width, height, end, gap)
                || PrintedStemDirection.detect(gray, width, height, end.x(), end.y(), gap) != stem) return null;
        var bow = readPair(frame, first, second, end, stem, gap);
        return bow == null ? null : new Observed(frame, bow, first.owner(), end.owner());
    }

    /** Trace one isolated bow on the open side of a two-head grace group. */
    private PrintedSlurContours.Bow readPair(
            PrintedSlurPageCapture.Frame<?> frame,
            PrintedSlurOwners.Location start, PrintedSlurOwners.Location middle,
            PrintedSlurOwners.Location end, int stem, float gap) {
        int side = stem;
        int left = Math.round(start.x() - gap * .55f);
        int right = Math.round(end.x() + gap * .55f);
        float extreme = side < 0 ? Math.min(middle.y(), Math.min(start.y(), end.y()))
                : Math.max(middle.y(), Math.max(start.y(), end.y()));
        float opposite = side < 0 ? Math.max(start.y(), end.y()) : Math.min(start.y(), end.y());
        int top = Math.round(side < 0 ? extreme - gap * 1.65f : opposite + gap * .25f);
        int bottom = Math.round(side < 0 ? opposite - gap * .25f : extreme + gap * 1.65f);
        if (left < frame.left() || right > frame.right() || top < 0 || bottom >= height
                || left < 0 || right >= width || top > bottom || left > right
                || !budget.take((long) (right - left + 1) * (bottom - top + 1) * 16)) return null;
        var window = RawNumeralComponents.captureLongWindow(gray, width, height, left, top, right, bottom, 130);
        PrintedSlurContours.Bow selected = null;
        for (var ink : window.components()) {
            if (Math.abs(ink.left - start.x()) > .45f * gap || Math.abs(ink.right - end.x()) > .45f * gap
                    || ink.top <= top || ink.bottom >= bottom || ink.left <= left || ink.right >= right) continue;
            int span = ink.right - ink.left + 1;
            int[] first = new int[span], last = new int[span], count = new int[span];
            Arrays.fill(first, Integer.MAX_VALUE);
            for (int i = 0; i < ink.size(); i++) {
                int pixel = ink.pixel(i), y = pixel / width, x = pixel % width - ink.left;
                first[x] = Math.min(first[x], y);
                last[x] = Math.max(last[x], y);
                count[x]++;
            }
            var runs = new ArrayList<PrintedSlurContours.ForeignRun>();
            for (int x = 0; x < span; x++) {
                if (count[x] == 0 || count[x] != last[x] - first[x] + 1
                        || count[x] > gap * .47f) break;
                runs.add(new PrintedSlurContours.ForeignRun(ink.left + x,
                        List.of(new PrintedSlurContours.RawBand(first[x], last[x]))));
            }
            if (runs.size() != span) continue;
            var bow = PrintedSlurContours.fitPixelCells(runs, frame.track());
            if (bow == null || bow.above() != (side < 0)) continue;
            if (side * (bow.start().y() - start.y()) < gap * .4f
                    || side * (bow.end().y() - end.y()) < gap * .4f) continue;
            if (selected != null) return null;
            selected = bow;
        }
        return selected;
    }

    long workRemaining() {
        return budget.remaining();
    }

    private boolean validNote(PrintedSlurOwners.Location h) {
        return h.owner() >= 0
                && h.owner() < notes.size()
                && notes.get(h.owner()).staffIndex() == h.staffIndex()
                && notes.get(h.owner()).staffCount() == h.staffCount();
    }

    private List<PrintedSlurContours.Bow> recognize(
            LiteralStaffContrast.Field field,
            PrintedSlurPageCapture.Frame<?> frame,
            PrintedSlurOwners.Location grace,
            PrintedSlurOwners.Location principal,
            int graceStem,
            float gap) {
        int left = field.left(),
                right = field.right(),
                top = field.firstY(),
                bottom = field.lastY(),
                w = right - left + 1,
                h = bottom - top + 1;
        long headWork = 0;
        for (var head : frame.heads()) {
            float g = frame.track().at(head.x())[1];
            headWork += (long) Math.ceil(g * g * 32 + 128);
        }
        if (!budget.take((long) w * h * 64 + headWork)) return List.of();
        boolean[] core = new boolean[w * h], extra = new boolean[w * h];
        var visible = new ArrayList<PrintedSlurOwners.Location>();
        for (var head : frame.heads())
            if (PrintedSlurOwners.headBody(
                    gray, width, height, head, frame.track().at(head.x())[1])) visible.add(head);
        var hints =
                PrintedSlurOwners.headEvidence(frame.heads(), gray, width, height, frame.track());
        boolean[] headFringe = new boolean[w * h];
        for (var head : visible) {
            float g = frame.track().at(head.x())[1];
            for (int yy = Math.max(top, Math.round(head.y() - .55f * g));
                    yy <= bottom && yy <= head.y() + .55f * g;
                    yy++)
                for (int xx = Math.max(left, Math.round(head.x() - .72f * g));
                        xx <= right && xx <= head.x() + .72f * g;
                        xx++) {
                    double dx = (xx - head.x()) / (.72 * g), dy = (yy - head.y()) / (.55 * g);
                    if (dx * dx + dy * dy <= 1) headFringe[(yy - top) * w + xx - left] = true;
                }
        }
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                var cell = field.cell(x, y);
                boolean ink = cell.kind() == LiteralStaffContrast.Kind.EXTRA_CORE,
                        fringe = cell.kind() == LiteralStaffContrast.Kind.EXTRA_FRINGE;
                if (!ink && !fringe || hints.contains(x, y)) continue;
                // The old independently visible head ellipse also bounds weak head-proximal
                // proposal fringe. It is excluded from this feature view, never called paper.
                boolean nearHead =
                        fringe && cell.observed() > 205 && headFringe[(y - top) * w + x - left];
                if (nearHead) continue;
                int p = (y - top) * w + x - left;
                core[p] = ink;
                extra[p] = true;
            }
        int side = graceStem > 0 ? 1 : -1;
        int first = Math.max(top, Math.round(grace.y() + Math.min(side * .4f, side * 1.8f) * gap));
        int last =
                Math.min(bottom, Math.round(grace.y() + Math.max(side * .4f, side * 1.8f) * gap));
        int maximum = Math.max(2, Math.round(gap * .42f));
        // Weak complete bands can support the taper or a short carrier crossing.
        // They cannot turn a tall unknown shaft/body into a thin curve.
        for (int x = left; x <= right; x++)
            for (int y = first; y <= last; ) {
                int p = (y - top) * w + x - left;
                if (!extra[p]) {
                    y++;
                    continue;
                }
                int begin = y;
                boolean strong = false;
                while (y <= last && extra[(y - top) * w + x - left]) {
                    strong |= core[(y - top) * w + x - left];
                    y++;
                }
                if (!strong && y - begin <= maximum)
                    for (int yy = begin; yy < y; yy++) core[(yy - top) * w + x - left] = true;
            }
        var bands = new ArrayList<Band>();
        var unowned = new ArrayList<Band>();
        var columns = new ArrayList<List<Integer>>(Collections.nCopies(w, null));
        for (int x = left; x <= right; x++)
            for (int y = top; y <= bottom; ) {
                if (!core[(y - top) * w + x - left]) {
                    y++;
                    continue;
                }
                int begin = y;
                while (y <= bottom && core[(y - top) * w + x - left]) y++;
                var band = new Band(x, begin, y - 1);
                if (y - begin > maximum) {
                    unowned.add(band);
                    continue;
                }
                int id = bands.size();
                bands.add(band);
                if (columns.get(x - left) == null) columns.set(x - left, new ArrayList<>());
                columns.get(x - left).add(id);
            }
        if (bands.size() > 4096 || unowned.size() > 4096) return List.of();
        int[] parents = new int[bands.size()];
        for (int i = 0; i < parents.length; i++) parents[i] = i;
        for (int x = 1; x < w; x++) {
            var a = columns.get(x - 1);
            var b = columns.get(x);
            if (a == null || b == null) continue;
            for (int i : a)
                for (int j : b) {
                    var aa = bands.get(i);
                    var bb = bands.get(j);
                    if (aa.top() <= bb.bottom() + 1 && bb.top() <= aa.bottom() + 1)
                        parents[root(j, parents)] = root(i, parents);
                }
        }
        var groups = new LinkedHashMap<Integer, List<Band>>();
        for (int i = 0; i < bands.size(); i++)
            groups.computeIfAbsent(root(i, parents), k -> new ArrayList<>()).add(bands.get(i));
        boolean rawStem =
                PrintedStemDirection.detect(gray, width, height, principal.x(), principal.y(), gap)
                        == -graceStem;
        var out = new ArrayList<PrintedSlurContours.Bow>();
        for (var component : groups.values()) {
            if (component.size() < 12) continue;
            if (!budget.take(component.size() * (unowned.size() * 16L + 512) + headWork))
                return List.of();
            var runs = new ArrayList<PrintedSlurContours.ForeignRun>();
            boolean valid = true;
            int previous = -1;
            for (var b : component) {
                if (b.x() <= previous
                        || b.x() == left
                        || b.x() == right
                        || b.top() == top
                        || b.bottom() == bottom) {
                    valid = false;
                    break;
                }
                previous = b.x();
                for (var u : unowned)
                    if (Math.abs(u.x() - b.x()) <= 1
                            && u.top() <= b.bottom() + 1
                            && b.top() <= u.bottom() + 1) {
                        float edge = principal.x() + (graceStem > 0 ? -.6f : .6f) * gap;
                        if (!rawStem || Math.abs(u.x() - edge) > .3f * gap) {
                            valid = false;
                            break;
                        }
                    }
                if (!valid) break;
                runs.add(
                        new PrintedSlurContours.ForeignRun(
                                b.x(),
                                List.of(new PrintedSlurContours.RawBand(b.top(), b.bottom()))));
            }
            if (!valid) continue;
            var bow = PrintedSlurContours.fitPixelCells(runs, frame.track());
            if (bow == null || bow.above() != (graceStem < 0)) continue;
            double startClear = side * (bow.start().y() - grace.y()) / gap,
                    endClear = side * (bow.end().y() - principal.y()) / gap;
            if (startClear < .2 || startClear > 2 || endClear < .2 || endClear > 2) continue;
            var bound =
                    PrintedSlurOwners.bindPixelCells(
                            "calibrated-grace",
                            0,
                            bow,
                            frame.heads(),
                            gray,
                            width,
                            height,
                            frame.track());
            if (bound.span().isEmpty()) continue;
            var span = bound.span().orElseThrow();
            if (span.start().noteIndex() == grace.owner()
                    && span.end().noteIndex() == principal.owner()) out.add(bow);
        }
        return out;
    }

    /** A bow above three beamed graces can touch the beam fringe in a contrast-prepared scan. */
    static ScoreSlurSource appendUpperGraceTrios(ScoreSlurSource source, ScorePageInterpretation score,
            int page, List<PrintedSlurOwners.Head> heads, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] original, byte[] prepared, byte[] labels, int w, int h,
            Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || original == prepared || original.length != (long) w * h
                || prepared.length != original.length || labels == null || labels.length != original.length)
            return source;
        var spans = new ArrayList<>(source.spans());
        var notes = score.notes();
        int attempts = 16;
        for (int i = 0; i + 2 < heads.size(); i++) {
            var a = heads.get(i);
            var middle = heads.get(i + 1);
            var b = heads.get(i + 2);
            var first = notes.get(a.owner());
            var next = notes.get(middle.owner());
            var last = notes.get(b.owner());
            if (!sameDescendingGrace(a, middle, first, next)
                    || !sameDescendingGrace(middle, b, next, last)
                    || first.beamCount() != 2 || first.stemDirection() != 1
                    || i > 0 && sameGraceAttack(a, heads.get(i - 1))
                    || i + 3 < heads.size() && sameGraceAttack(a, heads.get(i + 3))
                    || spans.stream().anyMatch(s -> s.start().pageIndex() == page
                            && s.start().noteIndex() == a.owner() && s.placement() == ScoreSlurSpan.Placement.ABOVE))
                continue;
            var staff = graceStaff(staffs, score.measures().get(first.measureIndex()), h);
            if (staff == null) continue;
            float gap = staff.gap(), dx = b.x() - a.x();
            boolean compactRaster = InclinedStaffSlurs.smallStaff(staff);
            if (dx < gap * (compactRaster ? 3.4f : 2.95f) || dx > gap * 4.65f
                    || middle.x() - a.x() < gap || b.x() - middle.x() < gap) continue;
            if (attempts-- == 0) break;
            var track = compactRaster ? InclinedStaffSlurs.refit(original, prepared, w, h, a, b, first, last, gap)
                    : wideGraceTrack(original, prepared, w, h, a, b, staff);
            if (track == null || !PrintedSlurOwners.headBody(original, w, h, middle, gap)
                    || !PrintedSlurOwners.headBody(prepared, w, h, middle, gap)) continue;
            int left = Math.round(a.x() - .8f * gap), right = Math.round(b.x() + .8f * gap);
            int top = Math.round(Math.min(a.y(), b.y()) - 4 * gap);
            int bottom = Math.round(Math.max(a.y(), b.y()) + 2 * gap);
            if (left < 0 || right >= w || top < 0 || bottom >= h) continue;
            if (!compactRaster) {
                var paired = wideGraceSlur(page, a, b, original, prepared, labels, w, h,
                        left, top, right, bottom, track, gap, ties);
                if (paired != null) spans.add(paired);
                continue;
            }
            var lane = heads.subList(Math.max(0, i - 2), Math.min(heads.size(), i + 8));
            var evidence = PrintedSlurOwners.headEvidence(lane, original, w, h, track);
            var curves = PrintedSlurContours.find(original, labels, w, h, left, top, right, bottom,
                    track, rejected -> {}, evidence);
            if (curves.limitReached()) continue;
            ScoreSlurPages.Span unique = null;
            for (var bow : curves.bows()) {
                if (!bow.above() || bow.rmsInGaps() > .09f || bow.bendInGaps() < .46f
                        || bow.bendInGaps() > 1.08f || bow.end().x() - bow.start().x() < dx * .84f
                        || Math.abs(bow.start().x() - a.x()) > .60f * gap
                        || Math.abs(bow.end().x() - b.x()) > .60f * gap
                        || !separatedGraceTrace(original, w, h, bow, gap)
                        || !separatedGraceTrace(prepared, w, h, bow, gap)) continue;
                String id = "printed-page-" + page + "-upper-grace-" + a.owner();
                var raw = PrintedSlurOwners.resolve(id, page, bow, lane, ties, original, w, h, track).span().orElse(null);
                var ready = PrintedSlurOwners.resolve(id, page, bow, lane, ties, prepared, w, h, track).span().orElse(null);
                if (raw == null || ready == null || raw.start().noteIndex() != a.owner()
                        || raw.end().noteIndex() != b.owner() || !raw.start().equals(ready.start())
                        || !raw.end().equals(ready.end())) continue;
                if (unique != null) { unique = null; break; }
                unique = raw;
            }
            if (unique != null) spans.add(unique);
        }
        if (spans.size() == source.spans().size()) return source;
        return ScoreSlurSource.capture(spans, source.candidates(),
                List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static PlayingTechniqueDetector.Staff graceStaff(
            List<PlayingTechniqueDetector.Staff> staffs, MeasureRegion bar, int height) {
        PlayingTechniqueDetector.Staff match = null;
        for (var staff : staffs) {
            float center = (staff.top() + staff.bottom()) * .5f / height;
            if (staff.count() != 1 || staff.gap() < 8.5f || staff.gap() > 20
                    || center < bar.top() || center >= bar.bottom()) continue;
            if (match != null) return null;
            match = staff;
        }
        return match;
    }

    private static StaffPitchTrack wideGraceTrack(byte[] raw, byte[] ready, int w, int h,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, PlayingTechniqueDetector.Staff staff) {
        return graceTrack(raw, ready, w, h, a, b, staff.gap(), staff.bottom(), staff.bottom());
    }

    private static StaffPitchTrack graceTrack(byte[] raw, byte[] ready, int w, int h,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float gap, float firstFloor, float lastFloor) {
        var samples = new ArrayList<float[]>();
        for (int k = -2; k <= 6; k++) {
            float fraction = k / 4f;
            float x = a.x() + (b.x() - a.x()) * fraction;
            float floor = firstFloor + (lastFloor - firstFloor) * fraction;
            var p = PrintedDirectionStaff.printedRules(raw, w, h, x, floor, gap);
            var q = PrintedDirectionStaff.printedRules(ready, w, h, x, floor, gap);
            if (p != null && q != null && Math.abs(p[0] - q[0]) <= gap * .16f
                    && Math.abs(p[1] - q[1]) <= gap * .08f)
                samples.add(new float[] {x, (p[0] + q[0]) * .5f, (p[1] + q[1]) * .5f});
        }
        if (samples.size() < 6 || samples.get(0)[0] >= a.x() || samples.get(samples.size() - 1)[0] <= b.x())
            return null;
        return StaffPitchTrack.fromVerifiedSamples(samples);
    }

    private static ScoreSlurPages.Span wideGraceSlur(int page, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            byte[] raw, byte[] ready, byte[] labels, int w, int h, int left, int top, int right, int bottom,
            StaffPitchTrack track, float gap, Set<PrintedSlurOwners.Tie> ties) {
        if (ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))) return null;
        var p = wideGraceBow(raw, labels, w, h, left, top, right, bottom, a, b, track, gap);
        var q = wideGraceBow(ready, labels, w, h, left, top, right, bottom, a, b, track, gap);
        if (p == null || !OuterRuleSlurInk.sameStroke(p, q)) return null;
        return new ScoreSlurPages.Span("printed-page-" + page + "-upper-grace-" + a.owner(),
                new ScoreSlurPages.Anchor(page, a.owner()), new ScoreSlurPages.Anchor(page, b.owner()),
                ScoreSlurSpan.Placement.ABOVE, ScoreSlurSpan.LineType.SOLID,
                List.of(new ScoreSlurSpan.ArcEvidence(page, p.start().x() / (float) w, p.start().y() / h,
                        p.end().x() / (float) w, p.end().y() / h)));
    }

    private static PrintedSlurContours.Bow wideGraceBow(byte[] ink, byte[] labels, int w, int h,
            int left, int top, int right, int bottom, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            StaffPitchTrack track, float gap) {
        int width = right - left + 1, height = bottom - top + 1;
        var parts = OuterRuleSlurInk.symbolComponents(ink, labels, w, left, top, width, height);
        PrintedSlurContours.Bow accepted = null;
        for (var part : parts.components()) {
            int first = left + part.left, last = left + part.right;
            if (first <= left || last >= right || part.top == 0 || part.bottom == height - 1
                    || last - first < (b.x() - a.x()) * .83f
                    || first - a.x() < 0 || first - a.x() > gap * .84f
                    || last - b.x() < 0 || last - b.x() > gap * .84f) continue;
            var columns = DetachedLedgerSlurComponents.columns(part, width, gap, left, top);
            var bow = PrintedSlurContours.fitPixelCells(columns, track);
            if (bow == null || !bow.above() || bow.bendInGaps() < .46f || bow.bendInGaps() > 1.08f
                    || bow.rmsInGaps() > .07f || !separatedGraceTrace(ink, w, h, bow, gap)
                    || !graceShaftBelow(ink, w, h, a, bow.start(), gap)
                    || !graceShaftBelow(ink, w, h, b, bow.end(), gap)) continue;
            if (accepted != null) return null;
            accepted = bow;
        }
        return accepted;
    }

    /** At larger sampling scales a cap can finish over the grace beam instead of its head.
     * Verify the visible shaft up to that beam in the same plane as the cap. */
    private static boolean graceShaftBelow(byte[] ink, int w, int h, PrintedSlurOwners.Head head,
            PrintedSlurContours.Point tip, float gap) {
        float clearance = (head.y() - tip.y()) / gap;
        if (clearance < 2.05f || clearance > 3.45f
                || !PrintedSlurOwners.headBody(ink, w, h, head, gap)) return false;
        int left = Math.round(Math.max(head.x() + .26f * gap, tip.x() - .42f * gap));
        int right = Math.round(Math.min(head.x() + .84f * gap, tip.x() + .42f * gap));
        int top = Math.round(tip.y() + .71f * gap), bottom = Math.round(head.y() - .19f * gap);
        int thinFrom = Math.round(tip.y() + 1.48f * gap);
        int side = Math.max(3, Math.round(.26f * gap));
        if (left - side < 0 || right + side >= w || top < 0 || bottom >= h || bottom - thinFrom < gap * .38f)
            return false;
        for (int x = left; x <= right; x++) {
            int dark = 0, thin = 0, missing = 0, longest = 0;
            for (int y = top; y <= bottom; y++) {
                int at = y * w + x;
                int tone = ink[at] & 255;
                if (tone < 158) {
                    dark++;
                    missing = 0;
                    if (y >= thinFrom && Math.max(ink[at - side] & 255, ink[at + side] & 255) - tone >= 22)
                        thin++;
                } else longest = Math.max(longest, ++missing);
            }
            if (dark >= (bottom - top + 1) * .87f && longest <= 2 && thin >= (bottom - thinFrom + 1) * .53f)
                return true;
        }
        return false;
    }

    /** The underside of a compact, descending grace trio can meet the local lower rules. */
    static ScoreSlurSource appendLowerGraceTrios(ScoreSlurSource source, ScorePageInterpretation score,
            int page, List<PrintedSlurOwners.Head> heads, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] original, byte[] prepared, byte[] labels, int w, int h,
            Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || original == prepared || original.length != (long) w * h
                || prepared.length != original.length || labels == null || labels.length != original.length)
            return source;
        var spans = new ArrayList<>(source.spans());
        var notes = score.notes();
        int attempts = 16;
        for (int i = 0; i + 2 < heads.size(); i++) {
            var a = heads.get(i);
            var middle = heads.get(i + 1);
            var b = heads.get(i + 2);
            var first = notes.get(a.owner());
            var next = notes.get(middle.owner());
            var last = notes.get(b.owner());
            if (!sameDescendingGrace(a, middle, first, next) || !sameDescendingGrace(middle, b, next, last)
                    || first.beamCount() != 2 || first.stemDirection() != 1
                    || first.staffStep() < 4 || first.staffStep() > 6
                    || i > 0 && sameGraceAttack(a, heads.get(i - 1))
                    || i + 3 < heads.size() && sameGraceAttack(a, heads.get(i + 3))
                    || spans.stream().anyMatch(s -> s.start().pageIndex() == page && s.start().noteIndex() == a.owner()
                            && s.placement() == ScoreSlurSpan.Placement.BELOW)) continue;
            var staff = graceStaff(staffs, score.measures().get(first.measureIndex()), h);
            if (staff == null || InclinedStaffSlurs.smallStaff(staff)) continue;
            float gap = staff.gap(), dx = b.x() - a.x();
            if (dx < gap * 2.20f || dx > gap * 2.77f || middle.x() - a.x() < gap
                    || b.x() - middle.x() < gap) continue;
            if (attempts-- == 0) break;
            float firstFloor = a.y() + first.staffStep() * gap * .5f;
            float lastFloor = b.y() + last.staffStep() * gap * .5f;
            var track = graceTrack(original, prepared, w, h, a, b, gap, firstFloor, lastFloor);
            if (track == null || !PrintedSlurOwners.headBody(original, w, h, middle, gap)
                    || !PrintedSlurOwners.headBody(prepared, w, h, middle, gap)) continue;
            int left = Math.round(a.x() - 1.45f * gap), right = Math.round(b.x() + 1.45f * gap);
            int top = Math.round(a.y() - 2.5f * gap), bottom = Math.round(b.y() + 2 * gap);
            if (left < 0 || right >= w || top < 0 || bottom >= h) continue;
            var lane = heads.subList(Math.max(0, i - 2), Math.min(heads.size(), i + 7));
            var evidence = PrintedSlurOwners.headEvidence(lane, original, w, h, track);
            var curves = PrintedSlurContours.find(original, labels, w, h, left, top, right, bottom,
                    track, rejected -> {}, evidence);
            if (curves.limitReached()) continue;
            ScoreSlurPages.Span unique = null;
            for (var bow : curves.bows()) {
                if (bow.above() || bow.rmsInGaps() > .13f || bow.bendInGaps() < .41f || bow.bendInGaps() > .76f
                        || bow.end().x() - bow.start().x() < .87f * dx
                        || Math.abs(bow.start().x() - a.x()) > gap * .40f
                        || Math.abs(bow.end().x() - b.x()) > gap * .40f
                        || !lowerGraceRidge(original, prepared, labels, w, h, a, b, track, bow, gap)) continue;
                String id = "printed-page-" + page + "-lower-grace-" + a.owner();
                var raw = PrintedSlurOwners.resolve(id, page, bow, lane, ties, original, w, h, track).span().orElse(null);
                var ready = PrintedSlurOwners.resolve(id, page, bow, lane, ties, prepared, w, h, track).span().orElse(null);
                if (raw == null || ready == null || raw.start().noteIndex() != a.owner()
                        || raw.end().noteIndex() != b.owner() || !raw.start().equals(ready.start())
                        || !raw.end().equals(ready.end())) continue;
                if (unique != null) { unique = null; break; }
                unique = raw;
            }
            if (unique != null) spans.add(unique);
        }
        if (spans.size() == source.spans().size()) return source;
        return ScoreSlurSource.capture(spans, source.candidates(),
                List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static boolean lowerGraceRidge(byte[] raw, byte[] prepared, byte[] labels, int w, int h,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, StaffPitchTrack track,
            PrintedSlurContours.Bow bow, float gap) {
        int left = bow.start().x(), span = bow.end().x() - left;
        int flank = Math.round(gap * .40f), below = Math.round(gap * .41f);
        int supported = 0, firstArm = 0, secondArm = 0, center = 0, lastX = left;
        for (var p : bow.points()) {
            int x = p.x();
            float phase = (x - left) / (float) span;
            float headY = a.y() + (b.y() - a.y()) * (x - a.x()) / (b.x() - a.x());
            int top = Math.max(Math.round(p.y() - .12f * gap), Math.round(headY + .34f * gap));
            int bottom = Math.min(Math.round(p.y()) + below, Math.round(track.at(x)[0] + .15f * gap));
            if (top - flank < 0 || bottom >= h) return false;
            for (int y = top; y <= bottom; y++) {
                int at = y * w + x;
                if (labels[at] != OmrMeasurePostProcessor.SYMBOL
                        || !observedRidge(raw, at, flank * w) || !observedRidge(prepared, at, flank * w)) continue;
                if (supported > 0 && x - lastX > gap * .44f) return false;
                supported++;
                lastX = x;
                if (phase <= .27f) firstArm++;
                if (phase >= .70f) secondArm++;
                if (phase > .34f && phase < .66f) center++;
                break;
            }
        }
        return supported >= .71f * span && firstArm >= .11f * span && secondArm >= .10f * span
                && center >= .23f * span;
    }

    private static boolean observedRidge(byte[] ink, int pixel, int flank) {
        int tone = ink[pixel] & 255;
        return tone <= 152 && (ink[pixel - flank] & 255) - tone >= 23;
    }

    private static boolean sameGraceAttack(PrintedSlurOwners.Head a, PrintedSlurOwners.Head b) {
        return a.grace() && b.grace() && a.attack() == b.attack() && a.voice() == b.voice()
                && a.staffIndex() == b.staffIndex() && a.staffCount() == b.staffCount();
    }

    private static boolean sameDescendingGrace(PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            ScoreNoteEvent first, ScoreNoteEvent last) {
        return a.staffCount() == 1 && sameGraceAttack(a, b) && b.owner() == a.owner() + 1
                && b.graceOrder() == a.graceOrder() + 1 && a.soundingPitch() > b.soundingPitch()
                && b.soundingPitch() >= 0 && first.measureIndex() == last.measureIndex()
                && first.staffStep() == last.staffStep() + 1 && first.beamCount() == last.beamCount()
                && first.stemDirection() == last.stemDirection() && !first.tiedFromPrevious()
                && !last.tiedFromPrevious();
    }

    private static boolean separatedGraceTrace(byte[] plane, int w, int h,
            PrintedSlurContours.Bow bow, float gap) {
        int left = bow.start().x(), span = bow.end().x() - left;
        int above = Math.max(2, Math.round(gap * .43f)), below = Math.round(gap * .45f);
        int count = 0, separated = 0;
        for (var point : bow.points()) {
            int x = point.x(), y = Math.round(point.y());
            if (y - above < 0 || y + gap * 1.65f >= h) return false;
            int tone = Math.min(plane[(y - 1) * w + x] & 255,
                    Math.min(plane[y * w + x] & 255, plane[(y + 1) * w + x] & 255));
            boolean taper = x - left < span * .17f || x - left > span * .83f;
            if (tone > (taper ? 185 : 156) || (plane[(y - above) * w + x] & 255) - tone < 28) return false;
            if (x - left < span * .24f || x - left > span * .76f) continue;
            count++;
            if ((plane[(y + below) * w + x] & 255) - tone < 34) continue;
            for (int row = y + Math.round(.79f * gap); row <= y + Math.round(1.53f * gap); row++) {
                if ((plane[row * w + x] & 255) < 124 && (plane[(row + 1) * w + x] & 255) < 124) {
                    separated++;
                    break;
                }
            }
        }
        return count >= 8 && separated >= .80f * count;
    }

    private static int root(int n, int[] parents) {
        while (parents[n] != n) {
            parents[n] = parents[parents[n]];
            n = parents[n];
        }
        return n;
    }
}
