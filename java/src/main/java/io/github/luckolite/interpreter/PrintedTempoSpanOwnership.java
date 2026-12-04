// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static io.github.luckolite.interpreter.PrintedTempoSpans.COUNTED_ACCELERATION;
import static io.github.luckolite.interpreter.PrintedTempoSpans.END_HINT;
import static io.github.luckolite.interpreter.PrintedTempoSpans.OPEN_HINT;
import static io.github.luckolite.interpreter.PrintedTempoSpans.SOURCE;
import static io.github.luckolite.interpreter.PrintedTempoSpans.STAFF_PROBE_FRACTIONS;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Printed tempo-span ownership and validated playback end anchors. */
final class PrintedTempoSpanOwnership {
    private PrintedTempoSpanOwnership() {}

    static ScorePageInterpretation countedRestAcceleration(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, int height) {
        if (score.multiRestGroups().isEmpty() || score.tempoChanges().isEmpty() || height <= 0) return score;
        var events = new ArrayList<>(score.expressiveEvents());
        for (var word : words) {
            if (word == null || word.text() == null) continue;
            var equation = COUNTED_ACCELERATION.matcher(word.text().strip());
            if (!equation.matches()) continue;
            int rate = Integer.parseInt(equation.group(1));
            for (var rest : score.multiRestGroups()) {
                int start = rest.firstMeasureIndex(), end = start + rest.measureCount();
                if (rest.staffCount() != 1 || end >= score.measures().size()) continue;
                var startBar = score.measures().get(start);
                var endBar = score.measures().get(end);
                if (Math.abs(startBar.top() - endBar.top()) > .003f
                        || word.left() < startBar.left() || word.left() > startBar.right()
                        || word.right() <= endBar.left() || word.right() > endBar.right()
                        || score.tempoChanges().stream().noneMatch(tempo -> tempo.measureIndex() == end
                                && tempo.positionInMeasure() == 0
                                && Math.abs(tempo.bpm() / tempo.beatUnit() - rate) < 1e-7)) continue;
                boolean above = staffs.stream().anyMatch(staff -> staff.index() == rest.staffIndex()
                        && staff.count() == 1 && (staff.top() + staff.bottom()) * .5f / height >= startBar.top()
                        && (staff.top() + staff.bottom()) * .5f / height <= startBar.bottom()
                        && word.bottom() * height <= staff.top()
                        && staff.top() - word.bottom() * height <= staff.gap() * 4);
                if (!above) continue;
                String id = "printed-counted-rest-acceleration:" + start;
                if (events.stream().anyMatch(e -> e.eventId().equals(id))) continue;
                events.add(new ScoreExpressiveEvent(id, Kind.ACCELERANDO,
                        Optional.of(new ScoreAnchor(start, 0)), Optional.of(new ScoreAnchor(end, 0)),
                        Scope.SCORE, rest.staffIndex(), rest.staffCount(), Optional.empty(),
                        Strength.UNSPECIFIED, "", List.of(new Evidence("printed-expression-word",
                                0, word.left(), rest.staffIndex(), rest.staffCount(), word.text()))));
            }
        }
        return events.size() == score.expressiveEvents().size() ? score : score.withExpressiveEvents(events);
    }

    static Optional<ScoreAnchor> preserveEnd(
            ScoreExpressiveEvent event,
            ScoreAnchor start,
            ScoreMeterMap meter,
            int measures,
            List<ScoreTempoChange> tempos) {
        if (!gradual(event.kind())
                || event.start().filter(a -> !a.equals(start)).isPresent()
                || event.evidence().stream().noneMatch(e -> e.sourceId().equals(SOURCE)))
            return Optional.empty();
        try {
            if (event.end().isPresent())
                return event.end()
                        .map(e -> e.canonical(meter, measures))
                        .filter(e -> e.compareTo(start) > 0);
            Integer delta = null;
            for (var evidence : event.evidence()) {
                if (!evidence.sourceId().startsWith(END_HINT)) continue;
                String value = evidence.sourceId().substring(END_HINT.length());
                if (!value.matches("[1-9][0-9]{0,3}")) return Optional.empty();
                int parsed = Integer.parseInt(value);
                if (delta != null && delta != parsed) return Optional.empty();
                delta = parsed;
            }
            if (delta == null) return Optional.empty();
            int target = Math.addExact(start.measureIndex(), delta);
            if (target >= measures) return Optional.empty();
            var marks =
                    tempos.stream()
                            .filter(t -> t.measureIndex() == target && t.positionInMeasure() == 0)
                            .toList();
            if (marks.isEmpty()
                    || marks.stream().map(ScoreTempoChange::bpm).distinct().count() != 1)
                return Optional.empty();
            return Optional.of(new ScoreAnchor(target, 0).canonical(meter, measures));
        } catch (IllegalArgumentException | ArithmeticException invalid) {
            return Optional.empty();
        }
    }

