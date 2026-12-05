// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Conservative detector for printed note-equals-number tempo marks. */
final class TempoChangeDetector {
    static final boolean PROVES_SPLIT_DECIMALS = PrintedTempoSpanPolicy.PROVES_SPLIT_DECIMALS;
    static final boolean CHECKS_LOW_RATE_TWICE = PrintedTempoSpanPolicy.CHECKS_LOW_RATE_TWICE;
    static final boolean ACCEPTS_ROOT_EQUALS = PrintedTempoSpanPolicy.ACCEPTS_ROOT_EQUALS;
    static final boolean SKIPS_EMPTY_TEMPO_SEARCH = PrintedTempoSpanPolicy.SKIPS_EMPTY_TEMPO_SEARCH;

    static final java.util.regex.Pattern ISOLATED_DIGITS =
            java.util.regex.Pattern.compile("([0-9]{2,3})[)\\]]?");
    static final java.util.regex.Pattern APPROXIMATE_EQUATION =
                java.util.regex.Pattern.compile(
                        "^[♩♪♫♬√J.•]?\\s*=\\s*(?:ca\\.?|c\\.|circa|~|\u2248)\\s*([0-9]{2,3})$",
                        java.util.regex.Pattern.CASE_INSENSITIVE);

    static final java.util.regex.Pattern DECIMAL_EQUATION =
            java.util.regex.Pattern.compile("^[Jj♩♪.]?\\s*=\\s*([0-9]{2,3})\\.([0-9]{1,17})$");
    static final java.util.regex.Pattern RANGE_EQUATION =
            java.util.regex.Pattern.compile("^[^=0-9]*=\\s*([0-9]{2,3})\\s*[-–—]\\s*([0-9]{2,3})\\s*[)\\]]?$");

    static final int MIN_HALF_NOTE_RATE = 20;

    private TempoChangeDetector() {}

    /** OCR may drop the note and equals sign while retaining a separate BPM numeral. */
    static List<MeasureNumberReconciler.NumberToken> withIsolatedDigits(
            List<MeasureNumberReconciler.NumberToken> tokens,
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray,
            int width,
            int height) {
        return TempoEquationDetection.withIsolatedDigits(tokens, words, gray, width, height);
    }

    /** Merged OCR still needs separate printed digits and a complete optical tempo equation. */
    static List<ScoreTempoChange> detect(
            List<MeasureNumberReconciler.NumberToken> tokens,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures) {
        return detectProved(tokens, gray, width, height, measures, java.util.Map.of(),
                java.util.Map.of(), new TempoDirectionGeometry(gray, width, height, measures));
    }

    static List<ScoreTempoChange> detectProved(
            List<MeasureNumberReconciler.NumberToken> tokens,
            byte[] gray, int width, int height, List<MeasureRegion> measures,
            java.util.Map<MeasureNumberReconciler.NumberToken, Integer> provedEquals,
            java.util.Map<MeasureNumberReconciler.NumberToken, Double> decimalRates,
            TempoDirectionGeometry geometry) {
        return TempoEquationDetection.detectProved(tokens, gray, width, height, measures, provedEquals, decimalRates,
                geometry, null, List.of(),
                PrintedTempoSpanPolicy.PASSES_NOTE_CONTEXT ? java.util.Set.of() : null,
                PrintedTempoSpanPolicy.PASSES_NOTE_CONTEXT ? List.of() : null,
                PrintedTempoSpanPolicy.PASSES_NOTE_CONTEXT ? List.of() : null);
    }

    static final java.util.regex.Pattern NAMED_TEMPO_HEADING =
            java.util.regex.Pattern.compile("(?iu)^(?:agitato|vivace|allegro|presto|prestissimo|"
                    + "andante|adagio|largo|lento|moderato)(?:\\h+(?:assai|molto|non molto|con brio|"
                    + "ma non troppo))?\\b");

    static boolean isNamedTempoHeading(String text) {
        return text != null && NAMED_TEMPO_HEADING.matcher(text.strip()).matches();
    }

    record ProvedTempo(
            ScoreTempoChange change, MeasureNumberReconciler.NumberToken digits,
            int equalsLeft, BeatGlyph glyph) {}

