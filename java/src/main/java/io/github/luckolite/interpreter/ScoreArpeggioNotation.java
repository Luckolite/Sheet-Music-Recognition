// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Printed arpeggio columns preserve written timing with optional proved roll evidence. */
public final class ScoreArpeggioNotation {
    private static final float COLUMN = .018f;

    private ScoreArpeggioNotation() {}

    public record Member(String eventId, int sourceIndex, ScoreAnchor attack) {}

    /** Accept only an independently proved glyph and its complete same-staff column. */
    public static ScorePageInterpretation capture(
            ScorePageInterpretation score, Collection<Integer> sourceIndices, Evidence glyph) {
        return capture(score, sourceIndices, glyph, false, false);
    }

    static ScorePageInterpretation captureGrandStaff(
            ScorePageInterpretation score, Collection<Integer> sourceIndices, Evidence glyph) {
        return capture(score, sourceIndices, glyph, true, false);
    }

    /** The closed wave and independently printed ledgers prove the same low-to-high column. */
    static ScorePageInterpretation captureLedgerRoll(
            ScorePageInterpretation score, Collection<Integer> sourceIndices, Evidence glyph) {
        if (!ArpeggioEvidencePolicy.ACCEPTS_RAISED_LEDGER_CHORD) return score;
        return capture(score, sourceIndices, glyph, false, true);
    }

    public static boolean hasLedgerRoll(ScoreExpressiveEvent event) {
        if (!ArpeggioEvidencePolicy.ACCEPTS_RAISED_LEDGER_CHORD) return false;
        if (!ArpeggioEvidence.owns(event) || !event.qualifierText().isEmpty() || !event.targetEventId().orElse("").startsWith(ArpeggioEvidence.PREFIX)) return false;
        var evidence = event.evidence();
        return evidence.stream().anyMatch(wave -> wave.sourceId().equals("printed-arpeggio-wave")
                && evidence.stream().anyMatch(roll -> roll.equals(new Evidence("printed-arpeggio-ledger-roll",
                        wave.pageIndex(), wave.visualX(), wave.staffIndex(), wave.staffCount(), "arpeggio"))));
    }


