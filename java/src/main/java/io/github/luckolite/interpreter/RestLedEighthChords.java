// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/** Keeps a literal eighth rest and a closed lane of five single-beamed chords on their own clock. */
final class RestLedEighthChords {
    static final double SPAN = 3;
    private static final String PREFIX = "rest-led-eighth-chords:";
    private static final List<Integer> RAIL = List.of(1, 1, 1, 1);

    private RestLedEighthChords() {}

    private record Run(ScoreRestEvent rest, List<List<Integer>> columns) {}
    private record RailSpan(PairedTremoloInk.Stem first, PairedTremoloInk.Stem last, float gap) {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] gray, byte[] raw,
            int width, int height, int page) {
        if (page < 0 || gray == null || raw == null || width < 1 || height < 1
                || gray.length != (long) width * height || raw.length != gray.length) return score;
        var source = score.beamSource();
        for (var run : runs(score)) {
            var bar = score.measures().get(run.rest().measureIndex());
            var rail = printed(run, score.notes(), bar, raw, gray, width, height);
            if (rail == null) continue;
            var columns = run.columns().stream().map(column -> new ScoreBeamSource.Column(column.stream()
                    .map(i -> new ScoreBeamSource.Anchor(page, i)).toList())).toList();
            var group = new ScoreBeamSource.Group(PREFIX + page + ":" + run.columns().get(0).get(0),
                    columns, RAIL, List.of());
            var captured = ScoreBeamSource.capture(page, score.notes().size(), List.of(group), List.of());
            var supplemented = PrintedBeamSource.supplement(source, captured, page);
            if (supplemented == source && endsHere(raw, width, height, rail)
                    && (gray == raw || endsHere(gray, width, height, rail))) {
                supplemented = replaceFragments(source, captured, run.columns(), page);
            }
            source = supplemented;
        }
        return source == score.beamSource() ? score : score.withBeamSource(source);
    }

    /** Replace only ordinary, shorter pieces entirely contained in this newly proved rail. */
    private static ScoreBeamSource replaceFragments(ScoreBeamSource existing, ScoreBeamSource recovered,
            List<List<Integer>> columns, int page) {
        var ownerColumns = new HashMap<Integer, Integer>();
        for (int i = 0; i < columns.size(); i++) {
            for (int owner : columns.get(i)) ownerColumns.put(owner, i);
        }
        var fragments = new HashSet<ScoreBeamSource.Group>();
        for (var group : existing.resolve().groups()) {
            if (group.columns().stream().flatMap(c -> c.owners().stream()).noneMatch(ownerColumns::containsKey))
                continue;
            if (!shorterFragment(group, ownerColumns, columns.size())) return existing;
            fragments.add(group.source());
        }
        if (fragments.isEmpty()) return existing;
        var withoutFragments = new ScoreBeamSource(existing.groups().stream().filter(g -> !fragments.contains(g)).toList(),
                existing.detachedColumns(), existing.noteOrigins());
        var repaired = PrintedBeamSource.supplement(withoutFragments, recovered, page);
        return repaired == withoutFragments ? existing : repaired;
    }

    private static boolean shorterFragment(ScoreBeamSource.ResolvedGroup group,
            Map<Integer, Integer> ownerColumns, int columnCount) {
        var source = group.source();
        if (!source.id().startsWith("printed-beam:") || !source.hooks().isEmpty() || source.tupletMark() != null
                || source.bridges().stream().anyMatch(mask -> mask != 1)
                || group.columns().size() >= columnCount) return false;
        int previous = -1;
        for (var c : group.columns()) {
            if (!c.usable() || c.owners().size() != c.source().members().size()) return false;
            Integer index = ownerColumns.get(c.owners().get(0));
            if (index == null || previous >= 0 && index != previous + 1
                    || c.owners().stream().anyMatch(owner -> !index.equals(ownerColumns.get(owner)))) return false;
            previous = index;
        }
        return true;
    }

    /** A thin staff rule can pass the shaft; a continued beam cannot. */
    private static boolean endsHere(byte[] ink, int width, int height, RailSpan rail) {
        var first = rail.first();
        var last = rail.last();
        float gap = rail.gap();
        float slope = (last.endY() - first.endY()) / (float) (last.x() - first.x());
        return clearBeyond(ink, width, height, first, -1, slope, gap)
                && clearBeyond(ink, width, height, last, 1, slope, gap);
    }

    private static boolean clearBeyond(byte[] ink, int width, int height, PairedTremoloInk.Stem stem,
            int direction, float slope, float gap) {
        int halfBand = Math.round(.28f * gap), thick = (int) Math.ceil(.32f * gap);
        int near = Math.round(.32f * gap), far = Math.round(.85f * gap);
        for (int distance = near; distance <= far; distance++) {
            int x = stem.x() + direction * distance;
            int y = stem.endY() + Math.round(direction * distance * slope - .20f * gap);
            if (x < 0 || x >= width || y - halfBand < 0 || y + halfBand >= height) return false;
            int dark = 0;
            for (int dy = -halfBand; dy <= halfBand; dy++) {
                dark = (ink[(y + dy) * width + x] & 255) < 165 ? dark + 1 : 0;
                if (dark >= thick) return false;
            }
        }
        return true;
    }

    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        if (score.beamSource().groups().stream().noneMatch(g -> g.id().startsWith(PREFIX))) return Map.of();
        var printed = new HashSet<List<List<Integer>>>();
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().id().startsWith(PREFIX) || !group.source().bridges().equals(RAIL)
                    || group.source().tupletMark() != null || !group.source().hooks().isEmpty()
                    || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 2)) continue;
            printed.add(group.columns().stream().map(c -> c.owners().stream().sorted().toList()).toList());
        }
        if (printed.isEmpty()) return Map.of();
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var run : runs(score)) if (printed.contains(run.columns())) {
            for (int c = 0; c < run.columns().size(); c++) {
                for (int i : run.columns().get(c)) result.put(score.notes().get(i), (c + 1) * .5);
            }
        }
        return result;
    }

    private static List<Run> runs(ScorePageInterpretation score) {
        var rests = new HashMap<Integer, ScoreRestEvent>();
        var rejected = new HashSet<Integer>();
        for (var rest : score.rests()) {
            if (rest.staffIndex() != 0) continue;
            int bar = rest.measureIndex();
            if (rest.staffCount() != 2 || rest.kind() != ScoreRestEvent.Kind.LITERAL
                    || rest.durationBeats() != .5 || rest.positionInMeasure() > .18f
                    || rests.putIfAbsent(bar, rest) != null) rejected.add(bar);
        }
        rejected.forEach(rests::remove);
        if (rests.isEmpty()) return List.of();
        var rows = new HashMap<Integer, List<Integer>>();
        var notes = score.notes();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.staffIndex() == 0 && rests.containsKey(note.measureIndex()))
                rows.computeIfAbsent(note.measureIndex(), unused -> new ArrayList<>(10)).add(i);
        }
        var result = new ArrayList<Run>();
        for (var e : rows.entrySet()) {
            int bar = e.getKey();
            if (bar < 0 || bar >= score.measures().size() || bar == 0 && score.openingPickup()) continue;
            var ids = e.getValue();
            if (ids.size() != 10) continue;
            ids.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var rest = rests.get(bar);
            var columns = columns(notes, ids, rest);
            if (!columns.isEmpty()) result.add(new Run(rest, columns));
        }
        return result;
    }

    private static List<List<Integer>> columns(List<ScoreNoteEvent> notes, List<Integer> ids, ScoreRestEvent rest) {
        var columns = new ArrayList<List<Integer>>(5);
        int clef = notes.get(ids.get(0)).clefBottomDiatonic();
        float previous = rest.positionInMeasure();
        for (int i = 0; i < ids.size(); i += 2) {
            int ai = ids.get(i), bi = ids.get(i + 1);
            var a = notes.get(ai);
            var b = notes.get(bi);
            float dx = a.positionInMeasure() - previous;
            if (dx < .10f || dx > .22f || b.positionInMeasure() - a.positionInMeasure() > .013f
                    || Math.abs(a.staffStep() - b.staffStep()) < 3 || Math.abs(a.staffStep() - b.staffStep()) > 7
                    || !ordinary(a, clef, i == 0) || !ordinary(b, clef, i == 0)
                    || a.stemDirection() == 0 && b.stemDirection() == 0) return List.of();
            columns.add(ai < bi ? List.of(ai, bi) : List.of(bi, ai));
            previous = a.positionInMeasure();
        }
        return previous < .86f || previous > .98f ? List.of() : columns;
    }

    private static boolean ordinary(ScoreNoteEvent n, int clef, boolean first) {
        return n.staffCount() == 2 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.visualSize() == ScoreNoteEvent.VisualSize.FULL && n.clefBottomDiatonic() == clef
                && n.beamCount() == 1 && n.augmentationDots() == 0 && n.tupletDivisor() == 1
                && n.tupletNormalNotes() == 1 && n.stemDirection() <= 0 && !n.crossStaffBeam()
                && !n.tiedFromPrevious() && n.boundaryTies() == 0 && n.followingRestBeats() == 0
                && n.leadingRestBeats() == (first ? .5 : 0) && (n.articulations() & NoteOrnament.GRACE) == 0
                && NoteOrnament.tremoloBeams(n.articulations()) == 0;
    }

    private static RailSpan printed(Run run, List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] raw, byte[] gray, int width, int height) {
        var highs = new ScoreNoteEvent[5];
        var lows = new ScoreNoteEvent[5];
        float gap = 0;
        for (int i = 0; i < highs.length; i++) {
            var col = run.columns().get(i);
            var a = notes.get(col.get(0));
            var b = notes.get(col.get(1));
            highs[i] = a.staffStep() > b.staffStep() ? a : b;
            lows[i] = highs[i] == a ? b : a;
            gap += 2 * height * (lows[i].pageY() - highs[i].pageY())
                    / (highs[i].staffStep() - lows[i].staffStep());
        }
        gap /= highs.length;
        if (!(gap >= 11 && gap <= 28)) return null;
        float rx = x(bar, run.rest().positionInMeasure(), width), ry = run.rest().pageY() * height;
        if (!restInk(raw, width, height, rx, ry, gap)
                || gray != raw && !restInk(gray, width, height, rx, ry, gap)) return null;
        PairedTremoloInk.Stem first = null, previous = null;
        boolean faded = false;
        for (int i = 0; i < highs.length; i++) {
            var top = stem(highs[i], bar, raw, width, height, gap);
            var lower = stem(lows[i], bar, raw, width, height, gap);
            if (top == null || lower == null || Math.abs(top.x() - lower.x()) > .16f * gap
                    || Math.abs(top.endY() - lower.endY()) > .23f * gap
                    || lower.endY() - lower.headY() < 2.2f * gap
                    || lower.endY() - lower.headY() > 5.8f * gap) return null;
            if (gray != raw) {
                var processed = stem(lows[i], bar, gray, width, height, gap);
                if (!sameEnd(lower, processed, gap)) {
                    var upper = stem(highs[i], bar, gray, width, height, gap);
                    if (faded || upper == null || Math.abs(upper.x() - top.x()) > .17f * gap
                            || upper.endY() < lower.headY() + 1.25f * gap
                            || upper.endY() > lower.endY() + .23f * gap
                            || lower.endY() - upper.endY() > 1.65f * gap) return null;
                    faded = true;
                }
            }
            if (previous != null && (!singleRail(raw, width, height, previous, lower, gap)
                    || gray != raw && !singleRail(gray, width, height, previous, lower, gap)))
                return null;
            if (first == null) first = lower;
            previous = lower;
        }
        return new RailSpan(first, previous, gap);
    }

    private static boolean singleRail(byte[] ink, int width, int height,
            PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, float gap) {
        int inset = Math.round(.19f * gap);
        return OpposedOpeningChordVoices.rail(ink, width, height, a, b, gap, -1, 1)
                && BeamInkConnectivity.connected(ink, width, height, a.x(), a.endY() - inset,
                        b.x(), b.endY() - inset, gap);
    }

    private static boolean sameEnd(PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, float gap) {
        return b != null && Math.abs(a.x() - b.x()) <= .16f * gap
                && Math.abs(a.endY() - b.endY()) <= .23f * gap;
    }

    private static PairedTremoloInk.Stem stem(ScoreNoteEvent n, MeasureRegion bar, byte[] ink,
            int width, int height, float gap) {
        return PairedTremoloInk.stem(ink, width, height, x(bar, n.positionInMeasure(), width),
                n.pageY() * height, gap, -1, 195);
    }

    private static float x(MeasureRegion bar, float p, int width) {
        return (bar.left() + (bar.right() - bar.left()) * p) * width;
    }

    /** Verify the literal rest's bulb and its narrow, descending tail independently of the staff lines. */
    private static boolean restInk(byte[] ink, int width, int height, float x, float y, float gap) {
        if (x < gap || x + gap >= width || y < gap || y + 1.15f * gap >= height) return false;
        int bulb = 0;
        for (int py = Math.round(y - .53f * gap); py <= Math.round(y - .22f * gap); py++)
            for (int px = Math.round(x - .48f * gap); px <= Math.round(x - .21f * gap); px++)
                if ((ink[py * width + px] & 255) < 145) bulb++;
        if (bulb < .055f * gap * gap) return false;
        int witnessed = 0;
        for (int py = Math.round(y + .27f * gap); py <= Math.round(y + .94f * gap); py++) {
            float phase = (py - y) / gap;
            float axis = x + (.30f - .40f * phase) * gap;
            int dark = 0;
            for (int px = Math.round(x - .72f * gap); px <= Math.round(x + .72f * gap); px++) {
                if ((ink[py * width + px] & 255) < 165) dark++;
            }
            if (dark == 0 || dark > .36f * gap) continue;
            int px = Math.round(axis);
            if ((ink[py * width + px] & 255) < 170
                    || (ink[py * width + px - 1] & 255) < 170) witnessed++;
        }
        return witnessed >= .48f * gap;
    }
}