    /** A proved equation may sit high above the rails to clear an elevated notehead. */
    static ScorePageInterpretation recoverAboveLedgerTempos(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        if (score.notes().isEmpty() || score.meterChanges().isEmpty()
                || words.isEmpty() || staffs.isEmpty() || gray == null
                || width <= 0 || height <= 0 || (long) width * height != gray.length) return score;
        List<ScoreTempoChange> added = new ArrayList<>();
        var meter = new ScoreMeterMap(Float.NaN, score.meterChanges());
        for (var token : withIsolatedDigits(List.of(), words, gray, width, height)) {
            var digits = TempoEquationInk.printedDigitBounds(token, gray, width, height);
            int equals = TempoEquationInk.equalsSignLeft(digits, gray, width, height);
            if (equals < 0) continue;
            int digitHeight = TempoEquationInk.printedDigitHeight(digits, gray, width, height);
            int[] light = new int[8], dark = new int[8];
            double pulse = TempoEquationInk.printedBeatUnitWithDigitHeight(
                    digits, gray, width, height, equals, 200, digitHeight, light);
            if (!Double.isFinite(pulse) || pulse != TempoEquationInk.printedBeatUnitWithDigitHeight(
                    digits, gray, width, height, equals, 165, digitHeight, dark)
                    || Math.abs(light[2] - dark[2]) > 2 || Math.abs(light[7] - dark[7]) > 2) continue;
            double bpm = pulse * token.value();
            RaisedTempoOwner owner;
            ScoreNoteEvent note;
            if (PrintedTempoSpanPolicy.RESTORES_ELEVATED_OPENINGS) {
                owner = highTempoOwner(score, staffs, gray, light[2], light[7], width, height);
                if (owner == null) continue;
                note = owner.note();
                if (score.tempoChanges().stream()
                        .anyMatch(mark -> mark.measureIndex() == note.measureIndex() && mark.bpm() == bpm)) continue;
            } else {
                note = highTempoOwner(score, staffs, light[2], light[7], width, height);
                if (note == null || score.tempoChanges().stream()
                        .anyMatch(mark -> mark.measureIndex() == note.measureIndex() && mark.bpm() == bpm)) continue;
            }
            float beats = meter.beatsInMeasure(note.measureIndex());
            if (!Float.isFinite(beats) || beats <= 0) continue;
            try (var timing = ScoreNoteTiming.beginTimingSession(score)) {
                var placement = ScoreNoteTiming.writtenPlacement(note, score.notes(), beats).orElse(null);
                if (PrintedTempoSpanPolicy.RESTORES_ELEVATED_OPENINGS) {
                    if (placement == null || placement.grace() || placement.onsetBeats() < 0
                            || placement.onsetBeats() >= beats
                            || owner.requiresBarStart() && placement.onsetBeats() != 0) continue;
                } else {
                    if (placement == null || placement.grace() || placement.onsetBeats() < 0
                            || placement.onsetBeats() >= beats) continue;
                }
                var change = new ScoreTempoChange(note.measureIndex(),
                        (float) (placement.onsetBeats() / beats), bpm, pulse);
                if (!added.contains(change)) added.add(change);
            }
        }
        if (added.isEmpty()) return score;
        added.addAll(score.tempoChanges());
        added.sort(Comparator.comparingInt(ScoreTempoChange::measureIndex)
                .thenComparingDouble(ScoreTempoChange::positionInMeasure));
        return score.withTempoChanges(added);
    }

    private record RaisedTempoOwner(ScoreNoteEvent note, boolean requiresBarStart) {}

    private static RaisedTempoOwner highTempoOwner(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray, int glyphX, int glyphBottom, int width, int height) {
        RaisedTempoOwner selected = null;
        float nearest = Float.POSITIVE_INFINITY;
        boolean ambiguous = false;
        for (var staff : staffs) {
            float gap = staff.gap();
            float clearance = staff.top() - glyphBottom;
            if (gap < 6 || clearance < gap * 6.25f || clearance > gap * 13) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            for (var note : score.notes()) {
                if (note.staffIndex() != staff.index() || note.staffCount() != staff.count()
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()) continue;
                var bar = score.measures().get(note.measureIndex());
                float y = note.pageY() * height;
                float elevation = staff.top() - y;
                if (center < bar.top() || center > bar.bottom()
                        || elevation < gap * 3.25f || y - glyphBottom < gap * 1.5f
                        || y - glyphBottom > gap * 6) continue;
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                if (x < glyphX - gap * .3f || x - glyphX > gap * 2.4f) continue;
                boolean closerToStaff = clearance < gap * 7 || elevation < gap * 4;
                if (closerToStaff) {
                    // A closer equation must sit over the opening of a bar with proved staff rails.
                    float edge = bar.left() * width;
                    if (staff.index() != 0 || x - edge > gap * 1.9f
                            || glyphX < edge - gap * .3f || glyphX - edge > gap * 1.5f
                            || Math.abs(x - glyphX) > gap * 1.2f
                            || PrintedDirectionStaff.printedRules(
                                    gray, width, height, x, staff.bottom(), gap) == null) continue;
                }
                float distance = Math.abs(x - glyphX);
                if (distance < nearest - 1) {
                    selected = new RaisedTempoOwner(note, closerToStaff);
                    nearest = distance;
                    ambiguous = false;
                } else if (Math.abs(distance - nearest) <= 1
                        && (note.measureIndex() != selected.note().measureIndex()
                            || note.staffIndex() != selected.note().staffIndex()
                            || Math.abs(note.positionInMeasure()
                                    - selected.note().positionInMeasure()) > .003f)) {
                    ambiguous = true;
                }
            }
        }
        return ambiguous ? null : selected;
    }


