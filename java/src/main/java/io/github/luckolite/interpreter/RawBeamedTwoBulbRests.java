// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Independent rounded-bulb and diagonal-shaft proof on the unchanged raster. */
final class RawBeamedTwoBulbRests {
    record Core(float x, float y) {}

    record Edge(int y, float x, int stroke) {}

    record Glyph(int left, int top, int right, int bottom, Core upper, Core lower) {}

    static final class Budget {
        long left;
        boolean refused;

        Budget(long amount) {
            left = amount;
        }

        boolean take(long amount) {
            if (amount < 0 || left < amount) {
                refused = true;
                return false;
            }
            left -= amount;
            return true;
        }
    }

    static SixteenthRestDetector.Detection add(
            SixteenthRestDetector.Detection current,
            byte[] g,
            int w,
            int h,
            List<MeasureRegion> bars,
            List<SixteenthRestDetector.Staff> staffs,
            List<ScoreNoteEvent> notes) {
        return add(current, g, w, h, bars, staffs, notes, 8_000_000);
    }

    static SixteenthRestDetector.Detection add(
            SixteenthRestDetector.Detection current,
            byte[] g,
            int w,
            int h,
            List<MeasureRegion> bars,
            List<SixteenthRestDetector.Staff> staffs,
            List<ScoreNoteEvent> notes,
            long allowance) {
        if (current == null
                || g == null
                || g.length != (long) w * h
                || w < 3
                || h < 3
                || w > 8192
                || h > 16384
                || bars == null
                || staffs == null
                || notes == null) return current;
        Budget budget = new Budget(allowance);
        Budget eighthBudget = new Budget(Math.min(allowance, 1_000_000));
        var result = new ArrayList<>(current.rests());
        for (var before : notes) {
            if (before == null
                    || before.beamCount() < 1
                    || before.crossStaffBeam()
                    || (before.articulations() & NoteOrnament.GRACE) != 0
                    || before.measureIndex() < 0
                    || before.measureIndex() >= bars.size()) continue;
            ScoreNoteEvent after = null;
            for (var n : notes)
                if (n != null
                        && n.measureIndex() == before.measureIndex()
                        && n.staffIndex() == before.staffIndex()
                        && n.staffCount() == before.staffCount()
                        && (n.articulations() & NoteOrnament.GRACE) == 0
                        && n.positionInMeasure() > before.positionInMeasure() + .018f
                        && (after == null || n.positionInMeasure() < after.positionInMeasure()))
                    after = n;
            if (after == null || after.beamCount() < 1 || after.crossStaffBeam()) continue;
            final ScoreNoteEvent next = after;
            if (result.stream()
                    .anyMatch(
                            r ->
                                    r.measureIndex() == before.measureIndex()
                                            && r.staffIndex() == before.staffIndex()
                                            && r.staffCount() == before.staffCount()
                                            && r.durationBeats() == .25
                                            && r.positionInMeasure() > before.positionInMeasure()
                                            && r.positionInMeasure() < next.positionInMeasure()))
                continue;
            MeasureRegion bar = bars.get(before.measureIndex());
            float middle = (before.pageY() + after.pageY()) * h * .5f;
            SixteenthRestDetector.Staff frame = null;
            float distance = Float.MAX_VALUE;
            for (var s : staffs)
                if (s.pitchTrack() == null
                        && s.index() == before.staffIndex()
                        && s.count() == before.staffCount()
                        && (s.top() + s.bottom()) * .5f >= bar.top() * h
                        && (s.top() + s.bottom()) * .5f <= bar.bottom() * h) {
                    float d = Math.abs((s.top() + s.bottom()) * .5f - middle);
                    if (d < distance) {
                        distance = d;
                        frame = s;
                    }
                }
            if (frame == null) continue;
            float gap = frame.gap();
            if (!Float.isFinite(gap) || gap < 8 || gap > 64) continue;
            float span = (bar.right() - bar.left()) * w,
                    ax = bar.left() * w + before.positionInMeasure() * span,
                    bx = bar.left() * w + after.positionInMeasure() * span;
            if (bx - ax < gap * 3 || bx - ax > gap * 18) continue;
            int left = Math.max(0, Math.round(ax + gap * .65f)),
                    right = Math.min(w - 1, Math.round(bx - gap * .65f));
            int top =
                    Math.max(0, Math.round(Math.min(before.pageY(), after.pageY()) * h - gap * 3));
            int bottom =
                    Math.min(
                            h - 1,
                            Math.round(Math.max(before.pageY(), after.pageY()) * h + gap * 4));
            for (var body : find(g, w, h, left, top, right, bottom, gap, budget)) {
                float cx = (body.left + body.right) * .5f, cy = (body.top + body.bottom) * .5f;
                boolean occupied = false;
                for (var n : notes)
                    if (n != null
                            && n.measureIndex() == before.measureIndex()
                            && n.staffIndex() == before.staffIndex()
                            && n.staffCount() == before.staffCount()) {
                        float x = bar.left() * w + n.positionInMeasure() * span;
                        if (x >= body.left - gap * .25f
                                && x <= body.right + gap * .25f
                                && n.pageY() * h >= body.top - gap * .25f
                                && n.pageY() * h <= body.bottom + gap * .25f) {
                            occupied = true;
                            break;
                        }
                    }
                if (occupied || dot(g, w, h, body, gap, budget)) continue;
                var rest =
                        new ScoreRestEvent(
                                before.measureIndex(),
                                (cx - bar.left() * w) / span,
                                cy / h,
                                (body.bottom - body.top + 1f) / h,
                                before.staffIndex(),
                                before.staffCount(),
                                .25);
                if (!BeamedRestVoice.owns(rest, before, notes, bar, g, w, h, gap)) continue;
                int duplicate = -1;
                boolean blocked = false;
                for (int i = 0; i < result.size(); i++) {
                    var old = result.get(i);
                    if (old.measureIndex() != rest.measureIndex()
                            || old.staffIndex() != rest.staffIndex()
                            || old.staffCount() != rest.staffCount()) continue;
                    float ox = bar.left() * w + old.positionInMeasure() * span,
                            oy = old.pageY() * h,
                            oh = old.pageHeight() * h;
                    if (Math.abs(ox - cx) > gap * .55f
                            || Math.abs(oy - cy) > Math.max(oh, body.bottom - body.top + 1) * .5f)
                        continue;
                    if (old.durationBeats() == .25) {
                        blocked = true;
                        break;
                    }
                    if (old.kind() != ScoreRestEvent.Kind.LITERAL
                            || old.durationBeats() != 1
                            || body.upper.y < oy - oh * .5f
                            || body.lower.y > oy + oh * .5f) {
                        blocked = true;
                        break;
                    }
                    duplicate = i;
                }
                if (blocked) continue;
                if (duplicate < 0) result.add(rest);
                else result.set(duplicate, rest);
            }
            if (!eighthBudget.refused && before.beamCount() == 1 && after.beamCount() == 1
                    && before.stemDirection() <= 0 && after.stemDirection() <= 0
                    && bx - ax >= 4 * gap && bx - ax <= 9 * gap
                    && Math.abs(before.pageY() - after.pageY()) * h <= .6f * gap
                    && result.stream().noneMatch(rest ->
                            rest.measureIndex() == before.measureIndex()
                                    && rest.staffIndex() == before.staffIndex()
                                    && rest.staffCount() == before.staffCount()
                                    && rest.positionInMeasure() > before.positionInMeasure()
                                    && rest.positionInMeasure() < next.positionInMeasure())) {
                Glyph eighth = attachedEighth(g, w, h, (ax + bx) * .5f, middle, gap, eighthBudget);
                if (eighth != null
                        && PrintedStemDirection.detect(g, w, h, ax, before.pageY() * h, gap) == -1
                        && !dot(g, w, h, eighth, gap, eighthBudget)) {
                    float cx = (eighth.left + eighth.right) * .5f;
                    var rest = new ScoreRestEvent(before.measureIndex(),
                            (cx - bar.left() * w) / span,
                            (eighth.top + eighth.bottom) * .5f / h,
                            (eighth.bottom - eighth.top + 1f) / h,
                            before.staffIndex(), before.staffCount(), .5);
                    if (BeamedRestVoice.owns(rest, before, notes, bar, g, w, h, gap))
                        result.add(rest);
                }
            }
            if (budget.refused) return current;
        }
        if (budget.refused || result.equals(current.rests())) return current;
        result.sort(
                Comparator.comparingInt(ScoreRestEvent::measureIndex)
                        .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return new SixteenthRestDetector.Detection(
                List.copyOf(result),
                current.dots().stream().filter(d -> result.contains(d.rest())).toList());
    }

    /** Preserve two printed sixteenth rests around a pair of dotted eighths. */
    static SixteenthRestDetector.Detection addDottedNoteRests(
            SixteenthRestDetector.Detection current, byte[] ink, int width, int height,
            List<MeasureRegion> bars, List<SixteenthRestDetector.Staff> staffs, List<ScoreNoteEvent> notes) {
        if (ink == null || ink.length != (long) width * height) return current;
        var byBar = new HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : notes)
            if (note.staffCount() == 1)
                byBar.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>(6)).add(note);
        var result = new ArrayList<>(current.rests());
        var budget = new Budget(500_000);
        for (var entry : byBar.entrySet()) {
            var row = entry.getValue();
            if (row.size() != 6 || entry.getKey() < 0 || entry.getKey() >= bars.size()) continue;
            row.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            var first = row.get(0);
            boolean literal = true;
            for (int i = 0; i < row.size(); i++) {
                var note = row.get(i);
                literal &= note.kind() == ScoreNoteEvent.Kind.PITCHED && note.staffIndex() == first.staffIndex()
                        && note.beamCount() == 1
                        && note.augmentationDots() == (i < 2 ? 1 : 0)
                        && note.tupletDivisor() == 1 && !note.crossStaffBeam()
                        && (note.articulations() & NoteOrnament.GRACE) == 0;
            }
            if (!literal) continue;
            var bar = bars.get(entry.getKey());
            float span = (bar.right() - bar.left()) * width;
            var staff = staffs.stream().filter(s -> s.index() == first.staffIndex() && s.count() == 1
                    && (s.top() + s.bottom()) * .5f >= bar.top() * height
                    && (s.top() + s.bottom()) * .5f <= bar.bottom() * height).findFirst().orElse(null);
            if (staff == null || staff.gap() < 10 || staff.gap() > 24) continue;
            float gap = staff.gap();
            float ax = bar.left() * width + first.positionInMeasure() * span;
            float bx = bar.left() * width + row.get(1).positionInMeasure() * span;
            float cx = bar.left() * width + row.get(2).positionInMeasure() * span;
            if (bx - ax < gap * 5 || bx - ax > gap * 12 || cx - bx < gap * 5 || cx - bx > gap * 12)
                continue;
            if (!separatePrintedBeamGroups(ink, width, height, bar, row, gap)) continue;
            var a = detachedDottedRest(ink, width, height, staff, ax, bx, budget);
            var b = detachedDottedRest(ink, width, height, staff, bx, cx, budget);
            if (a == null || b == null || budget.refused) continue;
            var rests = new ArrayList<ScoreRestEvent>(2);
            for (var glyph : List.of(a, b)) {
                float x = (glyph.upper.x + glyph.lower.x) * .5f;
                float position = (x - bar.left() * width) / span;
                var existing = result.stream().filter(rest -> rest.measureIndex() == first.measureIndex()
                        && rest.staffIndex() == first.staffIndex()
                        && Math.abs(rest.positionInMeasure() - position) * span <= gap).toList();
                if (existing.stream().anyMatch(rest -> rest.durationBeats() != .25)) {
                    rests.clear();
                    break;
                }
                if (existing.isEmpty())
                    rests.add(new ScoreRestEvent(first.measureIndex(), position,
                            (glyph.top + glyph.bottom) * .5f / height,
                            (glyph.bottom - glyph.top + 1f) / height,
                            first.staffIndex(), first.staffCount(), .25));
            }
            result.addAll(rests);
        }
        if (result.size() == current.rests().size()) return current;
        result.sort(Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return new SixteenthRestDetector.Detection(List.copyOf(result), current.dots());
    }

