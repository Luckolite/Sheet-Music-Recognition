// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Connects proved text, extension ink, and numeric endpoints without converting pixels to beats. */
final class PrintedTempoSpans {
    static final float[] STAFF_PROBE_FRACTIONS = {.125f, .25f, .375f, .5f, .625f, .75f, .875f};
    private static final java.util.regex.Pattern FASTER = java.util.regex.Pattern.compile("(?i)\\s*(?:[mpf]{1,3}\\s+)?faster\\s*[-.!]*\\s*");
    static final String SOURCE = "printed-tempo-dash-span";
    static final String OPEN_HINT = "printed-tempo-dash-page-edge-v1:";
    static final String END_HINT = "printed-tempo-dash-end-v1:";

    static final java.util.regex.Pattern COUNTED_ACCELERATION =
            java.util.regex.Pattern.compile(
                    "(?i)^accell?erando\\s+[^=0-9]*=\\s*([0-9]{2,3})[.)]?$");

    static ScorePageInterpretation apply(
            ScorePageInterpretation input,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height) {
        var score = PrintedTempoSpanOwnership.countedRestAcceleration(input, words, staffs, height);
        if (staffs.isEmpty() || width <= 0 || height <= 0) return score;
        int count = staffs.get(0).count();
        if ((count != 1 && count != 2) || staffs.stream().anyMatch(s -> s.count() != count))
            return score;
        boolean grandStaff = count == 2;
        boolean eligible =
                score.expressiveEvents().stream()
                        .anyMatch(e -> (PrintedTempoSpanOwnership.gradual(e.kind()) || bareFaster(e)) && e.end().isEmpty());
        if (!eligible) return score;
        var sizes = staffs.stream().map(PlayingTechniqueDetector.Staff::gap).sorted().toList();
        float gap = sizes.get(sizes.size() / 2), gx = gap / width, gy = gap / height;
        var runs = PrintedDashChains.detect(gray, width, height, gap, grandStaff);
        if (runs.isEmpty()) return score;
        var systems = new ArrayList<PrintedDashSpan.SystemBand>();
        int[] row = new int[score.measures().size()];
        for (int i = 0; i < score.measures().size(); i++) {
            var m = score.measures().get(i);
            if (systems.isEmpty()
                    || Math.abs(m.top() - systems.get(systems.size() - 1).top()) > gy * 2)
                systems.add(
                        new PrintedDashSpan.SystemBand(
                                m.left(), m.right(), m.top(), m.bottom(), Float.NaN));
            else {
                var s = systems.remove(systems.size() - 1);
                systems.add(
                        new PrintedDashSpan.SystemBand(
                                Math.min(s.left(), m.left()),
                                Math.max(s.right(), m.right()),
                                Math.min(s.top(), m.top()),
                                Math.max(s.bottom(), m.bottom()),
                                s.lastColumn()));
            }
            row[i] = systems.size() - 1;
        }
        float[] lastColumns = new float[systems.size()];
        Arrays.fill(lastColumns, Float.NaN);
        for (var n : score.notes()) {
            var m = score.measures().get(n.measureIndex());
            int at = row[n.measureIndex()];
            float x = m.left() + n.positionInMeasure() * (m.right() - m.left());
            float prior = lastColumns[at];
            lastColumns[at] = Float.isFinite(prior) ? Math.max(prior, x) : x;
        }
        for (int i = 0; i < systems.size(); i++) {
            var system = systems.get(i);
            systems.set(i, new PrintedDashSpan.SystemBand(system.left(), system.right(),
                    system.top(), system.bottom(), lastColumns[i]));
        }
        var upperStaffTops = grandStaff ? PrintedTempoSpanOwnership.grandStaffTops(systems, staffs, height) : List.<Float>of();
        if (grandStaff && upperStaffTops.isEmpty()) return score;
        var ownershipSystems = grandStaff ? systems : PrintedTempoSpanOwnership.printedOwnershipSystems(systems, staffs, gray, width, height);
        var spanCache = new HashMap<SpanQuery, Optional<PrintedDashSpan.Span>>();
        java.util.function.Function<SpanQuery, Optional<PrintedDashSpan.Span>> follow =
                query -> spanCache.computeIfAbsent(query, key ->
                        PrintedDashSpan.follow(runs, systems, key.word(), gx, gy,
                                ownershipSystems == systems ? List.of() : ownershipSystems,
                                key.system()));
        var competingEvidence = new IdentityHashMap<ScoreExpressiveEvent, Claim>();
        var events = new ArrayList<ScoreExpressiveEvent>(score.expressiveEvents().size());
        for (var event : score.expressiveEvents()) {
            boolean faster = bareFaster(event);
            if ((!PrintedTempoSpanOwnership.gradual(event.kind()) && !faster) || event.end().isPresent()) {
                events.add(event);
                continue;
            }
            var measure = ScoreExpressionDetector.measureOf(event);
            if (measure.isEmpty() || grandStaff && (event.staffIndex() != 0 || event.staffCount() != 2)) {
                events.add(event);
                continue;
            }
            // This zero is an ordering sentinel only; unresolved starts remain absent in output.
            ScoreAnchor start = event.start().orElse(new ScoreAnchor(measure.getAsInt(), 0));
            ScoreAnchor endpoint = null;
            boolean conflict = false;
            float endpointX = Float.NaN;
            boolean open = false;
            var sourceTexts = new HashSet<String>();
            for (var evidence : event.evidence())
                if (evidence.sourceId().equals("printed-expression-word"))
                    sourceTexts.add(evidence.printedText());
            for (var word : words) {
                if (!sourceTexts.contains(word.text()) || grandStaff && event.evidence().stream().noneMatch(e ->
                        e.sourceId().equals("printed-expression-word") && e.printedText().equals(word.text())
                                && Math.abs(e.visualX() - word.left()) <= gx * .25f)) continue;
                var wordQuery = query(word, row[measure.getAsInt()]);
                var span = grandStaff ? PrintedDashSpan.followAboveGrandStaff(
                        runs, systems, wordQuery.word(), gx, gy, upperStaffTops, wordQuery.system())
                        : follow.apply(wordQuery);
                if (span.isPresent()
                        && ownershipSystems != systems
                        && competingClaim(
                                event,
                                span.get(),
                                score,
                                words,
                                row,
                                follow,
                                competingEvidence)) continue;
                if (span.isEmpty()
                        || start.measureIndex() >= row.length
                        || row[start.measureIndex()] != span.get().firstSystem()) continue;
                if (span.get().end() == PrintedDashSpan.End.PAGE_EDGE) {
                    open = true;
                    endpointX = span.get().runs().get(span.get().runs().size() - 1).right();
                    continue;
                }
                var end =
                        PrintedDashEndpoint.numeric(
                                span.get(),
                                systems,
                                score.measures(),
                                score.tempoChanges(),
                                start,
                                gx,
                                gy);
                if (end.isEmpty()) continue;
                if (endpoint != null && !endpoint.equals(end.get())) {
                    conflict = true;
                    break;
                }
                endpoint = end.get();
                endpointX = span.get().runs().get(span.get().runs().size() - 1).right();
            }
            if (open && endpoint == null && !conflict) {
                var evidence = new ArrayList<>(event.evidence());
                var first = evidence.get(0);
                evidence.add(
                        new Evidence(
                                OPEN_HINT + (score.measures().size() - measure.getAsInt()),
                                first.pageIndex(),
                                endpointX,
                                event.staffIndex(),
                                event.staffCount(),
                                first.printedText()));
                events.add(
                        new ScoreExpressiveEvent(
                                event.eventId(),
                                event.kind(),
                                event.start(),
                                Optional.empty(),
                                Scope.UNRESOLVED,
                                event.staffIndex(),
                                event.staffCount(),
                                event.targetEventId(),
                                event.strength(),
                                event.qualifierText(),
                                evidence));
                continue;
            }
            if (endpoint == null || conflict || open || faster) {
                events.add(event);
                continue;
            }
            var evidence = new ArrayList<>(event.evidence());
            var first = evidence.get(0);
            evidence.add(
                    new Evidence(
                            SOURCE,
                            first.pageIndex(),
                            endpointX,
                            event.staffIndex(),
                            event.staffCount(),
                            first.printedText()));
            // Versioned, relative evidence survives page offsets without inventing an onset.
            evidence.add(
                    new Evidence(
                            END_HINT + (endpoint.measureIndex() - measure.getAsInt()),
                            first.pageIndex(),
                            endpointX,
                            event.staffIndex(),
                            event.staffCount(),
                            first.printedText()));
            events.add(
                    new ScoreExpressiveEvent(
                            event.eventId(),
                            event.kind(),
                            event.start(),
                            event.start().isPresent() ? Optional.of(endpoint) : Optional.empty(),
                            event.scope(),
                            event.staffIndex(),
                            event.staffCount(),
                            event.targetEventId(),
                            event.strength(),
                            event.qualifierText(),
                            evidence));
        }
        return score.withExpressiveEvents(events);
    }

