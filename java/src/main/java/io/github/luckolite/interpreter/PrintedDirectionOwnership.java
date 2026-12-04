// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.ScoreExpressionDetector.CodaCharacter;
import io.github.luckolite.interpreter.ScoreExpressionDetector.HighVibratoOwner;
import java.util.List;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Binds a printed expression or character direction to its staff and written attack. */
final class PrintedDirectionOwnership {
    private PrintedDirectionOwnership() {}

    /** A complete character caption above the unique opening attack of a real measure. */
    static ScoreNoteEvent intensityOwner(
            ScorePageInterpretation score, PlayingTechniqueDetector.Word word,
            PlayingTechniqueDetector.Staff staff, byte[] gray, int width, int height) {
        if (staff == null || gray == null) return null;
        float gap = staff.gap(), left = word.left() * width;
        float clearance = staff.top() - word.bottom() * height;
        float tall = (word.bottom() - word.top()) * height;
        if (gap < 6 || clearance < 0 || clearance > gap * 4
                || tall < gap * .9f || tall > gap * 3.8f
                || !ScoreDynamicsDetector.containsInk(word, gray, width, height)) return null;
        float staffCenter = (staff.top() + staff.bottom()) * .5f / height;
        ScoreNoteEvent owner = null;
        for (int m = 0; m < score.measures().size(); m++) {
            var bar = score.measures().get(m);
            float inset = left - bar.left() * width;
            if (staffCenter < bar.top() || staffCenter > bar.bottom()
                    || inset < -gap * 1.35f || inset > gap * 2) continue;
            ScoreNoteEvent first = null;
            for (var n : score.notes())
                if (n.measureIndex() == m && n.staffIndex() == staff.index()
                        && n.staffCount() == staff.count() && !n.crossStaffBeam()
                        && (n.articulations() & NoteOrnament.GRACE) == 0
                        && (first == null || n.positionInMeasure() < first.positionInMeasure()))
                    first = n;
            if (first == null) continue;
            float head = (bar.left() + first.positionInMeasure() * (bar.right() - bar.left())) * width;
            if (head < left || head - left > gap * 3.3f || head > word.right() * width) continue;
            if (owner != null) return null;
            owner = first;
        }
        return owner;
    }

    /** A merged navigation OCR line can also contain a separate incoming character caption. */
    static CodaCharacter codaCharacterCaption(
            ScorePageInterpretation score, PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        if (gray == null || !word.text().strip().matches(
                "(?i)d[.]?\\s*s[.]?\\s+al\\s+coda\\s+with\\s+power[!]"))
            return null;
        CodaCharacter found = null;
        for (var direction : score.playbackDirections()) {
            int m = direction.measureBoundary();
            if (direction.kind() != ScorePlaybackDirection.Kind.CODA
                    || m <= 0 || m >= score.measures().size()
                    || score.playbackDirections().stream().noneMatch(d ->
                            d.measureBoundary() == m
                                    && d.kind() == ScorePlaybackDirection.Kind.DAL_SEGNO_AL_CODA))
                continue;
            var bar = score.measures().get(m);
            if (bar.left() <= word.left() || bar.left() >= word.right()) continue;
            for (var staff : staffs) {
                float center = (staff.top() + staff.bottom()) * .5f / height;
                if (center < bar.top() || center > bar.bottom()
                        || word.top() * height > staff.top() - staff.gap()
                        || word.bottom() * height > staff.top() + staff.gap() * 1.6f) continue;
                float left = bar.left() + staff.gap() * 1.6f / width;
                float top = Math.max(word.top(), (staff.top() - staff.gap() * 4.1f) / height);
                float bottom = Math.min(word.bottom(), (staff.top() - staff.gap() * .8f) / height);
                if (left >= word.right() || bottom <= top) continue;
                var suffix = new PlayingTechniqueDetector.Word(
                        "with power!", left, top, word.right(), bottom);
                if (!ScoreDynamicsDetector.containsInk(suffix, gray, width, height)) continue;
                if (found != null) return null;
                found = new CodaCharacter(suffix, staff);
            }
        }
        return found;
    }

