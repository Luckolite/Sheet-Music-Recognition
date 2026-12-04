// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** The printed tie connects the repeat body to the second ending on its performed route. */
public final class PrintedEndingTie {
    private static final String SOURCE = "printed-ending-tie:v1";
    private PrintedEndingTie() {}

    public record Pair(int outgoing, int incoming) {}

    public static ScoreExpressiveEvent proof(ScoreNoteEvent from, ScoreNoteEvent to, int page,
            float outgoingX, float incomingX) {
        String endpoints = signature(from) + ":" + signature(to);
        String id = SOURCE + ":" + page + ":" + from.measureIndex() + ":" + to.measureIndex()
                + ":" + from.staffIndex() + ":" + endpoints;
        return new ScoreExpressiveEvent(id, ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION,
                Optional.of(new ScoreAnchor(from.measureIndex(), 0)),
                Optional.of(new ScoreAnchor(to.measureIndex(), 0)),
                ScoreExpressiveEvent.Scope.NOTE, from.staffIndex(), from.staffCount(),
                Optional.of(endpoints), ScoreExpressiveEvent.Strength.UNSPECIFIED, "",
                List.of(
                        new ScoreExpressiveEvent.Evidence(SOURCE + ":out", page, outgoingX,
                                from.staffIndex(), from.staffCount(), ""),
                        new ScoreExpressiveEvent.Evidence(SOURCE + ":in", page, incomingX,
                                to.staffIndex(), to.staffCount(), "")));
    }

    public static List<Pair> owners(List<ScoreExpressiveEvent> expressions, List<ScoreNoteEvent> notes) {
        var pairs = new LinkedHashSet<Pair>();
        for (var event : expressions) {
            if (event.kind() != ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                    || event.scope() != ScoreExpressiveEvent.Scope.NOTE
                    || !event.eventId().startsWith(SOURCE + ":")
                    || event.start().isEmpty() || event.end().isEmpty() || event.evidence().size() != 2)
                continue;
            var a = event.evidence().get(0);
            var b = event.evidence().get(1);
            if (!a.sourceId().equals(SOURCE + ":out") || !b.sourceId().equals(SOURCE + ":in")
                    || a.pageIndex() != b.pageIndex() || a.staffIndex() != event.staffIndex()
                    || b.staffIndex() != event.staffIndex() || a.staffCount() != event.staffCount()
                    || b.staffCount() != event.staffCount()) continue;
            var from = event.start().get();
            var to = event.end().get();
            if (from.quarterBeatOffset() != 0 || to.quarterBeatOffset() != 0
                    || to.measureIndex() - from.measureIndex() < 2) continue;
            String[] ids = event.targetEventId().orElse("").split(":");
            if (ids.length != 4) continue;
            int before = uniqueOwner(notes, event, from.measureIndex(), ids[0] + ":" + ids[1]);
            int after = uniqueOwner(notes, event, to.measureIndex(), ids[2] + ":" + ids[3]);
            if (before >= 0 && after >= 0) pairs.add(new Pair(before, after));
        }
        return List.copyOf(pairs);
    }

    private static int uniqueOwner(List<ScoreNoteEvent> notes, ScoreExpressiveEvent event,
            int bar, String endpoint) {
        int found = -1;
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            if (n.measureIndex() != bar || n.kind() != ScoreNoteEvent.Kind.PITCHED
                    || n.staffIndex() != event.staffIndex() || n.staffCount() != event.staffCount()
                    || !signature(n).equals(endpoint)) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }

    private static String signature(ScoreNoteEvent note) {
        return Float.floatToIntBits(note.positionInMeasure()) + ":" + note.staffStep();
    }
}
