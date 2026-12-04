// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SixteenthRestDetector.Staff;
import java.util.ArrayList;
import java.util.List;

/** Separates short rests from nearby quarter-note stems and joined glyphs. */
final class CompoundShortRestEvidence {
    private CompoundShortRestEvidence() {}

    /** A separately proved quarter shaft cannot own a complete eighth-rest body beside it. */
    static List<ScoreRestEvent> independentUpQuarterRests(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        var found = new ArrayList<ScoreRestEvent>();
        if (gray == null || (long) width * height != gray.length || notes == null) return found;
        for (var owner : notes) {
            if (owner == null
                    || owner.kind() != ScoreNoteEvent.Kind.PITCHED
                    || owner.beamCount() != 0
                    || owner.unbeamedDurationBeats() != 1
                    || owner.augmentationDots() != 0
                    || owner.tupletDivisor() != 1
                    || owner.tupletNormalNotes() != 1
                    || owner.crossStaffBeam()
                    || owner.tiedFromPrevious()
                    || (owner.articulations() & NoteOrnament.GRACE) != 0
                    || owner.measureIndex() < 0
                    || owner.measureIndex() >= measures.size()
                    || !Float.isFinite(owner.positionInMeasure())
                    || owner.positionInMeasure() < 0
                    || owner.positionInMeasure() > 1
                    || !Float.isFinite(owner.pageY())) continue;
            var region = measures.get(owner.measureIndex());
            float
                    hx =
                            (region.left()
                                            + owner.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width,
                    hy = owner.pageY() * height;
            if (!Float.isFinite(hx) || !Float.isFinite(hy)) continue;
            for (var staff : staffs) {
                if (staff.index() != owner.staffIndex() || staff.count() != owner.staffCount())
                    continue;
                float[] frame = PrintedRestFrameEvidence.restFrame(staff, hx);
                float gap = frame[1];
                if (!Float.isFinite(gap)
                        || gap < 4
                        || gap > height * .25f
                        || !Float.isFinite(frame[0])
                        || hy < frame[0] - 6 * gap
                        || hy > frame[0] + 2 * gap
                        || PrintedStemDirection.detect(gray, width, height, hx, hy, gap) != 1)
                    continue;
                int shaftTop = Math.round(hy - gap * 2.8f),
                        shaftBottom = Math.round(hy - gap * .45f);
                if (shaftTop < 0 || shaftBottom >= height) continue;
                int stemLeft = -1, stemRight = -1;
                for (int x = Math.max(0, Math.round(hx + gap * .4f));
                        x <= Math.min(width - 1, Math.round(hx + gap * .85f));
                        x++) {
                    int dark = 0;
                    for (int y = shaftTop; y <= shaftBottom; y++)
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    if (dark >= (shaftBottom - shaftTop + 1) * .9f) {
                        if (stemLeft < 0) stemLeft = x;
                        stemRight = x;
                    }
                }
                if (stemLeft < 0 || stemRight - stemLeft + 1 > gap * .25f) continue;
                int left = Math.max(0, Math.round(hx - gap * 1.1f));
                int right = stemLeft - Math.max(2, Math.round(gap * .12f));
                int top = Math.max(0, Math.round(hy - gap * 2.65f));
                int bottom = Math.min(height - 1, Math.round(hy - gap * .35f));
                if (right <= left
                        || top >= bottom
                        || bottom > region.bottom() * height
                        || top < region.top() * height
                        || left < region.left() * width
                        || right > region.right() * width) continue;
                boolean[] line = new boolean[bottom - top + 1];
                float printedTop = frame[0] - 4 * gap;
                for (int y = top; y <= bottom; y++)
                    for (int j = 0; j < 5; j++)
                        if (Math.abs(y - (printedTop + j * gap)) <= Math.max(1, gap * .12f))
                            line[y - top] = true;

                // A bare quarter shaft needs no page-sized scratch plane.
                // Any accepted rounded bulb must first have visible width away from its head.
                boolean bulbSeed = false;
                for (int y = top; y <= Math.min(bottom, Math.round(hy - gap * .9f)); y++) {
                    if (line[y - top]) continue;
                    int dark = 0;
                    for (int x = left; x <= right; x++)
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    if (dark >= Math.max(2, Math.round(gap * .4f))) {
                        bulbSeed = true;
                        break;
                    }
                }
                if (!bulbSeed) continue;
                // Remove only the physically continuous independent shaft from a local copy.
                // The known lower head is excluded from this local component plane;
                // the upper glyph must still pass every bulb/tail contour check;
                // the caller plane and all other owners survive.
                byte[] separate = gray.clone();
                for (int y = shaftTop; y <= shaftBottom; y++)
                    for (int x = stemLeft; x <= stemRight; x++)
                        separate[y * width + x] = (byte) 255;
                for (int y = Math.max(0, (int) Math.ceil(hy - gap * .7f));
                        y <= Math.min(height - 1, Math.round(hy + gap * .6f));
                        y++)
                    for (int x = Math.max(0, Math.round(hx - gap * .9f));
                            x <= Math.min(width - 1, Math.round(hx + gap * .9f));
                            x++) separate[y * width + x] = (byte) 255;

                var kept = new ArrayList<>(notes);
                kept.remove(owner);

                int inkLeft = right + 1,
                        inkRight = left - 1,
                        inkTop = bottom + 1,
                        inkBottom = top - 1;
                for (int y = top; y <= bottom; y++)
                    if (!line[y - top])
                        for (int x = left; x <= right; x++)
                            if ((separate[y * width + x] & 255) < 170) {
                                inkLeft = Math.min(inkLeft, x);
                                inkRight = Math.max(inkRight, x);
                                inkTop = Math.min(inkTop, y);
                                inkBottom = Math.max(inkBottom, y);
                            }
                if (inkLeft > inkRight
                        || inkTop > inkBottom
                        || inkTop <= top
                        || inkBottom >= bottom) continue;
                // Existing complete-bulb/tail checks can bridge verified ruled-row gaps.
                // Component flood fill need not join an occluding ruled row to a note owner.
                for (var body :
                        List.of(new SeparatedRestInk.Body(inkLeft, inkRight, inkTop, inkBottom))) {

                    if (body.bottom() - body.top() < gap * 1.3f
                            || body.bottom() - body.top() > gap * 2.2f
                            || body.right() - body.left() < gap * .7f
                            || body.right() - body.left() > gap * 1.6f) continue;
                    var local =
                            new Staff(
                                    body.top() - gap,
                                    body.top() + 3 * gap,
                                    gap,
                                    staff.index(),
                                    staff.count());
                    List<ScoreRestEvent> candidates = new ArrayList<>();
                    SixteenthRestDetector.inspect(
                            separate,
                            width,
                            height,
                            measures,
                            kept,
                            local,
                            top,
                            bottom,
                            line,
                            body.left(),
                            body.right(),
                            candidates,
                            new ArrayList<>(),
                            true,
                            false,
                            false,
                            false,
                            true,
                            false,
                            false,
                            (frame[0] - 2 * gap) / height,
                            false);
                    for (var rest : candidates)
                        if (rest.durationBeats() == .5
                                && rest.measureIndex() == owner.measureIndex()
                                && rest.staffIndex() == owner.staffIndex()
                                && rest.staffCount() == owner.staffCount()) found.add(rest);
                }
            }
        }
        return found;
    }

    /** A separate downward quarter can occlude the lower foot of another voice's rest. */
    static List<ScoreRestEvent> independentDownQuarterContacts(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        var found = new ArrayList<ScoreRestEvent>();
        if (gray == null || gray.length != (long) width * height || notes == null) return found;
        for (var owner : notes) {
            if (owner == null
                    || owner.kind() != ScoreNoteEvent.Kind.PITCHED
                    || owner.beamCount() != 0
                    || owner.unbeamedDurationBeats() != 1
                    || owner.augmentationDots() != 0
                    || owner.tupletDivisor() != 1
                    || owner.tupletNormalNotes() != 1
                    || owner.crossStaffBeam()
                    || owner.tiedFromPrevious()
                    || (owner.articulations() & NoteOrnament.GRACE) != 0
                    || owner.measureIndex() < 0
                    || owner.measureIndex() >= measures.size()
                    || !Float.isFinite(owner.positionInMeasure())
                    || owner.positionInMeasure() < 0
                    || owner.positionInMeasure() > 1
                    || !Float.isFinite(owner.pageY())) continue;
            var region = measures.get(owner.measureIndex());
            float hx =
                    (region.left() + owner.positionInMeasure() * (region.right() - region.left()))
                            * width;
            float hy = owner.pageY() * height;
            for (var staff : staffs) {
                if (staff.index() != owner.staffIndex() || staff.count() != owner.staffCount())
                    continue;
                float[] frame = PrintedRestFrameEvidence.restFrame(staff, hx);
                float gap = frame[1], printedTop = frame[0] - 4 * gap;
                if (!Float.isFinite(gap)
                        || gap < 4
                        || gap > height * .25f
                        || !Float.isFinite(frame[0])
                        || !Float.isFinite(hx)
                        || !Float.isFinite(hy)
                        || PrintedStemDirection.detect(gray, width, height, hx, hy, gap) != -1)
                    continue;
                int left = Math.max(0, Math.round(hx - gap * 1.1f));
                int right = Math.min(width - 1, Math.round(hx + gap * .9f));
                int top = Math.max(0, Math.round(hy - gap * 2.8f)),
                        bottom = Math.min(height - 1, Math.round(hy + gap * .6f));
                if (left < region.left() * width
                        || right > region.right() * width
                        || top < region.top() * height
                        || bottom > region.bottom() * height) continue;
                boolean[] line = new boolean[bottom - top + 1];
                for (int y = top; y <= bottom; y++)
                    for (int j = 0; j < 5; j++)
                        if (Math.abs(y - (printedTop + j * gap)) <= Math.max(1, gap * .12f))
                            line[y - top] = true;
                int[] counts = new int[line.length],
                        ls = new int[line.length],
                        rs = new int[line.length];
                java.util.Arrays.fill(ls, right + 1);
                java.util.Arrays.fill(rs, left - 1);
                for (int y = top; y <= bottom; y++)
                    if (!line[y - top])
                        for (int x = left; x <= right; x++)
                            if ((gray[y * width + x] & 255) < 170) {
                                counts[y - top]++;
                                ls[y - top] = Math.min(ls[y - top], x);
                                rs[y - top] = Math.max(rs[y - top], x);
                            }
                int headTop = -1, headRows = 0;
                for (int y = Math.max(top, Math.round(hy - gap * .65f)); y <= bottom; y++)
                    if (!line[y - top]) {
                        if (headTop < 0 && counts[y - top] >= gap * .35f) headTop = y;
                        if (Math.abs(y - hy) < gap * .45f
                                && counts[y - top] >= gap
                                && counts[y - top] <= gap * 1.85f) headRows++;
                    }
                if (headTop < 0
                        || headRows < 3
                        || headTop > hy - gap * .2f
                        || headTop < hy - gap * .65f) continue;
                int inkTop = headTop,
                        inkBottom = top - 1,
                        inkLeft = right + 1,
                        inkRight = left - 1,
                        peak = -1,
                        peakCount = 0;
                for (int y = top; y < headTop; y++)
                    if (!line[y - top] && counts[y - top] > 0) {
                        inkTop = Math.min(inkTop, y);
                        inkBottom = y;
                        inkLeft = Math.min(inkLeft, ls[y - top]);
                        inkRight = Math.max(inkRight, rs[y - top]);
                        if (counts[y - top] > peakCount) {
                            peakCount = counts[y - top];
                            peak = y;
                        }
                    }
                if (peak >= 0) {
                    int plateauLast = peak;
                    for (int y = peak + 1; y < headTop; y++) {
                        if (line[y - top]) continue;
                        if (counts[y - top] != peakCount) break;
                        plateauLast = y;
                    }
                    peak = (peak + plateauLast) / 2;
                }
                if (inkTop <= top
                        || inkBottom < headTop - 3
                        || peak < 0
                        || peakCount < gap * .6f
                        || peakCount > gap * 1.3f
                        || inkRight - inkLeft < gap * .7f
                        || inkRight - inkLeft > gap * 1.6f
                        || inkBottom - inkTop < gap
                        || inkBottom - inkTop > gap * 1.8f
                        || peak - inkTop < gap * .2f
                        || peak - inkTop > gap * .65f
                        || inkBottom - peak < gap * .55f
                        || inkBottom - peak > gap * 1.35f) continue;
                int tailFirst = -1, tailLast = -1, tailRows = 0;
                boolean bad = false;
                for (int y = peak + Math.max(2, Math.round(gap * .3f)); y < headTop; y++)
                    if (!line[y - top]) {
                        if (counts[y - top] < 1 || counts[y - top] > gap * .35f) {
                            bad = true;
                            break;
                        }
                        if (tailFirst < 0) tailFirst = y;
                        tailLast = y;
                        tailRows++;
                        if (tailFirst != y) {
                            float before = (ls[tailFirst - top] + rs[tailFirst - top]) * .5f;
                            float now = (ls[y - top] + rs[y - top]) * .5f;
                            if (now > before + gap * .1f) {
                                bad = true;
                                break;
                            }
                        }
                    }
                if (bad || tailRows < Math.max(3, Math.round(gap * .3f)) || tailLast < 0) continue;
                float lastX = (ls[tailLast - top] + rs[tailLast - top]) * .5f;
                float firstX = (ls[tailFirst - top] + rs[tailFirst - top]) * .5f;
                // A rest tail descends leftward. A straight shaft is not that evidence.
                if (firstX - lastX < Math.max(1, gap * .1f)) continue;
                // Prove leftward motion before the occluding head's rounded rim.
                // Its first few pixels must not provide the diagonal evidence.
                int interiorLast = -1;
                for (int y = tailFirst; y <= headTop - Math.max(2, Math.round(gap * .25f)); y++)
                    if (!line[y - top]) interiorLast = y;
                if (interiorLast <= tailFirst) continue;
                float interiorX = (ls[interiorLast - top] + rs[interiorLast - top]) * .5f;
                if (firstX - interiorX < Math.max(1, gap * .06f)) continue;
                if (inkRight - lastX < gap * .2f || Math.abs(lastX - hx) > gap * .65f) continue;
                // The last independently visible tail pixel must enter the measured head body.
                boolean contact = false;
                for (int x = Math.max(left, Math.round(lastX) - 1);
                        x <= Math.min(right, Math.round(lastX) + 1);
                        x++) if ((gray[headTop * width + x] & 255) < 170) contact = true;
                if (!contact) continue;
                boolean otherOwner = false;
                for (var n : notes)
                    if (n != owner && n.measureIndex() == owner.measureIndex()) {
                        float
                                x =
                                        (region.left()
                                                        + n.positionInMeasure()
                                                                * (region.right() - region.left()))
                                                * width,
                                y = n.pageY() * height;
                        if (Math.abs(x - (inkLeft + inkRight) * .5f) < gap * .8f
                                && y >= inkTop - gap * .5f
                                && y <= inkBottom + gap * .5f) {
                            otherOwner = true;
                            break;
                        }
                    }
                if (otherOwner) continue;
                float centerX = (inkLeft + inkRight) * .5f / width;
                found.add(
                        new ScoreRestEvent(
                                owner.measureIndex(),
                                (centerX - region.left()) / (region.right() - region.left()),
                                (inkTop + inkBottom) * .5f / height,
                                (inkBottom - inkTop + 1f) / height,
                                owner.staffIndex(),
                                owner.staffCount(),
                                .5));
            }
        }
        return found;
    }

    static List<ScoreRestEvent> joinedEighthRests(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        var result = new ArrayList<ScoreRestEvent>();
        if (gray == null || (long) width * height != gray.length || notes == null) return result;
        for (var owner : notes) {
            if (owner.beamCount() != 0
                    || owner.unbeamedDurationBeats() != 1
                    || owner.augmentationDots() != 0
                    || owner.crossStaffBeam()
                    || (owner.articulations() & NoteOrnament.GRACE) != 0
                    || owner.measureIndex() < 0
                    || owner.measureIndex() >= measures.size()) continue;
            var region = measures.get(owner.measureIndex());
            float hx =
                    (region.left() + owner.positionInMeasure() * (region.right() - region.left()))
                            * width;
            float hy = owner.pageY() * height;
            for (var staff : staffs) {
                if (staff.index() != owner.staffIndex() || staff.count() != owner.staffCount())
                    continue;
                float[] frame =
                        staff.pitchTrack() == null
                                ? new float[] {staff.bottom(), staff.gap()}
                                : staff.pitchTrack().at(hx);
                float gap = frame[1], top = frame[0] - gap * 4;
                if (gap < 4 || !Float.isFinite(gap)) continue;
                boolean independentUp =
                        independentUpQuarterHead(gray, width, height, owner, hx, hy, gap, top);
                for (int level = 0; level <= (independentUp ? 5 : 4); level++) {
                    int foot = Math.round(top + level * gap);
                    if (foot - hy < gap * .8f || foot - hy > gap * 2.3f) continue;
                    int
                            start =
                                    Math.max(
                                            Math.round(hy + gap * (independentUp ? .6f : .5f)),
                                            foot - Math.round(gap * .9f)),
                            end = foot - 2;
                    if (start < 0 || end >= height || end - start < gap * .7f) continue;
                    float tail = joinedRestTail(gray, width, height, hx, start, end, gap);
                    if (!Float.isFinite(tail)
                            || !(independentUp
                                    || continuingQuarterShaft(
                                            gray, width, height, hx, hy, tail, foot, gap)))
                        continue;
                    float x = tail / width,
                            pos = (x - region.left()) / (region.right() - region.left());
                    if (pos < 0 || pos > 1) continue;
                    var candidate =
                            new ScoreRestEvent(
                                    owner.measureIndex(),
                                    pos,
                                    (foot - gap * .925f) / height,
                                    gap * 1.85f / height,
                                    owner.staffIndex(),
                                    owner.staffCount(),
                                    .5);
                    boolean duplicate =
                            result.stream()
                                    .anyMatch(
                                            r ->
                                                    r.measureIndex() == candidate.measureIndex()
                                                            && r.staffIndex()
                                                                    == candidate.staffIndex()
                                                            && r.staffCount()
                                                                    == candidate.staffCount()
                                                            && Math.abs(r.positionInMeasure() - pos)
                                                                    < .018f);
                    if (duplicate) continue;
                    var rhythm =
                            TripletRhythmDetector.withRests(
                                    notes, List.of(candidate), measures, gray, width, height);
                    if (Math.abs(rhythm.rests().get(0).durationBeats() - 1. / 3) > .00001) continue;
                    var following = new ArrayList<ScoreNoteEvent>();
                    for (int i = 0; i < notes.size(); i++) {
                        var n = notes.get(i);
                        var marked = rhythm.notes().get(i);
                        if (n.measureIndex() == owner.measureIndex()
                                && n.staffIndex() == owner.staffIndex()
                                && n.staffCount() == owner.staffCount()
                                && n.beamCount() == 1
                                && n.positionInMeasure() > pos + .018f
                                && marked.tupletDivisor() == 3
                                && marked.tupletNormalNotes() == 2) following.add(n);
                        if (n.measureIndex() == owner.measureIndex()
                                && n.staffIndex() == owner.staffIndex()
                                && n.staffCount() == owner.staffCount()
                                && n.beamCount() == 0
                                && Math.abs(n.positionInMeasure() - pos) < .018f
                                && marked.tupletDivisor() != n.tupletDivisor()) {
                            following.clear();
                            break;
                        }
                    }
                    following.sort(
                            java.util.Comparator.comparingDouble(
                                    ScoreNoteEvent::positionInMeasure));
                    ScoreNoteEvent a = null, b = null;
                    for (var n : following)
                        if (a == null) a = n;
                        else if (n.positionInMeasure() > a.positionInMeasure() + .012f) {
                            b = n;
                            break;
                        }
                    if (a == null || b == null) continue;
                    float ax =
                            (region.left()
                                            + a.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width;
                    float bx =
                            (region.left()
                                            + b.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width;
                    int direction =
                            PrintedStemDirection.detect(
                                    gray, width, height, ax, a.pageY() * height, gap);
                    if (direction == 0
                            || PrintedStemDirection.detect(
                                            gray, width, height, bx, b.pageY() * height, gap)
                                    != direction
                            || !PrintedTupletBeamOwner.connectedHeads(
                                    gray,
                                    width,
                                    height,
                                    ax,
                                    a.pageY() * height,
                                    bx,
                                    b.pageY() * height,
                                    gap,
                                    direction)) continue;
                    result.add(candidate);
                }
            }
        }
        return result;
    }

    /** The quarter's actual upward shaft and broad head are independent of the tail below it. */
    private static boolean independentUpQuarterHead(
            byte[] gray,
            int width,
            int height,
            ScoreNoteEvent note,
            float hx,
            float hy,
            float gap,
            float staffTop) {
        if (note.kind() != ScoreNoteEvent.Kind.PITCHED
                || note.beamCount() != 0
                || note.unbeamedDurationBeats() != 1
                || note.augmentationDots() != 0
                || note.tupletDivisor() != 1
                || note.tupletNormalNotes() != 1
                || note.crossStaffBeam()
                || note.tiedFromPrevious()
                || (note.articulations() & NoteOrnament.GRACE) != 0
                || !Float.isFinite(hx)
                || !Float.isFinite(hy)
                || PrintedStemDirection.detect(gray, width, height, hx, hy, gap) != 1) return false;
        int rows = 0, upperRows = 0;
        for (int y = Math.max(0, Math.round(hy - gap * .35f));
                y <= Math.min(height - 1, Math.round(hy + gap * .15f));
                y++) {
            boolean line = false;
            for (int j = 0; j < 5; j++)
                if (Math.abs(y - (staffTop + j * gap)) <= Math.max(1, gap * .12f)) line = true;
            if (line) continue;
            int ink = 0;
            for (int x = Math.max(0, Math.round(hx - gap * .9f));
                    x <= Math.min(width - 1, Math.round(hx + gap * .9f));
                    x++) if ((gray[y * width + x] & 255) < 170) ink++;
            if (ink >= gap * .75f && ink <= gap * 1.85f) {
                rows++;
                if (y <= hy - gap * .1f) upperRows++;
            }
        }
        return rows >= 3 && upperRows >= 2;
    }

    private static float joinedRestTail(
            byte[] gray, int width, int height, float hx, int start, int end, float gap) {
        int left = Math.max(1, Math.round(hx - gap * 1.25f)),
                right = Math.min(width - 2, Math.round(hx + gap * .4f));
        for (int x = left; x <= right; x++) {
            if ((gray[start * width + x] & 255) >= 170 || (gray[start * width + x - 1] & 255) < 170)
                continue;
            int last = x;
            while (last + 1 <= right && (gray[start * width + last + 1] & 255) < 170) last++;
            if (last - x + 1 < 2 || last - x + 1 > gap * .34f) continue;
            float initial = (x + last) * .5f, previous = initial;
            boolean complete = true;
            for (int y = start + 1; y <= end; y++) {
                int seed = Math.round(previous);
                int lo = seed - 2, hi = seed + 2, found = -1;
                for (int px = Math.max(left, lo); px <= Math.min(right, hi); px++)
                    if ((gray[y * width + px] & 255) < 170) {
                        found = px;
                        break;
                    }
                if (found < 0) {
                    complete = false;
                    break;
                }
                int a = found, b = found;
                while (a > left && (gray[y * width + a - 1] & 255) < 170) a--;
                while (b < right && (gray[y * width + b + 1] & 255) < 170) b++;
                float middle = (a + b) * .5f;
                if (b - a + 1 < 2 || b - a + 1 > gap * .34f || Math.abs(middle - previous) > 1.1f) {
                    complete = false;
                    break;
                }
                previous = middle;
            }
            if (complete && initial - previous >= gap * .2f && initial - previous <= gap * .65f) {
                int continued = 0;
                for (int y = end + 5; y <= Math.min(height - 1, end + Math.round(gap * .6f)); y++) {
                    boolean ink = false;
                    for (int px = Math.max(left, Math.round(previous - gap * .18f));
                            px <= Math.min(right, Math.round(previous + gap * .18f));
                            px++) ink |= (gray[y * width + px] & 255) < 170;
                    if (ink) continued++;
                }
                if (continued <= 1) return (initial + previous) * .5f;
            }
        }
        return Float.NaN;
    }

    private static boolean continuingQuarterShaft(
            byte[] gray,
            int width,
            int height,
            float hx,
            float hy,
            float tail,
            int foot,
            float gap) {
        int start = Math.max(0, Math.round(hy + gap * .55f)),
                end = Math.min(height - 1, Math.round(foot + gap));
        if (end - start < gap * 1.4f) return false;
        for (int x = Math.max(1, Math.round(hx - gap * 1.35f));
                x <= Math.min(width - 2, Math.round(hx + gap * .1f));
                x++) {
            if (tail - x < gap * .25f || tail - x > gap * 1.2f) continue;
            int ink = 0;
            for (int y = start; y <= end; y++)
                if ((gray[y * width + x] & 255) < 170
                        && ((gray[y * width + x - 1] & 255) < 170
                                || (gray[y * width + x + 1] & 255) < 170)) ink++;
            if (ink >= (end - start + 1) * .85f) return true;
        }
        return false;
    }
}
