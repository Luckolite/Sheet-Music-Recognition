// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Written expression columns, note index lookups, and ownership across pages. */
final class ExpressionColumns {
    private ExpressionColumns() {}

    static final String TARGET = "expression-column:";
    static final String REST_TARGET = "expression-rest-column:";
    static final Set<Kind> KINDS =
            EnumSet.of(
                    Kind.RITARDANDO,
                    Kind.RALLENTANDO,
                    Kind.RITENUTO,
                    Kind.METRIC_MODULATION,
                    Kind.ACCELERANDO,
                    Kind.A_TEMPO,
                    Kind.TEMPO_PRIMO,
                    Kind.TEMPO_MARKING,
                    Kind.SAME_TEMPO,
                    Kind.SFORZANDO,
                    Kind.SFORZATO,
                    Kind.SFORZANDO_PIANO,
                    Kind.BREATH,
                    Kind.CAESURA,
                    Kind.UNRESOLVED_DIRECTION,
                    Kind.PEDAL_DOWN,
                    Kind.PEDAL_UP);
    private static final String SOURCE = "printed-expression-word";
    private static final String SYMBOL = "printed-expression-symbol";
    private static final String LEDGER_CAPTION = "printed-expression-ledger-caption";

    record Column(int measure, int staff, int count, float position, boolean rest) {}
    record PrintedBinding(int measure, int staff, int count, Kind kind, Strength strength,
            String qualifier, String text, List<Integer> targets) {}
    record NoteLane(int measure, int staff, int count) {}
    record CurrentRestTarget(int owner, boolean release, Scope scope) {}

    static boolean isColumnEvidence(Evidence evidence) {
        String source = evidence.sourceId();
        return source.equals(SOURCE) || source.equals(LEDGER_CAPTION) || source.equals(SYMBOL);
    }

