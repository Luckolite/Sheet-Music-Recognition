// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import io.github.luckolite.interpreter.ExpressionColumns.Column;
import io.github.luckolite.interpreter.ExpressionColumns.NoteLane;
import static io.github.luckolite.interpreter.ExpressionColumns.*;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** OCR directions attached to proved written columns; optical fractions never become beats. */
public final class ScoreExpressionDetector {

    static final String SOURCE = "printed-expression-word";
    static final String LEDGER_CAPTION = "printed-expression-ledger-caption";
    static final String SYMBOL = "printed-expression-symbol";

    static final boolean ACCEPT_LEDGER_CAPTION_COLUMNS = true;
    static final boolean CHECK_INDEXED_NOTE_LANE = false;

    static final boolean PROVES_BOW_CAPTIONS = true;
    static final boolean CACHES_CAPTION_PATTERNS = true;
    static final boolean PROVES_LEDGER_TEMPO_CAPTIONS = false;

    private ScoreExpressionDetector() {}

    static ScorePageInterpretation apply(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height,
            PrintedExpressionGlyphs glyphs) {
        var combined = new ArrayList<>(words);
        var symbols =
                glyphs.detect(score, staffs, gray, width, height).stream()
                        .map(m -> m.word(width, height))
                        .toList();
        combined.addAll(symbols);
        var releaseScore = TerminalExpressionRelease.removeCaesuraRestAliases(score, symbols);
        return PrintedExpressionRecognition.recognize(
                releaseScore, combined, staffs, gray, width, height, Set.copyOf(symbols));
    }

    static ScorePageInterpretation apply(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height) {
        return PrintedExpressionRecognition.recognize(score, words, staffs, gray, width, height, Set.of());
    }

    record CodaCharacter(PlayingTechniqueDetector.Word word, PlayingTechniqueDetector.Staff staff) {}

    record HighVibratoOwner(ScoreNoteEvent note, PlayingTechniqueDetector.Staff staff) {}

    /** Re-use exact silent-slot accounting; a spatially selected rest supplies no guessed beat. */
    private static double restRelease(
            ScorePageInterpretation score, Column column, float beats, double start) {
        if (!Double.isFinite(start) || start < 0) return Double.NaN;
        ScoreRestEvent target = null;
        for (var rest : score.rests())
            if (rest.measureIndex() == column.measure()
                    && rest.staffIndex() == column.staff()
                    && rest.staffCount() == column.count()
                    && Math.abs(rest.positionInMeasure() - column.position()) <= .018f) {
                if (target != null || rest.isFullMeasure()) return Double.NaN;
                target = rest;
            }
        if (target == null) return Double.NaN;
        double duration = target.resolvedDurationBeats(beats), end = start + duration;
        if (!Double.isFinite(duration)
                || duration <= 0
                || !Double.isFinite(end)
                || end <= start
                || end > beats) return Double.NaN;
        return end;
    }

    static boolean directBarlineDirection(ScoreExpressiveEvent event) {
        return event.scope() == Scope.SCORE && event.start().isPresent()
                && (event.eventId().startsWith("printed-tempo-restoration:")
                        || event.eventId().startsWith("printed-sectional-tempo:")
                        || event.eventId().startsWith("printed-metric-boundary:")
                        || ScoreRhythmicFeel.read(event).isPresent());
    }

    /** Called again after page concatenation, so continuation pages can use the inherited meter. */
    public static ScorePageInterpretation resolve(
            ScorePageInterpretation score, float openingBeats) {
        return resolveInternal(score, openingBeats, null);
    }

    static ScorePageInterpretation resolveWithCurrentRestClocks(
            ScorePageInterpretation score,
            float openingBeats,
            Set<Integer> currentRestOccurrences) {
        return resolveInternal(score, openingBeats, currentRestOccurrences);
    }

