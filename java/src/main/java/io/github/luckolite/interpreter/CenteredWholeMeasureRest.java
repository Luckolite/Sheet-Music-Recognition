// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

/** A centered hanging plate qualifies explicit silence in a previously unowned bar. */
final class CenteredWholeMeasureRest {
    private CenteredWholeMeasureRest() {}
    private record Plate(float x, float y, float height, float staffBottom, float staffGap) {}


    record OwnedSilence(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {}

    /** Reclassifies a centered hanging plate that segmentation counted as a pitched attack. */
    static OwnedSilence reconcilePitchAliases(List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests,
            List<MeasureRegion> measures, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray, byte[] source, int width, int height) {
        if (source == null || gray == null || gray.length != (long) width * height
                || source.length != gray.length) return new OwnedSilence(notes, rests);

        ArrayList<ScoreNoteEvent> retained = null;
        ArrayList<ScoreRestEvent> restored = null;
        for (int i = 0; i < notes.size(); i++) {
            var note = notes.get(i);
            var rest = pitchAlias(note, notes, rests, measures, staffs, gray, source, width, height);
            if (rest != null) {
                if (retained == null) {
                    retained = new ArrayList<>(notes.subList(0, i));
                    restored = new ArrayList<>(rests);
                }
                restored.add(rest);
            } else if (retained != null) {
                retained.add(note);
            }
        }
        var currentNotes = retained == null ? notes : List.copyOf(retained);
        var currentRests = restored == null ? rests : List.copyOf(restored);
        currentRests = recoverGrandStaffSilence(currentNotes, currentRests, measures, staffs,
                gray, source, width, height, 1);
        return new OwnedSilence(currentNotes, recoverGrandStaffSilence(currentNotes, currentRests,
                measures, staffs, gray, source, width, height, 0));
    }

    /** A centered plate can silence either staff while the other staff plays. */
    private static List<ScoreRestEvent> recoverGrandStaffSilence(List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, List<MeasureRegion> measures, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray, byte[] source, int width, int height, int silent) {
        if (staffs.stream().noneMatch(staff -> staff.count() == 2 && staff.index() == silent)) return rests;
        var playing = new BitSet();
        var occupied = new BitSet();
        var literal = new java.util.HashMap<Integer, Integer>();
        for (var note : notes) {
            if (note.staffCount() != 2 || note.measureIndex() < 0) continue;
            if (note.staffIndex() == 1 - silent && note.kind() == ScoreNoteEvent.Kind.PITCHED)
                playing.set(note.measureIndex());
            if (note.staffIndex() == silent) occupied.set(note.measureIndex());
        }
        for (int i = 0; i < rests.size(); i++) {
            var rest = rests.get(i);
            int bar = rest.measureIndex();
            if (rest.staffCount() != 2 || rest.staffIndex() != silent || bar < 0) continue;
            if (silent != 0 || rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != 4
                    || literal.putIfAbsent(bar, i) != null) occupied.set(bar);
        }
        playing.andNot(occupied);

        ArrayList<ScoreRestEvent> recovered = null;
        for (int i = playing.nextSetBit(0); i >= 0 && i < measures.size(); i = playing.nextSetBit(i + 1)) {
            var measure = measures.get(i);
            float left = measure.left() * width, right = measure.right() * width;
            if (measure.cadenceQuarterBeats() != 0) continue;
            Plate owner = null;
            for (var staff : staffs) {
                float gap = staff.gap();
                if (staff.count() != 2 || staff.index() != silent || gap < 9 || gap > 26
                        || right - left < 7 * gap || staff.top() < measure.top() * height
                        || staff.bottom() > measure.bottom() * height) continue;
                var plate = pairedStaffPlate(gray, source, width, height, left, right, staff.bottom(), gap);
                if (plate == null && silent == 0) {
                    // The page-wide frame can sit half a gap away from the left edge of a sloped system.
                    plate = pairedStaffPlate(gray, source, width, height, left, right,
                            staff.bottom() - gap * .45f, gap);
                    if (plate == null)
                        plate = pairedStaffPlate(gray, source, width, height, left, right,
                                staff.bottom() + gap * .45f, gap);
                }
                if (plate == null) continue;
                if (owner != null) {
                    owner = null;
                    break;
                }
                owner = plate;
            }
            if (owner == null) continue;
            var existing = literal.get(i);
            if (existing != null) {
                var rest = rests.get(existing);
                float x = left + rest.positionInMeasure() * (right - left);
                if (Math.abs(x - owner.x()) > owner.staffGap() * .38f
                        || Math.abs(rest.pageY() * height - owner.y()) > owner.staffGap() * .35f)
                    continue;
            }
            if (recovered == null) recovered = new ArrayList<>(rests);
            if (existing == null) {
                recovered.add(ScoreRestEvent.fullMeasure(i, (owner.x() - left) / (right - left),
                        owner.y() / height, owner.height() / height, silent, 2));
            } else {
                var rest = rests.get(existing);
                recovered.set(existing, ScoreRestEvent.fullMeasure(i, rest.positionInMeasure(),
                        rest.pageY(), rest.pageHeight(), silent, 2));
            }
        }
        return recovered == null ? rests : List.copyOf(recovered);
    }

    private static Plate pairedStaffPlate(byte[] gray, byte[] source, int width, int height,
            float left, float right, float hint, float gap) {
        var plate = staffPlate(source, width, height, left, right, hint, gap);
        if (plate == null || !hasClosingRule(source, width, height, right, plate)) return null;
        if (gray == source) return plate;
        var prepared = staffPlate(gray, width, height, left, right, hint, gap);
        if (prepared == null || Math.abs(plate.x() - prepared.x()) > .26f * gap
                || Math.abs(plate.y() - prepared.y()) > .25f * gap
                || !hasClosingRule(gray, width, height, right, prepared)) return null;
        return plate;
    }

    private static ScoreRestEvent pitchAlias(ScoreNoteEvent note, List<ScoreNoteEvent> notes,
            List<ScoreRestEvent> rests, List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, byte[] source, int width, int height) {
        int measureIndex = note.measureIndex(), staffIndex = note.staffIndex();
        if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.stemDirection() != 0 || note.beamCount() != 0
                || note.augmentationDots() != 0 || note.tiedFromPrevious() || note.boundaryTies() != 0
                || measureIndex < 0 || measureIndex >= measures.size()
                || Math.abs(note.positionInMeasure() - .5f) > .18f) return null;
        var measure = measures.get(measureIndex);
        if (measure.cadenceQuarterBeats() != 0) return null;

        float left = measure.left() * width, right = measure.right() * width;
        float x = left + (right - left) * note.positionInMeasure(), y = note.pageY() * height;
        Plate owner = null;
        for (var staff : staffs) {
            float gap = staff.gap();
            if (staff.index() != staffIndex || staff.count() != note.staffCount()
                    || gap < 8 || gap > 28 || right - left < 7 * gap
                    || Math.abs(y - (staff.bottom() - 2.7f * gap)) > .7f * gap) continue;
            var mark = staffPlate(source, width, height, left, right, staff.bottom(), gap);
            if (mark == null || Math.abs(mark.x() - x) > .45f * gap || Math.abs(mark.y() - y) > .35f * gap
                    || !hasClosingRule(source, width, height, right, mark)) continue;
            var decoded = gray == source ? mark : staffPlate(gray, width, height, left, right, staff.bottom(), gap);
            if (decoded == null || Math.abs(mark.x() - decoded.x()) > .26f * gap
                    || Math.abs(mark.y() - decoded.y()) > .25f * gap || owner != null) return null;
            owner = mark;
        }
        if (owner == null || notes.stream().filter(other -> other.measureIndex() == measureIndex
                && other.staffIndex() == staffIndex).limit(2).count() != 1
                || rests.stream().anyMatch(rest -> rest.measureIndex() == measureIndex
                        && rest.staffIndex() == staffIndex)) return null;
        return ScoreRestEvent.fullMeasure(measureIndex, (owner.x() - left) / (right - left),
                owner.y() / height, owner.height() / height, staffIndex, note.staffCount());
    }

