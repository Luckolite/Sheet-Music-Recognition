// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SixteenthRestDetector.Staff;
import java.util.ArrayList;
import java.util.List;

/** Checks printed rest bulbs, tails, and nearby strokes. */
final class FlaggedRestContourEvidence {
    private FlaggedRestContourEvidence() {}

    /** A cropped crossed head must retain the connected stem below its putative foot. */
    static boolean continuedRecoveredTail(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            ScoreRestEvent rest) {
        if (rest.durationBeats() != .5) return false;
        MeasureRegion region = measures.get(rest.measureIndex());
        float centerX =
                (region.left() + rest.positionInMeasure() * (region.right() - region.left()))
                        * width;
        int end = Math.round((rest.pageY() + rest.pageHeight() * .5f) * height) - 1;
        for (Staff staff : staffs)
            if (staff.index() == rest.staffIndex() && staff.count() == rest.staffCount()) {
                float gap =
                        staff.pitchTrack() == null
                                ? staff.gap()
                                : staff.pitchTrack().at(centerX)[1];
                int left = Math.max(0, Math.round(centerX - gap * .9f));
                int right = Math.min(width - 1, Math.round(centerX + gap * .9f));
                if (continuedRestTail(gray, width, height, left, right, end, gap)) return true;
            }
        return false;
    }

    /** Both accidental shafts must coexist on the same independently visible rows. */
    static boolean sharedShaftWindow(
            byte[] gray, int width, int left, int right, int minY, int maxY,
            boolean[] line, int top, float gap) {
        int span = Math.round(gap * 1.65f);
        int minimum = (int) Math.ceil(gap * .35f);
        int maximum = (int) Math.floor(gap * .9f);
        for (int start = minY; start + span <= maxY + 1; start++) {
            for (int x = left; x + minimum <= right; x++) {
                for (int second = x + minimum; second <= Math.min(right, x + maximum); second++) {
                    int visible = 0, paired = 0;
                    for (int row = start; row < start + span; row++) {
                        if (line[row - top]) continue;
                        visible++;
                        if ((gray[row * width + x] & 255) < 125
                                && (gray[row * width + second] & 255) < 125) paired++;
                    }
                    if (visible >= gap * .65f && paired >= visible * .9f) return true;
                }
            }
        }
        return false;
    }

