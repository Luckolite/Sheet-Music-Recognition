// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Optional;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Written arpeggio targets and their page and measure evidence. */
final class ArpeggioEvidence {
    private ArpeggioEvidence() {}

    static final String PREFIX = "arpeggio-column-v1:";
    static final String CROSS_PREFIX = "arpeggio-grand-staff-v1:";

    static String prefix(String target) {
        if (target.startsWith(CROSS_PREFIX)) return CROSS_PREFIX;
        return target.startsWith(PREFIX) ? PREFIX : "";
    }

    /** Rebase detector-owned optical identities together with their page/measure evidence. */
    static boolean owns(ScoreExpressiveEvent event) {
        return event.kind() == Kind.ARPEGGIO
                && !prefix(event.targetEventId().orElse("")).isEmpty()
                && event.evidence().stream()
                        .anyMatch(e -> e.sourceId().equals("printed-arpeggio-wave"));
    }

    static Optional<String> remapTargetMeasures(
            ScoreExpressiveEvent event, java.util.function.IntUnaryOperator mapper) {
        if (!owns(event)) return Optional.empty();
        String target = event.targetEventId().orElseThrow();
        String prefix = prefix(target);
        String[] fields = target.substring(prefix.length()).split(":", -1);
        if (fields.length != 5) return Optional.empty();
        try {
            fields[0] = Integer.toString(mapper.applyAsInt(Integer.parseInt(fields[0])));
            return Optional.of(prefix + String.join(":", fields));
        } catch (NumberFormatException malformed) {
            return Optional.empty();
        }
    }

    static ScoreExpressiveEvent offsetEvidence(ScoreExpressiveEvent event, int offset, int page) {
        if (!owns(event)) return event.offset(offset);
        String prefix = prefix(event.targetEventId().get());
        try {
            String[] fields = event.targetEventId().get().substring(prefix.length()).split(":", -1);
            if (fields.length != 5) return event.offset(offset);
            try {
                fields[0] = Integer.toString(Math.addExact(Integer.parseInt(fields[0]), offset));
                return new ScoreExpressiveEvent(
                        "page:" + page + "/" + event.eventId(),
                        event.kind(),
                        event.start().map(a -> a.offset(offset)),
                        event.end().map(a -> a.offset(offset)),
                        event.scope(),
                        event.staffIndex(),
                        event.staffCount(),
                        Optional.of(prefix + String.join(":", fields)),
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
            } catch (NumberFormatException malformed) {
                return event.offset(offset);
            }
        } catch (ArithmeticException overflow) {
            // Internal invalid ownership sentinel: never a valid column, but still detector-owned
            // so symbol-only consumers retain the evidence without generic fallback words.
            return new ScoreExpressiveEvent(
                    "page:" + page + "/" + event.eventId(),
                    event.kind(),
                    Optional.empty(),
                    Optional.empty(),
                    Scope.UNRESOLVED,
                    event.staffIndex(),
                    event.staffCount(),
                    Optional.of(prefix + "invalid-offset:" + event.targetEventId().orElse("")),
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
    }
}