    private static boolean separatePrintedBeamGroups(byte[] ink, int width, int height,
            MeasureRegion bar, List<ScoreNoteEvent> row, float gap) {
        float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
        int direction = PrintedStemDirection.detect(ink, width, height,
                left + span * row.get(0).positionInMeasure(), row.get(0).pageY() * height, gap);
        if (direction == 0) return false;
        for (int i = 1; i < row.size(); i++) {
            var a = row.get(i - 1);
            var b = row.get(i);
            boolean joined = PrintedTupletBeamOwner.connectedHeads(ink, width, height,
                    left + span * a.positionInMeasure(), a.pageY() * height,
                    left + span * b.positionInMeasure(), b.pageY() * height, gap, direction);
            if (joined != (i != 2)) return false;
        }
        return true;
    }

    private static Glyph detachedDottedRest(byte[] ink, int width, int height,
            SixteenthRestDetector.Staff staff, float before, float after, Budget budget) {
        float gap = staff.gap(), center = (before + after) * .5f;
        float bottom = staff.pitchTrack() == null ? staff.bottom() : staff.pitchTrack().at(center)[0];
        int left = Math.round(before + (after - before) * .31f);
        int right = Math.round(before + (after - before) * .72f);
        int top = Math.round(bottom - gap * 3.8f), limit = Math.round(bottom + gap * 1.7f);
        if (left < 0 || right >= width || top < 0 || limit >= height
                || !budget.take((long) (right - left + 1) * (limit - top + 1))) return null;

        // Light paper correction keeps two compact bulbs even when the original staff rules
        // connect to their cap. At this scale the bulbs have a two-pixel dark core.
        var cores = compactCores(ink, width, left, top, right, limit, gap * .76f, budget);
        Glyph found = null;
        for (var upper : cores) {
            for (var lower : cores) {
                float dy = lower.y - upper.y, dx = upper.x - lower.x;
                if (dy < gap * .79f || dy > gap * 1.19f || dx < gap * .24f || dx > gap * .51f)
                    continue;
                int end = detachedTailEnd(ink, width, height, upper, lower, gap, budget);
                if (end < 0) continue;
                if (found != null && Math.abs(found.upper.x - upper.x) > gap * .25f) return null;
                found = new Glyph(left, Math.round(upper.y - gap * .35f), right, end, upper, lower);
            }
        }
        return found;
    }

    private static int detachedTailEnd(byte[] ink, int width, int height, Core upper, Core lower,
            float gap, Budget budget) {
        int first = Math.round(upper.y + gap * .26f);
        int minEnd = Math.round(lower.y + gap * 1.14f), maxEnd = Math.round(lower.y + gap * 1.75f);
        if (maxEnd + 4 >= height || upper.x < gap * 2 || upper.x + gap * 2 >= width) return -1;
        int best = -1, bestSupport = 0;
        for (int start = Math.round(upper.x + gap * .53f); start <= upper.x + gap * .95f; start++) {
            for (int lean = 23; lean <= 47; lean += 4) {
                if (!budget.take((long) (maxEnd - first + 5) * 6)) return -1;
                int end = first - 1, support = 0, missing = 0;
                for (int y = first; y <= maxEnd + 4; y++) {
                    int x = Math.round(start - lean * .01f * (y - upper.y));
                    if ((ink[y * width + x - 1] & 255) < 145
                            || (ink[y * width + x] & 255) < 145
                            || (ink[y * width + x + 1] & 255) < 145) {
                        if (missing >= 3) break;
                        support++;
                        end = y;
                        missing = 0;
                    } else if (++missing >= 3) {
                        break;
                    }
                }
                if (end < minEnd || end > maxEnd || missing < 3 || support < (end - first + 1) * .9f)
                    continue;
                float xEnd = start - lean * .01f * (end - upper.y);
                if (xEnd < lower.x - gap * .3f || xEnd > lower.x + gap * .35f) continue;
                if (support > bestSupport) {
                    bestSupport = support;
                    best = end;
                }
            }
        }
        return best;
    }



