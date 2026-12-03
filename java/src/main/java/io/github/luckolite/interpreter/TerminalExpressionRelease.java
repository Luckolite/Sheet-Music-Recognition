// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Proves which printed note or rest owns a terminal expression. */
final class TerminalExpressionRelease {
    private TerminalExpressionRelease() {}

    /** Semantic rest detection may claim the first slash of a proved caesura. */
    static ScorePageInterpretation removeCaesuraRestAliases(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> symbols) {
        List<ScoreRestEvent> cleaned = null;
        for (var symbol : symbols) {
            if (!symbol.text().equals("caesura")) continue;
            ScoreRestEvent owned = null;
            for (var rest : score.rests()) {
                if (rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != .5
                        || rest.measureIndex() < 0 || rest.measureIndex() >= score.measures().size()
                        || rest.pageHeight() <= 0) continue;
                var measure = score.measures().get(rest.measureIndex());
                float x = measure.left() + rest.positionInMeasure() * (measure.right() - measure.left());
                if (!(x > symbol.left() && x < symbol.right()
                        && rest.pageY() > symbol.top() && rest.pageY() < symbol.bottom())) continue;
                float overlap = Math.min(rest.pageY() + rest.pageHeight() * .5f, symbol.bottom())
                        - Math.max(rest.pageY() - rest.pageHeight() * .5f, symbol.top());
                if (!(overlap >= rest.pageHeight() * .7f)) continue;
                if (owned != null) {
                    owned = null;
                    break;
                }
                owned = rest;
            }
            if (owned == null) continue;
            if (cleaned == null) cleaned = new ArrayList<>(score.rests());
            cleaned.remove(owned);
        }
        return cleaned == null ? score : score.withRests(List.copyOf(cleaned));
    }

    static int terminalMetricBoundary(
            List<MeasureRegion> measures,
            PlayingTechniqueDetector.Staff staff,
            PlayingTechniqueDetector.Word word,
            int width,
            int height) {
        float center = (staff.top() + staff.bottom()) * .5f / height;
        float margin = staff.gap() / height;
        int last = -1;
        for (int i = 0; i < measures.size(); i++) {
            var bar = measures.get(i);
            if (center < bar.top() - margin || center > bar.bottom() + margin) continue;
            if (last < 0 || bar.right() >= measures.get(last).right()) last = i;
        }
        if (last < 0 || word.bottom() * height >= staff.top()) return -1;
        float edge = measures.get(last).right();
        return word.left() < edge && edge < word.right() ? last + 1 : -1;
    }

    /** A raster-proved isolated release sign belongs to its containing written measure. */
    static ScoreNoteEvent terminalReleaseNote(
            ScorePageInterpretation score,
            PlayingTechniqueDetector.Staff staff,
            int width,
            int height,
            PlayingTechniqueDetector.Word word) {
        if (width <= 0
                || height <= 0
                || !Float.isFinite(staff.top())
                || !Float.isFinite(staff.bottom())
                || !Float.isFinite(staff.gap())
                || staff.gap() <= 0
                || staff.top() >= staff.bottom()
                || staff.top() < 0
                || staff.bottom() > height
                || staff.count() <= 0
                || staff.index() < 0
                || staff.index() >= staff.count()
                || !Float.isFinite(word.left())
                || !Float.isFinite(word.right())
                || !Float.isFinite(word.top())
                || !Float.isFinite(word.bottom())
                || word.left() < 0
                || word.right() > 1
                || word.left() >= word.right()
                || word.top() < 0
                || word.bottom() > 1
                || word.top() >= word.bottom()) return null;
        float center = (staff.top() + staff.bottom()) * .5f / height;
        float margin = staff.gap() / height;
        if (!Float.isFinite(center) || !Float.isFinite(margin)) return null;
        int measure = -1;
        for (int i = 0; i < score.measures().size(); i++) {
            var region = score.measures().get(i);
            if (!Float.isFinite(region.left())
                    || !Float.isFinite(region.right())
                    || !Float.isFinite(region.top())
                    || !Float.isFinite(region.bottom())
                    || region.left() < 0
                    || region.right() > 1
                    || region.left() >= region.right()
                    || region.top() < 0
                    || region.bottom() > 1
                    || region.top() >= region.bottom()) return null;
            if (center < region.top() - margin
                    || center > region.bottom() + margin
                    || word.left() < region.left()
                    || word.right() > region.right()) continue;
            if (measure >= 0) return null;
            measure = i;
        }
        if (measure < 0) return null;
        var region = score.measures().get(measure);
        ScoreNoteEvent terminal = null;
        for (var note : score.notes()) {
            if (note.measureIndex() != measure) continue;
            if (note.crossStaffBeam()
                    || note.staffCount() != staff.count()
                    || note.staffIndex() < 0
                    || note.staffIndex() >= staff.count()) return null;
            if (note.staffIndex() != staff.index()) continue;
            float position = note.positionInMeasure();
            if (!Float.isFinite(position)
                    || position < 0
                    || position > 1
                    || !Float.isFinite(note.pageY())
                    || note.pageY() < 0
                    || note.pageY() > 1) return null;
            float nx = (region.left() + position * (region.right() - region.left())) * width;
            // Every column in this lane must precede the glyph, not just a favorable note.
            if (!Float.isFinite(nx) || nx >= word.left() * width) return null;
            if (terminal == null || position > terminal.positionInMeasure()) terminal = note;
        }
        if (terminal == null) return null;
        // Use the resolver's existing column tolerance; all notes it will select
        // must be pitched. Its unchanged common-onset/common-release proof follows.
        for (var note : score.notes())
            if (note.measureIndex() == measure
                    && note.staffIndex() == staff.index()
                    && note.staffCount() == staff.count()
                    && Math.abs(note.positionInMeasure() - terminal.positionInMeasure()) <= .018f
                    && note.kind() != ScoreNoteEvent.Kind.PITCHED) return null;
        for (var rest : score.rests()) {
            if (rest.measureIndex() != measure) continue;
            if (rest.staffCount() != staff.count()
                    || rest.staffIndex() < 0
                    || rest.staffIndex() >= staff.count()) return null;
            if (rest.staffIndex() != staff.index()) continue;
            if (!Float.isFinite(rest.positionInMeasure())
                    || rest.positionInMeasure() < 0
                    || rest.positionInMeasure() > 1
                    || !Float.isFinite(rest.pageY())
                    || rest.pageY() < 0
                    || rest.pageY() > 1
                    || !Double.isFinite(rest.durationBeats())
                    || rest.durationBeats() <= 0
                    || rest.kind() == ScoreRestEvent.Kind.FULL_MEASURE
                    || rest.positionInMeasure() >= terminal.positionInMeasure()
                    || Math.abs(rest.positionInMeasure() - terminal.positionInMeasure()) <= .018f)
                return null;
        }
        return terminal;
    }