    static String bindingText(String text) {
        return text.trim().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    /** Repeated OCR coordinates may differ while the existing written-column membership is exact. */
    static PrintedBinding printedBinding(ScorePageInterpretation score, Column column,
            Kind kind, Strength strength, String qualifier, String text) {
        if (column.rest()) return null;
        var targets = targetIndicesForColumn(score, column);
        if (targets.isEmpty()) return null;
        return new PrintedBinding(column.measure(), column.staff(), column.count(), kind, strength,
                qualifier, kind == Kind.UNRESOLVED_DIRECTION ? bindingText(text) : "", List.copyOf(targets));
    }

    static String target(int measure, int staff, int count, float position, boolean rest) {
        return (rest ? REST_TARGET : TARGET)
                + measure
                + ":"
                + staff
                + ":"
                + count
                + ":"
                + Float.floatToIntBits(position);
    }

    static Optional<Column> column(ScoreExpressiveEvent event) {
        if (!KINDS.contains(event.kind())
                || (ScoreExpressionDetector.ACCEPT_LEDGER_CAPTION_COLUMNS
                                ? event.evidence().stream().noneMatch(ExpressionColumns::isColumnEvidence)
                                : event.evidence().stream().noneMatch(
                                        e -> e.sourceId().equals(SOURCE) || e.sourceId().equals(SYMBOL)))
                        && !PrintedCueSize.owns(event)
                || event.targetEventId().isEmpty()
                || !(event.targetEventId().get().startsWith(TARGET)
                        || event.targetEventId().get().startsWith(REST_TARGET)))
            return Optional.empty();
        try {
            boolean rest = event.targetEventId().get().startsWith(REST_TARGET);
            var fields =
                    event.targetEventId()
                            .get()
                            .substring(rest ? REST_TARGET.length() : TARGET.length())
                            .split(":");
            if (fields.length != 4) return Optional.empty();
            var value =
                    new Column(
                            Integer.parseInt(fields[0]),
                            Integer.parseInt(fields[1]),
                            Integer.parseInt(fields[2]),
                            Float.intBitsToFloat(Integer.parseInt(fields[3])),
                            rest);
            if (value.measure() < 0
                    || value.staff() != event.staffIndex()
                    || value.count() != event.staffCount()
                    || !Float.isFinite(value.position())
                    || value.position() < 0
                    || value.position() > 1) return Optional.empty();
            return Optional.of(value);
        } catch (NumberFormatException error) {
            return Optional.empty();
        }
    }

    static OptionalInt measureOf(ScoreExpressiveEvent event) {
        var c = column(event);
        return c.isPresent() ? OptionalInt.of(c.get().measure()) : OptionalInt.empty();
    }

    static boolean owns(ScoreExpressiveEvent event) {
        return column(event).isPresent();
    }

    static Optional<String> remapTargetMeasures(
            ScoreExpressiveEvent event, java.util.function.IntUnaryOperator mapper) {
        return column(event).map(c -> target(
                mapper.applyAsInt(c.measure()), c.staff(), c.count(), c.position(), c.rest()));
    }

    static ScoreExpressiveEvent offsetEvidence(ScoreExpressiveEvent event, int offset, int page) {
        var shiftedTarget = column(event).map(c -> target(
                Math.addExact(c.measure(), offset), c.staff(), c.count(), c.position(), c.rest()));
        return new ScoreExpressiveEvent(
                "page:" + page + "/" + event.eventId(),
                event.kind(),
                event.start().map(a -> a.offset(offset)),
                event.end().map(a -> a.offset(offset)),
                event.scope(),
                event.staffIndex(),
                event.staffCount(),
                shiftedTarget,
                event.strength(),
                event.qualifierText(),
                event.evidence().stream()
                        .map(
                                e ->
                                        new Evidence(
                                                e.sourceId(),
                                                page,
                                                e.visualX(),
                                                e.staffIndex(),
                                                e.staffCount(),
                                                e.printedText()))
                        .toList());
    }

    static List<Integer> targetIndicesForColumn(ScorePageInterpretation score, Column a) {
        var result = new ArrayList<Integer>();
        for (int i = 0; i < score.notes().size(); i++) {
            var note = score.notes().get(i);
            if (note.measureIndex() == a.measure()
                    && note.staffIndex() == a.staff()
                    && note.staffCount() == a.count()
                    && Math.abs(note.positionInMeasure() - a.position()) <= .018f) result.add(i);
        }
        return List.copyOf(result);
    }

    /** Original indices stay ordered; this index belongs only to one resolve call. */
    static Map<NoteLane, List<Integer>> indexNoteLanes(ScorePageInterpretation score) {
        Map<NoteLane, List<Integer>> result = new HashMap<>();
        for (int i = 0; i < score.notes().size(); i++) {
            var note = score.notes().get(i);
            var lane = new NoteLane(note.measureIndex(), note.staffIndex(), note.staffCount());
            result.computeIfAbsent(lane, unused -> new ArrayList<>()).add(i);
        }
        return result;
    }

    static List<Integer> targetIndicesForColumn(
            ScorePageInterpretation score, Column a, Map<NoteLane, List<Integer>> lanes) {
        var result = new ArrayList<Integer>();
        var lane = new NoteLane(a.measure(), a.staff(), a.count());
        for (int i : lanes.getOrDefault(lane, List.of())) {
            var note = score.notes().get(i);
            if ((!ScoreExpressionDetector.CHECK_INDEXED_NOTE_LANE
                            || note.measureIndex() == a.measure()
                                    && note.staffIndex() == a.staff()
                                    && note.staffCount() == a.count())
                    && Math.abs(note.positionInMeasure() - a.position()) <= .018f) result.add(i);
        }
        return List.copyOf(result);
    }

    /** Existing legacy Current grammar/evidence and the unchanged .018 candidate policy. */
    static Optional<CurrentRestTarget> currentRestTarget(
            ScorePageInterpretation fullCurrent, ScoreExpressiveEvent event) {
        var c = column(event);
        if (c.isEmpty() || !c.get().rest()) return Optional.empty();
        boolean release =
                (event.kind() == Kind.BREATH || event.kind() == Kind.CAESURA)
                        && event.evidence().stream().anyMatch(e -> e.sourceId().equals(SYMBOL));
        if (!PrintedRestDirection.allows(event.kind()) && !release)
            throw new IllegalArgumentException("Unsupported dependent Current rest direction role");
        var owners =
                PrintedRestDirection.currentTargetIndices(
                        fullCurrent,
                        c.get().measure(),
                        c.get().staff(),
                        c.get().count(),
                        c.get().position());
        if (owners.size() != 1)
            throw new IllegalArgumentException(
                    "Ambiguous or unresolved Current rest direction target");
        int owner = owners.get(0);
        if (fullCurrent.rests().get(owner).isFullMeasure())
            throw new IllegalArgumentException(
                    "Full-measure Current rest role needs a separate clock contract");
        return Optional.of(
                new CurrentRestTarget(owner, release, release ? Scope.PART : Scope.SCORE));
    }
}