    static boolean bareFaster(ScoreExpressiveEvent event) {
        return event.kind() == Kind.UNRESOLVED_DIRECTION
                && event.evidence().stream()
                        .anyMatch(
                                e ->
                                        e.sourceId().equals("printed-expression-word")
                                                && FASTER.matcher(e.printedText()).matches());
    }

    private record SpanQuery(PrintedDashSpan.WordBox word, int system) {}

    private static SpanQuery query(PlayingTechniqueDetector.Word word, int system) {
        return new SpanQuery(
                new PrintedDashSpan.WordBox(word.left(), word.right(), word.top(), word.bottom()),
                system);
    }

    private static boolean competingClaim(
            ScoreExpressiveEvent source,
            PrintedDashSpan.Span span,
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            int[] row,
            java.util.function.Function<SpanQuery, Optional<PrintedDashSpan.Span>> follow,
            Map<ScoreExpressiveEvent, Claim> competingEvidence) {
        for (var event : score.expressiveEvents()) {
            if (event == source) continue;
            Claim claim = competingEvidence.get(event);
            if (claim == null && !competingEvidence.containsKey(event)) {
                claim = claim(event, row);
                competingEvidence.put(event, claim);
            }
            if (claim == null) continue;
            for (var word : words) {
                if (!claim.texts().contains(word.text())) continue;
                var competing = follow.apply(query(word, claim.system()));
                if (competing.isPresent()
                        && competing.get().runs().stream().anyMatch(span.runs()::contains))
                    return true;
            }
        }
        return false;
    }

    private record Claim(int system, Set<String> texts) {}

    private static Claim claim(ScoreExpressiveEvent event, int[] row) {
        if (!PrintedTempoSpanOwnership.gradual(event.kind()) && !bareFaster(event)) return null;
        var measure = ScoreExpressionDetector.measureOf(event);
        if (measure.isEmpty() || measure.getAsInt() >= row.length) return null;
        var sourceTexts = new HashSet<String>();
        for (var evidence : event.evidence())
            if (evidence.sourceId().equals("printed-expression-word"))
                sourceTexts.add(evidence.printedText());
        if (sourceTexts.isEmpty()) return null;
        return new Claim(row[measure.getAsInt()], sourceTexts);
    }

    // Measure rectangles include engraving gutters. Only complete independently
    // proved staff rails may narrow ownership; numeric endpoints keep logical bands.
}