    private static ScorePageInterpretation resolveInternal(
            ScorePageInterpretation score,
            float openingBeats,
            Set<Integer> currentRestOccurrences) {
        if (!Float.isFinite(openingBeats)) {
            var first =
                    score.meterChanges().stream().filter(m -> m.measureIndex() == 0).findFirst();
            if (first.isEmpty()) return score;
            openingBeats = first.get().numerator() * 4f / first.get().denominator();
        }
        if (openingBeats <= 0) return score;
        var nominal = new ScoreMeterMap(openingBeats, score.meterChanges());
        double pickup = score.measures().size() > 1
                        && score.expressiveEvents().stream().anyMatch(event ->
                                column(event).filter(target -> target.measure() == 0).isPresent())
                ? ScoreOpeningDuration.provedQuarterBeats(score, nominal.beatsInMeasure(0))
                : Double.NaN;
        var meter = Double.isFinite(pickup)
                ? nominal.withOpeningQuarterBeats(pickup, score.measures().size())
                : nominal;
        var events = new ArrayList<ScoreExpressiveEvent>();
        Map<NoteLane, List<Integer>> noteLanes = null;
        Map<Column, Double> restOnsets = null;
        Deque<Optional<Column>> parsedAhead = null;
        boolean firstNoteColumn = true, indexDecision = false;
        int nextEventIndex = 0;
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            for (var event : score.expressiveEvents()) {
                nextEventIndex++;
                var c =
                        parsedAhead == null || parsedAhead.isEmpty()
                                ? column(event)
                                : parsedAhead.removeFirst();
                if (currentRestOccurrences != null
                        && currentRestOccurrences.contains(nextEventIndex - 1)) {
                    events.add(event);
                    continue;
                }
                if (c.isEmpty()) {
                    events.add(event);
                    continue;
                }
                List<Integer> indices;
                Column target = c.get();
                if (!target.rest() && !firstNoteColumn && !indexDecision) {
                    indexDecision = true;
                    if (score.expressiveEvents().size() - nextEventIndex >= 3) {
                        parsedAhead = new ArrayDeque<>();
                        if (hasThreeMoreColumns(
                                score.expressiveEvents(), nextEventIndex, parsedAhead, currentRestOccurrences))
                            noteLanes = indexNoteLanes(score);
                    }
                }
                indices = target.rest() ? List.of()
                        : noteLanes == null
                                ? targetIndicesForColumn(score, target)
                                : targetIndicesForColumn(score, target, noteLanes);
                if (!target.rest()) firstNoteColumn = false;
                double start = -1, release = -1;
                boolean proved = !indices.isEmpty();
                boolean tempoOnset = tempoDirection(event.kind());
                for (int index : indices) {
                    var note = score.notes().get(index);
                    float beats = meter.beatsInMeasure(note.measureIndex());
                    double onset = ScoreNoteTiming.beatInMeasure(note, score.notes(), beats);
                    if (tempoOnset) {
                        if (!Double.isFinite(onset) || onset < 0 || onset >= beats
                                || start >= 0 && Math.abs(onset - start) > 1e-7) proved = false;
                        start = onset;
                        continue;
                    }
                    double end =
                            onset
                                    + ScoreNoteTiming.resolvedWrittenDurationBeats(
                                            note, score.notes(), beats);
                    end = ScoreAnchor.computedOffset(note.measureIndex(), end, meter);
                    if (!Double.isFinite(onset)
                            || !Double.isFinite(end)
                            || end <= onset
                            || end > beats
                            || start >= 0
                                    && (Math.abs(onset - start) > 1e-7
                                            || Math.abs(end - release) > 1e-7)) proved = false;
                    start = onset;
                    release = end;
                }
                boolean breath = event.kind() == Kind.BREATH || event.kind() == Kind.CAESURA;
                boolean pedalCaption = false;
                if (target.rest()) {
                    pedalCaption = PrintedRestDirection.pedalCaption(event);
                    boolean onsetRole = PrintedRestDirection.allows(event.kind()) || pedalCaption;
                    boolean releaseRole = breath && event.evidence().stream()
                            .anyMatch(e -> e.sourceId().equals(SYMBOL));
                    if (onsetRole || releaseRole) {
                        float beats = meter.beatsInMeasure(target.measure());
                        if (restOnsets == null) restOnsets = new HashMap<>();
                        start = restOnsets.computeIfAbsent(target, column ->
                                PrintedRestDirection.onset(score, column.measure(), column.staff(),
                                        column.count(), column.position(), beats));
                        proved = onsetRole && Double.isFinite(start) && start >= 0 && start < beats;
                        if (releaseRole) {
                            release = restRelease(score, target, beats, start);
                            proved = Double.isFinite(release);
                        }
                    }
                }
                boolean attack =
                        event.kind() == Kind.SFORZANDO
                                || event.kind() == Kind.SFORZATO
                                || event.kind() == Kind.SFORZANDO_PIANO;
                Optional<ScoreAnchor> anchor = proved
                        ? Optional.of(new ScoreAnchor(target.measure(), breath ? release : start)
                                .canonical(meter, score.measures().size()))
                        : Optional.empty();
                events.add(
                        new ScoreExpressiveEvent(
                                event.eventId(),
                                event.kind(),
                                anchor,
                                proved
                                        ? PrintedTempoSpanOwnership.preserveEnd(
                                                event,
                                                anchor.orElseThrow(),
                                                meter,
                                                score.measures().size(),
                                                score.tempoChanges())
                                        : Optional.empty(),
                                proved
                                        ? (PrintedTempoSpanOwnership.hasOpen(event)
                                                ? Scope.UNRESOLVED
                                                : attack
                                                        ? Scope.NOTE
                                                        : breath
                                                                        || event.kind()
                                                                                == Kind.PEDAL_DOWN
                                                                        || event.kind()
                                                                                == Kind.PEDAL_UP
                                                                        || pedalCaption
                                                                        || PrintedCueSize.owns(
                                                                                event)
                                                                        || ownedPartDirection(event)
                                                                ? Scope.PART
                                                                : Scope.SCORE)
                                        : Scope.UNRESOLVED,
                                event.staffIndex(),
                                event.staffCount(),
                                event.targetEventId(),
                                event.strength(),
                                event.qualifierText(),
                                event.evidence()));
            }
        }
        return score.withExpressiveEvents(events);
    }

    private static boolean ownedPartDirection(ScoreExpressiveEvent event) {
        return event.kind() == Kind.UNRESOLVED_DIRECTION && event.evidence().stream().anyMatch(v ->
                v.staffIndex() == event.staffIndex() && v.staffCount() == event.staffCount()
                        && (v.sourceId().equals(LEDGER_CAPTION)
                            || v.sourceId().equals(SOURCE) && (SuddenDynamicText.parse(v.printedText()).isPresent()
                                || ExpressiveDirectionText.isShortBowCaption(v.printedText())
                                || "segue".equalsIgnoreCase(v.printedText()))));
    }

    public static boolean tempoDirection(Kind kind) {
        return PrintedRestDirection.allows(kind);
    }

    public static List<Integer> targetIndices(
            ScorePageInterpretation score, ScoreExpressiveEvent event) {
        var c = column(event);
        if (c.isEmpty() || c.get().rest()) return List.of();
        return targetIndicesForColumn(score, c.get());
    }

    /** Build only when at least four queries remain to share the allocation cost. */
    private static boolean hasThreeMoreColumns(
            List<ScoreExpressiveEvent> events, int from, Deque<Optional<Column>> parsedAhead,
            Set<Integer> currentRestOccurrences) {
        int found = 0;
        for (int i = from; i < events.size(); i++) {
            var value = column(events.get(i));
            parsedAhead.addLast(value);
            if (value.isPresent() && !value.get().rest()
                    && (currentRestOccurrences == null || !currentRestOccurrences.contains(i))
                    && ++found == 3) return true;
        }
        return false;
    }

}
