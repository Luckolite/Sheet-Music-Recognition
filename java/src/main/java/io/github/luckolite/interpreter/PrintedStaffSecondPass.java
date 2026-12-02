// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** An explicit repeat-pass instruction owns a printed reduced auxiliary staff. */
final class PrintedStaffSecondPass {
    static final String SOURCE = "printed-auxiliary-second-pass:v1";
    static final String OPENING = "printed-auxiliary-opening:v1";

    private PrintedStaffSecondPass() {}

    private record System(int first, int end, List<PlayingTechniqueDetector.Staff> staffs) {}

    static ScorePageInterpretation capture(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height,
            int page) {
        var systems = systems(score.measures(), staffs, height);
        if (systems.isEmpty()) return score;
        var events = new ArrayList<>(score.expressiveEvents());
        int opening = 0, openingCount = systems.get(0).staffs().size();
        for (var system : systems) {
            int count = system.staffs().size();
            boolean continueOpening =
                    openingCount >= 3 && system.first() == opening && count == openingCount;
            for (int staff = 0; staff < count - 1; staff++) {
                var owner = system.staffs().get(staff);
                for (var word : words) {
                    if (!instruction(word.text())
                            || word.bottom() * height > owner.top()
                            || owner.top() - word.bottom() * height > owner.gap() * 3) continue;
                    int first = entrance(score, system, owner, word, width);
                    if (first < 0) continue;
                    int end = first;
                    while (end < system.end()
                            && printedRails(gray, width, height, score.measures().get(end), owner))
                        end++;
                    if (end > first)
                        add(
                                events,
                                mark(
                                        SOURCE,
                                        page,
                                        staff,
                                        count,
                                        first,
                                        end,
                                        word.left(),
                                        word.text()));
                }
            }
            if (!continueOpening) continue;
            for (int m = system.first(); m < system.end(); m++) {
                boolean supported = true;
                for (int staff = 0; staff < count - 1; staff++)
                    if (!printedRails(
                            gray,
                            width,
                            height,
                            score.measures().get(m),
                            system.staffs().get(staff))) supported = false;
                if (!supported) break;
                opening++;
            }
        }
        if (opening > 0 && page > 0)
            for (int staff = 0; staff < openingCount - 1; staff++)
                add(events, mark(OPENING, page, staff, openingCount, 0, opening, 0, ""));
        return events.size() == score.expressiveEvents().size()
                ? score
                : score.withExpressiveEvents(events);
    }

    private static List<System> systems(
            List<MeasureRegion> measures, List<PlayingTechniqueDetector.Staff> staffs, int height) {
        var result = new ArrayList<System>();
        for (int position = 0; position < staffs.size(); ) {
            var first = staffs.get(position);
            int count = first.count();
            if (first.index() != 0 || count < 2 || position + count > staffs.size()) {
                position++;
                continue;
            }
            var group = staffs.subList(position, position + count);
            position += count;
            var principal = group.get(count - 1);
            if (principal.gap() < 10
                    || principal.count() != count
                    || principal.index() != count - 1) continue;
            boolean small = true;
            for (int staff = 0; staff < count - 1; staff++) {
                var lane = group.get(staff);
                if (lane.index() != staff
                        || lane.count() != count
                        || lane.gap() < 6
                        || lane.gap() < principal.gap() * .53f
                        || lane.gap() > principal.gap() * .81f) small = false;
            }
            if (!small) continue;
            int start = -1, end = -1;
            for (int m = 0; m < measures.size(); m++) {
                var bar = measures.get(m);
                if (bar.top() * height <= first.top()
                        && bar.bottom() * height >= principal.bottom()) {
                    if (start < 0) start = m;
                    end = m + 1;
                } else if (start >= 0) break;
            }
            if (start >= 0) result.add(new System(start, end, group));
        }
        return result;
    }

    private static int entrance(
            ScorePageInterpretation score,
            System system,
            PlayingTechniqueDetector.Staff owner,
            PlayingTechniqueDetector.Word word,
            int width) {
        for (int m = system.first(); m < system.end(); m++) {
            var bar = score.measures().get(m);
            if (Math.abs(bar.left() - word.left()) * width > owner.gap() * 3.5f
                    || word.right() >= bar.right()) continue;
            int measure = m;
            if (score.notes().stream()
                    .noneMatch(
                            n ->
                                    n.measureIndex() >= system.first()
                                            && n.measureIndex() < measure
                                            && n.staffIndex() == owner.index()
                                            && n.staffCount() == owner.count())) return m;
        }
        return -1;
    }