    /** Recover a small two-hook rest suspended above an independently proved double beam. */
    static List<ScoreRestEvent> recoverCompactBeamRests(
            List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<SixteenthRestDetector.Staff> staffs, byte[] labels, byte[] prepared,
            byte[] original, int width, int height) {
        if (original == null || prepared == original || original.length != (long) width * height
                || prepared.length != original.length || labels.length != original.length) return rests;
        var notesByBar = new HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : notes)
            if (note.staffIndex() == 0 && note.staffCount() == 2
                    && note.measureIndex() >= 0 && note.measureIndex() < bars.size())
                notesByBar.computeIfAbsent(note.measureIndex(), key -> new ArrayList<>()).add(note);
        List<ScoreRestEvent> result = null;
        for (var entry : notesByBar.entrySet()) {
            int measure = entry.getKey();
            var bar = bars.get(measure);
            float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
            var attacks = entry.getValue();
            attacks.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            for (int i = 1; i < attacks.size(); i++) {
                var a = attacks.get(i - 1);
                var b = attacks.get(i);
                if (a.staffStep() != b.staffStep() || !compactBeamEndpoints(a, b)) continue;
                float x1 = left + a.positionInMeasure() * span, x2 = left + b.positionInMeasure() * span;
                float y1 = a.pageY() * height, y2 = b.pageY() * height;
                float middle = (x1 + x2) / 2;
                for (var staff : staffs) {
                    if (staff.index() != 0 || staff.count() != 2) continue;
                    float[] frame = staff.pitchTrack() == null ? null : staff.pitchTrack().at(middle);
                    float bottom = frame == null ? staff.bottom() : frame[0];
                    float gap = frame == null ? staff.gap() : frame[1];
                    if (!compactRestFrame(x1, y1, x2, y2, a.staffStep(), bottom, gap)) continue;
                    if (rests.stream().anyMatch(rest -> rest.measureIndex() == measure && rest.staffIndex() == 0
                            && rest.positionInMeasure() > a.positionInMeasure()
                            && rest.positionInMeasure() < b.positionInMeasure())) break;
                    var glyph = compactRestBetweenBeamEndpoints(
                            labels, prepared, original, width, height, x1, y1, x2, y2, a.staffStep(), bottom, gap);
                    if (glyph == null) break;
                    if (result == null) result = new ArrayList<>(rests);
                    float x = (glyph.upper().x() + glyph.lower().x()) / 2;
                    result.add(new ScoreRestEvent(measure, (x - left) / span,
                            (glyph.top() + glyph.bottom()) / (2f * height),
                            (glyph.bottom() - glyph.top() + 1f) / height, 0, 2, .25));
                    break;
                }
            }
        }
        if (result == null) return rests;
        result.sort(Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return List.copyOf(result);
    }

    static boolean compactBeamEndpoints(ScoreNoteEvent a, ScoreNoteEvent b) {
        return a.beamCount() == 2 && b.beamCount() == 2 && !a.crossStaffBeam() && !b.crossStaffBeam()
                && a.stemDirection() <= 0 && b.stemDirection() <= 0
                && a.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && b.visualSize() == ScoreNoteEvent.VisualSize.FULL;
    }

    private static boolean compactRestFrame(
            float x1, float y1, float x2, float y2, int step, float bottom, float gap) {
        return gap >= 12 && gap <= 28 && x2 - x1 >= 3.1f * gap && x2 - x1 <= 4.1f * gap
                && Math.abs(y1 - y2) <= .32f * gap
                && Math.abs((y1 + y2) / 2 - (bottom - step * gap / 2)) <= .50f * gap;
    }

    static Glyph compactRestBetweenBeamEndpoints(
            byte[] labels, byte[] prepared, byte[] original, int width, int height,
            float x1, float y1, float x2, float y2, int step, float bottom, float gap) {
        if (!compactRestFrame(x1, y1, x2, y2, step, bottom, gap)) return null;
        float middle = (x1 + x2) / 2;
        var glyph = compactTwoBulbRest(labels, prepared, original, width, height,
                Math.round(middle - .93f * gap), Math.round(middle + .77f * gap),
                bottom - 1.65f * gap, gap, Math.round(x2 - .65f * gap));
        if (glyph == null || glyph.bottom() < y1 + 1.4f * gap || glyph.bottom() > y1 + 2.3f * gap
                || !compactRestBeam(prepared, width, height, x1, x2, glyph.bottom(), gap)
                || !compactRestBeam(original, width, height, x1, x2, glyph.bottom(), gap)) return null;
        return glyph;
    }

    /** Thick, slightly sloped rails may touch in some columns but retain a pale separator. */
    private static boolean compactRestBeam(byte[] plane, int width, int height,
            float leftHead, float rightHead, int tail, float gap) {
        int from = Math.round(leftHead - .05f * gap), to = Math.round(rightHead - .78f * gap);
        float center = (from + to) / 2f;
        if (from < 0 || to >= width || tail < gap || tail + 3 * gap >= height || to <= from) return false;
        int columns = to - from + 1;
        for (float slope : new float[] {-.16f, -.08f, 0, .08f, .16f}) {
            for (float offset : new float[] {.58f, .73f, .88f}) {
                int paired = 0, divided = 0;
                for (int x = from; x <= to; x++) {
                    float phase = tail + offset * gap + (x - center) * slope;
                    int upper = plane[Math.round(phase) * width + x] & 255;
                    int lower = plane[Math.round(phase + .88f * gap) * width + x] & 255;
                    if (Math.max(upper, lower) >= 153) continue;
                    paired++;
                    int divider = plane[Math.round(phase + .46f * gap) * width + x] & 255;
                    if (divider - Math.max(upper, lower) >= 35) divided++;
                }
                if (paired >= .88f * columns && divided >= .48f * columns) return true;
            }
        }
        return false;
    }