    /** Optical staff frame for a previously located full-measure plate. */
    static float[] printedPlateFrame(ScoreRestEvent rest, MeasureRegion bar, byte[] ink,
            int width, int height, float gap) {
        float left = bar.left() * width, right = bar.right() * width;
        float x = left + (right - left) * rest.positionInMeasure(), y = rest.pageY() * height;
        var mark = staffPlate(ink, width, height, left, right, y + 2.75f * gap, gap);
        if (mark == null || Math.abs(mark.x() - x) > .28f * gap || Math.abs(mark.y() - y) > .26f * gap
                || !hasClosingRule(ink, width, height, right, mark)) return null;
        return new float[] {mark.staffBottom(), mark.staffGap()};
    }

    private static boolean hasClosingRule(byte[] raster, int width, int height, float right, Plate mark) {
        float gap = mark.staffGap();
        int top = Math.round(mark.staffBottom() - 4 * gap), bottom = Math.round(mark.staffBottom());
        if (top < 0 || bottom >= height) return false;
        int first = Math.max(0, Math.round(right - gap)), last = Math.min(width - 1, Math.round(right + gap));
        for (int x = first; x <= last; x++)
            if (OmrMeasurePostProcessor.verticalRuleAt(raster, width, x, top, bottom, gap)) return true;
        return false;
    }