    /** Complete flagged-rest contour proof shared by ordinary reads and quarter conflicts. */
    static boolean completeFlaggedRestContour(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY,
            float gap,
            boolean eighth,
            boolean sixteenth,
            boolean thirtySecond,
            boolean lowered,
            boolean deepLowered,
            boolean noteDotRemoved,
            int[] ink,
            boolean faintShapes,
            FaintQuarterRestInk.Budget quarterBudget) {

        if (eighth
                && PrintedFlatGlyph.matches(
                        gray, width, height, left, minY, right, maxY, gap, quarterBudget))
            return false;
        if (eighth
                && RestShaftEvidence.straightShafts(
                        gray,
                        width,
                        left,
                        right,
                        Math.max(0, minY - Math.round(gap)),
                        maxY,
                        line,
                        top,
                        gap,
                        false,
                        quarterBudget)
                && !(lowered
                        && separatedUpQuarterAboveRest(
                                gray, width, height, measures, notes, staff, left, right, minY,
                                maxY, line, top, gap))) return false;
        // Three rest bulbs also reverse their row centres five times. The
        // complete bulb count, spacing and diagonal foot below adjudicate
        // those glyphs; a wave silhouette alone must not erase them.
        if (!thirtySecond
                && RestVerticalWave.crosses(
                        gray, width, height, left, right, minY, maxY, gap, quarterBudget))
            return false;
        if ((!eighth && !sixteenth && !thirtySecond)
                || minY
                        < Math.round(
                                staff.top()
                                        + gap * (thirtySecond ? .15f : deepLowered ? .8f : .85f))
                || minY > staff.top() + gap * 1.55f) return false;
        List<Integer> lobes =
                restBulbs(ink, line, top, minY, maxY, gap, faintShapes, quarterBudget);
        if (thirtySecond
                ? lobes.size() != 3
                        || lobes.get(1) - lobes.get(0) < gap * .7f
                        || lobes.get(1) - lobes.get(0) > gap * 1.3f
                        || lobes.get(2) - lobes.get(1) < gap * .7f
                        || lobes.get(2) - lobes.get(1) > gap * 1.3f
                        || maxY - lobes.get(2) < gap * .8f
                : eighth
                        ? lobes.size() != 1 || maxY - lobes.get(0) < gap * .8f
                        : lobes.size() != 2
                                || lobes.get(1) - lobes.get(0) < gap * .7f
                                || lobes.get(1) - lobes.get(0) > gap * 1.3f
                                || maxY - lobes.get(1) < gap * .8f) return false;
        // Below the second bulb only a narrow tail remains. Its foot slopes left of the tip;
        // accidentals, paired dots and isolated note flags do not have this geometry.
        int footRight = -1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = maxY - Math.round(gap * .45f); y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (!line[y - top]) {
                    if (ink[y - top] > gap * .50f) {
                        // A thin antialiased edge of the next verified staff rule can join
                        // the tail for one row without widening the printed rest itself.
                        boolean ruleEdge = false;
                        int reach = noteDotRemoved ? Math.max(1, Math.round(gap * .2f)) : 1;
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int dy = 1; dy <= reach && y + dy <= bottom; dy++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if (line[y + dy - top]) {
                                    ruleEdge = true;
                                    break;
                                }
                            }
                        }

                        if (ruleEdge) continue;
                        return false;
                    }
                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        for (int x = left; x <= right; x++) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            if ((gray[y * width + x] & 255) < 170)
                                footRight = Math.max(footRight, x);
                        }
                    }
                }
            }
        }

        if (footRight < 0 || right - footRight < gap * .15f) return false;
        if (RestDiagonalContinuation.crosses(
                gray, width, left, right, minY, maxY, gap, quarterBudget)) return false;
        if (eighth && deepLowered && continuedRestTail(gray, width, height, left, right, maxY, gap))
            return false;

        return true;
    }

    /** A separate upward quarter shaft cannot be the tail of the complete rest below it. */
    private static boolean separatedUpQuarterAboveRest(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap) {
        if (RestShaftEvidence.straightShafts(gray, width, left, right, minY, maxY, line, top, gap, false))
            return false;
        for (var note : notes) {
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.staffIndex() != staff.index()
                    || note.staffCount() != staff.count()
                    || note.measureIndex() < 0
                    || note.measureIndex() >= measures.size()
                    || note.beamCount() != 0
                    || note.unbeamedDurationBeats() != 1
                    || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1
                    || note.tupletNormalNotes() != 1
                    || note.crossStaffBeam()
                    || note.tiedFromPrevious()
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            var measure = measures.get(note.measureIndex());
            float x =
                    (measure.left() + note.positionInMeasure() * (measure.right() - measure.left()))
                            * width;
            float y = note.pageY() * height;
            if (!Float.isFinite(x)
                    || !Float.isFinite(y)
                    || note.positionInMeasure() < 0
                    || note.positionInMeasure() > 1
                    || x < left - gap * .65f
                    || x > right + gap * .65f
                    || minY - y < gap * .65f
                    || minY - y > gap * 2.3f
                    || minY < measure.top() * height
                    || minY > measure.bottom() * height
                    || PrintedStemDirection.detect(gray, width, height, x, y, gap) != 1) continue;
            int blank = 0;
            for (int row = Math.max(0, Math.round(y + gap * .35f)); row < minY; row++) {
                boolean empty = true;
                for (int col = left; col <= right; col++)
                    if ((gray[row * width + col] & 255) < 170) {
                        empty = false;
                        break;
                    }
                blank = empty ? blank + 1 : 0;
                if (blank >= Math.max(2, Math.round(gap * .12f))) return true;
            }
        }
        return false;
    }

    /** A looped text initial leads at least three closely spaced lowercase letter bodies. */
    static boolean raisedEighthRestInitial(byte[] gray, int width, int height,
            int left, int right, int minY, int maxY, float gap) {
        int glyphWidth = right - left + 1, glyphHeight = maxY - minY + 1;
        if (glyphWidth < .8f * gap || glyphWidth > 1.4f * gap
                || glyphHeight < 1.1f * gap || glyphHeight > 1.65f * gap) return false;
        // The same upper-bowl pocket must be bounded both ways across several rows.
        int threshold = 155, middleX = left + glyphWidth * 5 / 8;
        int lastY = minY + glyphHeight / 2;
        int pocketRows = 0, upperInk = 0, lowerInk = 0;
        for (int y = minY; y <= lastY; y++) {
            boolean ink = (gray[y * width + middleX] & 255) < threshold;
            if (ink && pocketRows == 0) upperInk++;
            else if (ink) lowerInk++;
            else if (upperInk >= 2 && lowerInk == 0) {
                int l = middleX, r = middleX;
                while (l > left && (gray[y * width + l - 1] & 255) >= threshold) l--;
                while (r < right && (gray[y * width + r + 1] & 255) >= threshold) r++;
                if (l <= left || r >= right || r - l + 1 < gap * .16f) continue;
                pocketRows++;
            }
        }
        if (pocketRows < gap * .18f || lowerInk < 2) return false;
        // An ordinary rest's diagonal occupies this lower-right corridor; a P-like
        // initial leaves it clear and visibly continues to the left-hand baseline.
        int footRows = 0, interiorRight = right - Math.max(1, Math.round(gap * .14f));
        for (int y = minY + glyphHeight * 2 / 3; y <= maxY; y++) {
            boolean stem = false;
            for (int x = left; x <= interiorRight; x++) {
                if ((gray[y * width + x] & 255) >= threshold) continue;
                if (x >= middleX) return false;
                stem = true;
            }
            if (stem) footRows++;
        }
        return footRows >= gap * .3f
                && eighthRestLetterRow(gray, width, height, left, right, minY, maxY, gap, true);
    }

    static boolean eighthRestLetterRow(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int minY,
            int maxY,
            float gap,
            boolean raisedWord) {
        int x0 = Math.max(0, Math.round(left - gap * 5)),
                x1 = Math.min(width - 1, Math.round(right + gap * 5));
        int y0 = Math.max(0, Math.round(minY - gap * .55f)),
                y1 = Math.min(height - 1, Math.round(maxY + gap * (raisedWord ? .62f : .15f)));
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        int threshold = raisedWord ? 155 : 170;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        List<int[]> letters = new ArrayList<>();
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin] || (gray[(y0 + origin / w) * width + x0 + origin % w] & 255) >= threshold)
                continue;
            int take = 0, size = 1, area = 0, a = x1, b = x0, c = y1, d = y0;
            queue[0] = origin;
            seen[origin] = true;
            while (take < size) {
                int at = queue[take++], x = x0 + at % w, y = y0 + at / w;
                area++;
                a = Math.min(a, x);
                b = Math.max(b, x);
                c = Math.min(c, y);
                d = Math.max(d, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < x0 || xx > x1 || yy < y0 || yy > y1) continue;
                        int next = (yy - y0) * w + xx - x0;
                        if (!seen[next] && (gray[yy * width + xx] & 255) < threshold) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            int glyphWidth = b - a + 1, glyphHeight = d - c + 1;
            if (a == x0
                    || b == x1
                    || c == y0
                    || d == y1
                    || (raisedWord ? a < right : a <= right && b >= left)
                    || glyphWidth < gap * .35f
                    || glyphWidth > gap * 1.4f
                    || glyphHeight < gap * .65f
                    || glyphHeight > gap * 1.65f
                    || (raisedWord
                            ? Math.abs(c - minY) > gap * .6f
                                    || d < maxY - gap * .12f || d > maxY + gap * .52f
                            : Math.abs(c - minY) > gap * .4f || d > maxY - gap * .25f)
                    || area < gap * gap * .10f
                    || area > glyphWidth * glyphHeight * .72f) continue;
            letters.add(new int[] {a, b, d});
        }
        if (raisedWord) {
            letters.sort(java.util.Comparator.comparingInt(glyph -> glyph[0]));
            int count = 0, cursor = right;
            for (int[] glyph : letters) {
                if (glyph[0] > cursor + gap * .42f) break;
                if (glyph[0] < cursor - gap * .18f) continue;
                if (count < 2 && Math.abs(glyph[2] - maxY) > gap * .12f) continue;
                cursor = glyph[1];
                count++;
                if (count >= 3 && cursor - left >= 3 * gap) return true;
            }
            return false;
        }
        for (int[] seed : letters) {
            int count = 0, first = right, last = left;
            for (int[] glyph : letters)
                if (Math.abs(glyph[2] - seed[2]) <= gap * .22f) {
                    count++;
                    first = Math.min(first, glyph[0]);
                    last = Math.max(last, glyph[1]);
                }
            if (count >= 3 && last - first >= gap * 3) return true;
        }
        return false;
    }

    /** Count rounded flag bulbs without letting suppressed staff rows split them. */
    static List<Integer> restBulbs(
            int[] source,
            boolean[] line,
            int top,
            int minY,
            int maxY,
            float gap,
            boolean faintShapes) {
        return restBulbs(source, line, top, minY, maxY, gap, faintShapes, null);
    }

    static List<Integer> restBulbs(
            int[] source,
            boolean[] line,
            int top,
            int minY,
            int maxY,
            float gap,
            boolean faintShapes,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int[] ink =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        1L + (source == null ? 0 : (source).length),
                                        32L + 8L * (source == null ? 0 : (source).length))
                        ? source.clone()
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = minY; y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (line[y - top]) {
                    int before = y - 1, after = y + 1;
                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        while (before >= minY && line[before - top]) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            before--;
                        }
                    }

                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        while (after <= maxY && line[after - top]) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            after++;
                        }
                    }

                    if (before >= minY && after <= maxY)
                        ink[y - top] = Math.round((ink[before - top] + ink[after - top]) * .5f);
                }
            }
        }

        var lobes =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<Integer>()
                        : null);
        int run = 0, start = 0;
        int bulbWidth = Math.max(2, Math.round(gap * (faintShapes ? .50f : .58f)));
        int bulbRows = Math.max(2, Math.round(gap * .22f));
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = minY; y <= maxY + 1; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                boolean bulb =
                        y <= maxY
                                && (ink[y - top] >= bulbWidth
                                        || y > minY
                                                && y < maxY
                                                && ink[y - top] == bulbWidth - 1
                                                && ink[y - 1 - top] >= bulbWidth
                                                && ink[y + 1 - top] >= bulbWidth);
                if (bulb) {
                    if (run++ == 0) start = y;
                } else {
                    if (run >= bulbRows)
                        appendRestBulbs(
                                lobes,
                                ink,
                                line,
                                top,
                                start,
                                y - 1,
                                gap,
                                bulbRows,
                                false,
                                quarterBudget);
                    run = 0;
                }
            }
        }

        return lobes;
    }

    /**
     * A broad mask can keep the valley above the width threshold. Separately rounded, visible peaks
     * still prove two flags at the printed spacing.
     */
    private static void appendRestBulbs(
            List<Integer> lobes,
            int[] ink,
            boolean[] line,
            int top,
            int start,
            int end,
            float gap,
            int bulbRows,
            boolean refined) {
        appendRestBulbs(lobes, ink, line, top, start, end, gap, bulbRows, refined, null);
    }

    private static void appendRestBulbs(
            List<Integer> lobes,
            int[] ink,
            boolean[] line,
            int top,
            int start,
            int end,
            float gap,
            int bulbRows,
            boolean refined,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int reach = Math.max(2, Math.round(gap * 1.25f));
        int prominence = Math.max(2, (int) Math.ceil(gap * .18f));
        int support = Math.max(1, Math.round(gap * .22f));
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int valley = start + bulbRows; valley <= end - bulbRows; valley++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int left = -1, right = -1;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = Math.max(start, valley - reach); y < valley; y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (left < 0 || ink[y - top] >= ink[left - top]) left = y;
                    }
                }

                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = valley + 1; y <= Math.min(end, valley + reach); y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (right < 0 || ink[y - top] > ink[right - top]) right = y;
                    }
                }

                if (left < 0
                        || right < 0
                        || right - left < gap * .7f
                        || right - left > gap * 1.3f
                        || Math.min(ink[left - top], ink[right - top]) - ink[valley - top]
                                < prominence) continue;
                int visibleLeft = 0, visibleRight = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = Math.max(start, left - support);
                            y <= Math.min(valley - 1, left + support);
                            y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (!line[y - top] && ink[y - top] >= ink[left - top] - 2) visibleLeft++;
                    }
                }

                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = Math.max(valley + 1, right - support);
                            y <= Math.min(end, right + support);
                            y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (!line[y - top] && ink[y - top] >= ink[right - top] - 2) visibleRight++;
                    }
                }

                if (visibleLeft < bulbRows || visibleRight < bulbRows) continue;
                appendRestBulbs(
                        lobes, ink, line, top, start, valley, gap, bulbRows, true, quarterBudget);
                appendRestBulbs(
                        lobes, ink, line, top, valley + 1, end, gap, bulbRows, true, quarterBudget);
                return;
            }
        }

        int peak = start;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = start + 1; y <= end; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (ink[y - top] > ink[peak - top]) peak = y;
            }
        }

        FaintQuarterRestInk.add(
                quarterBudget,
                lobes,
                FaintQuarterRestInk.boxInt(quarterBudget, refined ? peak : (start + end) / 2));
    }

    /** A staff mask must not turn a longer connected glyph into an eighth rest. */
    static boolean continuedRestTail(
            byte[] gray, int width, int height, int left, int right, int end, float gap) {
        int above = Math.max(3, Math.round(gap * .5f)), below = Math.max(4, Math.round(gap * .65f));
        if (end - above < 0 || end + below >= height) return false;
        if (ShortRestContourSourcePolicy.USE_EARLY_EXITS) {
            int insideNeeded = (int) Math.ceil((above + 1) * .85f);
            int outsideNeeded = (int) Math.ceil(below * .85f);
            for (int origin = left; origin <= right; origin++)
                for (int step = 2; step <= 12; step++) {
                    float slope = -step * .1f;
                    if (tailSectionHasInk(gray, width, origin, end, slope, -above, 0, insideNeeded)
                            && tailSectionHasInk(
                                    gray, width, origin, end, slope, 1, below, outsideNeeded))
                        return true;
                }
            return false;
        } else {
            for (int origin = left; origin <= right; origin++)
                for (int step = 2; step <= 12; step++) {
                    float slope = -step * .1f;
                    int inside = 0, outside = 0;
                    for (int dy = -above; dy <= below; dy++) {
                        int x = Math.round(origin + slope * dy), y = end + dy;
                        if (x < 1 || x >= width - 1) continue;
                        boolean ink =
                                (gray[y * width + x] & 255) < 170
                                        && ((gray[y * width + x - 1] & 255) < 170
                                                || (gray[y * width + x + 1] & 255) < 170);
                        if (ink) {
                            if (dy <= 0) inside++;
                            else outside++;
                        }
                    }
                    if (inside >= (above + 1) * .85f && outside >= below * .85f) return true;
                }
            return false;
        }
    }

    private static boolean tailSectionHasInk(
            byte[] gray, int width, int origin, int end, float slope,
            int first, int last, int needed) {
        int row = (end + first) * width;
        for (int dy = first; needed <= last - dy + 1; dy++, row += width) {
            int x = Math.round(origin + slope * dy);
            if (x < 1 || x >= width - 1) continue;
            int pixel = row + x;
            if ((gray[pixel] & 255) < 170
                    && ((gray[pixel - 1] & 255) < 170 || (gray[pixel + 1] & 255) < 170)
                    && --needed == 0) return true;
        }
        return false;
    }
}