    /** Recover a sixteenth rest close to the barline, before a distant double-beamed attack. */
    static List<ScoreRestEvent> recoverBarlineSixteenths(
            List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            byte[] prepared, byte[] original, int width, int height) {
        if (prepared == null || original == null || prepared.length != (long) width * height
                || original.length != prepared.length) return rests;
        var upperByBar = new HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : notes)
            if (note.staffIndex() == 0 && note.staffCount() == 2
                    && note.measureIndex() > 0 && note.measureIndex() < bars.size())
                upperByBar.computeIfAbsent(note.measureIndex(), key -> new ArrayList<>()).add(note);
        List<ScoreRestEvent> result = null;
        for (var entry : upperByBar.entrySet()) {
            int measure = entry.getKey();
            var upper = entry.getValue();
            if (upper.size() < 2) continue;
            upper.sort(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            var first = upper.get(0);
            var second = upper.get(1);
            // A below-staff fast-lane note can share the second attack's column.
            if (second.staffStep() < 0 && second.beamCount() >= 3 && upper.size() > 2
                    && upper.get(2).positionInMeasure() - second.positionInMeasure() <= .013f)
                second = upper.get(2);
            int steps = second.staffStep() - first.staffStep();
            if (!openingDoubleBeamNote(first) || !openingDoubleBeamNote(second)
                    || first.tiedFromPrevious() || second.tiedFromPrevious() || steps < 3 || steps > 6
                    || first.clefBottomDiatonic() != second.clefBottomDiatonic()) continue;
            float gap = (first.pageY() - second.pageY()) * height * 2 / steps;
            if (!(gap >= 12 && gap <= 26)) continue;
            var bar = bars.get(measure);
            float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
            float firstX = left + first.positionInMeasure() * span;
            float secondX = left + second.positionInMeasure() * span;
            float firstY = first.pageY() * height, secondY = second.pageY() * height;
            if (firstX - left < 3.6f * gap || firstX - left > 6.1f * gap
                    || secondX - firstX < 2.5f * gap || secondX - firstX > 4.5f * gap) continue;
            var openingRests = rests.stream().filter(rest -> rest.measureIndex() == measure
                    && rest.staffCount() == 2 && rest.staffIndex() == 0
                    && rest.positionInMeasure() < first.positionInMeasure()).toList();
            if (openingRests.size() > 1 || !openingRests.isEmpty()
                    && (openingRests.get(0).kind() != ScoreRestEvent.Kind.LITERAL
                        || openingRests.get(0).durationBeats() != .125)) continue;
            var raw = barlineRest(original, width, height, left, firstY, gap);
            if (raw == null) continue;
            var clean = prepared == original ? raw : barlineRest(prepared, width, height, left, firstY, gap);
            if (clean == null || !sameBulb(raw.upper(), clean.upper(), gap)
                    || !sameBulb(raw.lower(), clean.lower(), gap)
                    || !openingDoubleBeam(original, width, height, firstX, firstY, secondX, secondY, gap)
                    || prepared != original
                        && !openingDoubleBeam(prepared, width, height, firstX, firstY, secondX, secondY, gap))
                continue;
            float position = ((raw.left() + raw.right()) * .5f - left) / span;
            int replacement = -1;
            if (!openingRests.isEmpty()) {
                var prior = openingRests.get(0);
                if (Math.abs(prior.positionInMeasure() - position) * span > .5f * gap
                        || Math.abs(prior.pageY() * height - (raw.top() + raw.bottom()) * .5f) > .6f * gap)
                    continue;
                replacement = rests.indexOf(prior);
            }
            var rest = new ScoreRestEvent(measure, position, (raw.top() + raw.bottom()) * .5f / height,
                    (raw.bottom() - raw.top() + 1f) / height, 0, 2, .25);
            if (result == null) result = new ArrayList<>(rests);
            if (replacement < 0) result.add(rest);
            else result.set(replacement, rest);
        }
        if (result == null) return rests;
        result.sort(Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return List.copyOf(result);
    }

    private static boolean openingDoubleBeamNote(ScoreNoteEvent note) {
        return note.kind() == ScoreNoteEvent.Kind.PITCHED && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && note.stemDirection() <= 0 && note.beamCount() == 2 && !note.crossStaffBeam()
                && note.augmentationDots() == 0 && note.tupletDivisor() == 1
                && (note.articulations() & NoteOrnament.GRACE) == 0;
    }

    /** Recheck a retained opening rest whose body sits close to the barline. */
    static boolean provesRetainedBarlineSixteenth(ScoreRestEvent rest, MeasureRegion bar,
            ScoreNoteEvent first, byte[] prepared, byte[] original, int width, int height, float gap) {
        float left = bar.left() * width, y = first.pageY() * height;
        var raw = barlineRest(original, width, height, left, y, gap);
        var clean = original == prepared ? raw : barlineRest(prepared, width, height, left, y, gap);
        if (raw == null || clean == null || !sameBulb(raw.upper(), clean.upper(), gap)
                || !sameBulb(raw.lower(), clean.lower(), gap)) return false;
        float x = left + rest.positionInMeasure() * (bar.right() - bar.left()) * width;
        return Math.abs(x - (raw.left() + raw.right()) * .5f) <= gap * .45f
                && Math.abs(rest.pageY() * height - (raw.top() + raw.bottom()) * .5f) <= gap * .50f;
    }


    private static Glyph barlineRest(byte[] ink, int width, int height, float left, float y, float gap) {
        var rest = openingRest(ink, width, height, Math.round(left + .40f * gap),
                Math.round(left + 1.45f * gap), y, gap, 1.28f);
        // The wider search excludes a dark divider fringe. Its tighter counterpart can
        // resolve a glyph closer to the divider without pairing it with nearby rule ink.
        if (rest == null) rest = openingRest(ink, width, height, Math.round(left + .10f * gap),
                Math.round(left + .95f * gap), y, gap, 1.28f);
        return rest != null && !dot(ink, width, height, rest, gap, new Budget(160_000), true) ? rest : null;
    }

    private static boolean openingDoubleBeam(byte[] ink, int width, int height,
            float firstX, float firstY, float secondX, float secondY, float gap) {
        var first = PairedTremoloInk.stem(ink, width, height, firstX, firstY, gap, -1, 165);
        var second = PairedTremoloInk.stem(ink, width, height, secondX, secondY, gap, -1, 165);
        return OpposedSixteenthVoice.doubleRails(ink, width, height, gap, -1,
                new PairedTremoloInk.Stem[] {first, second}, 0, 1, 2f, .65f, 150);
    }

    /** Reclassify a detached closing rest once both rasters prove its complete undotted flag. */
    static List<ScoreRestEvent> refineClosingQuarterProposals(
            List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<SixteenthRestDetector.Staff> staffs, byte[] prepared, byte[] original, int width, int height) {
        if (prepared == null || original == null || prepared.length != (long) width * height
                || original.length != prepared.length) return rests;
        List<ScoreRestEvent> result = null;
        for (int i = 0; i < rests.size(); i++) {
            var rest = rests.get(i);
            if (rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != 1
                    || rest.measureIndex() < 0 || rest.measureIndex() >= bars.size()) continue;
            var bar = bars.get(rest.measureIndex());
            float span = (bar.right() - bar.left()) * width;
            float x = bar.left() * width + rest.positionInMeasure() * span;
            float y = rest.pageY() * height, h = rest.pageHeight() * height;
            float gap = 0;
            for (var staff : staffs) {
                if (staff.index() != rest.staffIndex() || staff.count() != rest.staffCount()) continue;
                float[] pitch = staff.pitchTrack() == null ? null : staff.pitchTrack().at(x);
                float bottom = pitch == null ? staff.bottom() : pitch[0];
                float spacing = pitch == null ? staff.gap() : pitch[1];
                if (Math.abs(y - (bottom - 2 * spacing)) <= .85f * spacing) {
                    gap = spacing;
                    break;
                }
            }
            if (!(gap >= 10 && gap <= 34 && h >= 2.45f * gap && h <= 3.55f * gap)
                    || x - bar.left() * width < 1.2f * gap || bar.right() * width - x < 1.2f * gap) continue;
            if (!followsLastAttack(rest, notes, span, y, h, height, gap)) continue;
            if (!provesDetachedUndottedSixteenth(prepared, original, width, height, x, y, h, gap)) continue;
            if (result == null) result = new ArrayList<>(rests);
            result.set(i, new ScoreRestEvent(rest.measureIndex(), rest.positionInMeasure(), rest.pageY(),
                    rest.pageHeight(), rest.staffIndex(), rest.staffCount(), .25));
        }
        return result == null ? rests : List.copyOf(result);
    }

    private static boolean followsLastAttack(ScoreRestEvent rest, List<ScoreNoteEvent> notes,
            float span, float y, float restHeight, int imageHeight, float gap) {
        boolean previous = false;
        for (var note : notes) {
            if (note.measureIndex() != rest.measureIndex() || note.staffIndex() != rest.staffIndex()
                    || note.staffCount() != rest.staffCount()) continue;
            float dx = (note.positionInMeasure() - rest.positionInMeasure()) * span;
            if (Math.abs(dx) <= gap && Math.abs(note.pageY() * imageHeight - y) <= restHeight / 2 + .45f * gap)
                return false;
            // Leave room for barline ink that was assigned to the clipped boundary itself.
            if (dx > 0 && (1 - note.positionInMeasure()) * span >= .45f * gap) return false;
            if (dx < -gap && (note.articulations() & NoteOrnament.GRACE) == 0) previous = true;
        }
        return previous;
    }

    private static boolean sameBulb(Core a, Core b, float gap) {
        return Math.abs(a.x - b.x) <= .27f * gap && Math.abs(a.y - b.y) <= .32f * gap;
    }

    static boolean provesDetachedUndottedSixteenth(byte[] prepared, byte[] original, int width,
            int height, float x, float y, float restHeight, float gap) {
        if (restHeight < 2.45f * gap || restHeight > 3.55f * gap) return false;
        var raw = detachedQuarterProposal(original, width, height, x, y, restHeight, gap);
        if (raw == null) return false;
        var clean = prepared == original ? raw : detachedQuarterProposal(prepared, width, height, x, y, restHeight, gap);
        return clean != null && sameBulb(raw.upper, clean.upper, gap) && sameBulb(raw.lower, clean.lower, gap)
                && Math.abs(raw.bottom - clean.bottom) <= .30f * gap;
    }

    /** Preserve a rest whose optical tail was segmented as an accidental. */
    static Glyph restAboveClosedDownstemTrio(byte[] labels, byte[] prepared, byte[] original,
            int width, int height, float[] xs, float[] ys, float gap) {
        if (xs.length != 3 || ys.length != 3 || xs[1] - xs[0] < gap * 2.65f
                || xs[1] - xs[0] > gap * 3.35f || xs[2] - xs[1] < gap * 1.25f
                || xs[2] - xs[1] > gap * 1.80f || Math.abs(ys[0] - ys[1]) > gap * .23f
                || ys[2] - ys[1] < gap * .35f || ys[2] - ys[1] > gap * .83f) return null;
        int left = Math.round(xs[0] + gap * .48f), right = Math.round(xs[1] - gap * .60f);
        if (left < gap || right + gap >= width) return null;
        var glyph = compactTwoBulbRest(labels, prepared, original, width, height, left, right,
                ys[0] + gap * .46f, gap, right, true);
        if (glyph == null || Math.abs(glyph.upper.y - ys[0]) > gap * .28f
                || glyph.bottom - ys[0] < gap * 1.45f || glyph.bottom - ys[0] > gap * 2.14f) return null;
        var rails = PairedGraceBeamInk.closedDownstemRestTrio(prepared, original, width, height, xs, ys, gap);
        if (rails == null) return null;
        float paper = rails.top() + rails.offset(glyph.lower.x) - glyph.bottom;
        return paper >= gap * .34f && paper <= gap * 1.0f ? glyph : null;
    }

    /** Short rest tails can fade where the rest crosses a printed staff line. */
    static Glyph compactTwoBulbRest(byte[] labels, byte[] prepared, byte[] original, int width,
            int height, int left, int right, float centerY, float gap) {
        return compactTwoBulbRest(labels, prepared, original, width, height, left, right, centerY, gap, width);
    }

    private static Glyph compactTwoBulbRest(byte[] labels, byte[] prepared, byte[] original,
            int width, int height, int left, int right, float centerY, float gap, int lastDotX) {
        return compactTwoBulbRest(labels, prepared, original, width, height, left, right,
                centerY, gap, lastDotX, false);
    }

    private static Glyph compactTwoBulbRest(byte[] labels, byte[] prepared, byte[] original,
            int width, int height, int left, int right, float centerY, float gap, int lastDotX,
            boolean allowAccidentalTail) {
        int top = Math.round(centerY - gap * 1.7f), bottom = Math.round(centerY + gap * 1.6f);
        int flank = Math.round(gap * .52f);
        if (prepared == original || gap < 12 || gap > 28 || left - flank < 0
                || right + flank >= width || right - left < gap || right - left > gap * 2.7f
                || top < 0 || bottom >= height) return null;
        var ready = compactCores(prepared, width, left, top, right, bottom, gap, new Budget(90_000));
        var raw = compactCores(original, width, left, top, right, bottom, gap * .79f, new Budget(90_000));
        List<Core> lowerHooks = ready;
        if (lastDotX < width) {
            lowerHooks = new ArrayList<>(ready);
            for (var smaller : compactCores(prepared, width, left, top, right, bottom, gap * .79f,
                    new Budget(90_000)))
                if (ready.stream().noneMatch(core -> sameBulb(core, smaller, gap))) lowerHooks.add(smaller);
        }
        Glyph chosen = null;
        for (var upper : ready) {
            for (var lower : lowerHooks) {
                float fall = lower.y - upper.y, inset = upper.x - lower.x;
                if (fall < gap * .48f || fall > gap * .96f || inset < gap * .12f
                        || inset > gap * .40f || raw.stream().noneMatch(c -> sameBulb(c, upper, gap))
                        || raw.stream().noneMatch(c -> sameBulb(c, lower, gap))) continue;
                int end = sharedCompactTail(labels, prepared, original, width, height, lower, gap, allowAccidentalTail);
                if (end < 0) continue;
                var glyph = new Glyph(Math.round(lower.x - gap * .32f), Math.round(upper.y - gap * .34f),
                        Math.round(upper.x + gap * .55f), end, upper, lower);
                if (dot(prepared, width, height, glyph, gap, new Budget(75_000), true, lastDotX)
                        && dot(original, width, height, glyph, gap, new Budget(75_000), true, lastDotX)) continue;
                if (chosen != null) return null;
                chosen = glyph;
            }
        }
        return chosen;
    }

    private static int sharedCompactTail(byte[] labels, byte[] prepared, byte[] raw, int width,
            int height, Core lower, float gap, boolean allowAccidentalTail) {
        int left = Math.round(lower.x + gap * .18f), right = Math.round(lower.x + gap * .68f);
        int first = Math.round(lower.y + gap * .19f), last = Math.round(lower.y + gap);
        int flank = Math.max(3, Math.round(gap * .39f));
        if (left - flank < 0 || right + flank >= width || first < 0 || last >= height) return -1;
        int accepted = 0, end = -1, previous = -1;
        for (int y = first; y <= last; y++) {
            int best = -1, strength = 0;
            for (int x = left; x <= right; x++) {
                int at = y * width + x, tag = labels[at];
                if (tag != OmrMeasurePostProcessor.STEM_OR_REST && tag != OmrMeasurePostProcessor.SYMBOL
                        && !(allowAccidentalTail && tag == OmrMeasurePostProcessor.CLEF_OR_KEY)) continue;
                int a = tailContrast(prepared, at, flank), b = tailContrast(raw, at, flank);
                if (a >= 27 && b >= 14 && a + b > strength) {
                    strength = a + b;
                    best = x;
                }
            }
            if (best < 0) continue;
            if (previous >= 0 && (best > previous + (accepted < 2 ? 3 : 2)
                    || best < previous - Math.round(gap * .30f)
                    || y - end > gap * .22f)) return -1;
            previous = best;
            end = y;
            accepted++;
        }
        return accepted >= gap * .44f && end - lower.y >= gap * .66f ? end : -1;
    }

    private static int tailContrast(byte[] ink, int at, int flank) {
        return Math.max(ink[at - flank] & 255, ink[at + flank] & 255) - (ink[at] & 255);
    }

    private static Glyph detachedQuarterProposal(byte[] ink, int w, int h, float x, float y, float height, float gap) {
        int left = Math.round(x - gap), right = Math.round(x + gap);
        int top = Math.round(y - height / 2 - .62f * gap), bottom = Math.round(y + height / 2 + .22f * gap);
        if (left < 1 || right + 1 >= w || top < 1 || bottom + 1 >= h) return null;
        var budget = new Budget(85_000);
        var cores = compactCores(ink, w, left, top, right, bottom, gap, budget);
        Glyph found = null;
        for (var upper : cores) {
            for (var lower : cores) {
                float fall = lower.y - upper.y, inset = upper.x - lower.x;
                if (fall < .73f * gap || fall > 1.20f * gap || inset < .16f * gap || inset > .48f * gap
                        || Math.abs((upper.x + lower.x) * .5f - x) > .42f * gap
                        || upper.y < y - height / 2 + .28f * gap
                        || upper.y > y - .30f * gap || lower.y > y + .68f * gap) continue;
                int end = detachedTailEnd(ink, w, h, upper, lower, gap, budget);
                if (end < 0 || Math.abs(end - (y + height / 2)) > .42f * gap) continue;
                if (cores.stream().anyMatch(core -> !sameBulb(core, upper, gap) && !sameBulb(core, lower, gap)))
                    continue;
                var glyph = new Glyph(left, Math.round(upper.y - .38f * gap),
                        Math.round(upper.x + gap), end, upper, lower);
                if (dot(ink, w, h, glyph, gap, budget, true)) continue;
                if (found != null && (!sameBulb(found.upper, upper, gap) || !sameBulb(found.lower, lower, gap)))
                    return null;
                found = glyph;
            }
        }
        return budget.refused ? null : found;
    }

    static List<Glyph> find(byte[] g, int w, int h, int l, int t, int r, int b, float gap) {
        return find(g, w, h, l, t, r, b, gap, new Budget(8_000_000));
    }

    private static List<Glyph> find(
            byte[] g, int w, int h, int l, int t, int r, int b, float gap, Budget budget) {
        if (g == null
                || g.length != (long) w * h
                || w < 3
                || h < 3
                || !Float.isFinite(gap)
                || gap < 8
                || gap > 64
                || l < 0
                || t < 0
                || r >= w
                || b >= h
                || r < l
                || b < t
                || r - l > gap * 18
                || b - t > gap * 16) return List.of();
        var centers = compactCores(g, w, l, t, r, b, gap, budget);
        if (budget.refused) return List.of();
        centers.sort(Comparator.comparingDouble(Core::y));
        var result = new ArrayList<Glyph>();
        for (int i = 0; i < centers.size(); i++)
            for (int j = i + 1; j < centers.size(); j++) {
                Core a = centers.get(i), c = centers.get(j);
                float dy = c.y - a.y, dx = c.x - a.x;
                if (dy < gap * .7f || dy > gap * 1.3f || dx > gap * .12f || dx < -gap * .45f)
                    continue;
                if (!budget.take((long) Math.ceil(gap * gap * (64 + gap * 8)))) return List.of();
                Glyph glyph = prove(g, w, h, a, c, gap);
                if (glyph != null
                        && result.stream()
                                .noneMatch(
                                        old ->
                                                Math.abs(old.upper.x - a.x) < gap * .3f
                                                        && Math.abs(old.upper.y - a.y) < gap * .3f))
                    result.add(glyph);
            }
        return result;
    }

    static boolean twoBulbsAndDescendingTail(byte[] gray, int width, int height, float x, float y, float gap) {
        int left = Math.round(x - gap), right = Math.round(x + gap * 1.3f);
        int top = Math.round(y - gap * 2.05f), bottom = Math.round(y + gap);
        if (left < 1 || right + 1 >= width || top < 0 || bottom >= height) return false;
        var cores = compactCores(gray, width, left, top, right, bottom, gap, new Budget(45000));
        if (cores.size() != 2) return false;
        var a = cores.get(0);
        var b = cores.get(1);
        if (a.y() > b.y()) {
            var swap = a;
            a = b;
            b = swap;
        }
        float fall = b.y() - a.y(), inset = a.x() - b.x();
        if (fall < gap * .73f || fall > gap * 1.16f || inset < gap * .10f || inset > gap * .47f
                || Math.abs(x - (a.x() + b.x()) * .5f) > gap * .25f) return false;
        return descendingTail(gray, width, height, b, gap);
    }

    /** Find a sixteenth-rest body in the bounded leading space of a separate printed beam. */
    static Glyph openingRest(byte[] gray, int width, int height, float headX, float headY, float gap) {
        int left = Math.round(headX - gap * 3.05f), right = Math.round(headX - gap * 1.61f);
        return openingRest(gray, width, height, left, right, headY, gap, 1.18f);
    }

    private static Glyph openingRest(byte[] gray, int width, int height, int left, int right,
            float headY, float gap, float maxFall) {
        int top = Math.round(headY - gap * .75f), bottom = Math.round(headY + gap * 2.6f);
        if (left < 1 || right + 1 >= width || top < 0 || bottom >= height) return null;
        var cores = compactCores(gray, width, left, top, right, bottom, gap, new Budget(45000));
        if (cores.size() < 2 || cores.size() > 4) return null;
        var ordered = new ArrayList<>(cores);
        ordered.sort(Comparator.comparingDouble(Core::y));
        var a = ordered.get(0);
        var b = ordered.get(ordered.size() - 1);
        float fall = b.y() - a.y(), inset = a.x() - b.x();
        if (fall < .77f * gap || fall > maxFall * gap || inset < .04f * gap || inset > .42f * gap) return null;
        for (int i = 1; i < ordered.size() - 1; i++) {
            var extra = ordered.get(i);
            if (Math.abs(extra.x() - a.x()) > .27f * gap || extra.y() - a.y() > .38f * gap) return null;
        }
        if (!descendingTail(gray, width, height, b, gap)) return null;
        return new Glyph(Math.round(b.x() - gap * .31f), Math.round(a.y() - gap * .33f),
                Math.round(a.x() + gap * .55f), Math.round(b.y() + gap * 1.03f), a, b);
    }

    /** A prepared glyph can locate each original lobe where staff ink joins neighboring stems. */
    static boolean confirmsOpeningRest(byte[] ink, int width, int height, Glyph prepared, float gap) {
        return compactOpeningRestLobe(ink, width, height, prepared.upper(), gap)
                && compactOpeningRestLobe(ink, width, height, prepared.lower(), gap)
                && descendingTail(ink, width, height, prepared.lower(), gap);
    }

    private static boolean compactOpeningRestLobe(byte[] ink, int width, int height, Core lobe, float gap) {
        int x = Math.round(lobe.x()), y = Math.round(lobe.y());
        int radius = Math.max(2, Math.round(gap * .21f));
        int flank = Math.round(gap * .49f);
        if (x - flank < 0 || x + flank >= width || y - radius < 0 || y + radius >= height) return false;
        int tested = 0, dark = 0, leftPaper = 0, rightPaper = 0;
        for (int dy = -radius; dy <= radius; dy++) {
            int row = (y + dy) * width;
            for (int dx = -radius; dx <= radius; dx++) {
                if (dx * dx + dy * dy > radius * radius) continue;
                tested++;
                if ((ink[row + x + dx] & 255) < 170) dark++;
            }
            if ((ink[row + x - flank] & 255) >= 178) leftPaper++;
            if ((ink[row + x + flank] & 255) >= 178) rightPaper++;
        }
        return dark >= tested * .84f && Math.max(leftPaper, rightPaper) >= radius;
    }

    private static boolean descendingTail(byte[] gray, int width, int height, Core b, float gap) {
        int tailStart = Math.round(b.y() + gap * .54f), tailEnd = Math.round(b.y() + gap * 1.1f);
        int tailLeft = Math.round(b.x() + gap * .14f), tailRight = Math.round(b.x() + gap * .72f);
        if (tailStart < 0 || tailEnd >= height || tailLeft < 0 || tailRight >= width) return false;
        float previous = Float.NaN;
        int witnessed = 0;
        for (int row = tailStart; row <= tailEnd; row++) {
            if (rule(gray, width, height, row, Math.round(b.x()), gap)) continue;
            int first = width, last = -1;
            for (int px = tailLeft; px <= tailRight; px++) {
                if ((gray[row * width + px] & 255) < 145) {
                    first = Math.min(first, px);
                    last = px;
                }
            }
            if (last < first || last - first > gap * .42f) continue;
            float center = (first + last) * .5f;
            if (Float.isFinite(previous) && center > previous + 1) return false;
            previous = center;
            witnessed++;
        }
        return witnessed >= gap * .30f;
    }

    private static List<Core> compactCores(byte[] g, int w, int l, int t, int r, int b,
            float gap, Budget budget) {
        int radius = Math.max(2, Math.round(gap * .22f)), sw = r - l + 1, sh = b - t + 1;
        boolean[] core = new boolean[sw * sh];
        for (int y = t + radius; y <= b - radius; y++)
            for (int x = l + radius; x <= r - radius; x++) {
                if (!budget.take(1)) return List.of();
                if ((g[y * w + x] & 255) >= 170) continue;
                boolean filled = true;
                for (int dy = -radius; dy <= radius && filled; dy++)
                    for (int dx = -radius; dx <= radius; dx++)
                        if (dx * dx + dy * dy <= radius * radius) {
                            if (!budget.take(1)) return List.of();
                            if ((g[(y + dy) * w + x + dx] & 255) >= 170) {
                                filled = false;
                                break;
                            }
                        }
                core[(y - t) * sw + x - l] = filled;
            }
        var centers = new ArrayList<Core>();
        int[] queue = new int[core.length];
        for (int seed = 0; seed < core.length; seed++)
            if (core[seed]) {
                int count = 1, cursor = 0, minX = r, maxX = l, minY = b, maxY = t;
                long sx = 0, sy = 0;
                queue[0] = seed;
                core[seed] = false;
                while (cursor < count) {
                    int p = queue[cursor++], x = l + p % sw, y = t + p / sw;
                    sx += x;
                    sy += y;
                    minX = Math.min(minX, x);
                    maxX = Math.max(maxX, x);
                    minY = Math.min(minY, y);
                    maxY = Math.max(maxY, y);
                    for (int dy = -1; dy <= 1; dy++)
                        for (int dx = -1; dx <= 1; dx++) {
                            int xx = x + dx, yy = y + dy;
                            if (xx < l || xx > r || yy < t || yy > b) continue;
                            int at = (yy - t) * sw + xx - l;
                            if (core[at]) {
                                core[at] = false;
                                queue[count++] = at;
                            }
                        }
                }
                if (maxX - minX <= gap * .55f && maxY - minY <= gap * .55f)
                    centers.add(new Core(sx / (float) count, sy / (float) count));
                if (centers.size() > 64) {
                    budget.refused = true;
                    return List.of();
                }
            }
        return centers;
    }

    /** A hanging eighth rest can join the upper edge of the beam that connects its notes. */
    private static Glyph attachedEighth(byte[] g, int w, int h, float x, float noteY,
            float gap, Budget budget) {
        if (gap < 10 || gap > 28) return null;
        int xc = Math.round(x), reach = Math.round(gap * 1.2f);
        int first = Math.round(noteY + gap * 2.1f), last = Math.round(noteY + gap * 4.2f);
        if (xc - 3 * reach < 0 || xc + 3 * reach >= w || first < 1 || last >= h - 1
                || !budget.take((long) Math.ceil(gap * gap * 32))) return null;
        int beamTop = -1, runStart = -1;
        for (int y = first; y <= last; y++) {
            int ink = 0;
            for (int xx = xc - reach; xx <= xc + reach; xx++)
                if ((g[y * w + xx] & 255) < 170) ink++;
            if (ink >= (2 * reach + 1) * .9f && y < last) {
                if (runStart < 0) runStart = y;
            } else if (runStart >= 0) {
                if (y - runStart >= Math.max(3, Math.round(gap * .25f))) {
                    if (beamTop >= 0 || y - runStart > gap * .75f) return null;
                    beamTop = runStart;
                }
                runStart = -1;
            }
        }
        if (beamTop < 0) return null;
        int t = Math.round(beamTop - gap * 2.15f), b = Math.round(beamTop - gap * .6f);
        if (t < 1 || b >= h - 1) return null;
        Glyph result = null;
        for (Core core : compactCores(g, w, xc - reach, t, xc + reach, b, gap, budget)) {
            if (Math.abs(core.x - x) > gap * .65f
                    || beamTop - core.y < gap * 1.05f || beamTop - core.y > gap * 1.85f)
                continue;
            if (!hangingDiagonal(g, w, h, core, beamTop, gap)) continue;
            if (result != null) return null;
            result = new Glyph(Math.round(core.x - gap * .4f), Math.round(core.y - gap * .4f),
                    Math.round(core.x + gap * .8f), beamTop - 1, core, core);
        }
        return result;
    }

    private static boolean hangingDiagonal(byte[] g, int w, int h, Core core, int beamTop,
            float gap) {
        int cx = Math.round(core.x), from = Math.round(core.y + gap * .52f);
        int firstX = Math.round(core.x - gap * .2f), lastX = Math.round(core.x + gap);
        float start = Float.NaN, trailing = Float.NaN;
        int samples = 0;
        for (int y = from; y < beamTop; y++) {
            if (rule(g, w, h, y, cx, gap)) continue;
            int min = lastX + 1, max = firstX - 1;
            for (int x = firstX; x <= lastX; x++) {
                if ((g[y * w + x] & 255) >= 170) continue;
                min = Math.min(min, x);
                max = Math.max(max, x);
            }
            if (min > max || max - min + 1 > gap * .32f) return false;
            float middle = (min + max) * .5f;
            if (Float.isNaN(start)) start = middle;
            if (Float.isFinite(trailing) && (middle > trailing + 1 || trailing - middle > gap * .16f))
                return false;
            trailing = middle;
            samples++;
        }
        return samples >= Math.max(5, gap * .45f)
                && start - core.x >= gap * .3f && start - core.x <= gap * .95f
                && trailing - core.x >= 0 && trailing - core.x <= gap * .5f
                && start - trailing >= gap * .18f
                && (g[(beamTop - 1) * w + Math.round(trailing)] & 255) < 170;
    }

    private static Glyph prove(byte[] g, int w, int h, Core a, Core b, float gap) {
        var samples = new ArrayList<Edge>();
        float previous = Float.NaN;
        for (int y = Math.round(b.y + gap * .45f);
                y <= Math.min(h - 1, Math.round(b.y + gap * 1.8f));
                y++) {
            if (rule(g, w, h, y, Math.round(b.x), gap)) continue;
            int left = Math.max(0, Math.round(b.x - gap * .05f)),
                    right = Math.min(w - 1, Math.round(b.x + gap));
            Edge chosen = null;
            for (int x = left; x <= right; ) {
                if ((g[y * w + x] & 255) >= 170) {
                    x++;
                    continue;
                }
                int start = x;
                while (x <= right && (g[y * w + x] & 255) < 170) x++;
                if (x - start <= gap * .5f) {
                    chosen = new Edge(y, (start + x - 1) * .5f, x - start);
                    break;
                }
            }
            if (chosen == null) {
                if (!samples.isEmpty()) break;
                continue;
            }
            if (Float.isFinite(previous)
                    && (chosen.x > previous + 1 || previous - chosen.x > gap * .25f)) break;
            samples.add(chosen);
            previous = chosen.x;
        }
        if (samples.size() < Math.max(4, Math.ceil(gap * .4f))) return null;
        int lastY = samples.get(samples.size() - 1).y, firstY = samples.get(0).y;
        if (lastY - firstY < gap * .5f || lastY - b.y < gap * .8f || lastY - b.y > gap * 1.9f)
            return null;
        double sx = 0, sy = 0, sxx = 0, sxy = 0;
        for (var p : samples) {
            double y = p.y - firstY;
            sx += y;
            sy += p.x;
            sxx += y * y;
            sxy += y * p.x;
        }
        double n = samples.size(), den = n * sxx - sx * sx;
        if (den <= 0) return null;
        double slope = (n * sxy - sx * sy) / den, intercept = (sy - slope * sx) / n;
        if (slope > -.025 || slope < -.55) return null;
        for (var p : samples)
            if (Math.abs(p.x - (intercept + slope * (p.y - firstY))) > Math.max(1, gap * .08f))
                return null;
        for (var p : new Core[] {a, b}) {
            double offset = intercept + slope * (p.y - firstY) - p.x;
            if (offset < gap * .25f || offset > gap) return null;
        }
        int visible = 0, connected = 0, axisRadius = Math.max(1, Math.round(gap * .15f));
        int top = Math.max(0, Math.round(a.y - gap * .4f));
        for (int y = Math.round(a.y - gap * .15f); y <= lastY; y++) {
            if (rule(g, w, h, y, Math.round(b.x), gap)) continue;
            visible++;
            int x = (int) Math.round(intercept + slope * (y - firstY)), ink = 0;
            for (int xx = Math.max(0, x - axisRadius); xx <= Math.min(w - 1, x + axisRadius); xx++)
                if ((g[y * w + xx] & 255) < 170) ink++;
            if (ink >= 2) connected++;
        }
        if (visible < gap || connected < visible * .9f) return null;
        int[] strokes = samples.stream().mapToInt(Edge::stroke).sorted().toArray();
        int requiredClear = Math.max(3, strokes[strokes.length / 2]);
        int clear = 0;
        for (int y = lastY + 1; y <= Math.min(h - 1, lastY + Math.round(gap * 1.5f)); y++) {
            if (rule(g, w, h, y, Math.round(b.x), gap)) continue;
            int x = (int) Math.round(intercept + slope * (y - firstY));
            boolean paper = true;
            for (int xx = Math.max(0, x - 1); xx <= Math.min(w - 1, x + 1); xx++)
                if ((g[y * w + xx] & 255) < 170) paper = false;
            if (!paper) break;
            if (++clear >= requiredClear) break;
        }
        if (clear < requiredClear) return null;
        int left = Math.max(0, (int) Math.floor(Math.min(a.x, b.x) - gap * .5f));
        int
                right =
                        Math.min(
                                w - 1,
                                (int) Math.ceil(intercept + slope * (top - firstY) + gap * .25f)),
                outside = 0;
        if (!completeUpperCap(g, w, h, a, b, gap, left, top, right, intercept, slope, firstY))
            return null;
        for (int y = top; y <= lastY; y++) {
            if (rule(g, w, h, y, Math.round(b.x), gap)) continue;
            double axis = intercept + slope * (y - firstY);
            for (int x = left; x <= right; x++)
                if ((g[y * w + x] & 255) < 170) {
                    boolean bulb = false;
                    for (var p : new Core[] {a, b})
                        if (Math.pow((x - p.x) / (gap * .5), 2)
                                        + Math.pow((y - p.y) / (gap * .4), 2)
                                <= 1) bulb = true;
                    if (!bulb
                            && Math.abs(x - axis) > gap * .25f
                            && ++outside > Math.max(2, gap * .2f)) return null;
                }
        }
        return new Glyph(left, top, right, lastY, a, b);
    }

    /** The selected upper bulb must own a closed cap, not the lower part of a larger glyph. */
    private static boolean completeUpperCap(
            byte[] g,
            int w,
            int h,
            Core upper,
            Core lower,
            float gap,
            int left,
            int top,
            int right,
            double intercept,
            double slope,
            int firstY) {
        if (left <= 0 || right >= w - 1 || top <= 0) return false;
        int l = Math.max(0, left - 1),
                r = Math.min(w - 1, right + 1),
                t = Math.max(0, top - (int) Math.ceil(gap));
        int bottom = Math.min(h - 1, Math.round(upper.y + gap * .4f)),
                sw = r - l + 1,
                sh = bottom - t + 1;
        if (sw < 1 || sh < 1 || top <= t) return false;
        boolean[] staff = new boolean[sh], seen = new boolean[sw * sh];
        int[] queue = new int[seen.length];
        for (int y = t; y <= bottom; y++)
            staff[y - t] = exactRuleRow(g, w, h, y, Math.round(lower.x), gap);
        int sy = Math.round(upper.y), count = 0, cursor = 0;
        // Rule contact can hide a bulb-to-shaft neck. Both independently proved roles own the cap.
        for (int sx :
                new int[] {
                    Math.round(upper.x), (int) Math.round(intercept + slope * (sy - firstY))
                })
            for (int y = Math.max(top, sy - 1); y <= Math.min(bottom, sy + 1); y++)
                for (int x = Math.max(left, sx - 1); x <= Math.min(right, sx + 1); x++)
                    if (!staff[y - t] && (g[y * w + x] & 255) < 170) {
                        int at = (y - t) * sw + x - l;
                        if (!seen[at]) {
                            seen[at] = true;
                            queue[count++] = at;
                        }
                    }
        if (count == 0) return false;
        while (cursor < count) {
            int at = queue[cursor++], x = l + at % sw, y = t + at / sw;
            for (int dy = -1; dy <= 1; dy++) {
                int yy = y + dy, skipped = 0;
                while (yy >= t && yy <= bottom && staff[yy - t]) {
                    if (dy == 0) break;
                    yy += dy;
                    skipped++;
                }
                if (yy < t) {
                    if (skipped > 0) return false;
                    continue;
                }
                if (yy > bottom || staff[yy - t]) continue;
                int reach = skipped == 0 ? 1 : 1 + (int) Math.ceil(.55 * skipped);
                for (int xx = Math.max(l, x - reach); xx <= Math.min(r, x + reach); xx++) {
                    if ((g[yy * w + xx] & 255) >= 170) continue;
                    if (xx < left || xx > right || yy < top) return false;
                    int next = (yy - t) * sw + xx - l;
                    if (!seen[next]) {
                        seen[next] = true;
                        queue[count++] = next;
                    }
                }
            }
        }
        return true;
    }

    /** Cap connectivity removes actual rule ink, preserving paper next to a padded rule band. */
    private static boolean exactRuleRow(byte[] g, int w, int h, int y, int cx, float gap) {
        for (int direction : new int[] {-1, 1}) {
            int samples = 0, ink = 0;
            for (int dx = Math.round(gap * 2); dx <= Math.round(gap * 4); dx++) {
                int x = cx + direction * dx;
                if (x < 0 || x >= w) continue;
                samples++;
                if ((g[y * w + x] & 255) < 170) ink++;
            }
            if (samples < Math.max(6, Math.round(gap)) || ink < samples * .85f) return false;
        }
        return true;
    }

    private static boolean rule(byte[] g, int w, int h, int y, int x, float gap) {
        return FlagRootStaffRule.matches(g, w, h, y, x, gap, 170);
    }

    private static boolean dot(byte[] g, int w, int h, Glyph body, float gap, Budget budget) {
        return dot(g, w, h, body, gap, budget, false);
    }

    private static boolean dot(byte[] g, int w, int h, Glyph body, float gap, Budget budget,
            boolean ignoreStaffRule) {
        return dot(g, w, h, body, gap, budget, ignoreStaffRule, w);
    }

    private static boolean dot(byte[] g, int w, int h, Glyph body, float gap, Budget budget,
            boolean ignoreStaffRule, int lastDotX) {
        int radius = Math.max(1, Math.round(gap * .12f));
        if (!budget.take((long) Math.ceil(gap * gap * (16 + gap * 6)))) return true;
        for (int y = Math.max(radius, Math.round(body.upper.y - gap * .3f));
                y <= Math.min(h - 1 - radius, Math.round(body.lower.y + gap * .3f));
                y++) {
            if (ignoreStaffRule && exactRuleRow(g, w, h, y, body.right, gap)) continue;
            for (int x = Math.max(radius, Math.round(body.right + gap * .25f));
                    x <= Math.min(lastDotX, Math.min(w - 1 - radius, Math.round(body.right + gap)));
                    x++) {
                if ((g[y * w + x] & 255) >= 170) continue;
                boolean filled = true;
                for (int dy = -radius; dy <= radius && filled; dy++)
                    for (int dx = -radius; dx <= radius; dx++)
                        if (dx * dx + dy * dy <= radius * radius
                                && (g[(y + dy) * w + x + dx] & 255) >= 170) {
                            filled = false;
                            break;
                        }
                if (filled) return true;
            }
        }
        return false;
    }
}