    static boolean printedRails(
            byte[] gray,
            int width,
            int height,
            MeasureRegion bar,
            PlayingTechniqueDetector.Staff staff) {
        int votes = 0;
        int offset = Math.max(2, Math.round(staff.gap() * .34f));
        for (int station = 1; station < 10; station++) {
            int x = Math.round((bar.left() + (bar.right() - bar.left()) * station / 10f) * width);
            if (x < 0 || x >= width) continue;
            int lines = 0;
            for (int line = 0; line < 5; line++) {
                int nominal = Math.round(staff.top() + staff.gap() * line);
                for (int y = nominal - 2; y <= nominal + 2; y++) {
                    if (y < offset || y + offset >= height) continue;
                    int grayValue = gray[y * width + x] & 255;
                    if (grayValue <= 170
                            && (gray[(y - offset) * width + x] & 255) >= grayValue + 12
                            && (gray[(y + offset) * width + x] & 255) >= grayValue + 12) {
                        lines++;
                        break;
                    }
                }
            }
            if (lines >= 4) votes++;
        }
        return votes >= 5;
    }

    static List<ScoreExpressiveEvent> continued(
            ScorePageInterpretation previous, ScorePageInterpretation next) {
        if (previous == null
                || next == null
                || previous.firstMeasureNumber() <= 0
                || previous.firstMeasureNumber() + previous.measures().size()
                        != next.firstMeasureNumber()) return List.of();
        var left = previous.clockContextSource().origin();
        var right = next.clockContextSource().origin();
        if (!left.boundDocument()
                || !right.boundDocument()
                || !left.documentSha256().equals(right.documentSha256())
                || left.physicalPageCount() != right.physicalPageCount()
                || left.physicalPageIndex() + 1 != right.physicalPageIndex()) return List.of();
        var outgoing =
                previous.expressiveEvents().stream()
                        .filter(
                                e ->
                                        isSpan(e, SOURCE, previous.measures().size())
                                                && e.end().get().measureIndex()
                                                        == previous.measures().size()
                                                && e.evidence().get(0).pageIndex()
                                                        == left.physicalPageIndex())
                        .toList();
        var incoming =
                next.expressiveEvents().stream()
                        .filter(
                                e ->
                                        isSpan(e, OPENING, next.measures().size())
                                                && e.start().get().measureIndex() == 0
                                                && e.evidence().get(0).pageIndex()
                                                        == right.physicalPageIndex())
                        .toList();
        if (outgoing.size() < 2 || incoming.size() != outgoing.size()) return List.of();
        int count = outgoing.get(0).staffCount();
        int start = outgoing.get(0).start().get().measureIndex();
        int end = incoming.get(0).end().get().measureIndex();
        if (count != outgoing.size() + 1) return List.of();
        var result = new ArrayList<ScoreExpressiveEvent>();
        for (int staff = 0; staff < count - 1; staff++) {
            int lane = staff;
            var marked =
                    outgoing.stream()
                            .filter(
                                    e ->
                                            e.staffIndex() == lane
                                                    && e.staffCount() == count
                                                    && e.start().get().measureIndex() == start)
                            .toList();
            var printed =
                    incoming.stream()
                            .filter(
                                    e ->
                                            e.staffIndex() == lane
                                                    && e.staffCount() == count
                                                    && e.end().get().measureIndex() == end)
                            .toList();
            if (marked.size() != 1 || printed.size() != 1) return List.of();
            if (next.expressiveEvents().stream()
                    .anyMatch(
                            e ->
                                    isSpan(e, SOURCE, next.measures().size())
                                            && e.staffIndex() == lane
                                            && e.staffCount() == count
                                            && e.start().get().measureIndex() < end)) continue;
            var word = marked.get(0).evidence().get(0);
            result.add(
                    mark(
                            SOURCE,
                            right.physicalPageIndex(),
                            staff,
                            count,
                            0,
                            end,
                            word.visualX(),
                            word.printedText()));
        }
        return List.copyOf(result);
    }