    static HighVibratoOwner highVibratoOwner(
            ScorePageInterpretation score, PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        if (gray == null || !ScoreDynamicsDetector.containsInk(word, gray, width, height)) return null;
        HighVibratoOwner owner = null;
        float left = word.left() * width, right = word.right() * width;
        for (var staff : staffs) {
            float gap = staff.gap();
            float center = (staff.top() + staff.bottom()) * .5f / height;
            var note = closestDirectionNote(score, staff, width, height, left, right);
            if (note == null || note.tiedFromPrevious() || note.crossStaffBeam()) continue;
            var bar = score.measures().get(note.measureIndex());
            if (center < bar.top() || center > bar.bottom()) continue;
            float headX = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
            float headY = note.pageY() * height;
            float clearance = headY - word.bottom() * height;
            if (headX < left || headX > right || staff.top() - headY < gap * 2
                    || clearance < gap * .15f || clearance > gap * 1.35f) continue;
            if (owner != null) return null;
            owner = new HighVibratoOwner(note, staff);
        }
        return owner;
    }

    static boolean ownsStackedCharacter(
            ScorePageInterpretation score, PlayingTechniqueDetector.Word word,
            List<PlayingTechniqueDetector.Word> words, PlayingTechniqueDetector.Staff staff,
            ScoreNoteEvent owner, byte[] gray, int width, int height) {
        if (gray == null || word.bottom() * height >= staff.top()
                || !ScoreDynamicsDetector.containsInk(word, gray, width, height)) return false;
        PlayingTechniqueDetector.Word matched = null;
        for (var sibling : words) {
            if (!EnglishCharacterOcrContext.stackedSibling(sibling.text())
                    || sibling.top() <= word.top() || sibling.bottom() <= word.bottom()
                    || sibling.bottom() * height >= staff.top()
                    || Math.abs(sibling.top() - word.bottom()) * height > staff.gap()
                    || Math.abs(sibling.left() - word.left()) * width > staff.gap()
                    || !ScoreDynamicsDetector.containsInk(sibling, gray, width, height)) continue;
            float left = sibling.left() * width;
            var siblingOwner = closestDirectionNote(score, staff, width, height, left, left);
            if (siblingOwner == null)
                siblingOwner = closestDirectionNote(score, staff, width, height,
                        left, sibling.right() * width);
            if (!owner.equals(siblingOwner)) continue;
            // Native intake can report the same physical OCR line in two word lists.
            if (matched != null && !matched.equals(sibling)) return false;
            matched = sibling;
        }
        return matched != null;
    }

    /** A proved equation straddling the last barline in its system belongs to the next bar. */
    static int metricMeterOnset(
            ScorePageInterpretation score,
            PlayingTechniqueDetector.Staff staff,
            PlayingTechniqueDetector.Word equation, int width, int height) {
        float x = equation.left() * width, right = equation.right() * width;
        float center = (staff.top() + staff.bottom()) * .5f;
        float gap = staff.gap();
        if (equation.bottom() * height > staff.top() - gap * .35f) return -1;
        int selected = -1;
        for (var change : score.meterChanges()) {
            int index = change.measureIndex();
            if (index < 0 || index >= score.measures().size()) continue;
            var region = score.measures().get(index);
            if (center < region.top() * height - gap || center > region.bottom() * height + gap) continue;
            float left = region.left() * width;
            if (x < left - gap * 1.5f || x > left + gap * 4.5f || right < left
                    || right > region.right() * width + gap * .5f) continue;
            if (selected >= 0 && selected != index) return -1;
            selected = index;
        }
        return selected;
    }

    static ScoreNoteEvent closestDirectionNote(
            ScorePageInterpretation score,
            PlayingTechniqueDetector.Staff staff,
            int width,
            int height,
            float left,
            float right) {
        ScoreNoteEvent closest = null;
        float distance = Float.MAX_VALUE;
        for (var note : score.notes()) {
            if (note.staffIndex() != staff.index() || note.staffCount() != staff.count()) continue;
            var region = score.measures().get(note.measureIndex());
            float center = (staff.top() + staff.bottom()) * .5f / height;
            if (center < region.top() - staff.gap() / height
                    || center > region.bottom() + staff.gap() / height) continue;
            float nx =
                    (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                            * width;
            float d = Math.max(0, Math.max(left - nx, nx - right));
            if (d < distance && d <= staff.gap() * 3) {
                closest = note;
                distance = d;
            }
        }
        return closest;
    }
}