    private static ScoreNoteEvent highTempoOwner(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            int glyphX, int glyphBottom, int width, int height) {
        ScoreNoteEvent selected = null;
        float nearest = Float.POSITIVE_INFINITY;
        boolean ambiguous = false;
        for (var staff : staffs) {
            float gap = staff.gap();
            if (gap < 6 || staff.top() - glyphBottom < gap * 7
                    || staff.top() - glyphBottom > gap * 13) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            for (var note : score.notes()) {
                if (note.staffIndex() != staff.index() || note.staffCount() != staff.count()
                        || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()) continue;
                var bar = score.measures().get(note.measureIndex());
                float y = note.pageY() * height;
                if (center < bar.top() || center > bar.bottom()
                        || staff.top() - y < gap * 4 || y - glyphBottom < gap * 1.5f
                        || y - glyphBottom > gap * 6) continue;
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                if (x < glyphX - gap * .3f || x - glyphX > gap * 2.4f) continue;
                float distance = Math.abs(x - glyphX);
                if (distance < nearest - 1) {
                    selected = note;
                    nearest = distance;
                    ambiguous = false;
                } else if (Math.abs(distance - nearest) <= 1
                        && (note.measureIndex() != selected.measureIndex()
                            || note.staffIndex() != selected.staffIndex()
                            || Math.abs(note.positionInMeasure() - selected.positionInMeasure()) > .003f)) {
                    ambiguous = true;
                }
            }
        }
        return ambiguous ? null : selected;
    }

    /** A complete tempo equation may sit above a chord row at a later system start. */
    private static int provedElevatedSystemTempo(
            MeasureNumberReconciler.NumberToken token,
            byte[] gray, int width, int height, int equals, List<MeasureRegion> measures) {
        return TempoEquationDetection.provedElevatedSystemTempo(token, gray, width, height, equals, measures,
                new TempoDirectionGeometry(gray, width, height, measures));
    }

    record BeatGlyph(int measure, int left, int right, int top, int bottom, int headX, int headY) {}

    static List<ScoreTempoChange> detectWithWords(
            List<MeasureNumberReconciler.NumberToken> tokens,
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures) {
        return detectWithWords(tokens, words, gray, width, height, measures, null);
    }

    static List<ScoreTempoChange> detectWithWords(
            List<MeasureNumberReconciler.NumberToken> tokens,
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures, List<BeatGlyph> beatGlyphs) {
        if (PrintedTempoSpanPolicy.PASSES_NOTE_CONTEXT) {
            return detectWithWords(tokens, words, gray, width, height, measures, beatGlyphs,
                    List.of(), List.of());
        }
        return TempoEquationDetection.detectWithWords(tokens, words, gray, width, height, measures, beatGlyphs,
                null, null);
    }

    static List<ScoreTempoChange> detectWithWords(
            List<MeasureNumberReconciler.NumberToken> tokens,
            List<PlayingTechniqueDetector.Word> words,
            byte[] gray, int width, int height, List<MeasureRegion> measures,
            List<BeatGlyph> beatGlyphs, List<ScoreNoteEvent> notes, List<ScoreRestEvent> rests) {
        return TempoEquationDetection.detectWithWords(tokens, words, gray, width, height, measures, beatGlyphs,
                notes, rests);
    }

    record TempoRange(MeasureNumberReconciler.NumberToken lower, int equalsLeft) { }

}
