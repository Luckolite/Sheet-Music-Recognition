// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Slices score directions and expressions by their starting page. */
final class ScorePageLayout {
    private ScorePageLayout() {}

    /** Each boundary belongs to the page containing the sign's incoming/outgoing bar. */
    static List<ScorePlaybackDirection> directionsOnPage(
            List<ScorePlaybackDirection> changes, int firstMeasure, int measureAfterLast) {
        if (firstMeasure < 0 || measureAfterLast < firstMeasure)
            throw new IllegalArgumentException("Invalid page measure range");
        if (changes == null || changes.isEmpty() || firstMeasure == measureAfterLast)
            return List.of();
        return changes.stream()
                .filter(
                        change -> {
                            int boundary = change.measureBoundary();
                            boolean outgoing =
                                    change.kind().outgoing()
                                            && change.details().quarterBeatOffset() == 0;
                            return outgoing
                                    ? boundary > firstMeasure && boundary <= measureAfterLast
                                    : boundary >= firstMeasure && boundary < measureAfterLast;
                        })
                .map(change -> change.offset(-firstMeasure))
                .collect(java.util.stream.Collectors.toList());
    }

    /** The final output page also owns terminal releases at the score-end anchor. */
    static List<ScoreExpressiveEvent> expressionsStartingOnPage(
            List<ScoreExpressiveEvent> events,
            int firstMeasure,
            int measureAfterLast,
            boolean finalPage) {
        if (firstMeasure < 0 || measureAfterLast < firstMeasure)
            throw new IllegalArgumentException("Invalid page measure range");
        if (events == null || events.isEmpty() || firstMeasure == measureAfterLast)
            return List.of();
        // Anchorless evidence remains unresolved and is retained once on the first
        // output page. Exact physical-note marks follow their source-note identity.
        return events.stream()
                .filter(
                        event -> {
                            if (event.start().isEmpty()) {
                                if (event.kind() == ScoreExpressiveEvent.Kind.NATURAL_HARMONIC
                                        && event.targetEventId().isPresent()) {
                                    var measure =
                                            ScoreNaturalHarmonicNotation.targetMeasure(
                                                    event.targetEventId().get());
                                    return measure.isPresent()
                                            && measure.getAsInt() >= firstMeasure
                                            && measure.getAsInt() < measureAfterLast;
                                }
                                if (event.kind() == ScoreExpressiveEvent.Kind.FALL_OFF
                                        && event.targetEventId().isPresent()) {
                                    var measure =
                                            ScoreFallOffNotation.targetMeasure(
                                                    event.targetEventId().get());
                                    return measure.isPresent()
                                            && measure.getAsInt() >= firstMeasure
                                            && measure.getAsInt() < measureAfterLast;
                                }
                                if (event.kind()
                                                == ScoreExpressiveEvent.Kind
                                                        .PARENTHESIZED_NOTE_GROUP
                                        && event.targetEventId().isPresent()) {
                                    var measure =
                                            ScoreParenthesizedNoteGroup.targetMeasure(
                                                    event.targetEventId().get());
                                    return measure.isPresent()
                                            && measure.getAsInt() >= firstMeasure
                                            && measure.getAsInt() < measureAfterLast;
                                }
                                return firstMeasure == 0;
                            }
                            return event.start().get().measureIndex() >= firstMeasure
                                    && (event.start().get().measureIndex() < measureAfterLast
                                            || finalPage
                                                    && event.start()
                                                            .get()
                                                            .equals(
                                                                    new ScoreAnchor(
                                                                            measureAfterLast, 0)));
                        })
                .map(event -> event.offset(-firstMeasure))
                .collect(java.util.stream.Collectors.toList());
    }

    /** Keep a cross-page hairpin once, with its full endpoint relative to its starting page. */
    static List<ScoreDynamicChange> dynamicsStartingOnPage(
            List<ScoreDynamicChange> changes, int firstMeasure, int measureAfterLast) {
        if (firstMeasure < 0 || measureAfterLast < firstMeasure)
            throw new IllegalArgumentException("Invalid page measure range");
        if (changes == null || changes.isEmpty()) return List.of();
        return changes.stream()
                .filter(
                        change ->
                                change.measureIndex() >= firstMeasure
                                        && change.measureIndex() < measureAfterLast)
                .map(change -> change.offset(-firstMeasure))
                .collect(java.util.stream.Collectors.toList());
    }
}
