// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import java.util.Locale;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Evidence for local tempo text, attacks, and restoration rails. */
final class PrintedTempoExpressionEvidence {
    private PrintedTempoExpressionEvidence() {}

    static PlayingTechniqueDetector.Word localizedRehearsalTempo(
            PlayingTechniqueDetector.Word line, byte[] gray, int width, int height) {
        if (gray == null || gray.length != (long) width * height) return null;
        int left = Math.round(line.left() * width), right = Math.round(line.right() * width);
        int top = Math.round(line.top() * height), bottom = Math.round(line.bottom() * height);
        if (left < 0 || right > width || top < 0 || bottom > height || right <= left || bottom <= top)
            return null;
        int glyphHeight = bottom - top;
        int requiredGap = Math.max(5, (int) Math.ceil(glyphHeight * .08));
        int rightOfInitial = -1, emptyFrom = -1;
        boolean hasInk = false;
        for (int x = left; x < right && x - left <= glyphHeight * 4; x++) {
            boolean ink = false;
            for (int y = top; y < bottom && !ink; y++) ink = (gray[y * width + x] & 255) < 160;
            if (!ink) {
                if (hasInk && emptyFrom < 0) emptyFrom = x;
                continue;
            }
            if (emptyFrom >= 0 && x - emptyFrom >= requiredGap) {
                if (rightOfInitial < 0) {
                    if (emptyFrom - left > glyphHeight * 1.1f || x - emptyFrom < requiredGap * 2)
                        return null;
                    rightOfInitial = x;
                } else {
                    if (emptyFrom - rightOfInitial < glyphHeight * .65f) return null;
                    return new PlayingTechniqueDetector.Word(line.text(), rightOfInitial / (float) width,
                            line.top(), emptyFrom / (float) width, line.bottom(), line.admission());
                }
            }
            hasInk = true;
            emptyFrom = -1;
        }
        return null;
    }

    static boolean clippedLentoInVerse(
            PlayingTechniqueDetector.Word word, List<PlayingTechniqueDetector.Word> words) {
        if (!word.text().strip().equalsIgnoreCase("lento")) return false;
        for (var line : words) {
            if (line.left() + .006f >= word.left() || line.right() <= word.right()
                    || ExpressiveDirectionText.sectionalTempoCaption(line.text()) != null) continue;
            float overlap = Math.min(line.bottom(), word.bottom()) - Math.max(line.top(), word.top());
            if (overlap < (word.bottom() - word.top()) * .6f) continue;
            // A second crop can read the leading V in a verse's "vento" as an L or I.
            if (line.text().strip().toLowerCase(Locale.ROOT).matches(
                    ".*[ ](?:lento|iento|vento)[ ].*")) return true;
        }
        return false;
    }

    static boolean startsSystem(ScorePageInterpretation score, int index) {
        if (index == 0) return true;
        var bar = score.measures().get(index);
        var previous = score.measures().get(index - 1);
        return bar.top() > (previous.top() + previous.bottom()) * .5f;
    }

    static boolean nearFirstWrittenColumn(
            ScorePageInterpretation score, int measure, float x, int width, float gap) {
        var bar = score.measures().get(measure);
        float position = Float.POSITIVE_INFINITY;
        for (var note : score.notes())
            if (note.measureIndex() == measure) position = Math.min(position, note.positionInMeasure());
        for (var rest : score.rests())
            if (rest.measureIndex() == measure) position = Math.min(position, rest.positionInMeasure());
        float first = (bar.left() + position * (bar.right() - bar.left())) * width;
        return Math.abs(x - first) <= gap * 1.25f;
    }

    static boolean coveredTempoWord(
            PlayingTechniqueDetector.Word word, List<PlayingTechniqueDetector.Word> words) {
        String qualified = switch (word.text().strip().toLowerCase(Locale.ROOT)) {
            case "slower" -> "slightly slower";
            case "adagio" -> "molto adagio";
            default -> "";
        };
        if (qualified.isEmpty()) return false;
        for (var other : words) {
            if (!other.text().strip().replaceFirst("[.!]$", "").equalsIgnoreCase(qualified)
                    || other.left() >= word.left() || other.right() + .002f < word.right()) continue;
            float overlap = Math.min(word.bottom(), other.bottom()) - Math.max(word.top(), other.top());
            if (overlap >= (word.bottom() - word.top()) * .6f) return true;
        }
        return false;
    }

    /** A uniquely aligned sounding column can realize the tempo shared with a silent staff. */
    static ScoreNoteEvent alignedTempoAttack(ScorePageInterpretation score, ScoreRestEvent rest) {
        if (rest.staffCount() < 2 || rest.isFullMeasure()) return null;
        ScoreNoteEvent selected = null;
        for (var note : score.notes()) {
            if (note.measureIndex() != rest.measureIndex() || note.staffCount() != rest.staffCount()
                    || note.staffIndex() == rest.staffIndex() || note.crossStaffBeam()
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || Math.abs(note.positionInMeasure() - rest.positionInMeasure()) > .008f) continue;
            if (selected != null && (selected.staffIndex() != note.staffIndex()
                    || Math.abs(selected.positionInMeasure() - note.positionInMeasure()) > .003f)) return null;
            selected = note;
        }
        return selected;
    }

    static boolean localTempoNote(
            ScorePageInterpretation score, ScoreNoteEvent note, PlayingTechniqueDetector.Staff staff,
            PlayingTechniqueDetector.Word word, int width, int height) {
        if (note == null || staff == null) return false;
        var measure = score.measures().get(note.measureIndex());
        float column = measure.left() + note.positionInMeasure() * (measure.right() - measure.left());
        float vertical = staff.top() - word.bottom() * height;
        return vertical >= -staff.gap() * .3f && vertical <= staff.gap() * 2.5f
                && Math.abs(column - word.left()) * width <= staff.gap() * .85f;
    }

    static boolean restorationRails(
            List<RawStaffLineDetector.StaffLines> rows, PlayingTechniqueDetector.Staff staff,
            byte[] gray, int width, int height, float x) {
        float gap = staff.gap();
        int left = Math.max(0, Math.round(x - gap)), right = Math.min(width - 1, Math.round(x + gap));
        if (right - left < 4) return false;
        for (var row : rows) {
            if (Math.abs(row.bottom() - staff.bottom()) > gap * .6f
                    || Math.abs(row.gap() - gap) > gap * .15f) continue;
            int supported = 0;
            for (int y : row.rows()) {
                if (y <= 0 || y + 1 >= height) continue;
                int ink = 0;
                for (int col = left; col <= right; col++)
                    if ((gray[(y - 1) * width + col] & 255) <= 175
                            || (gray[y * width + col] & 255) <= 175
                            || (gray[(y + 1) * width + col] & 255) <= 175) ink++;
                if (ink * 2 >= right - left + 1) supported++;
            }
            if (supported >= 4) return true;
        }
        return false;
    }
}
