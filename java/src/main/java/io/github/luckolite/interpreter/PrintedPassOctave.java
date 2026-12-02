// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import java.util.regex.Pattern;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Written octave instructions scoped to a proved second traversal of a delimited passage. */
public final class PrintedPassOctave {
    private static final String SOURCE = "printed-second-pass-octave:v1";
    private static final String RESET_SOURCE = "printed-second-pass-octave-reset:v1";
    private static final Pattern START = Pattern.compile("play (8v[ab]) (?:second|2nd) time(?: only)?");
    private static final Pattern RESET = Pattern.compile("play as written (?:first|1st) and (?:second|2nd) times?");
    private PrintedPassOctave() {}

    private record Caption(int measure, PlayingTechniqueDetector.Word word) {}
    private record Span(int start, int end, int shift) {}

    static ScorePageInterpretation capture(ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray, int width, int height, int physicalPage) {
        if (physicalPage < 0 || gray == null || gray.length != (long) width * height) return score;
        var starts = new ArrayList<Caption>();
        var resets = new ArrayList<Caption>();
        for (var word : words) {
            int shift = instruction(word.text());
            if (shift == 0 && !isReset(word.text())) continue;
            int measure = owner(score.measures(), staffs, word, gray, width, height, shift != 0);
            if (measure < 0 || tiedOpening(score.notes(), measure)) continue;
            (shift == 0 ? resets : starts).add(new Caption(measure, word));
        }
        if (starts.isEmpty() || resets.isEmpty()) return score;
        var events = new ArrayList<>(score.expressiveEvents());
        for (var start : starts) {
            int first = start.measure();
            int shift = instruction(start.word().text());
            if (score.playbackDirections().stream().noneMatch(mark ->
                    mark.measureBoundary() == first && mark.kind() == ScorePlaybackDirection.Kind.SEGNO)
                    || starts.stream().anyMatch(other -> other.measure() == first
                            && instruction(other.word().text()) != shift)) continue;
            int next = starts.stream().mapToInt(Caption::measure).filter(bar -> bar > first)
                    .min().orElse(score.measures().size());
            var end = resets.stream().filter(c -> c.measure() > first && c.measure() < next)
                    .min(Comparator.comparingInt(Caption::measure));
            if (end.isEmpty()) continue;
            int last = end.get().measure();
            if (score.notes().stream().anyMatch(note -> note.measureIndex() >= first
                    && note.measureIndex() < last && (note.staffIndex() != 0 || note.staffCount() != 1)))
                continue;
            String id = SOURCE + ":" + physicalPage + ":" + first;
            if (events.stream().anyMatch(e -> e.eventId().equals(id))) continue;
            events.add(new ScoreExpressiveEvent(id, Kind.UNRESOLVED_DIRECTION,
                    Optional.of(new ScoreAnchor(first, 0)), Optional.of(new ScoreAnchor(last, 0)),
                    Scope.UNRESOLVED, 0, 1, Optional.empty(), Strength.UNSPECIFIED, "",
                    List.of(new Evidence(SOURCE, physicalPage, start.word().left(), 0, 1, start.word().text()),
                            new Evidence(RESET_SOURCE, physicalPage, end.get().word().left(), 0, 1,
                                    end.get().word().text()))));
        }
        return events.size() == score.expressiveEvents().size() ? score : score.withExpressiveEvents(events);
    }

    private static int owner(List<MeasureRegion> measures, List<PlayingTechniqueDetector.Staff> staffs,
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height, boolean start) {
        int found = -1;
        float middle = (word.left() + word.right()) * .5f;
        for (int m = 0; m < measures.size(); m++) {
            var bar = measures.get(m);
            if (middle < bar.left() || middle > bar.right() || !start && word.left() < bar.left()) continue;
            for (var staff : staffs) {
                if (staff.count() != 1 || staff.index() != 0 || staff.gap() < 6) continue;
                float center = (staff.top() + staff.bottom()) * .5f / height;
                float clearance = staff.top() - word.bottom() * height;
                if (center < bar.top() || center > bar.bottom() || clearance < staff.gap() * .25f
                        || clearance > staff.gap() * 6
                        || start && (Math.abs(word.left() - bar.left()) * width > staff.gap() * 3
                                || middle > (bar.left() + bar.right()) * .5f)) continue;
                var rails = PrintedDirectionStaff.printedRules(
                        gray, width, height, middle * width, staff.bottom(), staff.gap());
                if (rails == null || Math.abs(rails[0] - staff.bottom()) > staff.gap() * .6f
                        || Math.abs(rails[1] - staff.gap()) > staff.gap() * .15f) continue;
                if (found >= 0 && found != m) return -1;
                found = m;
            }
        }
        return found;
    }