    static boolean provesTerminalBar(
            MeasureRegion measure, byte[] labels, byte[] gray, int width, int height) {
        if (labels == null || gray == null || gray.length != (long) width * height
                || labels.length != gray.length || measure.right() - measure.left() < .5f
                || measure.cadenceQuarterBeats() != 0) return false;
        float left = measure.left() * width, right = measure.right() * width;
        float gap = (measure.bottom() - measure.top()) * height / 8.15f;
        if (gap < 8 || gap > 28) return false;
        var rest = plate(gray, width, height, left, right, measure.bottom() * height - gap * 2.05f, gap);
        if (rest == null) return false;

        gap = rest.staffGap();
        int rim = Math.round(gap * .8f);
        int first = Math.max(0, Math.round(left)), last = Math.round(right);
        int inside = last - rim;
        if (!containsOnlyTerminalRest(measure, labels, gray, null, width, height, rest)) return false;

        int topRule = Math.round(rest.staffBottom() - 4 * gap), bottomRule = Math.round(rest.staffBottom());
        if (topRule < 0 || bottomRule >= height) return false;
        boolean closed = false;
        for (int x = first + rim; x <= Math.min(width - 1, last + rim); x++) {
            if (!OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, topRule, bottomRule, gap)) continue;
            if (x < inside) return false;
            closed = true;
        }
        return closed;
    }

    /** The region envelope can overestimate staff spacing on a gently sloped last system. */
    static boolean provesSlopedTerminalBar(MeasureRegion bar, byte[] labels,
            byte[] gray, byte[] source, int width, int height) {
        if (source == null || source == gray || labels == null || gray == null
                || source.length != (long) width * height || gray.length != source.length
                || labels.length != source.length || bar.right() - bar.left() < .5f
                || bar.cadenceQuarterBeats() != 0) return false;
        float left = bar.left() * width, right = bar.right() * width;
        float extent = (bar.bottom() - bar.top()) * height;
        float estimatedGap = extent / 8.15f;
        if (estimatedGap < 9 || estimatedGap > 28) return false;
        float hint = bar.bottom() * height - estimatedGap * 2.05f;
        float localGap = estimatedGap * .91f;
        var mark = plate(gray, width, height, left, right, hint, localGap);
        var raw = plate(source, width, height, left, right, hint, localGap);
        if (mark == null || raw == null || Math.abs(mark.x() - (left + right) * .5f) > .07f * (right - left)
                || Math.abs(raw.x() - mark.x()) > .26f * localGap
                || Math.abs(raw.y() - mark.y()) > .25f * localGap) return false;
        if (!containsOnlyTerminalRest(bar, labels, gray, source, width, height, mark)) return false;
        int divider = slopedTerminalDivider(gray, width, height, left, right, mark);
        int rawDivider = slopedTerminalDivider(source, width, height, left, right, raw);
        return divider >= 0 && rawDivider >= 0 && Math.abs(divider - rawDivider) <= 2;
    }

    private static int slopedTerminalDivider(byte[] raster, int width, int height,
            float left, float right, Plate mark) {
        float gap = mark.staffGap(), inset = gap * 4.75f;
        float lx = left + inset, rx = right - inset, cx = (left + right) * .5f;
        var start = PrintedDirectionStaff.printedRules(raster, width, height, lx, mark.staffBottom(), gap);
        var end = PrintedDirectionStaff.printedRules(raster, width, height, rx, mark.staffBottom(), gap);
        if (start == null || end == null || Math.abs(start[1] - end[1]) > gap * .12f
                || Math.abs(start[0] - mark.staffBottom()) > gap * .75f
                || Math.abs(end[0] - mark.staffBottom()) > gap * .75f) return -1;
        int rim = Math.round(gap * .85f), first = Math.round(left + rim), last = Math.round(right);
        int divider = -1;
        for (int x = first; x <= Math.min(width - 1, last + rim); x++) {
            float at = x < cx
                    ? start[0] + (mark.staffBottom() - start[0]) * (x - lx) / (cx - lx)
                    : mark.staffBottom() + (end[0] - mark.staffBottom()) * (x - cx) / (rx - cx);
            int top = Math.round(at - 4 * gap), bottom = Math.round(at);
            if (top < 0 || bottom >= height) return -1;
            if (!OmrMeasurePostProcessor.verticalRuleAt(raster, width, x, top, bottom, gap)) continue;
            if (x < last - rim) return -1;
            if (divider < 0) divider = x;
        }
        return divider;
    }

    private static boolean containsOnlyTerminalRest(MeasureRegion measure, byte[] labels,
            byte[] gray, byte[] source, int width, int height, Plate rest) {
        float gap = rest.staffGap();
        int first = Math.max(0, Math.round(measure.left() * width));
        int inside = Math.round(measure.right() * width) - Math.round(gap * .8f);
        int top = Math.max(0, Math.round(measure.top() * height));
        int bottom = Math.min(height - 1, Math.round(measure.bottom() * height));
        int lineClearance = Math.round(gap * .25f), specks = 0;
        for (int y = top; y <= bottom; y++) {
            for (int x = first; x < inside; x++) {
                byte label = labels[y * width + x];
                if (label == 0 || label == OmrMeasurePostProcessor.STAFF) continue;
                // A thin bottom rule can carry a few generic symbol pixels.
                if (label == OmrMeasurePostProcessor.SYMBOL
                        && Math.abs(y - rest.staffBottom()) <= .45f * gap
                        && y >= lineClearance && y + lineClearance < height
                        && !ink(gray, width, x, y - lineClearance)
                        && !ink(gray, width, x, y + lineClearance)) continue;
                // Let a few isolated paper specks below the stave pass, never a stroke.
                if (source != null && label == OmrMeasurePostProcessor.SYMBOL && specks < 2
                        && y > rest.staffBottom() + .75f * gap
                        && tinySpeck(gray, width, height, x, y)
                        && tinySpeck(source, width, height, x, y)) {
                    specks++;
                    continue;
                }
                if (label == OmrMeasurePostProcessor.NOTEHEAD
                        || Math.abs(x - rest.x()) > 1.35f * gap
                        || Math.abs(y - rest.y()) > gap) return false;
            }
        }

        return true;
    }

    private static boolean tinySpeck(byte[] gray, int width, int height, int x, int y) {
        if (x < 3 || x + 3 >= width || y < 3 || y + 3 >= height) return false;
        int dark = 0;
        for (int dy = -3; dy <= 3; dy++)
            for (int dx = -3; dx <= 3; dx++)
                if (ink(gray, width, x + dx, y + dy)
                        && (Math.abs(dx) == 3 || Math.abs(dy) == 3 || ++dark > 4)) return false;
        return true;
    }

    /** A narrow, quiet bar can give its whole-rest plate the default literal value. */
    private static ArrayList<ScoreRestEvent> qualifyNarrowRests(ScorePageInterpretation page,
            byte[] gray, byte[] source, int width, int height) {
        ArrayList<ScoreRestEvent> result = null;
        for (int i = 0; i < page.rests().size(); i++) {
            var rest = page.rests().get(i);
            int mi = rest.measureIndex();
            if (rest.staffCount() != 1 || rest.kind() != ScoreRestEvent.Kind.LITERAL
                    || rest.durationBeats() != 4 || mi <= 0 || mi >= page.measures().size()) continue;
            var bar = page.measures().get(mi);
            float left = bar.left() * width, right = bar.right() * width;
            float gap = (bar.bottom() - bar.top()) * height / 8.15f;
            if (gap < 8 || gap > 28 || right - left < 3.3f * gap || right - left > 5.8f * gap
                    || bar.cadenceQuarterBeats() != 0 || Math.abs(rest.positionInMeasure() - .5f) > .12f
                    || overlapsAnotherLane(page, mi, bar, gap / height)
                    || page.notes().stream().anyMatch(note -> note.measureIndex() == mi)
                    || page.rests().stream().filter(other -> other.measureIndex() == mi).limit(2).count() != 1
                    || page.multiRestGroups().stream().anyMatch(group -> mi >= group.firstMeasureIndex()
                            && mi < group.firstMeasureIndex() + group.measureCount())) continue;
            float x = left + (right - left) * rest.positionInMeasure(), y = rest.pageY() * height;
            var mark = enclosedPlate(source, width, height, left, right, x, y, gap);
            if (mark == null) continue;
            var prepared = gray == source ? mark : enclosedPlate(gray, width, height, left, right, x, y, gap);
            if (prepared == null || Math.abs(mark.x() - prepared.x()) > .26f * gap
                    || Math.abs(mark.y() - prepared.y()) > .25f * gap) continue;
            if (result == null) result = new ArrayList<>(page.rests());
            result.set(i, ScoreRestEvent.fullMeasure(mi, rest.positionInMeasure(), rest.pageY(),
                    rest.pageHeight(), rest.staffIndex(), rest.staffCount()));
        }
        return result;
    }

    private static Plate enclosedPlate(byte[] gray, int width, int height, float left, float right,
            float x, float y, float gap) {
        float hint = y + 2.75f * gap;
        var rails = printedRules(gray, width, height, x, hint, gap);
        if (rails == null || Math.abs(rails[0] - hint) > gap * .52f) return null;
        gap = rails[1];
        int bottom = Math.round(rails[0]), top = Math.round(rails[0] - 4 * gap);
        if (top < 0 || bottom >= height) return null;
        int start = singleBarline(gray, width, left, top, bottom, gap);
        int end = singleBarline(gray, width, right, top, bottom, gap);
        if (start < 0 || end - start < 3.6f * gap || end - start > 6.5f * gap
                || Math.abs(x - (start + end) * .5f) > .38f * gap) return null;

        // In a deep shadow, paper can be darker than the ordinary ink threshold.
        int background = 255;
        int upperSpace = Math.round(rails[0] - 3.5f * gap);
        int lowerSpace = Math.round(rails[0] - 2.25f * gap);
        for (int dx = -1; dx <= 1; dx++) {
            int col = Math.round(x + dx * .95f * gap);
            background = Math.min(background, Math.min(gray[upperSpace * width + col] & 255,
                    gray[lowerSpace * width + col] & 255));
        }
        int threshold = Math.min(155, background - 35);
        if (threshold < 70) return null;
        var mark = plate(gray, width, height, start, end, hint, gap, rails, threshold);
        if (mark == null || Math.abs(mark.x() - x) > .28f * gap || Math.abs(mark.y() - y) > .26f * gap)
            return null;
        return clearAroundPlate(gray, width, start, end, mark, threshold) ? mark : null;
    }

    private static int singleBarline(byte[] gray, int width, float edge, int top, int bottom, float gap) {
        int first = -1, last = -1;
        for (int x = Math.max(0, Math.round(edge - gap));
                x <= Math.min(width - 1, Math.round(edge + gap)); x++) {
            if (!OmrMeasurePostProcessor.verticalRuleAt(gray, width, x, top, bottom, gap)) continue;
            if (first < 0) first = x;
            else if (x > last + 1) return -1;
            last = x;
        }
        return first < 0 || last - first > .73f * gap ? -1 : (first + last + 1) / 2;
    }

    private static boolean clearAroundPlate(byte[] gray, int width, int left, int right,
            Plate mark, int threshold) {
        float gap = mark.staffGap();
        for (int y = Math.round(mark.staffBottom() - 4 * gap); y <= mark.staffBottom(); y++) {
            float rail = (mark.staffBottom() - y) / gap;
            if (Math.abs(rail - Math.round(rail)) < .17f) continue;
            int run = 0;
            for (int x = Math.round(left + .43f * gap); x <= right - .43f * gap; x++) {
                boolean body = Math.abs(x - mark.x()) < .92f * gap
                        && Math.abs(y - mark.y()) < mark.height() * .5f + .15f * gap;
                run = !body && ink(gray, width, x, y, threshold) ? run + 1 : 0;
                if (run >= Math.max(3, Math.round(.22f * gap))) return false;
            }
        }
        return true;
    }

    static ScorePageInterpretation recover(ScorePageInterpretation page, byte[] gray,
            byte[] source, int width, int height) {
        return recover(page, null, gray, source, width, height);
    }

    static ScorePageInterpretation recover(ScorePageInterpretation page, byte[] labels, byte[] gray,
            byte[] source, int width, int height) {
        if (gray == null || source == null || gray.length != (long)width*height
                || source.length != gray.length) return page;
        var occupied = new BitSet();
        for (var note : page.notes()) occupied.set(note.measureIndex());
        for (var rest : page.rests()) occupied.set(rest.measureIndex());
        for (var group : page.multiRestGroups())
            occupied.set(group.firstMeasureIndex(),group.firstMeasureIndex()+group.measureCount());
        ArrayList<ScoreRestEvent> result = qualifyNarrowRests(page, gray, source, width, height);
        int terminal = page.measures().size() - 1, owner = -1;
        if (terminal >= 0 && labels != null && !page.rests().isEmpty()
                && page.rests().get(page.rests().size() - 1).measureIndex() == terminal
                && page.notes().stream().noneMatch(note -> note.measureIndex() == terminal)
                && page.multiRestGroups().stream().noneMatch(group -> terminal >= group.firstMeasureIndex()
                        && terminal < group.firstMeasureIndex() + group.measureCount())) {
            for (int i = 0; i < page.rests().size(); i++) {
                if (page.rests().get(i).measureIndex() != terminal) continue;
                if (owner >= 0) {
                    owner = -1;
                    break;
                }
                owner = i;
            }
        }
        if (owner >= 0) {
            var rest = page.rests().get(owner);
            var bar = page.measures().get(terminal);
            if (rest.staffCount() == 1 && rest.kind() == ScoreRestEvent.Kind.LITERAL
                    && rest.durationBeats() == 4 && Math.abs(rest.positionInMeasure() - .5f) <= .07f
                    && provesSlopedTerminalBar(bar, labels, gray, source, width, height)) {
                if (result == null) result = new ArrayList<>(page.rests());
                result.set(owner, ScoreRestEvent.fullMeasure(terminal, rest.positionInMeasure(), rest.pageY(),
                        rest.pageHeight(), rest.staffIndex(), rest.staffCount()));
            }
        }
        for (int i = 0; i < page.measures().size(); i++) {
            if (occupied.get(i)) continue;
            var measure = page.measures().get(i);
            float gap = (measure.bottom()-measure.top())*height/8.15f;
            float left = measure.left()*width, right = measure.right()*width;
            if (gap < 8 || gap > 28 || right-left < gap*7 || measure.cadenceQuarterBeats() != 0) continue;
            if (overlapsAnotherLane(page,i,measure,gap/height)) continue;
            var mark = plate(source,width,height,left,right,measure.bottom()*height-gap*2.05f,gap);
            if (mark == null) continue;
            var processed = gray == source ? mark
                    : plate(gray,width,height,left,right,measure.bottom()*height-gap*2.05f,gap);
            if (processed == null || Math.abs(mark.x()-processed.x()) > .26f*gap
                    || Math.abs(mark.y()-processed.y()) > .25f*gap) continue;
            if (result == null) result = new ArrayList<>(page.rests());
            result.add(ScoreRestEvent.fullMeasure(i,(mark.x()-left)/(right-left),mark.y()/height,
                    mark.height()/height,0,1));
        }
        if (result == null) return page;
        var before = page.clockContextSource();
        if (result.size() == page.rests().size())
            return page.withRests(result).withClockContextSource(before);
        var after = new ScoreClockContextSource(before.origin(),before.noteCount(),before.measureCount(),result.size(),
                before.partWords(),before.numbers(),before.meters(),before.printedValues(),before.glyphLedgers(),
                before.restValues(),before.voiceGroups(),before.syncAnchors(),before.missing());
        return page.withRests(result).withClockContextSource(after);
    }

    private static boolean overlapsAnotherLane(
            ScorePageInterpretation page,int index,MeasureRegion region,float gap) {
        for (int i = 0; i < page.measures().size(); i++) {
            if (i == index) continue;
            var other = page.measures().get(i);
            if (other.left() < region.right() && other.right() > region.left()
                    && other.top() < region.bottom()+gap && other.bottom() > region.top()-gap) return true;
        }
        return false;
    }

    private static Plate plate(byte[] gray,int w,int h,float left,float right,float hint,float gap) {
        var rails = PrintedDirectionStaff.printedRules(gray, w, h, (left + right) * .5f, hint, gap);
        return plate(gray, w, h, left, right, hint, gap, rails);
    }

    private static Plate staffPlate(byte[] gray, int w, int h, float left, float right, float hint, float gap) {
        var rails = printedRules(gray, w, h, (left + right) * .5f, hint, gap);
        return plate(gray, w, h, left, right, hint, gap, rails);
    }

    private static Plate plate(byte[] gray, int w, int h, float left, float right, float hint, float gap,
            float[] rails) {
        return plate(gray, w, h, left, right, hint, gap, rails, 155);
    }

    private static Plate plate(byte[] gray, int w, int h, float left, float right, float hint, float gap,
            float[] rails, int threshold) {
        float center = (left + right) * .5f;
        if (rails == null || Math.abs(rails[0]-hint) > gap*.52f) return null;
        gap = rails[1];
        int rule = Math.round(rails[0]-3*gap);
        int searchLeft = Math.round(center-(right-left)*.18f), searchRight = Math.round(center+(right-left)*.18f);
        if (searchLeft < 0 || searchRight >= w || rule-gap*.5f < 0 || rule+gap >= h) return null;
        Plate best = null;
        for (int y = rule+Math.round(gap*.22f); y <= rule+Math.round(gap*.44f); y++)
            for (int x = searchLeft; x < searchRight; x++) {
                if (!ink(gray,w,x,y,threshold)) continue;
                int start = x;
                while (x <= searchRight && ink(gray,w,x,y,threshold)) x++;
                int edge = x-1, length = x-start;
                if (start == searchLeft || edge == searchRight || length < gap*.80f || length > gap*1.75f)
                    continue;
                int middle = (start+edge)/2;
                int top = y, bottom = y;
                while (top > rule-Math.round(gap*.18f) && ink(gray,w,middle,top-1,threshold)) top--;
                while (bottom < rule+Math.round(gap*.70f) && ink(gray,w,middle,bottom+1,threshold)) bottom++;
                if (top > rule+1 || top < rule-gap*.18f || bottom < rule+gap*.26f || bottom > rule+gap*.62f)
                    continue;
                int uniform = 0;
                for (int xx = start; xx <= edge; xx++)
                    if (ink(gray,w,xx,Math.round(rule+gap*.23f),threshold)
                            && ink(gray,w,xx,bottom-1,threshold)
                            && !ink(gray,w,xx,Math.round(rule-gap*.28f),threshold)
                            && !ink(gray,w,xx,Math.round(rule+gap*.71f),threshold)) uniform++;
                if (uniform < length*.75f) continue;
                if (best != null && Math.abs(best.x()-middle) > gap*.32f) return null;
                best = new Plate(middle,(top+bottom)*.5f,bottom-top+1f,rails[0],gap);
            }
        return best;
    }


    private static float[] printedRules(byte[] gray, int width, int height, float x, float hint, float gap) {
        if (hint >= gap * 5.5f)
            return PrintedDirectionStaff.printedRules(gray, width, height, x, hint, gap);
        if (hint < gap * 4) return null;

        // Some system crops keep all five rules but cut away the margin above the top rule.
        int radius = (int) Math.ceil(5.5f * gap) + 2;
        int center = Math.round(x), left = center - radius, trimWidth = radius * 2 + 1;
        if (left < 0 || left + trimWidth > width) return null;
        int pad = (int) Math.ceil(gap * 2), rows = Math.min(height, (int) Math.ceil(hint + gap * 3));
        byte[] crop = new byte[trimWidth * (pad + rows)];
        Arrays.fill(crop, 0, trimWidth * pad, (byte) 255);
        for (int row = 0; row < rows; row++)
            System.arraycopy(gray, row * width + left, crop, (row + pad) * trimWidth, trimWidth);
        var rails = PrintedDirectionStaff.printedRules(crop, trimWidth, pad + rows, x - left, hint + pad, gap);
        if (rails == null || rails[0] - pad - 4 * rails[1] < 0) return null;
        rails[0] -= pad;
        return rails;
    }

    private static boolean ink(byte[] gray,int width,int x,int y) {
        return ink(gray,width,x,y,155);
    }

    private static boolean ink(byte[] gray,int width,int x,int y,int threshold) {
        return (gray[y*width+x]&255)<threshold;
    }
}
