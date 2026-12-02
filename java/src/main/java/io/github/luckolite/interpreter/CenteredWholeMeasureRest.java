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
        return retained == null ? new OwnedSilence(notes, rests)
                : new OwnedSilence(List.copyOf(retained), List.copyOf(restored));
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
        int top = Math.max(0, Math.round(measure.top() * height));
        int bottom = Math.min(height - 1, Math.round(measure.bottom() * height));
        int lineClearance = Math.round(gap * .25f);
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
                if (label == OmrMeasurePostProcessor.NOTEHEAD
                        || Math.abs(x - rest.x()) > 1.35f * gap
                        || Math.abs(y - rest.y()) > gap) return false;
            }
        }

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

    static ScorePageInterpretation recover(ScorePageInterpretation page, byte[] gray,
            byte[] source, int width, int height) {
        if (gray == null || source == null || gray.length != (long)width*height
                || source.length != gray.length) return page;
        var occupied = new BitSet();
        for (var note : page.notes()) occupied.set(note.measureIndex());
        for (var rest : page.rests()) occupied.set(rest.measureIndex());
        for (var group : page.multiRestGroups())
            occupied.set(group.firstMeasureIndex(),group.firstMeasureIndex()+group.measureCount());
        ArrayList<ScoreRestEvent> result = null;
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
        float center = (left + right) * .5f;
        if (rails == null || Math.abs(rails[0]-hint) > gap*.52f) return null;
        gap = rails[1];
        int rule = Math.round(rails[0]-3*gap);
        int searchLeft = Math.round(center-(right-left)*.18f), searchRight = Math.round(center+(right-left)*.18f);
        if (searchLeft < 0 || searchRight >= w || rule-gap*.5f < 0 || rule+gap >= h) return null;
        Plate best = null;
        for (int y = rule+Math.round(gap*.22f); y <= rule+Math.round(gap*.44f); y++)
            for (int x = searchLeft; x < searchRight; x++) {
                if (!ink(gray,w,x,y)) continue;
                int start = x;
                while (x <= searchRight && ink(gray,w,x,y)) x++;
                int edge = x-1, length = x-start;
                if (start == searchLeft || edge == searchRight || length < gap*.80f || length > gap*1.75f)
                    continue;
                int middle = (start+edge)/2;
                int top = y, bottom = y;
                while (top > rule-Math.round(gap*.18f) && ink(gray,w,middle,top-1)) top--;
                while (bottom < rule+Math.round(gap*.70f) && ink(gray,w,middle,bottom+1)) bottom++;
                if (top > rule+1 || top < rule-gap*.18f || bottom < rule+gap*.26f || bottom > rule+gap*.62f)
                    continue;
                int uniform = 0;
                for (int xx = start; xx <= edge; xx++)
                    if (ink(gray,w,xx,Math.round(rule+gap*.23f))
                            && ink(gray,w,xx,bottom-1)
                            && !ink(gray,w,xx,Math.round(rule-gap*.28f))
                            && !ink(gray,w,xx,Math.round(rule+gap*.71f))) uniform++;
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
        return (gray[y*width+x]&255)<155;
    }
}