    /** A literal terminal rest is an explicit silent owner; no rest is inferred from a note. */
    static ScoreRestEvent terminalReleaseRest(
            ScorePageInterpretation score,
            PlayingTechniqueDetector.Staff staff,
            int width,
            int height,
            PlayingTechniqueDetector.Word word) {
        if (width <= 0
                || height <= 0
                || !Float.isFinite(staff.top())
                || !Float.isFinite(staff.bottom())
                || !Float.isFinite(staff.gap())
                || staff.gap() <= 0
                || staff.top() >= staff.bottom()
                || staff.top() < 0
                || staff.bottom() > height
                || staff.count() <= 0
                || staff.index() < 0
                || staff.index() >= staff.count()
                || !Float.isFinite(word.left())
                || !Float.isFinite(word.right())
                || !Float.isFinite(word.top())
                || !Float.isFinite(word.bottom())
                || word.left() < 0
                || word.right() > 1
                || word.left() >= word.right()
                || word.top() < 0
                || word.bottom() > 1
                || word.top() >= word.bottom()) return null;
        float center = (staff.top() + staff.bottom()) * .5f / height;
        float margin = staff.gap() / height;
        if (!Float.isFinite(center) || !Float.isFinite(margin)) return null;
        int measure = -1;
        for (int i = 0; i < score.measures().size(); i++) {
            var region = score.measures().get(i);
            if (!Float.isFinite(region.left())
                    || !Float.isFinite(region.right())
                    || !Float.isFinite(region.top())
                    || !Float.isFinite(region.bottom())
                    || region.left() < 0
                    || region.right() > 1
                    || region.left() >= region.right()
                    || region.top() < 0
                    || region.bottom() > 1
                    || region.top() >= region.bottom()) return null;
            if (center < region.top() - margin
                    || center > region.bottom() + margin
                    || word.left() < region.left()
                    || word.right() > region.right()) continue;
            if (measure >= 0) return null;
            measure = i;
        }
        if (measure < 0) return null;
        var region = score.measures().get(measure);
        ScoreRestEvent terminal = null;
        for (var rest : score.rests()) {
            if (rest.measureIndex() != measure) continue;
            if (rest.staffCount() != staff.count()
                    || rest.staffIndex() < 0
                    || rest.staffIndex() >= staff.count()) return null;
            if (rest.staffIndex() != staff.index()) continue;
            float position = rest.positionInMeasure();
            if (!Float.isFinite(position)
                    || position < 0
                    || position > 1
                    || !Float.isFinite(rest.pageY())
                    || rest.pageY() < 0
                    || rest.pageY() > 1
                    || Math.abs(rest.pageY() * height - (staff.top() + staff.bottom()) * .5f)
                            > staff.gap() * 2.5f
                    || !Float.isFinite(rest.pageHeight())
                    || rest.pageHeight() <= 0
                    || rest.pageHeight() > 1
                    || !Double.isFinite(rest.durationBeats())
                    || rest.durationBeats() <= 0
                    || rest.isFullMeasure()) return null;
            float rx = (region.left() + position * (region.right() - region.left())) * width;
            if (!Float.isFinite(rx) || rx >= word.left() * width) return null;
            if (terminal == null || position > terminal.positionInMeasure()) terminal = rest;
        }
        if (terminal == null) return null;
        int owners = 0;
        for (var rest : score.rests())
            if (rest.measureIndex() == measure
                    && rest.staffIndex() == staff.index()
                    && rest.staffCount() == staff.count()
                    && Math.abs(rest.positionInMeasure() - terminal.positionInMeasure()) <= .018f)
                owners++;
        if (owners != 1) return null;
        for (var note : score.notes()) {
            if (note.measureIndex() != measure) continue;
            if (note.crossStaffBeam()
                    || note.staffCount() != staff.count()
                    || note.staffIndex() < 0
                    || note.staffIndex() >= staff.count()) return null;
            if (note.staffIndex() != staff.index()) continue;
            float position = note.positionInMeasure();
            if (!Float.isFinite(position)
                    || position < 0
                    || position > 1
                    || !Float.isFinite(note.pageY())
                    || note.pageY() < 0
                    || note.pageY() > 1
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || position >= terminal.positionInMeasure()
                    || Math.abs(position - terminal.positionInMeasure()) <= .018f) return null;
        }
        return terminal;
    }
}