    static boolean hasOpen(ScoreExpressiveEvent event) {
        return event.evidence().stream().anyMatch(e -> e.sourceId().startsWith(OPEN_HINT));
    }

    static boolean gradual(Kind kind) {
        return kind == Kind.ACCELERANDO || kind == Kind.RITARDANDO || kind == Kind.RALLENTANDO;
    }

    /** Each logical row must have one upper and one lower staff in printed order. */
    static List<Float> grandStaffTops(
            List<PrintedDashSpan.SystemBand> systems, List<PlayingTechniqueDetector.Staff> staffs,
            int height) {
        if (staffs.size() != systems.size() * 2) return List.of();
        var tops = new ArrayList<Float>(systems.size());
        for (var system : systems) {
            PlayingTechniqueDetector.Staff upper = null, lower = null;
            for (var staff : staffs) {
                float center = (staff.top() + staff.bottom()) * .5f / height;
                if (center < system.top() || center > system.bottom()) continue;
                if (staff.index() == 0 && upper == null) upper = staff;
                else if (staff.index() == 1 && lower == null) lower = staff;
                else return List.of();
            }
            if (upper == null || lower == null || upper.bottom() >= lower.top()) return List.of();
            tops.add(upper.top() / height);
        }
        return List.copyOf(tops);
    }

    static List<PrintedDashSpan.SystemBand> printedOwnershipSystems(
            List<PrintedDashSpan.SystemBand> systems,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height) {
        var proved = new ArrayList<PrintedDashSpan.SystemBand>();
        for (var system : systems) {
            PlayingTechniqueDetector.Staff owner = null;
            for (var staff : staffs) {
                float center = (staff.top() + staff.bottom()) * .5f / height;
                if (center < system.top() || center > system.bottom()) continue;
                if (owner != null || staff.index() != 0 || staff.count() != 1) return systems;
                owner = staff;
            }
            if (owner == null) return systems;
            float gap = owner.gap();
            float[] firstWitness = null;
            float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
            float bottoms = 0, gaps = 0;
            int witnesses = 0;
            for (float part : STAFF_PROBE_FRACTIONS) {
                float x = (system.left() + (system.right() - system.left()) * part) * width;
                var found =
                        PrintedDirectionStaff.printedRules(
                                gray, width, height, x, owner.bottom(), gap);
                if (found == null) continue;
                if (firstWitness != null
                        && (Math.abs(
                                                (firstWitness[0] - 4 * firstWitness[1])
                                                        - (found[0] - 4 * found[1]))
                                        > gap * .2f
                                || Math.abs(firstWitness[1] - found[1]) > gap * .08f))
                    return systems;
                if (firstWitness == null) firstWitness = found;
                witnesses++;
                bottoms += found[0];
                gaps += found[1];
                minX = Math.min(minX, x);
                maxX = Math.max(maxX, x);
            }
            if (witnesses < 2 || maxX - minX < gap * 6) return systems;
            float bottom = bottoms / witnesses, spacing = gaps / witnesses;
            float top = bottom - 4 * spacing;
            if (Math.abs(top - owner.top()) > gap * .35f
                    || Math.abs(spacing - gap) > gap * .12f
                    || top / height < system.top() - gap / height * .3f
                    || bottom / height > system.bottom() + gap / height * .3f) return systems;
            proved.add(
                    new PrintedDashSpan.SystemBand(
                            system.left(),
                            system.right(),
                            top / height,
                            bottom / height,
                            system.lastColumn()));
        }
        return List.copyOf(proved);
    }
}