    private static boolean isSpan(ScoreExpressiveEvent event, String source, int measureCount) {
        if (!event.eventId().startsWith(source + ":")
                || event.kind() != ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                || event.scope() != ScoreExpressiveEvent.Scope.VOICE
                || event.staffIndex() >= event.staffCount() - 1
                || event.evidence().size() != 1
                || event.start().isEmpty()
                || event.end().isEmpty()) return false;
        var a = event.start().get();
        var b = event.end().get();
        var evidence = event.evidence().get(0);
        return a.quarterBeatOffset() == 0
                && b.quarterBeatOffset() == 0
                && b.measureIndex() > a.measureIndex()
                && b.measureIndex() <= measureCount
                && evidence.sourceId().equals(source)
                && evidence.staffIndex() == event.staffIndex()
                && evidence.staffCount() == event.staffCount()
                && (source.equals(OPENING)
                        ? evidence.printedText().isEmpty()
                        : instruction(evidence.printedText()));
    }

    static ScoreNavigationNoteProjection.Result project(
            ScoreNavigationNoteProjection.Result performance,
            List<ScoreExpressiveEvent> events,
            List<ScoreNoteEvent> notes,
            ScoreNavigationPlan plan) {
        var scopes =
                events.stream().filter(e -> isSpan(e, SOURCE, plan.sourceMeasureCount())).toList();
        if (scopes.isEmpty()) return performance;
        var first = new java.util.HashMap<Integer, String>();
        var counts = new java.util.HashMap<Integer, Integer>();
        for (var visit : plan.traversal().occurrences()) {
            int bar = visit.start().measureIndex();
            if (visit.start().quarterBeatOffset() == 0
                    && visit.end().equals(new ScoreAnchor(bar + 1, 0))) {
                first.putIfAbsent(bar, visit.occurrenceId());
                counts.merge(bar, 1, Integer::sum);
            }
        }
        var projected =
                performance.notes().stream()
                        .filter(
                                note -> {
                                    var source = notes.get(note.sourceIndex());
                                    int bar = source.measureIndex();
                                    if (counts.getOrDefault(bar, 0) != 2
                                            || note.navigationOccurrences().isEmpty()
                                            || !note.navigationOccurrences()
                                                    .get(0)
                                                    .equals(first.get(bar))) return true;
                                    return scopes.stream()
                                            .noneMatch(
                                                    scope ->
                                                            scope.start().get().measureIndex()
                                                                            <= bar
                                                                    && scope.end()
                                                                                    .get()
                                                                                    .measureIndex()
                                                                            > bar
                                                                    && scope.staffIndex()
                                                                            == source.staffIndex()
                                                                    && scope.staffCount()
                                                                            == source.staffCount());
                                })
                        .toList();
        return projected.size() == performance.notes().size()
                ? performance
                : new ScoreNavigationNoteProjection.Result(projected, performance.performedBeats());
    }

    private static void add(List<ScoreExpressiveEvent> events, ScoreExpressiveEvent mark) {
        if (events.stream().noneMatch(e -> e.eventId().equals(mark.eventId()))) events.add(mark);
    }

    static boolean instruction(String text) {
        String phrase = text.toLowerCase(Locale.ROOT).strip().replaceAll("\s+", " ");
        return phrase.equals("2nd time only") || phrase.equals("second time only");
    }

    private static ScoreExpressiveEvent mark(
            String source,
            int page,
            int staff,
            int count,
            int first,
            int end,
            float x,
            String text) {
        String id = source + ":" + page + ":" + first + ":" + staff;
        return new ScoreExpressiveEvent(
                id,
                ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION,
                Optional.of(new ScoreAnchor(first, 0)),
                Optional.of(new ScoreAnchor(end, 0)),
                ScoreExpressiveEvent.Scope.VOICE,
                staff,
                count,
                Optional.empty(),
                ScoreExpressiveEvent.Strength.UNSPECIFIED,
                "",
                List.of(new ScoreExpressiveEvent.Evidence(source, page, x, staff, count, text)));
    }
}
