// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Bounded word-interior fallback; both positions must independently prove the same five rails. */
final class PrintedDirectionWordStaff {
    static PlayingTechniqueDetector.Staff preferLedgerAttack(
            PlayingTechniqueDetector.Staff current, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, byte[] gray,
            int width, int height, PlayingTechniqueDetector.Word word) {
        float top = word.top() * height, bottom = word.bottom() * height;
        if (current.count() != 1 || top < current.bottom() || word.left() >= word.right()) return current;
        PlayingTechniqueDetector.Staff preferred = null;
        for (var staff : staffs) {
            float gap = staff.gap(), clearance = staff.top() - bottom;
            if (staff.count() != 1 || clearance < gap || clearance > gap * 4.5f) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            for (var note : notes) {
                if (note.staffCount() != 1 || note.crossStaffBeam()
                        || note.measureIndex() < 0 || note.measureIndex() >= measures.size()
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
                var bar = measures.get(note.measureIndex());
                if (center < bar.top() || center > bar.bottom()) continue;
                float y = note.pageY() * height;
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                if (x < word.left() * width || x > word.right() * width
                        || y - bottom < gap * .2f || y - bottom > gap * 2.1f
                        || y > staff.top() - gap * .7f) continue;
                var rails = PrintedDirectionStaff.local(staff, measures, notes, gray, width, height, x);
                if (rails == null || Math.abs(rails.bottom() - staff.bottom()) > gap * .7f) continue;
                if (preferred != null && Math.abs(preferred.bottom() - rails.bottom()) > gap * .7f)
                    return current;
                preferred = rails;
            }
        }
        return preferred == null ? current : preferred;
    }

    static PlayingTechniqueDetector.Staff find(
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height,
            PlayingTechniqueDetector.Word word) {
        float left = word.left() * width, right = word.right() * width;
        if (!Float.isFinite(left) || !Float.isFinite(right) || right <= left) return null;
        var center =
                PrintedDirectionStaff.at(
                        staffs,
                        measures,
                        notes,
                        gray,
                        width,
                        height,
                        (left + right) * .5f,
                        word.top() * height,
                        word.bottom() * height);
        if (center == null || right - left > center.gap() * 6 || right - left < center.gap() * .5f)
            return null;
        var edge =
                PrintedDirectionStaff.at(
                        staffs,
                        measures,
                        notes,
                        gray,
                        width,
                        height,
                        right,
                        word.top() * height,
                        word.bottom() * height);
        if (edge == null
                || center.index() != edge.index()
                || center.count() != edge.count()
                || Math.abs(center.bottom() - edge.bottom()) > center.gap() * .2f
                || Math.abs(center.gap() - edge.gap()) > center.gap() * .08f) return null;
        return center;
    }

    /** A high gradual tempo marking can share the baseline of a proved restoration. */
    static PlayingTechniqueDetector.Staff nearRestoration(
            List<PlayingTechniqueDetector.Word> words, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, List<ScoreNoteEvent> notes, byte[] gray,
            int width, int height, PlayingTechniqueDetector.Word word) {
        float left = word.left() * width, right = word.right() * width;
        float top = word.top() * height, bottom = word.bottom() * height;
        if (left >= right || top >= bottom) return null;
        PlayingTechniqueDetector.Staff result = null;
        PlayingTechniqueDetector.Word restoration = null;
        for (var next : words) {
            if (next.left() <= word.right() || next.left() - word.right() > .45f
                    || ExpressiveDirectionText.parse(next.text()).stream()
                            .noneMatch(direction -> direction.kind() == ScoreExpressiveEvent.Kind.A_TEMPO)) continue;
            var staff = PrintedDirectionStaff.at(staffs, measures, notes, gray, width, height,
                    next.left() * width, next.top() * height, next.bottom() * height);
            if (staff == null)
                staff = nearTempoWord(staffs, measures, notes, gray, width, height, next);
            if (staff == null || staff.count() != 1 || right - left > staff.gap() * 6
                    || Math.abs(next.bottom() * height - bottom) > staff.gap() * .45f
                    || Math.abs(next.top() * height - top) > staff.gap() * .75f
                    || staff.top() - bottom <= staff.gap() * 4.5f
                    || staff.top() - bottom > staff.gap() * 8f) continue;
            var first = PrintedDirectionStaff.local(staff, measures, notes, gray, width, height, left);
            var second = PrintedDirectionStaff.local(staff, measures, notes, gray, width, height,
                    left + (right - left) * .875f);
            if (first == null || second == null
                    || Math.abs(first.bottom() - second.bottom()) > staff.gap() * .4f) continue;
            if (restoration != null) {
                float overlap = Math.min(restoration.right(), next.right()) - Math.max(restoration.left(), next.left());
                float shorter = Math.min(restoration.right() - restoration.left(), next.right() - next.left());
                if (overlap < shorter * .6f || Math.abs(result.bottom() - first.bottom()) > staff.gap() * .4f)
                    return null;
            }
            restoration = next;
            result = first;
        }
        return result;
    }

    /** A short tempo instruction can straddle an interruption in the staff scan. */
    static PlayingTechniqueDetector.Staff nearTempoWord(
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            byte[] gray,
            int width,
            int height,
            PlayingTechniqueDetector.Word word) {
        float left = word.left() * width, span = (word.right() - word.left()) * width;
        if (!Float.isFinite(left) || !Float.isFinite(span) || span <= 0) return null;
        float top = word.top() * height, bottom = word.bottom() * height;
        PlayingTechniqueDetector.Staff proof = null;
        float firstX = 0;
        boolean corroborated = false;
        for (float offset : new float[] {.5f, .625f, .125f, .875f, 1, -.5f, -.75f}) {
            float x = left + span * offset;
            var owner = PrintedDirectionStaff.at(
                    staffs, measures, notes, gray, width, height, x, top, bottom);
            if (owner == null || span > owner.gap() * 8 || span < owner.gap() * .5f
                    || bottom > owner.top() - owner.gap() * .25f) continue;
            if (proof == null) {
                proof = owner;
                firstX = x;
                continue;
            }
            if (proof.index() != owner.index() || proof.count() != owner.count()
                    || Math.abs(proof.bottom() - owner.bottom()) > proof.gap() * .35f
                    || Math.abs(proof.gap() - owner.gap()) > proof.gap() * .08f) return null;
            if (Math.abs(x - firstX) >= proof.gap() * .5f) corroborated = true;
        }
        return corroborated ? proof : null;
    }
}
