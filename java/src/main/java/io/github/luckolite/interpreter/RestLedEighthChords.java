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
    private static final String OPPOSED_BASS = ":paired-opposed-bass";
    private static final String PREFIX = "rest-led-eighth-chords:";
    private static final List<Integer> RAIL = List.of(1, 1, 1, 1);
    private static final String CLOSED_PREFIX = "closed-eighth-chords:";
    private static final List<Integer> CLOSED_RAIL = List.of(1, 1, 1, 1, 1);

    private RestLedEighthChords() {}

    private record Run(ScoreRestEvent rest, List<List<Integer>> columns) {}
    private record RailSpan(PairedTremoloInk.Stem first, PairedTremoloInk.Stem last, float gap) {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] gray, byte[] raw,
            int width, int height, int page) {
        if (page < 0 || gray == null || raw == null || width < 1 || height < 1
                || gray.length != (long) width * height || raw.length != gray.length) return score;
        score = captureClosedRails(score, gray, raw, width, height, page);
        score = WrittenThreeBeatSpans.captureFlaggedBassOctaves(score, gray, raw, width, height, page);
        var source = score.beamSource();
        var recovered = new HashMap<Integer, ScoreNoteEvent>();
        var rewritten = new HashMap<Integer, ScoreNoteEvent>();
        for (var run : runs(score, true)) {
            var bar = score.measures().get(run.rest().measureIndex());
            var rail = printed(run, score.notes(), bar, raw, gray, width, height);
            if (rail == null && !hasTerminalBeamOverread(run, score.notes()))
                rail = shadedDyadRail(run, score.notes(), bar, raw, gray, width, height);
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
            if (supplemented.groups().stream().anyMatch(g -> g.id().equals(group.id()))) {
                for (var column : run.columns()) for (int owner : column) {
                    var note = score.notes().get(owner);
                    if (note.beamCount() != 1)
                        rewritten.put(owner, note.withBeamAndStem(1, -1, 0));
                }
                if (gray != raw)
                    recoverOpenBassHalf(score, bar, run, rail, gray, raw, width, height, recovered, rewritten);
            }
            source = supplemented;
        }
        var edited = source == score.beamSource() ? score : score.withBeamSource(source);
        if (recovered.isEmpty() && rewritten.isEmpty())
            return WrittenThreeBeatSpans.captureOpposedBass(edited, gray, raw, width, height);
        var notes = new ArrayList<ScoreNoteEvent>();
        var owners = new ArrayList<Integer>();
        for (int i = 0; i < score.notes().size(); i++) {
            notes.add(rewritten.getOrDefault(i, score.notes().get(i)));
            owners.add(i);
            var restored = recovered.get(i);
            if (restored != null) {
                notes.add(restored);
                owners.add(-1);
            }
        }
        return WrittenThreeBeatSpans.captureOpposedBass(edited.withNotes(notes, owners), gray, raw, width, height);
    }

    /** A rest-free opening can occupy all six positions of a single written eighth rail. */
    private static ScorePageInterpretation captureClosedRails(ScorePageInterpretation score, byte[] gray, byte[] raw,
            int width, int height, int page) {
        if (gray == raw) return score;
        var blocked = new HashSet<Integer>();
        for (var rest : score.rests()) blocked.add(rest.measureIndex());
        var rows = new HashMap<Integer, List<Integer>>();
        var notes = score.notes();
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            if (note.staffIndex() == 0 && !blocked.contains(note.measureIndex()))
                rows.computeIfAbsent(note.measureIndex(), unused -> new ArrayList<>(12)).add(i);
        }
        var source = score.beamSource();
        for (var row : rows.entrySet()) {
            int bar = row.getKey();
            var owners = row.getValue();
            if (owners.size() != 12 || bar < 0 || bar >= score.measures().size()
                    || bar == 0 && score.openingPickup()) continue;
            var region = score.measures().get(bar);
            if (region.cadenceQuarterBeats() != 0) continue;
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var columns = closedColumns(notes, owners);
            if (columns.isEmpty() || !printedClosedRail(columns, notes, region, raw, gray, width, height))
                continue;
            var anchors = columns.stream().map(column -> new ScoreBeamSource.Column(column.stream()
                    .map(i -> new ScoreBeamSource.Anchor(page, i)).toList())).toList();
            var group = new ScoreBeamSource.Group(CLOSED_PREFIX + page + ":" + columns.get(0).get(0),
                    anchors, CLOSED_RAIL, List.of());
            var captured = ScoreBeamSource.capture(page, notes.size(), List.of(group), List.of());
            var supplemented = PrintedBeamSource.supplement(source, captured, page);
            source = supplemented == source ? replaceFragments(source, captured, columns, page) : supplemented;
        }
        return source == score.beamSource() ? score : score.withBeamSource(source);
    }

    private static List<List<Integer>> closedColumns(List<ScoreNoteEvent> notes, List<Integer> owners) {
        var result = new ArrayList<List<Integer>>(6);
        int clef = notes.get(owners.get(0)).clefBottomDiatonic();
        float previous = 0;
        for (int i = 0; i < owners.size(); i += 2) {
            int ai = owners.get(i), bi = owners.get(i + 1);
            var a = notes.get(ai);
            var b = notes.get(bi);
            float x = a.positionInMeasure();
            float step = x - previous;
            int interval = Math.abs(a.staffStep() - b.staffStep());
            if (step < (i == 0 ? .04f : .10f) || step > (i == 0 ? .20f : .24f)
                    || b.positionInMeasure() - x > .014f || interval < 3 || interval > 7
                    || !ordinary(a, clef, 0, false, i == 0)
                    || !ordinary(b, clef, 0, false, i == 0)
                    || a.stemDirection() == 0 && b.stemDirection() == 0) return List.of();
            result.add(ai < bi ? List.of(ai, bi) : List.of(bi, ai));
            previous = x;
        }
        return previous < .85f || previous > .98f ? List.of() : result;
    }

    private static boolean printedClosedRail(List<List<Integer>> columns, List<ScoreNoteEvent> notes,
            MeasureRegion region, byte[] raw, byte[] gray, int width, int height) {
        var highs = new ArrayList<ScoreNoteEvent>(6);
        var lows = new ArrayList<ScoreNoteEvent>(6);
        float gap = 0;
        for (var column : columns) {
            var a = notes.get(column.get(0));
            var b = notes.get(column.get(1));
            var top = a.staffStep() > b.staffStep() ? a : b;
            var bottom = top == a ? b : a;
            highs.add(top);
            lows.add(bottom);
            gap += dyadGap(top, bottom, height) / columns.size();
        }
        if (!(gap >= 11 && gap <= 28)) return false;
        PairedTremoloInk.Stem firstRaw = null, priorRaw = null, firstGray = null, priorGray = null;
        for (int i = 0; i < columns.size(); i++) {
            boolean terminal = i + 1 == columns.size();
            var inRaw = closedDyadStem(highs.get(i), lows.get(i), region, raw, width, height, gap, terminal);
            var inGray = closedDyadStem(highs.get(i), lows.get(i), region, gray, width, height, gap, terminal);
            if (inRaw == null || !sameEnd(inRaw, inGray, gap)) return false;
            if (priorRaw != null && (!singleRail(raw, width, height, priorRaw, inRaw, gap)
                    || !singleRail(gray, width, height, priorGray, inGray, gap))) return false;
            if (firstRaw == null) {
                firstRaw = inRaw;
                firstGray = inGray;
            }
            priorRaw = inRaw;
            priorGray = inGray;
        }
        return endsHere(raw, width, height, new RailSpan(firstRaw, priorRaw, gap))
                && endsHere(gray, width, height, new RailSpan(firstGray, priorGray, gap));
    }

    static float closedRailGap(List<List<ScoreNoteEvent>> columns, int height) {
        float total = 0;
        for (var column : columns) total += dyadGap(column.get(0), column.get(1), height);
        return total / columns.size();
    }

    private static float dyadGap(ScoreNoteEvent a, ScoreNoteEvent b, int height) {
        return 2 * height * (b.pageY() - a.pageY()) / (a.staffStep() - b.staffStep());
    }

    private static PairedTremoloInk.Stem closedDyadStem(ScoreNoteEvent high, ScoreNoteEvent low,
            MeasureRegion region, byte[] ink, int width, int height, float gap, boolean terminal) {
        var top = stem(high, region, ink, width, height, gap);
        var bottom = stem(low, region, ink, width, height, gap);
        if (top == null) return null;
        if (bottom != null) return sameEnd(top, bottom, gap) ? bottom : null;
        if (!terminal || low.stemDirection() != 0) return null;
        float lowX = x(region, low.positionInMeasure(), width), lowY = low.pageY() * height;
        float remaining = top.endY() - lowY;
        if (top.x() < gap || top.x() + gap >= width
                || remaining < gap * 1.65f || remaining > gap * 2.35f
                || Math.abs(lowX - top.x() - gap * .52f) > gap * .18f
                || !FilledSparseBeamHead.completeInterior(ink, width, height, lowX, lowY, gap)
                || !ShadedLedgerRule.shaftBetween(ink, width, top.x(),
                        lowY + .44f * gap, top.endY() - .32f * gap, gap, .55f)) return null;
        return top;
    }

    static List<List<ScoreNoteEvent>> closedRailColumns(ScorePageInterpretation score, ScoreBeamSource.ResolvedGroup group) {
        var source = group.source();
        if (!closedRail(source) || !source.bridges().equals(CLOSED_RAIL) || source.tupletMark() != null
                || !source.hooks().isEmpty()
                || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 2)) return List.of();
        var owners = group.columns().stream().flatMap(c -> c.owners().stream()).toList();
        var notes = score.notes();
        int bar = notes.get(owners.get(0)).measureIndex();
        if (bar < 0 || bar >= score.measures().size() || owners.stream().anyMatch(i -> notes.get(i).measureIndex() != bar || notes.get(i).staffIndex() != 0)
                || score.rests().stream().anyMatch(r -> r.measureIndex() == bar)) return List.of();
        var sorted = new ArrayList<>(owners);
        sorted.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        var columns = closedColumns(notes, sorted);
        if (!columns.equals(group.columns().stream().map(c -> c.owners().stream().sorted().toList()).toList()))
            return List.of();
        return columns.stream().map(c -> c.stream().map(notes::get).toList()).toList();
    }

    static boolean closedRail(ScoreBeamSource.Group group) {
        return group.id().startsWith(CLOSED_PREFIX);
    }

    /** The shared shaft and the exposed lower rim can prove a half note crossed by a staff rule. */
    private static void recoverOpenBassHalf(ScorePageInterpretation score, MeasureRegion region, Run run,
            RailSpan rail, byte[] gray, byte[] raw, int width, int height,
            Map<Integer, ScoreNoteEvent> recovered, Map<Integer, ScoreNoteEvent> rewritten) {
        var notes = score.notes();
        int measure = run.rest().measureIndex();
        var bass = new ArrayList<Integer>(6);
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.measureIndex() == measure && n.staffIndex() == 1 && n.staffCount() == 2) bass.add(i);
        }
        if (bass.size() != 5) return;
        bass.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        var first = notes.get(bass.get(0));
        var octave = notes.get(bass.get(1));
        var moving = notes.get(bass.get(2));
        int index = bass.get(3);
        var anchor = notes.get(index);
        var closing = notes.get(bass.get(4));
        if (first.unbeamedDurationBeats() != 1 || octave.unbeamedDurationBeats() != 1
                || Math.abs(first.staffStep() - octave.staffStep()) != 7
                || Math.abs(first.positionInMeasure() - octave.positionInMeasure()) > .014f
                || moving.stemDirection() != 1 || closing.stemDirection() != 1
                || anchor.stemDirection() > 0 || anchor.beamCount() != 0 || anchor.unbeamedDurationBeats() != 2
                || moving.staffStep() != anchor.staffStep() || anchor.augmentationDots() != 0
                || closing.beamCount() != 0 || closing.unbeamedDurationBeats() != 1
                || anchor.kind() != ScoreNoteEvent.Kind.PITCHED
                || anchor.visualSize() != ScoreNoteEvent.VisualSize.FULL) return;
        float gap = rail.gap(), cy = anchor.pageY() * height;
        int x = Math.round(x(region, anchor.positionInMeasure(), width));
        float offset = x - x(region, moving.positionInMeasure(), width);
        float upperAttack = notes.get(run.columns().get(1).get(0)).positionInMeasure();
        float closingAttack = notes.get(run.columns().get(3).get(0)).positionInMeasure();
        if (offset < gap * .8f || offset > gap * 1.55f
                || Math.abs(anchor.positionInMeasure() - upperAttack) > .035f
                || Math.abs(closing.positionInMeasure() - closingAttack) > .025f
                || !PrintedCadenceDurations.hollowPocket(gray, width, height, x, cy, gap)
                || !PrintedCadenceDurations.hollowPocket(raw, width, height, x, cy, gap)) return;
        var stem = PairedTremoloInk.stem(raw, width, height, x(region, moving.positionInMeasure(), width),
                moving.pageY() * height, gap * .9f, 1, 183);
        var preparedStem = PairedTremoloInk.stem(gray, width, height, x(region, moving.positionInMeasure(), width),
                moving.pageY() * height, gap * .9f, 1, 183);
        if (!bareQuarterTip(raw, width, height, stem, gap) || !bareQuarterTip(gray, width, height, preparedStem, gap)
                || Math.abs(stem.x() - preparedStem.x()) > gap * .10f
                || Math.abs(stem.endY() - preparedStem.endY()) > gap * .24f) return;
        int from = Math.round(cy + gap * 1.05f), to = Math.round(cy + gap * 1.24f);
        for (int line = from; line <= to; line++) {
            if (!openBassHalfRim(gray, width, height, x, line, gap)
                    || !openBassHalfRim(raw, width, height, x, line, gap)) continue;
            rewritten.put(bass.get(2), moving.withBeamAndStem(0, 1, 1));
            rewritten.put(index, anchor.withStemDirection(-1));
            recovered.put(index, new ScoreNoteEvent(measure, anchor.positionInMeasure(), anchor.staffStep() - 2,
                    1, 2, line / (float) height, false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                    2, 1, 0, 0, anchor.clefBottomDiatonic(), false, 0, false, 0, 0, 1, -1));
            return;
        }
    }

    private static boolean bareQuarterTip(byte[] gray, int w, int h, PairedTremoloInk.Stem stem, float gap) {
        if (stem == null || stem.headY() - stem.endY() < gap * 2.1f || stem.headY() - stem.endY() > gap * 3.1f) return false;
        int near = Math.round(gap * .22f), far = Math.round(gap * .58f);
        int top = stem.endY() - Math.round(gap * .1f), bottom = stem.endY() + Math.round(gap * .64f);
        int x = stem.x();
        if (x - far < 0 || x + far >= w || top < 0 || bottom >= h) return false;
        for (int y = top; y <= bottom; y++) {
            for (int dx = near; dx <= far; dx++) {
                if ((gray[y * w + x + dx] & 255) < 181 || (gray[y * w + x - dx] & 255) < 181)
                    return false;
            }
        }
        return true;
    }

    static boolean openBassHalfRim(byte[] gray, int w, int h, int x, int line, float gap) {
        int from = x - Math.round(gap * .32f), to = x + Math.round(gap * .53f);
        int first = line + Math.round(gap * .10f), last = line + Math.round(gap * .53f);
        int leftShaft = x - Math.round(gap * .63f);
        int shaftStart = line + Math.round(gap * .16f), shaftEnd = line + Math.round(gap * 3.05f);
        if (leftShaft < 1 || from < 0 || to >= w || first < 0 || shaftEnd >= h) return false;
        int minRim = Math.round(gap * .16f), maxRim = Math.round(gap * .53f);
        int firstEdge = -1, previous = -1;
        for (int y = first; y <= last; y++) {
            int left = -1, right = -1, count = 0;
            for (int at = from; at <= to; at++) {
                if ((gray[y * w + at] & 255) >= 142) continue;
                if (left < 0) left = at;
                count++;
                right = at;
            }
            if (count < minRim || count > maxRim || right - left + 1 != count
                    || previous >= 0 && right - previous > Math.round(gap * .05f)) return false;
            if (firstEdge < 0) firstEdge = right;
            previous = right;
        }
        if (firstEdge - previous < gap * .26f || firstEdge - previous > gap * .55f) return false;
        for (int shaft = leftShaft; shaft <= leftShaft + 1; shaft++) {
            int dark = 0;
            for (int y = shaftStart; y < shaftEnd; y++)
                if ((gray[y * w + shaft] & 255) < 181) dark++;
            if (dark < (shaftEnd - shaftStart) * .90f) return false;
        }
        return true;
    }

    /** Replace only ordinary, shorter pieces entirely contained in this newly proved rail. */
    static ScoreBeamSource replaceFragments(ScoreBeamSource existing, ScoreBeamSource recovered,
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

    static boolean restLedRail(ScoreBeamSource.Group group) {
        return group.id().startsWith(PREFIX);
    }

    static boolean hasOpposedBassProof(ScoreBeamSource.Group group) {
        return (restLedRail(group) || closedRail(group)) && group.id().endsWith(OPPOSED_BASS);
    }

    static ScoreBeamSource.Group withOpposedBassProof(ScoreBeamSource.Group group) {
        return new ScoreBeamSource.Group(group.id() + OPPOSED_BASS,
                group.columns(), group.bridges(), group.hooks(), group.tupletMark());
    }

    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        return onsets(score, false);
    }

    static Map<ScoreNoteEvent, Double> opposedBassProof(ScorePageInterpretation score) {
        return onsets(score, true);
    }

    private static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score, boolean opposedBassOnly) {
        if (score.beamSource().groups().stream()
                .noneMatch(g -> hasOpposedBassProof(g) || !opposedBassOnly && restLedRail(g))) return Map.of();
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        var printed = new HashSet<List<List<Integer>>>();
        for (var group : score.beamSource().resolve().groups()) {
            if (closedRail(group.source()) && hasOpposedBassProof(group.source())) {
                var columns = closedRailColumns(score, group);
                for (int c = 0; c < columns.size(); c++)
                    for (var note : columns.get(c)) result.put(note, c * .5);
                continue;
            }
            if ((opposedBassOnly ? !hasOpposedBassProof(group.source()) : !restLedRail(group.source()))
                    || !group.source().bridges().equals(RAIL)
                    || group.source().tupletMark() != null || !group.source().hooks().isEmpty()
                    || group.columns().stream().anyMatch(c -> !c.usable() || c.owners().size() != 2)) continue;
            printed.add(group.columns().stream().map(c -> c.owners().stream().sorted().toList()).toList());
        }
        if (printed.isEmpty()) return result;
        for (var run : runs(score, false)) if (printed.contains(run.columns())) {
            for (int c = 0; c < run.columns().size(); c++) {
                for (int i : run.columns().get(c)) result.put(score.notes().get(i), (c + 1) * .5);
            }
        }
        return result;
    }

    private static List<Run> runs(ScorePageInterpretation score, boolean repairOneMember) {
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
            var columns = columns(notes, ids, rest, repairOneMember);
            if (!columns.isEmpty()) result.add(new Run(rest, columns));
        }
        return result;
    }

    private static List<List<Integer>> columns(List<ScoreNoteEvent> notes, List<Integer> ids,
            ScoreRestEvent rest, boolean repairOneMember) {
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
                    || !ordinary(a, clef, i == 0 ? .5f : 0, repairOneMember, false, i + 2 == ids.size())
                    || !ordinary(b, clef, i == 0 ? .5f : 0, repairOneMember, false, i + 2 == ids.size())
                    || a.beamCount() != 1 && b.beamCount() != 1
                    || a.stemDirection() == 0 && b.stemDirection() == 0) return List.of();
            columns.add(ai < bi ? List.of(ai, bi) : List.of(bi, ai));
            previous = a.positionInMeasure();
        }
        return previous < .845f || previous > .98f ? List.of() : columns;
    }

    private static boolean ordinary(ScoreNoteEvent n, int clef, float leading, boolean repairOneMember,
            boolean incomingTieAllowed) {
        return ordinary(n, clef, leading, repairOneMember, incomingTieAllowed, false);
    }

    private static boolean ordinary(ScoreNoteEvent n, int clef, float leading, boolean repairOneMember,
            boolean incomingTieAllowed, boolean terminal) {
        return n.staffCount() == 2 && n.kind() == ScoreNoteEvent.Kind.PITCHED
                && n.visualSize() == ScoreNoteEvent.VisualSize.FULL && n.clefBottomDiatonic() == clef
                && (n.beamCount() == 1 || repairOneMember
                        && (n.beamCount() == 0 && n.unbeamedDurationBeats() == 1 || n.beamCount() == 2
                                || terminal && n.beamCount() == 3))
                && n.augmentationDots() == 0 && n.tupletDivisor() == 1
                && n.tupletNormalNotes() == 1 && n.stemDirection() <= 0 && !n.crossStaffBeam()
                && (incomingTieAllowed || !n.tiedFromPrevious()) && n.boundaryTies() == 0
                && n.followingRestBeats() == 0 && n.leadingRestBeats() == leading
                && (n.articulations() & NoteOrnament.GRACE) == 0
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
        boolean terminalOverread = hasTerminalBeamOverread(run, notes);
        if (terminalOverread && gray == raw) return null;
        if ((!restInk(raw, width, height, rx, ry, gap)
                || gray != raw && !restInk(gray, width, height, rx, ry, gap))
                && (gray == raw || !shiftedRestInk(raw, gray, width, height, rx, ry, gap))) return null;
        PairedTremoloInk.Stem first = null, previous = null;
        boolean faded = false;
        for (int i = 0; i < highs.length; i++) {
            var top = stem(highs[i], bar, raw, width, height, gap);
            var lower = stem(lows[i], bar, raw, width, height, gap);
            if (terminalOverread && i == highs.length - 1) {
                var terminal = fadedTerminalDyad(highs[i], lows[i], bar, first, previous, top,
                        raw, gray, width, height, gap);
                return terminal == null ? null : new RailSpan(first, terminal, gap);
            }
            boolean shortLower = lower == null;
            if (shortLower) lower = lowerHeadOnShortSharedShaft(top, highs[i], lows[i], bar, raw, width, height, gap);
            if (top == null || lower == null || Math.abs(top.x() - lower.x()) > .16f * gap
                    || Math.abs(top.endY() - lower.endY()) > .23f * gap
                    || lower.endY() - lower.headY() < (shortLower ? 1.95f : 2.2f) * gap
                    || lower.endY() - lower.headY() > 5.8f * gap) return null;
            if (gray != raw) {
                var processed = stem(lows[i], bar, gray, width, height, gap);
                if (shortLower && processed == null)
                    processed = lowerHeadOnShortSharedShaft(stem(highs[i], bar, gray, width, height, gap),
                            highs[i], lows[i], bar, gray, width, height, gap);
                if (shortLower && !sameEnd(lower, processed, gap)) return null;
                if (!sameEnd(lower, processed, gap)
                        && !reconnectedPreparedDyad(highs[i], lows[i], bar, gray, width, height, lower, gap)) {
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

    /** The source stem fixes the endpoint when whitening breaks a prepared stem scan. */
    static boolean reconnectedPreparedDyad(ScoreNoteEvent high, ScoreNoteEvent low, MeasureRegion bar,
            byte[] ink, int width, int height, PairedTremoloInk.Stem shaft, float gap) {
        float highY = high.pageY() * height, lowY = low.pageY() * height;
        float highX = x(bar, high.positionInMeasure(), width), lowX = x(bar, low.positionInMeasure(), width);
        int axis = shaft.x();
        return axis >= gap && axis + gap < width && highY >= gap && shaft.endY() < height
                && Math.abs(lowX - axis - gap * .50f) <= gap * .19f
                && FilledSparseBeamHead.completeInterior(ink, width, height, highX, highY, gap)
                && FilledSparseBeamHead.completeInterior(ink, width, height, lowX, lowY, gap)
                && ShadedLedgerRule.shaftBetween(ink, width, axis,
                        highY + .52f * gap, lowY - .43f * gap, gap, .53f)
                && ShadedLedgerRule.shaftBetween(ink, width, axis,
                        lowY + .43f * gap, shaft.endY() - .50f * gap, gap, .53f);
    }

    private static boolean hasTerminalBeamOverread(Run run, List<ScoreNoteEvent> notes) {
        return run.columns().get(run.columns().size() - 1).stream().anyMatch(i -> notes.get(i).beamCount() == 3);
    }

    /** A filled lower head can end too close to the common rail for an independent stem read. */
    private static PairedTremoloInk.Stem lowerHeadOnShortSharedShaft(PairedTremoloInk.Stem top,
            ScoreNoteEvent high, ScoreNoteEvent low, MeasureRegion bar, byte[] ink,
            int width, int height, float gap) {
        if (top == null || low.stemDirection() > 0) return null;
        float highY = high.pageY() * height, lowY = low.pageY() * height;
        float lowX = x(bar, low.positionInMeasure(), width);
        int axis = top.x();
        float remaining = top.endY() - lowY;
        if (axis < gap || axis + gap >= width
                || remaining < gap * 1.95f || remaining > gap * 2.38f
                || Math.abs(lowX - axis - gap * .50f) > gap * .18f
                || !FilledSparseBeamHead.completeInterior(ink, width, height, lowX, lowY, gap)
                || !ShadedLedgerRule.shaftBetween(ink, width, axis,
                        highY + .48f * gap, lowY - .42f * gap, gap, .51f)
                || !ShadedLedgerRule.shaftBetween(ink, width, axis,
                        lowY + .43f * gap, top.endY() - .34f * gap, gap, .52f)) return null;
        return new PairedTremoloInk.Stem(axis, Math.round(lowY), top.endY());
    }

    /** Follow a pale last shaft from both its written heads to the uninterrupted single rail. */
    private static PairedTremoloInk.Stem fadedTerminalDyad(ScoreNoteEvent high, ScoreNoteEvent low,
            MeasureRegion bar, PairedTremoloInk.Stem first, PairedTremoloInk.Stem previous,
            PairedTremoloInk.Stem upper, byte[] raw, byte[] gray, int width, int height, float gap) {
        var preparedUpper = stem(high, bar, gray, width, height, gap);
        float hx = x(bar, high.positionInMeasure(), width), hy = high.pageY() * height;
        float lx = x(bar, low.positionInMeasure(), width), ly = low.pageY() * height;
        if (first == null || previous == null || previous.x() <= first.x()
                || upper == null || preparedUpper == null || Math.abs(upper.x() - preparedUpper.x()) > gap * .16f
                || Math.min(upper.endY(), preparedUpper.endY()) < ly + gap * .30f
                || lx < gap * 2 || lx + gap * 2 >= width || hy < gap || ly + gap * 4 >= height
                || !FilledSparseBeamHead.completeInterior(raw, width, height, hx, hy, gap)
                || !FilledSparseBeamHead.completeInterior(gray, width, height, hx, hy, gap)
                || !FilledSparseBeamHead.completeInterior(raw, width, height, lx, ly, gap)
                || !FilledSparseBeamHead.completeInterior(gray, width, height, lx, ly, gap)) return null;

        float slope = (previous.endY() - first.endY()) / (float) (previous.x() - first.x());
        float staffTop = hy + (high.staffStep() - 8) * gap * .5f;
        int[] prior = {previous.x(), previous.endY(), 1};
        int fromX = Math.round(lx - gap * .65f), toX = Math.round(lx - gap * .43f);
        for (int sx = fromX; sx <= toX; sx++) {
            if (Math.abs(sx - upper.x()) > gap * .16f
                    || !sharedShaft(raw, gray, width, sx, hy + .50f * gap, ly - .48f * gap, gap)) continue;
            int predicted = Math.round(previous.endY() + slope * (sx - previous.x()));
            int tolerance = Math.round(gap * .24f);
            for (int sy = predicted - tolerance; sy <= predicted + tolerance; sy++) {
                if (sy - ly < gap * 2.33f || sy - ly > gap * 3.45f
                        || !ShadedLedgerRule.shaftBetween(raw, width, sx, ly + .50f * gap, sy - .28f * gap, gap, .53f)
                        || !ShadedLedgerRule.shaftBetween(gray, width, sx, ly + .50f * gap, sy - .28f * gap, gap, .53f))
                    continue;
                var terminal = new PairedTremoloInk.Stem(sx, Math.round(ly), sy);
                var span = new RailSpan(first, terminal, gap);
                int[] suffix = {sx, sy, 1};
                if (singleRail(raw, width, height, previous, terminal, gap)
                        && singleRail(gray, width, height, previous, terminal, gap)
                        && !PrintedSingleBeamPath.secondaryHook(raw, width, height, prior, suffix, gap, staffTop)
                        && !PrintedSingleBeamPath.secondaryHook(gray, width, height, prior, suffix, gap, staffTop)
                        && endsHere(raw, width, height, span) && endsHere(gray, width, height, span))
                    return terminal;
            }
        }
        return null;
    }

    /** Close a pale dyad rail only where each pair has two physical heads on the same shaft. */
    private static RailSpan shadedDyadRail(Run run, List<ScoreNoteEvent> notes, MeasureRegion bar,
            byte[] raw, byte[] gray, int width, int height) {
        if (raw == gray) return null;
        var high = new ArrayList<ScoreNoteEvent>(5);
        var low = new ArrayList<ScoreNoteEvent>(5);
        float gap = 0;
        for (var col : run.columns()) {
            var a = notes.get(col.get(0));
            var b = notes.get(col.get(1));
            var top = a.staffStep() > b.staffStep() ? a : b;
            var bottom = top == a ? b : a;
            if (top.staffStep() - bottom.staffStep() != 5) return null;
            high.add(top);
            low.add(bottom);
            gap += 2 * (bottom.pageY() - top.pageY()) * height / 25;
        }
        if (!(gap >= 12 && gap <= 26)
                || !shiftedRestInk(raw, gray, width, height, x(bar, run.rest().positionInMeasure(), width),
                        run.rest().pageY() * height, gap)) return null;
        int[][] shafts = new int[5][];
        var lowerStems = new PairedTremoloInk.Stem[5];
        float staffTop = 0;
        for (int i = 0; i < shafts.length; i++) {
            var top = high.get(i);
            var bottom = low.get(i);
            float topY = top.pageY() * height, lowY = bottom.pageY() * height;
            float topX = x(bar, top.positionInMeasure(), width), lowX = x(bar, bottom.positionInMeasure(), width);
            if (topX < 2 * gap || topX + 2 * gap >= width || topY < gap || lowY + 4.4f * gap >= height
                    || !FilledSparseBeamHead.completeInterior(gray, width, height, topX, topY, gap)
                    || !FilledSparseBeamHead.completeInterior(raw, width, height, topX, topY, gap)
                    || !FilledSparseBeamHead.completeInterior(gray, width, height, lowX, lowY, gap)
                    || !FilledSparseBeamHead.completeInterior(raw, width, height, lowX, lowY, gap)) return null;
            var shaft = stem(bottom, bar, gray, width, height, gap);
            if (shaft == null || shaft.endY() - lowY < 2.32f * gap || shaft.endY() - lowY > 4.15f * gap)
                return null;
            lowerStems[i] = shaft;
            shafts[i] = new int[]{shaft.x(), shaft.endY(), 1};
            staffTop += (topY + (top.staffStep() - 8) * gap / 2) / shafts.length;
            if (!sharedShaft(raw, gray, width, shaft.x(), topY + .51f * gap, lowY - .45f * gap, gap)
                    || !ShadedLedgerRule.shaftBetween(raw, width, shaft.x(), lowY + .45f * gap,
                            shaft.endY() - .48f * gap, gap, .53f)) return null;
        }
        int originalSingles = 0;
        int inset = Math.round(.19f * gap);
        for (int i = 1; i < shafts.length; i++) {
            var a = shafts[i - 1];
            var b = shafts[i];
            if (!singleRail(gray, width, height, lowerStems[i - 1], lowerStems[i], gap)
                    || !BeamInkConnectivity.connected(raw, width, height, a[0], a[1] - inset,
                            b[0], b[1] - inset, gap)
                    || PrintedSingleBeamPath.secondaryHook(gray, width, height, a, b, gap, staffTop)
                    || PrintedSingleBeamPath.secondaryHook(raw, width, height, a, b, gap, staffTop)
                    || PairedGraceBeamInk.countPrintedSize(raw, width, height, a, b, gap, staffTop, null) > 1)
                return null;
            if (singleRail(raw, width, height, lowerStems[i - 1], lowerStems[i], gap)
                    || PairedGraceBeamInk.countSinglePrinted(raw, width, height, a, b, gap, staffTop, null) == 1)
                originalSingles++;
        }
        return originalSingles < 3 ? null : new RailSpan(lowerStems[0], lowerStems[4], gap);
    }

    private static boolean sharedShaft(byte[] raw, byte[] gray, int width, int x, float from, float to, float gap) {
        int radius = Math.round(gap * .14f);
        for (int at = x - radius; at <= x + radius; at++)
            if (ShadedLedgerRule.shaftBetween(gray, width, at, from, to, gap, .53f)
                    && ShadedLedgerRule.shaftBetween(raw, width, at, from, to, gap, .53f)) return true;
        return false;
    }

    static boolean shiftedRestInk(byte[] raw, byte[] gray, int width, int height, float x, float y, float gap) {
        int horizontal = Math.round(.12f * gap), vertical = Math.round(.20f * gap);
        for (int dy = -vertical; dy <= vertical; dy++)
            for (int dx = -horizontal; dx <= horizontal; dx++)
                if (restInk(raw, width, height, x + dx, y + dy, gap)
                        && restInk(gray, width, height, x + dx, y + dy, gap)) return true;
        return false;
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
