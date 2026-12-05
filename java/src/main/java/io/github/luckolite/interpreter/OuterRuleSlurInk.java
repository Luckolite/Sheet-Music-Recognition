// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/** Reads a returning symbol stroke even where the outer staff rule interrupts a raw contour. */
final class OuterRuleSlurInk {
    private static final int INK_LIMIT = 150;

    private enum Path { BELOW, UPPER_APEX, ACROSS_BAR, FLAG_SIDE }

    private OuterRuleSlurInk() {}

    static ScoreSlurSource append(ScoreSlurSource source, ScorePageInterpretation score, int page,
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames,
            Set<PrintedSlurOwners.Tie> ties) {
        if (original == null || original == prepared || labels == null
                || original.length != (long) width * height || original.length != prepared.length
                || labels.length != original.length)
            return source;
        var notes = score.notes();
        var result = new ArrayList<>(source.spans());
        long remaining = 800_000;
        int flagSideRefits = 18;
        for (var frame : frames) {
            var lane = frame.heads().stream().sorted(Comparator.comparingDouble(PrintedSlurOwners.Head::x)).toList();
            var track = frame.track();
            for (int i = 0; i + 1 < lane.size(); i++) {
                var a = lane.get(i);
                if (a.grace() || a.staffCount() != 1 || a.soundingPitch() < 0) continue;
                for (int j = i + 1; j <= i + 3 && j < lane.size(); j++) {
                    var b = lane.get(j);
                    if (b.grace() || b.staffCount() != 1 || b.soundingPitch() < 0
                            || a.soundingPitch() == b.soundingPitch() || a.attack() >= b.attack()
                            || ties.contains(new PrintedSlurOwners.Tie(a.owner(), b.owner()))
                            || result.stream().anyMatch(span -> span.start().pageIndex() == page
                                    && span.start().noteIndex() == a.owner())) continue;
                    var first = notes.get(a.owner());
                    var last = notes.get(b.owner());
                    if (last.tiedFromPrevious() || first.crossStaffBeam() || last.crossStaffBeam()) continue;
                    var path = path(notes, lane, i, j);
                    if (path == null) continue;
                    float gap = track.at(a.x())[1], span = (b.x() - a.x()) / gap;
                    if (gap < 7 || gap > 28 || !admissibleSpan(path, span)) continue;
                    if (path == Path.FLAG_SIDE) {
                        if (flagSideRefits <= 0) continue;
                        flagSideRefits--;
                        var bow = readPairedFlagSide(original, prepared, labels, width, height,
                                lane, a, b, first, last, gap);
                        if (bow != null) {
                            String id = "printed-page-" + page + "-flag-side-" + a.owner();
                            result.add(PrintedSlurOwners.geometryBinding(id, page, bow, a, b, width, height)
                                    .span().orElseThrow());
                        }
                        continue;
                    }
                    int left = Math.round(a.x() - gap * .6f), right = Math.round(b.x() + gap * .6f);
                    float topOffset = path == Path.BELOW ? -.85f : -5.5f;
                    float bottomOffset = path == Path.BELOW ? 1.8f : -2.65f;
                    int top = Math.round(track.at(a.x())[0] + gap * topOffset);
                    int bottom = Math.round(track.at(b.x())[0] + gap * bottomOffset);
                    if (left < frame.left() || right > frame.right()
                            || top < frame.top() || bottom > frame.bottom() || top >= bottom) continue;
                    remaining -= 2L * (right - left + 1) * (bottom - top + 1);
                    if (remaining < 0) return source;
                    float boundary = Float.NaN;
                    if (path == Path.ACROSS_BAR) {
                        var previous = score.measures().get(first.measureIndex());
                        var next = score.measures().get(last.measureIndex());
                        boundary = (previous.right() + next.left()) * width * .5f;
                        if (!barRule(original, width, height, track, boundary, gap)
                                || !barRule(prepared, width, height, track, boundary, gap)) continue;
                    }
                    var raw = read(original, labels, width, height, left, top, right, bottom,
                            path, track, lane, a, b, gap, boundary);
                    if (raw == null) continue;
                    var ready = read(prepared, labels, width, height, left, top, right, bottom,
                            path, track, lane, a, b, gap, boundary);
                    if (!sameStroke(raw, ready)) continue;
                    String id = "printed-page-" + page + "-outer-rule-" + a.owner() + "-" + b.owner();
                    result.add(PrintedSlurOwners.geometryBinding(id, page, raw, a, b, width, height)
                            .span().orElseThrow());
                }
            }
        }
        return result.size() == source.spans().size() ? source
                : ScoreSlurSource.capture(result, source.candidates(),
                        List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static Path path(List<ScoreNoteEvent> notes, List<PrintedSlurOwners.Head> lane, int i, int j) {
        var first = notes.get(lane.get(i).owner());
        var last = notes.get(lane.get(j).owner());
        int distance = j - i, bar = first.measureIndex();
        if (last.measureIndex() == bar) {
            if (distance == 2 && first.stemDirection() == 1 && last.stemDirection() == -1
                    && first.beamCount() == 1 && last.beamCount() == 1
                    && first.staffStep() >= 1 && first.staffStep() <= 4
                    && last.staffStep() - first.staffStep() == 4) {
                var between = lane.get(i + 1);
                var middle = notes.get(between.owner());
                if (!between.grace() && between.staffCount() == 1 && !middle.crossStaffBeam()
                        && between.owner() == lane.get(i).owner() + 1
                        && lane.get(j).owner() == between.owner() + 1
                        && between.voice() == lane.get(i).voice() && between.voice() == lane.get(j).voice()
                        && between.attack() > lane.get(i).attack() && between.attack() < lane.get(j).attack()
                        && middle.measureIndex() == bar && middle.stemDirection() == -1 && middle.beamCount() == 0
                        && middle.staffStep() > first.staffStep() && middle.staffStep() < last.staffStep())
                    return Path.FLAG_SIDE;
            }
            if (distance == 1 && first.stemDirection() == -1 && last.stemDirection() == -1)
                return Path.UPPER_APEX;
            if (distance == 2 && first.stemDirection() == 1 && last.stemDirection() == 1
                    && !lane.get(i + 1).grace()) return Path.BELOW;
        }
        if (distance != 3 || last.measureIndex() != bar + 1 || first.stemDirection() != 1
                || last.stemDirection() != 1 || first.beamCount() != 1) return null;
        var inside = lane.get(i + 1);
        var secondInside = lane.get(i + 2);
        var next = notes.get(inside.owner());
        var after = notes.get(secondInside.owner());
        return !inside.grace() && !secondInside.grace() && inside.attack() > lane.get(i).attack()
                && secondInside.attack() > inside.attack() && lane.get(j).attack() > secondInside.attack()
                && next.measureIndex() == bar + 1 && after.measureIndex() == bar + 1
                && next.stemDirection() == -1 && after.stemDirection() == 1 ? Path.ACROSS_BAR : null;
    }

    private static boolean admissibleSpan(Path path, float span) {
        return switch (path) {
            case BELOW -> span >= 5.5f && span <= 9f;
            case UPPER_APEX -> span >= 2.9f && span <= 5f;
            case ACROSS_BAR -> span >= 10f && span <= 14f;
            case FLAG_SIDE -> span >= 6.45f && span <= 7.65f;
        };
    }

    private static boolean barRule(byte[] gray, int width, int height, StaffPitchTrack track, float boundary, float gap) {
        int radius = Math.round(gap * .28f);
        for (int x = Math.round(boundary) - radius; x <= Math.round(boundary) + radius; x++) {
            if (x < 0 || x >= width) continue;
            var staff = track.at(x);
            int top = Math.round(staff[0] - 3.6f * staff[1]);
            int bottom = Math.round(staff[0] - .4f * staff[1]);
            if (top < 0 || bottom >= height) continue;
            int dark = 0;
            for (int y = top; y <= bottom; y++)
                if ((gray[y * width + x] & 255) <= INK_LIMIT) dark++;
            if (dark >= (bottom - top + 1) * .9f) return true;
        }
        return false;
    }

    private static PrintedSlurContours.Bow read(byte[] ink, byte[] labels, int width, int height,
            int left, int top, int right, int bottom, Path path, StaffPitchTrack track,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            float gap, float boundary) {
        int w = right - left + 1, h = bottom - top + 1;
        var graph = symbolComponents(ink, labels, width, left, top, w, h);
        PrintedSlurContours.Bow accepted = null;
        for (var part : graph.components()) {
            if (part.right - part.left < (b.x() - a.x()) * .8f
                    || part.left == 0 || part.right == w - 1 || part.top == 0 || part.bottom == h - 1)
                continue;
            // The measured upper rule/bar corner can contribute one extra pixel to a thin column.
            float columnGap = path == Path.ACROSS_BAR ? gap * 1.17f : gap;
            var columns = DetachedLedgerSlurComponents.columns(part, w, columnGap, left, top);
            if (path == Path.ACROSS_BAR) {
                int thin = Math.round(gap * .42f);
                var wide = columns.stream().filter(c -> {
                    var band = c.members().get(0);
                    return band.last() - band.first() + 1 > thin;
                }).toList();
                if (wide.size() > 1 || (wide.size() == 1
                        && Math.abs(wide.get(0).x() - boundary) > gap * .36f)) continue;
            }
            var bow = PrintedSlurContours.fitPixelCells(columns, track);
            if (bow == null || bow.asymmetric() || bow.rmsInGaps() > .075f
                    || !outerRuleShape(path, bow, track, gap, boundary)
                    || !owns(path, bow, track, lane, a, b, ink, width, height, gap)) continue;
            if (accepted != null) return null;
            accepted = bow;
        }
        return accepted;
    }

    private static boolean outerRuleShape(Path path, PrintedSlurContours.Bow bow,
            StaffPitchTrack track, float gap, float boundary) {
        boolean below = path == Path.BELOW;
        if (bow.above() == below || bow.bendInGaps() < .56f || bow.bendInGaps() > 1.38f) return false;
        float start = outerDepth(bow.start(), track, below) / gap;
        float end = outerDepth(bow.end(), track, below) / gap;
        if (below) return start >= -.95f && start <= -.25f && end >= .65f && end <= 1.40f;
        float apex = Float.POSITIVE_INFINITY;
        for (var point : bow.points()) apex = Math.min(apex, outerDepth(point, track, false) / gap);
        if (path == Path.UPPER_APEX)
            return start >= .30f && start <= .95f && end >= .35f && end <= 1.05f
                    && apex >= -.25f && apex <= .21f;
        return start >= .52f && start <= 1f && end >= -.45f && end <= .22f && apex < -.75f
                && bow.start().x() + gap * .8f < boundary && boundary + gap * 4 < bow.end().x();
    }

    private static float outerDepth(PrintedSlurContours.Point point, StaffPitchTrack track, boolean below) {
        var at = track.at(point.x());
        return point.y() - (below ? at[0] : at[0] - 4 * at[1]);
    }

    private static boolean owns(Path path, PrintedSlurContours.Bow bow, StaffPitchTrack track,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            byte[] ink, int width, int height, float gap) {
        if (path != Path.ACROSS_BAR) {
            var span = PrintedSlurOwners.bind("rule", 0, bow, lane, ink, width, height, track)
                    .span().orElse(null);
            return span != null && span.start().noteIndex() == a.owner() && span.end().noteIndex() == b.owner();
        }
        return ownsRaisedStemStart(bow, track, lane, a, b, ink, width, height, gap);
    }

    static boolean ownsRaisedStemStart(PrintedSlurContours.Bow bow, StaffPitchTrack track,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            byte[] ink, int width, int height, float gap) {
        var start = PrintedSlurOwners.rawCapEvidence(bow.start(), true, true, lane, ink, width, height, track);
        var end = PrintedSlurOwners.rawCapEvidence(bow.end(), true, false, lane, ink, width, height, track);
        if (!start.possibleOwners().isEmpty() || end.owner().map(h -> h.owner() != b.owner()).orElse(true)
                || bow.start().x() - a.x() < gap || bow.start().x() - a.x() > gap * 1.52f
                || Math.abs(bow.end().x() - b.x()) > gap * .40f) return false;
        var stem = PairedTremoloInk.stem(ink, width, height, a.x(), a.y(), gap, 1, INK_LIMIT);
        return stem != null && PrintedSlurOwners.headBody(ink, width, height, a, gap)
                && bow.start().x() - stem.x() >= gap * .56f && bow.start().x() - stem.x() <= gap
                && bow.start().y() - stem.endY() >= -gap * .14f
                && bow.start().y() - stem.endY() <= gap * .45f;
    }

    private static PrintedSlurContours.Bow readPairedFlagSide(
            byte[] original, byte[] prepared, byte[] labels, int width, int height,
            List<PrintedSlurOwners.Head> lane, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            ScoreNoteEvent first, ScoreNoteEvent last, float gap) {
        var track = InclinedStaffSlurs.refit(original, prepared, width, height, a, b, first, last, gap);
        if (track == null) return null;
        var raw = readFlagSide(original, labels, width, height, track, lane, a, b, gap);
        if (raw == null) return null;
        var ready = readFlagSide(prepared, labels, width, height, track, lane, a, b, gap);
        return sameStroke(raw, ready) ? raw : null;
    }

    /** An upstem flag at the first note supplies ownership for the laterally displaced left cap. */
    private static PrintedSlurContours.Bow readFlagSide(byte[] ink, byte[] labels, int width, int height,
            StaffPitchTrack track, List<PrintedSlurOwners.Head> lane,
            PrintedSlurOwners.Head a, PrintedSlurOwners.Head b, float gap) {
        var stem = PairedTremoloInk.stem(ink, width, height, a.x(), a.y(), gap, 1, 165);
        if (stem == null || !descendingFlagShoulder(ink, labels, width, height, stem, gap)) return null;
        int left = stem.x() + Math.round(gap * .36f), right = Math.round(b.x() + gap * .30f);
        int top = Math.round(Math.min(a.y(), b.y()) - gap * 3.2f);
        int bottom = Math.round(topRule(track, b.x()));
        if (left < 0 || right >= width || top < 0 || bottom >= height || left >= right || top >= bottom)
            return null;
        int w = right - left + 1, h = bottom - top + 1;
        byte[] crop = new byte[w * h];
        Arrays.fill(crop, (byte) 255);
        for (int x = left; x <= right; x++) {
            // The nearby horizontal rule otherwise joins the flag to a false left cap.
            int stop = Math.min(bottom, Math.round(topRule(track, x) - gap * .12f));
            for (int y = top; y <= stop; y++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.SYMBOL)
                    crop[(y - top) * w + x - left] = ink[at];
            }
        }
        var graph = RawNumeralComponents.captureLongWindow(crop, w, h, 0, 0, w - 1, h - 1, INK_LIMIT);
        PrintedSlurContours.Bow accepted = null;
        for (var part : graph.components()) {
            if (part.right - part.left < (b.x() - a.x()) * .75f || part.left == 0 || part.right == w - 1
                    || part.top == 0 || part.bottom == h - 1 || Math.abs(part.right + left - b.x()) > gap * .20f)
                continue;
            var bow = PrintedSlurContours.fitPixelCells(
                    DetachedLedgerSlurComponents.columns(part, w, gap, left, top), track);
            if (bow == null || !bow.above() || bow.asymmetric() || bow.rmsInGaps() > .05f
                    || bow.bendInGaps() < .80f || bow.bendInGaps() > 1.20f) continue;
            var start = bow.start();
            float offStem = start.x() - stem.x(), belowTip = start.y() - stem.endY();
            float startClearance = topRule(track, start.x()) - start.y();
            float endClearance = topRule(track, bow.end().x()) - bow.end().y();
            if (offStem < gap * .53f || offStem > gap * .83f
                    || belowTip < gap * .42f || belowTip > gap * .76f
                    || startClearance < gap * .09f || startClearance > gap * .33f
                    || endClearance < gap * .38f || endClearance > gap * .65f) continue;
            var startOwner = PrintedSlurOwners.rawCapEvidence(start, true, true, lane, ink, width, height, track);
            var endOwner = PrintedSlurOwners.rawCapEvidence(bow.end(), true, false, lane, ink, width, height, track);
            if (!startOwner.possibleOwners().isEmpty()
                    || endOwner.owner().map(head -> head.owner() != b.owner()).orElse(true)) continue;
            if (accepted != null) return null;
            accepted = bow;
        }
        return accepted;
    }

    private static boolean descendingFlagShoulder(byte[] ink, byte[] labels, int width, int height,
            PairedTremoloInk.Stem stem, float gap) {
        int left = stem.x() + Math.round(gap * .17f), right = stem.x() + Math.round(gap * .49f);
        int top = stem.endY() + Math.round(gap * .40f), bottom = stem.endY() + Math.round(gap * 1.64f);
        if (right >= width || bottom >= height) return false;
        int first = -1, last = -1;
        for (int x = left; x <= right; x++) {
            int stroke = -1;
            for (int y = bottom; y >= top; y--) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.SYMBOL && (ink[at] & 255) <= INK_LIMIT) {
                    stroke = y;
                    break;
                }
            }
            if (stroke < 0 || last >= 0 && Math.abs(stroke - last) > gap * .16f) return false;
            if (x == left) first = stroke;
            last = stroke;
        }
        return last - first >= gap * .20f;
    }

    private static float topRule(StaffPitchTrack track, float x) {
        var rules = track.at(x);
        return rules[0] - 4 * rules[1];
    }

    static RawNumeralComponents symbolComponents(byte[] ink, byte[] labels, int width,
            int left, int top, int w, int h) {
        byte[] symbols = new byte[w * h];
        Arrays.fill(symbols, (byte) 255);
        for (int y = 0; y < h; y++) {
            int at = (top + y) * width + left;
            for (int x = 0; x < w; x++)
                if (labels[at + x] == OmrMeasurePostProcessor.SYMBOL)
                    symbols[y * w + x] = ink[at + x];
        }
        return RawNumeralComponents.captureLongWindow(symbols, w, h, 0, 0, w - 1, h - 1, INK_LIMIT);
    }

    static boolean sameStroke(PrintedSlurContours.Bow a, PrintedSlurContours.Bow b) {
        return b != null && Math.abs(a.start().x() - b.start().x()) <= 2
                && Math.abs(a.end().x() - b.end().x()) <= 2
                && Math.abs(a.start().y() - b.start().y()) <= 2
                && Math.abs(a.end().y() - b.end().y()) <= 2
                && Math.abs(a.bendInGaps() - b.bendInGaps()) <= .16f;
    }
}