    private static ScorePageInterpretation capture(
            ScorePageInterpretation score, Collection<Integer> sourceIndices, Evidence glyph,
            boolean grandStaff, boolean ledgerRoll) {
        var indices = new TreeSet<Integer>(sourceIndices);
        if (indices.size() < 2) return score;
        ScoreNoteEvent first = null;
        var steps = grandStaff ? new TreeSet<String>()
                : new TreeSet<String>(Comparator.comparingInt(Integer::parseInt));
        var staffOwners = new TreeSet<Integer>();
        float minPosition = Float.POSITIVE_INFINITY, maxPosition = Float.NEGATIVE_INFINITY;
        for (int i : indices) {
            if (i < 0 || i >= score.notes().size())
                throw new IllegalArgumentException("Source index outside score");
            var n = score.notes().get(i);
            if (n.kind() != ScoreNoteEvent.Kind.PITCHED || (n.articulations() & 32768) != 0)
                return score;
            if (first == null) first = n;
            if (n.measureIndex() != first.measureIndex()
                    || !grandStaff && n.staffIndex() != first.staffIndex()
                    || n.staffCount() != first.staffCount()
                    || Math.abs(n.positionInMeasure() - first.positionInMeasure()) > COLUMN
                    || (!grandStaff && n.staffIndex() != glyph.staffIndex())
                    || (grandStaff && (n.staffCount() != 2 || glyph.staffIndex() != 0))
                    || n.staffCount() != glyph.staffCount()) return score;
            staffOwners.add(n.staffIndex());
            steps.add(memberKey(n, grandStaff));
            minPosition = Math.min(minPosition, n.positionInMeasure());
            maxPosition = Math.max(maxPosition, n.positionInMeasure());
        }
        if (grandStaff && !staffOwners.equals(Set.of(0, 1))) return score;
        if (steps.size() != indices.size() || maxPosition - minPosition > COLUMN) return score;
        // Reject partial columns: no head at this optical attack may be silently discarded.
        for (int i = 0; i < score.notes().size(); i++) {
            var n = score.notes().get(i);
            if (n.kind() == ScoreNoteEvent.Kind.PITCHED
                    && (n.articulations() & 32768) == 0
                    && n.measureIndex() == first.measureIndex()
                    && (grandStaff || n.staffIndex() == first.staffIndex())
                    && n.staffCount() == first.staffCount()
                    && Math.abs(n.positionInMeasure() - first.positionInMeasure()) <= COLUMN
                    && !indices.contains(i)) return score;
        }
        String target =
                (grandStaff ? ArpeggioEvidence.CROSS_PREFIX : ArpeggioEvidence.PREFIX)
                        + first.measureIndex()
                        + ":"
                        + glyph.staffIndex()
                        + ":"
                        + first.staffCount()
                        + ":"
                        + Float.toHexString(minPosition)
                        + ":"
                        + String.join(",", steps);
        var events = new ArrayList<>(score.expressiveEvents());
        if (events.stream()
                .anyMatch(
                        e ->
                                e.kind() == Kind.ARPEGGIO
                                        && e.targetEventId().orElse("").equals(target)))
            return score;
        events.add(
                new ScoreExpressiveEvent(
                        "printed-" + target,
                        Kind.ARPEGGIO,
                        Optional.empty(),
                        Optional.empty(),
                        Scope.UNRESOLVED,
                        glyph.staffIndex(),
                        first.staffCount(),
                        Optional.of(target),
                        Strength.UNSPECIFIED,
                        "",
                        ArpeggioEvidencePolicy.ACCEPTS_RAISED_LEDGER_CHORD && ledgerRoll
                                ? List.of(glyph, new Evidence("printed-arpeggio-ledger-roll",
                                glyph.pageIndex(), glyph.visualX(), glyph.staffIndex(), glyph.staffCount(), "arpeggio"))
                                : List.of(glyph)));
        return score.withExpressiveEvents(events);
    }

    private static String memberKey(ScoreNoteEvent note, boolean grandStaff) {
        return grandStaff ? note.staffIndex() + "/" + note.staffStep()
                : Integer.toString(note.staffStep());
    }

    /** Re-resolve source identity against the current page; list positions are never serialized. */
    public static List<Integer> targetIndices(
            ScorePageInterpretation score, ScoreExpressiveEvent event) {
        if (event.kind() != Kind.ARPEGGIO
                || event.targetEventId().isEmpty()
                || event.evidence().stream()
                        .noneMatch(e -> e.sourceId().equals("printed-arpeggio-wave")))
            return List.of();
        String target = event.targetEventId().get();
        String prefix = ArpeggioEvidence.prefix(target);
        if (prefix.isEmpty()) return List.of();
        boolean grandStaff = prefix.equals(ArpeggioEvidence.CROSS_PREFIX);
        try {
            String[] t = target.substring(prefix.length()).split(":", -1);
            if (t.length != 5) return List.of();
            int measure = Integer.parseInt(t[0]),
                    staff = Integer.parseInt(t[1]),
                    count = Integer.parseInt(t[2]);
            float position = Float.parseFloat(t[3]);
            if (staff != event.staffIndex()
                    || count != event.staffCount()
                    || grandStaff && (staff != 0 || count != 2)
                    || measure < 0
                    || measure >= score.measures().size()
                    || !Float.isFinite(position)
                    || position < 0
                    || position > 1) return List.of();
            var expected = new TreeSet<String>();
            var staffOwners = new TreeSet<Integer>();
            for (String step : t[4].split(",", -1)) {
                if (grandStaff) {
                    String[] member = step.split("/", -1);
                    if (member.length != 2) return List.of();
                    int owner = Integer.parseInt(member[0]);
                    staffOwners.add(owner);
                    if (!expected.add(owner + "/" + Integer.parseInt(member[1]))) return List.of();
                } else if (!expected.add(Integer.toString(Integer.parseInt(step)))) return List.of();
            }
            if (expected.size() < 2 || grandStaff && !staffOwners.equals(Set.of(0, 1)))
                return List.of();
            if (event.evidence().stream()
                    .noneMatch(
                            e ->
                                    e.sourceId().equals("printed-arpeggio-wave")
                                            && e.staffIndex() == staff
                                            && e.staffCount() == count)) return List.of();
            var found = new TreeSet<String>();
            var result = new ArrayList<Integer>();
            for (int i = 0; i < score.notes().size(); i++) {
                var n = score.notes().get(i);
                if (n.kind() == ScoreNoteEvent.Kind.PITCHED
                        && (n.articulations() & 32768) == 0
                        && n.measureIndex() == measure
                        && (grandStaff || n.staffIndex() == staff)
                        && n.staffCount() == count
                        && Math.abs(n.positionInMeasure() - position) <= COLUMN) {
                    if (!found.add(memberKey(n, grandStaff))) return List.of();
                    result.add(i);
                }
            }
            return !found.equals(expected) ? List.of() : List.copyOf(result);
        } catch (IllegalArgumentException malformed) {
            return List.of();
        }
    }

