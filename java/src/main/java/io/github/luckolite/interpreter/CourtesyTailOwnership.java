// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

final class CourtesyTailOwnership {
    private CourtesyTailOwnership() {}

    static boolean printedRepeatOpening(ScorePageInterpretation score, int boundary) {
        return score.playbackDirections().stream().anyMatch(d ->
                        d.measureBoundary() == boundary
                                && d.kind() == ScorePlaybackDirection.Kind.REPEAT_START
                                && d.details().quarterBeatOffset() == 0
                                && d.details().eventId().startsWith("printed-repeat:")
                                && !d.details().evidence().isEmpty())
                || score.expressiveEvents().stream().anyMatch(e ->
                        e.kind() == ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                                && e.start().filter(a -> a.measureIndex() == boundary
                                        && a.quarterBeatOffset() == 0).isPresent()
                                && e.evidence().stream().anyMatch(p ->
                                        p.sourceId().startsWith("printed-repeat-start:v1:")));
    }

    static boolean hasDigitFragment(
            byte[] labels, byte[] gray, int width, int height, int x, int y, float gap) {
        int radius = Math.round(gap * .55f);
        for (int yy = Math.max(0, y - radius); yy <= Math.min(height - 1, y + radius); yy++)
            for (int xx = Math.max(0, x - radius); xx <= Math.min(width - 1, x + radius); xx++) {
                int pixel = yy * width + xx;
                if (labels[pixel] == OmrMeasurePostProcessor.NOTEHEAD && (gray[pixel] & 255) < 180)
                    return true;
            }
        return false;
    }

    static boolean hasTimedOwners(ScorePageInterpretation s, int index, boolean allowBoundaryEnd) {
        return s.rests().stream().anyMatch(r -> r.measureIndex() == index)
                || s.tempoChanges().stream().anyMatch(t -> t.measureIndex() == index)
                || s.techniqueChanges().stream().anyMatch(t -> t.measureIndex() == index)
                || s.dynamicChanges().stream()
                            .anyMatch(
                                    d -> d.measureIndex() == index || d.endMeasureIndex() == index)
                || s.expressiveEvents().stream()
                            .anyMatch(
                                    e ->
                                            e.start()
                                                            .filter(a -> a.measureIndex() == index)
                                                            .isPresent()
                                                || e.end()
                                                            .filter(a -> a.measureIndex() == index
                                                                    && (!allowBoundaryEnd || a.quarterBeatOffset() != 0))
                                                            .isPresent())
                || s.playbackDirections().stream()
                            .anyMatch(
                                    d ->
                                            (d.measureBoundary() == index
                                                            && d.details().quarterBeatOffset() != 0)
                                                || d.details()
                                                            .end()
                                                            .filter(
                                                                    a ->
                                                                            a.measureIndex()
                                                                                            == index
                                                                                    && a
                                                                                                    .quarterBeatOffset()
                                                                                            != 0)
                                                            .isPresent());
    }
}
