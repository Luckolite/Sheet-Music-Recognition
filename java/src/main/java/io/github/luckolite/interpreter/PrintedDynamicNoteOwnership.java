// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** A beamed note head inside a purported letter box is independent notation evidence. */
final class PrintedDynamicNoteOwnership {
    private PrintedDynamicNoteOwnership() {}

    static boolean containsBeamedHead(
            PlayingTechniqueDetector.Word word,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        if (word.right() <= word.left() || word.bottom() <= word.top()) return false;
        for (var note : notes) {
            if (note.beamCount() <= 0
                    || note.measureIndex() < 0
                    || note.measureIndex() >= measures.size()) continue;
            var measure = measures.get(note.measureIndex());
            float x =
                    measure.left() + (measure.right() - measure.left()) * note.positionInMeasure();
            if (x >= word.left()
                    && x <= word.right()
                    && note.pageY() >= word.top()
                    && note.pageY() <= word.bottom()) return true;
        }
        return false;
    }

    /** A printed mordent already owned by a note cannot double as a dynamic. */
    static boolean containsOwnedMordent(
            PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height) {
        return containsOwnedMordent(word, staffs, measures, notes, gray, width, height, null);
    }

    static boolean containsOwnedMordent(
            PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height,
            byte[] original) {
        if (!word.text().trim().equalsIgnoreCase("m")
                || gray == null
                || width < 1
                || height < 1
                || gray.length != (long) width * height
                || !Float.isFinite(word.left() + word.top() + word.right() + word.bottom())
                || word.left() < 0
                || word.top() < 0
                || word.right() > 1
                || word.bottom() > 1
                || word.right() <= word.left()
                || word.bottom() <= word.top()) return false;
        int left = Math.round(word.left() * width),
                right = Math.round(word.right() * width),
                top = Math.round(word.top() * height),
                bottom = Math.round(word.bottom() * height);
        var wordBounds = new PortableNoteOrnaments.Bounds(left, top, right, bottom);
        var ink = inkBounds(gray, width, wordBounds, 180);
        if (ink == null) return false;
        boolean shortContour = MordentContour.matches(gray, width, wordBounds)
                || MordentContour.matches(gray, width, ink);
        boolean longContour = original != null && original != gray && original.length == gray.length
                && MordentContour.longMatches(gray, width, inkBounds(gray, width, wordBounds, 165));
        if (!shortContour && !longContour)
            return false;
        for (var note : notes) {
            if (NoteOrnament.type(note.articulations()) != NoteOrnament.MORDENT
                    || note.measureIndex() < 0
                    || note.measureIndex() >= measures.size()) continue;
            boolean longMordent = NoteOrnament.longMordent(note.articulations());
            if (!shortContour && !(longMordent && longContour)) continue;
            var measure = measures.get(note.measureIndex());
            float x =
                    (measure.left() + (measure.right() - measure.left()) * note.positionInMeasure())
                            * width;
            if (x < ink.left || x >= ink.right) continue;
            for (var staff : staffs) {
                if (staff.index() != note.staffIndex()
                        || !Float.isFinite(staff.gap())
                        || staff.gap() <= 0) continue;
                float gap = staff.gap(), dy = (note.pageY() * height - (ink.top + ink.bottom) * .5f) / gap;
                if (ink.bottom <= staff.top() + gap * .1f
                        && ink.bottom >= staff.top() - gap * 5.5f
                        && dy >= .65f
                        && dy <= 10
                        && note.pageY() * height >= staff.top() - gap * 2.5f
                        && note.pageY() * height <= staff.bottom() + gap * 2.5f
                        && (shortContour || originalLongContour(original, width, height, wordBounds, gap)))
                    return true;
            }
        }
        return false;
    }

    private static PortableNoteOrnaments.Bounds inkBounds(
            byte[] gray, int width, PortableNoteOrnaments.Bounds box, int threshold) {
        int left = box.right, right = box.left, top = box.bottom, bottom = box.top;
        for (int y = box.top; y < box.bottom; y++)
            for (int x = box.left; x < box.right; x++)
                if ((gray[y * width + x] & 255) < threshold) {
                    left = Math.min(left, x);
                    right = Math.max(right, x + 1);
                    top = Math.min(top, y);
                    bottom = Math.max(bottom, y + 1);
                }
        return left < right && top < bottom
                ? new PortableNoteOrnaments.Bounds(left, top, right, bottom) : null;
    }

    private static boolean originalLongContour(
            byte[] original, int width, int height, PortableNoteOrnaments.Bounds box, float gap) {
        if (box.width() > gap * 4 || box.height() > gap * 2.5f) return false;
        int pad = Math.round(gap * .6f);
        int left = Math.max(0, box.left - pad), top = Math.max(0, box.top - pad);
        int right = Math.min(width, box.right + pad), bottom = Math.min(height, box.bottom + pad);
        int cropWidth = right - left, cropHeight = bottom - top;
        byte[] crop = new byte[cropWidth * cropHeight];
        for (int y = 0; y < cropHeight; y++)
            System.arraycopy(original, (top + y) * width + left, crop, y * cropWidth, cropWidth);
        var normalized = RestPaperTone.normalizeOrdinaryRestInk(crop, cropWidth, cropHeight, gap);
        var word = new PortableNoteOrnaments.Bounds(
                box.left - left, box.top - top, box.right - left, box.bottom - top);
        return MordentContour.longMatches(normalized, cropWidth, inkBounds(normalized, cropWidth, word, 165));
    }
}