    /** A resolved mark identifies a simultaneous written attack, not a performed roll. */
    public static ScorePageInterpretation resolve(
            ScorePageInterpretation score, float openingBeats) {
        var all = new ArrayList<Integer>();
        for (int i = 0; i < score.notes().size(); i++) all.add(i);
        var attacks = new HashMap<String, ScoreAnchor>();
        for (var member : plan(score, all, openingBeats))
            attacks.put(member.eventId(), member.attack());
        var events = new ArrayList<ScoreExpressiveEvent>();
        for (var e : score.expressiveEvents()) {
            if (!ArpeggioEvidence.owns(e)) {
                events.add(e);
                continue;
            }
            var anchor = Optional.ofNullable(attacks.get(e.eventId()));
            events.add(
                    new ScoreExpressiveEvent(
                            e.eventId(),
                            e.kind(),
                            anchor,
                            Optional.empty(),
                            anchor.isPresent() ? Scope.NOTE : Scope.UNRESOLVED,
                            e.staffIndex(),
                            e.staffCount(),
                            e.targetEventId(),
                            e.strength(),
                            e.qualifierText(),
                            e.evidence()));
        }
        return score.withExpressiveEvents(events);
    }

    /** Only a complete available chord receives arpeggiate; no order, direction, or spread is invented. */
    public static List<Member> plan(
            ScorePageInterpretation score, Collection<Integer> available, float openingBeats) {
        return plan(score, available, openingBeats, Map.of());
    }

    /** Retained clocks are keyed by the unchanged full source score, not selected note slots. */
    public static List<Member> plan(
            ScorePageInterpretation score,
            Collection<Integer> available,
            float openingBeats,
            Map<Integer, ScoreNoteTiming.WrittenPlacement> writtenPlacements) {
        var allowed = new HashSet<>(available);
        for (int i : allowed)
            if (i < 0 || i >= score.notes().size())
                throw new IllegalArgumentException("Source index outside score");
        if (!Float.isFinite(openingBeats) || openingBeats <= 0) return List.of();
        var meter = new ScoreMeterMap(openingBeats, score.meterChanges());
        var retained = ScorePlacementMap.validatedWritten(writtenPlacements, score.notes());
        if (!retained.isEmpty()) return ScoreArpeggioClock.planWithClock(score, allowed, meter, retained);
        try (var session = ScoreNoteTiming.beginTimingSession(score)) {
            return ScoreArpeggioClock.planWithClock(score, allowed, meter, Map.of());
        }
    }
    /** Arpeggiation owns a shared attack; independently written releases may differ. */
    static boolean compatibleMember(double start, double end, double measureBeats, double onset) {
        return Double.isFinite(start) && Double.isFinite(end) && Double.isFinite(measureBeats)
                && start >= 0 && end > start && end <= measureBeats
                && (!Double.isFinite(onset) || Math.abs(start - onset) <= 1e-7);
    }
}