    private static boolean tiedOpening(List<ScoreNoteEvent> notes, int measure) {
        float first = Float.POSITIVE_INFINITY;
        for (var note : notes) if (note.measureIndex() == measure && note.staffCount() == 1)
            first = Math.min(first, note.positionInMeasure());
        for (var note : notes) if (note.measureIndex() == measure && note.staffCount() == 1
                && Math.abs(note.positionInMeasure() - first) < .006f && note.tiedFromPrevious()) return true;
        return false;
    }

    private static int instruction(String text) {
        var caption = START.matcher(normalize(text));
        if (!caption.matches()) return 0;
        return caption.group(1).equals("8vb") ? -12 : 12;
    }

    private static boolean isReset(String text) {
        return RESET.matcher(normalize(text)).matches();
    }

    private static String normalize(String text) {
        return text.toLowerCase(Locale.ROOT).strip().replaceAll("\\s+", " ").replaceFirst("[.!]$", "");
    }

    private static Span span(ScoreExpressiveEvent event, int measures) {
        if (!event.eventId().startsWith(SOURCE + ":") || event.kind() != Kind.UNRESOLVED_DIRECTION
                || event.scope() != Scope.UNRESOLVED || event.staffIndex() != 0 || event.staffCount() != 1
                || event.start().isEmpty() || event.end().isEmpty() || event.evidence().size() != 2)
            return null;
        var start = event.start().get();
        var end = event.end().get();
        var caption = event.evidence().get(0);
        var reset = event.evidence().get(1);
        int shift = instruction(caption.printedText());
        if (start.quarterBeatOffset() != 0 || end.quarterBeatOffset() != 0
                || end.measureIndex() <= start.measureIndex() || end.measureIndex() >= measures
                || !caption.sourceId().equals(SOURCE) || !reset.sourceId().equals(RESET_SOURCE)
                || caption.staffIndex() != 0 || caption.staffCount() != 1
                || reset.staffIndex() != 0 || reset.staffCount() != 1
                || reset.pageIndex() != caption.pageIndex() || shift == 0 || !isReset(reset.printedText())) return null;
        return new Span(start.measureIndex(), end.measureIndex(), shift);
    }

    /** Match only the second complete contiguous visit to all written measures in a span. */
    public static Map<String, Integer> occurrenceShifts(
            List<ScoreExpressiveEvent> events, ScoreNavigationPlan plan) {
        var spans = events.stream().map(e -> span(e, plan.sourceMeasureCount())).filter(Objects::nonNull).toList();
        if (spans.isEmpty()) return Map.of();
        var counts = new HashMap<Integer, Integer>();
        var second = new HashMap<Integer, ScoreNavigationTraversal.Occurrence>();
        for (var visit : plan.traversal().occurrences()) {
            int bar = visit.start().measureIndex();
            if (visit.start().quarterBeatOffset() == 0 && visit.end().equals(new ScoreAnchor(bar + 1, 0))
                    && counts.merge(bar, 1, Integer::sum) == 2) second.put(bar, visit);
        }
        var result = new HashMap<String, Integer>();
        for (var span : spans) {
            var visits = new ArrayList<String>();
            double priorEnd = Double.NaN;
            for (int bar = span.start(); bar < span.end(); bar++) {
                var visit = second.get(bar);
                if (visit == null || Double.isFinite(priorEnd) && visit.performanceStartBeat() != priorEnd) break;
                visits.add(visit.occurrenceId());
                priorEnd = visit.performanceEndBeat();
            }
            if (visits.size() != span.end() - span.start()) continue;
            for (String id : visits) result.merge(id, span.shift(), (a, b) -> a.equals(b) ? a : 0);
        }
        return Map.copyOf(result);
    }
}
