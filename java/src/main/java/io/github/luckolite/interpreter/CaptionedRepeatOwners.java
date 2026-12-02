// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/** Ownership of a play-count caption by an otherwise unrecognized, paired repeat row. */
final class CaptionedRepeatOwners {
    record Repeat(PrintedRepeatGlyphs.Mark start, PrintedRepeatGlyphs.Mark end,
            PlayingTechniqueDetector.Word caption, float staffCenter, float gap) {}
    record OpeningBox(int left, int top, int right, int bottom) {}

    private CaptionedRepeatOwners() {}

    static OpeningBox openingBox(byte[] original, int width, int height, List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs, List<PrintedRepeatGlyphs.Mark> recognized) {
        OpeningBox selected = null;
        for (var staff : staffs) {
            float gap = staff.gap();
            if (staff.index() != 0 || staff.count() != 1 || gap < 5 || gap > 40) continue;
            float staffCenter = (staff.top() + staff.bottom()) * .5f;
            float center = staffCenter / height;
            int first = 0;
            while (first < Math.min(2, measures.size()) && !contains(measures.get(first), center)) first++;
            if (first == Math.min(2, measures.size())) continue;
            int last = first;
            while (last + 1 < measures.size() && contains(measures.get(last + 1), center)
                    && measures.get(last).right() <= measures.get(last + 1).left()) last++;
            if (last == first || last + 1 < measures.size() && contains(measures.get(last + 1), center))
                continue;
            var repeat = marks(original, width, height, measures, staff, staffCenter, first, last, null,
                    recognized);
            if (repeat == null) continue;
            if (selected != null) return null;
            float close = repeat.end().x() * width;
            int left = Math.max(Math.round(measures.get(last).left() * width), Math.round(close - gap * 16));
            int right = Math.min(width, Math.round(close - gap * 2.1f));
            int top = Math.max(0, Math.round(staff.top() - gap * 3.95f));
            int bottom = Math.min(height, Math.round(staff.top() + gap * .23f));
            if (right - left >= gap * 5 && bottom - top >= gap * 2)
                selected = new OpeningBox(left, top, right, bottom);
        }
        return selected;
    }

    static List<Repeat> prove(byte[] original, int width, int height, List<MeasureRegion> measures,
            List<PlayingTechniqueDetector.Staff> staffs, PlayingTechniqueDetector.Word caption,
            List<PrintedRepeatGlyphs.Mark> recognized) {
        if (width <= 0 || height <= 0 || caption.left() < 0 || caption.right() > 1
                || caption.top() < 0 || caption.bottom() > 1 || caption.left() >= caption.right()
                || caption.top() >= caption.bottom())
            return List.of();
        float captionCenter = (caption.left() + caption.right()) * .5f;
        var found = new ArrayList<Repeat>();
        for (var staff : staffs) {
            if (staff.index() != 0 || staff.count() != 1 || staff.gap() < 5) continue;
            float above = (staff.top() - caption.bottom() * height) / staff.gap();
            if (above < -.55f || above > 3.5f) continue;
            float staffCenter = (staff.top() + staff.bottom()) * .5f;
            float center = staffCenter / height;
            for (int last = 0; last < measures.size(); last++) {
                var ending = measures.get(last);
                if (!contains(ending, center) || caption.left() < ending.left() || caption.right() > ending.right()
                        || captionCenter < (ending.left() + ending.right()) * .5f
                        || last + 1 < measures.size() && contains(measures.get(last + 1), center))
                    continue;
                int first = last;
                while (first > 0 && contains(measures.get(first - 1), center)
                        && measures.get(first - 1).right() <= measures.get(first).left())
                    first--;
                var repeat = marks(original, width, height, measures, staff, staffCenter, first, last,
                        caption, recognized);
                if (repeat == null || (repeat.end().x() - caption.right()) * width > 6 * staff.gap()
                        || repeat.end().x() < caption.right())
                    continue;
                found.add(repeat);
            }
        }
        return found.size() == 1 ? List.copyOf(found) : List.of();
    }

    private static Repeat marks(byte[] original, int width, int height, List<MeasureRegion> measures,
            PlayingTechniqueDetector.Staff staff, float staffCenter, int first, int last,
            PlayingTechniqueDetector.Word caption, List<PrintedRepeatGlyphs.Mark> recognized) {
        int boundary = last + 1;
        if (recognized.stream().anyMatch(mark -> mark.boundary() >= first && mark.boundary() <= boundary))
            return null;
        var opening = measures.get(first);
        var ending = measures.get(last);
        var openingEdge = CaptionedRepeatEdge.find(original, width, height,
                opening.left() * width, staffCenter, staff.gap(), false);
        if (openingEdge == null) return null;
        float closingCenter = staffCenter + (ending.top() + ending.bottom() - opening.top() - opening.bottom())
                * height * .5f;
        var closingEdge = CaptionedRepeatEdge.find(original, width, height,
                ending.right() * width, closingCenter, staff.gap(), true);
        if (closingEdge == null || closingEdge.x() <= openingEdge.x()) return null;
        return new Repeat(new PrintedRepeatGlyphs.Mark(first, false, openingEdge.x(), staff.index(), staff.count()),
                new PrintedRepeatGlyphs.Mark(boundary, true, closingEdge.x(), staff.index(), staff.count()),
                caption, openingEdge.staffCenter(), staff.gap());
    }

    private static boolean contains(MeasureRegion bar, float center) {
        return bar.top() <= center && center <= bar.bottom();
    }
}
