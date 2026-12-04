// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.SixteenthRestDetector.InkDot;
import io.github.luckolite.interpreter.SixteenthRestDetector.Staff;
import java.util.ArrayList;
import java.util.List;

/** Proves and assigns augmentation dots to a printed rest. */
final class PrintedRestDotEvidence {
    private PrintedRestDotEvidence() {}

    /** A separate staccato above a lower note must not lengthen the rest above it. */
    static int withoutFollowingNoteDot(
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int left,
            int right,
            int top,
            int[] ink,
            boolean[] line,
            int minY,
            int maxY) {
        return withoutFollowingNoteDot(
                width, height, measures, notes, staff, left, right, top, ink, line, minY, maxY,
                null);
    }

    static int withoutFollowingNoteDot(
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int left,
            int right,
            int top,
            int[] ink,
            boolean[] line,
            int minY,
            int maxY,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap();
        if (maxY - minY < gap * 2) return maxY;
        int start = maxY;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (start > minY && (ink[start - 1 - top] > 0 || line[start - 1 - top])) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                start--;
            }
        }

        if (maxY - start + 1 > gap * .6f) return maxY;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = start; y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (ink[y - top] > gap * .6f) return maxY;
            }
        }

        int end = start - 1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (end > minY && ink[end - top] == 0) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                end--;
            }
        }

        if (start - end < gap * .25f
                || start - end > gap * .8f
                || end - minY < gap * 1.3f
                || end - minY > gap * 2.2f) return maxY;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (ScoreNoteEvent note : notes) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                if (note.staffIndex() != staff.index()
                        || note.staffCount() != staff.count()
                        || note.measureIndex() < 0
                        || note.measureIndex() >= measures.size()) continue;
                float y = note.pageY() * height;
                if (y < maxY + gap * .3f || y > maxY + gap * 2) continue;
                MeasureRegion region = measures.get(note.measureIndex());
                float x =
                        (region.left()
                                        + note.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                if (Math.abs(x - (left + right) * .5f) <= gap * .65f) return end;
            }
        }

        return maxY;
    }

    /** Dots belong to a recognized rest only in the adjacent upper staff space. */
    static List<InkDot> augmentationDots(
            byte[] gray,
            int width,
            int height,
            Staff staff,
            int restRight,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure) {
        return augmentationDots(
                gray, width, height, staff, restRight, region, notes, measure, null);
    }

    static List<InkDot> augmentationDots(
            byte[] gray,
            int width,
            int height,
            Staff staff,
            int restRight,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap();
        int left = Math.max(0, restRight + Math.max(2, Math.round(gap * .12f)));
        int right =
                Math.min(
                        width - 1,
                        Math.min(
                                Math.round(region.right() * width) - 1,
                                restRight + Math.round(gap * 2.4f)));
        int top = Math.max(0, Math.round(staff.top() + gap * 1.03f));
        int bottom = Math.min(height - 1, Math.round(staff.top() + gap * 1.97f));
        if (left >= right || top >= bottom)
            return (quarterBudget == null || quarterBudget.allocate(1, 128) ? List.of() : null);
        int w = right - left + 1, h = bottom - top + 1;
        boolean[] seen =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (w * h))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (w * h))))
                        ? new boolean[w * h]
                        : null);
        int[] stack =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (w * h))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (w * h))))
                        ? new int[w * h]
                        : null);
        // A dot can touch the antialiased edge of a thick staff rule. Exclude
        // only long rows at the expected rule height before tracing components;
        // otherwise that small round mark becomes a crop-wide rejected component.
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = top; y <= bottom; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                float nearestLine = staff.top() + Math.round((y - staff.top()) / gap) * gap;
                if (Math.abs(y - nearestLine) > gap * .2f) continue;
                int dark = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = 0; x < width; x++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    }
                }

                if (dark > width * .25f)
                    FaintQuarterRestInk.fill(
                            quarterBudget, seen, (y - top) * w, (y - top + 1) * w, true);
            }
        }

        List<InkDot> dots =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int seed = 0; seed < seen.length; seed++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int sx = seed % w, sy = seed / w;
                if (seen[seed] || (gray[(top + sy) * width + left + sx] & 255) >= 170) continue;
                int size = 0;
                stack[size++] = seed;
                seen[seed] = true;
                int area = 0, minX = w, maxX = -1, minY = h, maxY = -1;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    while (size > 0) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int at = stack[--size], x = at % w, y = at / w;
                        area++;
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int dy = -1; dy <= 1; dy++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                {
                                    if (quarterBudget != null)
                                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                    for (int dx = -1; dx <= 1; dx++) {
                                        if (quarterBudget != null)
                                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                                        int nx = x + dx, ny = y + dy;
                                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                                        int next = ny * w + nx;
                                        if (!seen[next]
                                                && (gray[(top + ny) * width + left + nx] & 255)
                                                        < 170) {
                                            seen[next] = true;
                                            stack[size++] = next;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                int dw = maxX - minX + 1, dh = maxY - minY + 1;
                if (minX == 0
                        || maxX == w - 1
                        || minY == 0
                        || maxY == h - 1
                        || dw < gap * .16f
                        || dh < gap * .16f
                        || dw > gap * .7f
                        || dh > gap * .7f
                        || dw > dh * 2
                        || dh > dw * 2
                        || area < gap * gap * .025f
                        || area > gap * gap * .32f
                        || area < dw * dh * .5f) continue;
                float x = left + (minX + maxX) * .5f, y = top + (minY + maxY) * .5f;
                if (Math.abs(y - (staff.top() + gap * 1.5f)) > gap * .25f) continue;
                boolean ownedByNote = false;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                    for (ScoreNoteEvent note : notes) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (note.measureIndex() == measure
                                && note.staffIndex() == staff.index()
                                && note.staffCount() == staff.count()) {
                            float nx =
                                    (region.left()
                                                    + note.positionInMeasure()
                                                            * (region.right() - region.left()))
                                            * width;
                            if (Math.abs(nx - x) < gap * .65f) {
                                ownedByNote = true;
                                break;
                            }
                        }
                    }
                }

                if (!ownedByNote)
                    FaintQuarterRestInk.add(
                            quarterBudget,
                            dots,
                            (quarterBudget == null || quarterBudget.allocate(1, 256)
                                    ? new InkDot(x, y)
                                    : null));
            }
        }

        FaintQuarterRestInk.sort(
                quarterBudget,
                dots,
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? java.util.Comparator.comparingDouble(InkDot::x)
                        : null));
        List<InkDot> accepted =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        float previous = restRight;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (InkDot dot : dots) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                float distance = dot.x() - previous;
                if (accepted.isEmpty()
                        ? distance < gap * .25f || distance > gap * 1.3f
                        : distance < gap * .4f || distance > gap * 1.1f) continue;
                FaintQuarterRestInk.add(quarterBudget, accepted, dot);
                previous = dot.x();
                if (accepted.size() == 2) break;
            }
        }

        return (quarterBudget == null
                        || quarterBudget.allocate(
                                1L + 4L * (accepted).size(), 128L + 32L * (accepted).size())
                ? List.copyOf(accepted)
                : null);
    }
}
