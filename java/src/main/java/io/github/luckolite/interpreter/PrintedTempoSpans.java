// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;
import static io.github.luckolite.interpreter.ScoreExpressiveEvent.*;

/** Connects proved text, extension ink, and numeric endpoints without converting pixels to beats. */
final class PrintedTempoSpans {
    static final boolean PACKS_LAST_COLUMNS = PrintedTempoSpanPolicy.PACKS_LAST_COLUMNS;
    static final float[] STAFF_PROBE_FRACTIONS = {.125f, .25f, .375f, .5f, .625f, .75f, .875f};
    private static final java.util.regex.Pattern FASTER =
            PrintedTempoSpanPolicy.CACHES_QUERIES ? java.util.regex.Pattern.compile("(?i)\\s*(?:[mpf]{1,3}\\s+)?faster\\s*[-.!]*\\s*") : null;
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
        if (PrintedTempoSpanPolicy.RESTORES_DOTTED_SPANS) {
            score = closingDottedRitardando(score, words, staffs, gray, width, height);
        }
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
        List<PrintedDashChains.Run> dotRuns;
        if (PrintedTempoSpanPolicy.RESTORES_DOTTED_SPANS) {
            boolean dottedRestoration = !grandStaff && score.expressiveEvents().stream()
                    .anyMatch(e -> e.kind() == Kind.TEMPO_PRIMO && e.start().isPresent())
                    && score.expressiveEvents().stream().anyMatch(e -> e.kind() == Kind.ACCELERANDO
                            && e.end().isEmpty());
            dotRuns = dottedRestoration
                    ? PrintedTempoSpanPolicy.detectTempoDots(gray, width, height, gap)
                    : List.<PrintedDashChains.Run>of();
            if (runs.isEmpty() && dotRuns.isEmpty()) return score;
        } else if (runs.isEmpty()) return score;
        var systems = new ArrayList<PrintedDashSpan.SystemBand>();
        int[] row = new int[score.measures().size()];
        PrintedTempoSpanSystems.project(score, gy, systems, row);
        var upperStaffTops = grandStaff ? PrintedTempoSpanOwnership.grandStaffTops(systems, staffs, height) : List.<Float>of();
        if (grandStaff && upperStaffTops.isEmpty()) return score;
        var ownershipSystems = grandStaff ? systems : PrintedTempoSpanOwnership.printedOwnershipSystems(systems, staffs, gray, width, height);
        java.util.function.Function<SpanQuery, Optional<PrintedDashSpan.Span>> follow;
        IdentityHashMap<ScoreExpressiveEvent, Claim> competingEvidence;
        if (PrintedTempoSpanPolicy.CACHES_QUERIES) {
            var spanCache = new HashMap<SpanQuery, Optional<PrintedDashSpan.Span>>();
            follow =
                    query -> spanCache.computeIfAbsent(query, key ->
                            PrintedDashSpan.follow(runs, systems, key.word(), gx, gy,
                                    ownershipSystems == systems ? List.of() : ownershipSystems,
                                    key.system()));
            competingEvidence = new IdentityHashMap<ScoreExpressiveEvent, Claim>();
        }
        var events = PrintedTempoSpanPolicy.CACHES_QUERIES
                ? new ArrayList<ScoreExpressiveEvent>(score.expressiveEvents().size())
                : new ArrayList<ScoreExpressiveEvent>();
        ArrayList<ScoreExpressiveEvent> promotedFaster;
        if (PrintedTempoSpanPolicy.PROMOTES_FASTER_CAPTIONS) promotedFaster = new ArrayList<>();
        for (var event : score.expressiveEvents()) {
            if (PrintedTempoSpanPolicy.PROMOTES_FASTER_CAPTIONS) {
                if (promotedFaster.stream().anyMatch(prior -> sameFasterCaption(prior, event, gx))) continue;
            }
            boolean faster = bareFaster(event);
            if ((!PrintedTempoSpanOwnership.gradual(event.kind())
                            && !(PrintedTempoSpanPolicy.CACHES_QUERIES ? faster : bareFaster(event)))
                    || event.end().isPresent()) {
                events.add(event);
                continue;
            }
            var measure = ExpressionColumns.measureOf(event);
            if (PrintedTempoSpanPolicy.RESTORES_SILENT_OPENINGS) {
                if (grandStaff && measure.isPresent()) {
                    var silent = silentSystemOpening(score, event, measure.getAsInt(), row, words,
                            runs, systems, upperStaffTops, gray, width, height, gap);
                    if (silent.isPresent()) {
                        var span = silent.get();
                        if (events.stream().noneMatch(previous -> previous.eventId().equals(span.eventId())))
                            events.add(span);
                        continue;
                    }
                }
            }
            if (measure.isEmpty() || grandStaff && (event.staffIndex() != 0 || event.staffCount() != 2)) {
                events.add(event);
                continue;
            }
            if (PrintedTempoSpanPolicy.RESTORES_DOTTED_SPANS) {
                if (event.kind() == Kind.ACCELERANDO && !dotRuns.isEmpty()) {
                    var dotted = dottedRestoration(
                            score, event, words, dotRuns, systems, ownershipSystems, row,
                            measure.getAsInt(), gx, gy);
                    if (dotted.isPresent()) {
                        events.add(dotted.get());
                        continue;
                    }
                }
            }
            // This zero is an ordering sentinel only; unresolved starts remain absent in output.
            ScoreAnchor start = event.start().orElse(new ScoreAnchor(measure.getAsInt(), 0));
            ScoreAnchor endpoint = null;
            boolean conflict = false;
            float endpointX = Float.NaN;
            boolean open = false;
            HashSet<String> sourceTexts;
            if (PrintedTempoSpanPolicy.CACHES_QUERIES) {
                sourceTexts = new HashSet<String>();
                for (var evidence : event.evidence())
                    if (evidence.sourceId().equals("printed-expression-word"))
                        sourceTexts.add(evidence.printedText());
            }
            for (var word : words) {
                Optional<PrintedDashSpan.Span> span;
                if (PrintedTempoSpanPolicy.CACHES_QUERIES) {
                    if (!sourceTexts.contains(word.text()) || grandStaff && event.evidence().stream().noneMatch(e ->
                            e.sourceId().equals("printed-expression-word") && e.printedText().equals(word.text())
                                    && Math.abs(e.visualX() - word.left()) <= gx * .25f)) continue;
                    var wordQuery = query(word, row[measure.getAsInt()]);
                    span = grandStaff ? PrintedDashSpan.followAboveGrandStaff(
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
                } else {
                    if (event.evidence().stream()
                            .noneMatch(
                                    e ->
                                            e.sourceId().equals("printed-expression-word")
                                                    && e.printedText().equals(word.text())
                                                    && (!grandStaff || Math.abs(e.visualX() - word.left()) <= gx * .25f)))
                        continue;
                    span = grandStaff
                            ? PrintedDashSpan.followAboveGrandStaff(
                                    runs, systems, new PrintedDashSpan.WordBox(
                                            word.left(), word.right(), word.top(), word.bottom()),
                                    gx, gy, upperStaffTops, row[measure.getAsInt()])
                            : PrintedDashSpan.follow(
                                    runs,
                                    systems,
                                    new PrintedDashSpan.WordBox(
                                            word.left(), word.right(), word.top(), word.bottom()),
                                    gx,
                                    gy,
                                    ownershipSystems == systems ? List.of() : ownershipSystems,
                                    row[measure.getAsInt()]);
                    if (span.isPresent()
                            && ownershipSystems != systems
                            && competingClaim(
                                    event,
                                    span.get(),
                                    score,
                                    words,
                                    runs,
                                    systems,
                                    ownershipSystems,
                                    row,
                                    gx,
                                    gy)) continue;
                }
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
            if (endpoint == null || conflict || open
                    || (PrintedTempoSpanPolicy.PROMOTES_FASTER_CAPTIONS
                            ? faster && !increasingNumericSpan(score, event, start, endpoint) : faster)) {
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
            if (PrintedTempoSpanPolicy.PROMOTES_FASTER_CAPTIONS) {
                if (faster) {
                    promotedFaster.add(event);
                    events.removeIf(prior -> sameFasterCaption(prior, event, gx));
                }
            }
            events.add(
                    new ScoreExpressiveEvent(
                            event.eventId(),
                            PrintedTempoSpanPolicy.PROMOTES_FASTER_CAPTIONS && faster
                                    ? Kind.ACCELERANDO : event.kind(),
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

    static final String SILENT_START = "printed-silent-tempo-span:";

    /** Reassign a low neighboring system's word only to a fully silent, independently proved bar. */
    private static Optional<ScoreExpressiveEvent> silentSystemOpening(
            ScorePageInterpretation score, ScoreExpressiveEvent event, int previous, int[] rows,
            List<PlayingTechniqueDetector.Word> words, List<PrintedDashChains.Run> runs,
            List<PrintedDashSpan.SystemBand> systems, List<Float> upperTops,
            byte[] gray, int width, int height, float gap) {
        if (event.staffIndex() != 1 || event.staffCount() != 2
                || (event.kind() != Kind.RITARDANDO && event.kind() != Kind.RALLENTANDO)
                || previous >= rows.length) return Optional.empty();
        int row = rows[previous] + 1;
        if (row >= systems.size()) return Optional.empty();
        int opening = previous + 1;
        while (opening < rows.length && rows[opening] < row) opening++;
        if (opening + 1 >= rows.length || rows[opening + 1] != row) return Optional.empty();

        int restLanes = 0;
        for (var rest : score.rests()) {
            if (rest.measureIndex() != opening) continue;
            if (!rest.isFullMeasure() || rest.staffCount() != 2
                    || rest.staffIndex() < 0 || rest.staffIndex() > 1) return Optional.empty();
            restLanes |= 1 << rest.staffIndex();
        }
        final int start = opening;
        if (restLanes != 3 || score.notes().stream().anyMatch(note -> note.measureIndex() == start))
            return Optional.empty();

        float gx = gap / width, gy = gap / height, staffTop = upperTops.get(row);
        var bar = score.measures().get(opening);
        var next = score.measures().get(opening + 1);
        ScoreExpressiveEvent found = null;
        for (var word : words) {
            if (word.left() < bar.left() - gx || word.left() > bar.left() + gx * 2
                    || word.right() >= bar.left() + (bar.right() - bar.left()) * .4f
                    || word.bottom() > staffTop - gy * .25f
                    || staffTop - word.bottom() > gy * 4.25f
                    || event.evidence().stream().noneMatch(e -> e.sourceId().equals("printed-expression-word")
                            && e.printedText().equals(word.text())
                            && Math.abs(e.visualX() - word.left()) <= gx * .25f)) continue;
            var span = PrintedDashSpan.followAboveGrandStaff(runs, systems,
                    new PrintedDashSpan.WordBox(word.left(), word.right(), word.top(), word.bottom()),
                    gx, gy, upperTops, row);
            if (span.isEmpty() || span.get().lastSystem() != row) continue;
            var run = span.get().runs().get(0);
            if (run.right() < next.left() - gx || run.right() > next.left() + gx * 1.25f) continue;
            float railBottom = staffTop * height + gap * 4;
            var firstRails = PrintedDirectionStaff.printedRules(
                    gray, width, height, (run.left() + run.right()) * width * .5f, railBottom, gap);
            var lastRails = PrintedDirectionStaff.printedRules(
                    gray, width, height, (run.left() + run.right() * 3) * width * .25f, railBottom, gap);
            if (firstRails == null || lastRails == null
                    || Math.abs(firstRails[0] - railBottom) > gap * .5f
                    || Math.abs(lastRails[0] - firstRails[0]) > gap * .25f) continue;
            if (found != null && Math.abs(found.evidence().get(0).visualX() - word.left()) > gx * .25f)
                return Optional.empty();
            var evidence = List.of(
                    new Evidence("printed-expression-word", 0, word.left(), 0, 2, word.text()),
                    new Evidence(SOURCE, 0, run.right(), 0, 2, word.text()));
            found = new ScoreExpressiveEvent(SILENT_START + event.kind() + ":" + opening, event.kind(),
                    Optional.of(new ScoreAnchor(opening, 0)), Optional.of(new ScoreAnchor(opening + 1, 0)),
                    Scope.SCORE, 0, 2, Optional.empty(), event.strength(), event.qualifierText(), evidence);
        }
        return Optional.ofNullable(found);
    }

    private record ClosingDots(int measure, int end, PlayingTechniqueDetector.Staff staff,
            float attackX, float left, float right, float y) {}

    @FunctionalInterface
    interface ClosingWordReader {
        OcrText read(int left, int top, int right, int bottom, int scale) throws Exception;
    }

    /** Tight crop only at the beginning of an already corroborated closing dotted extension. */
    static List<PlayingTechniqueDetector.Word> supplementClosingWord(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height,
            ClosingWordReader reader) {
        var candidate = closingDots(score, staffs, gray, width, height);
        if (candidate.isEmpty()) return words;
        var dots = candidate.get();
        if (words.stream().anyMatch(w -> ownsClosingWord(w, dots, width, height))) return words;
        float gap = dots.staff.gap();
        int left = Math.max(0, Math.round(dots.left - 4.4f * gap));
        int right = Math.min(width, Math.round(dots.left - .10f * gap));
        int top = Math.max(0, Math.round(dots.y - 2.4f * gap));
        int bottom = Math.min(height, Math.round(dots.y + .65f * gap));
        if (right <= left || bottom <= top) return words;
        try {
            PlayingTechniqueDetector.Word accepted = null;
            for (int scale : new int[] {2, 3}) {
                var text = reader.read(left, top, right, bottom, scale);
                if (text == null || !closingRitText(text.text())) return words;
                PlayingTechniqueDetector.Word word = null;
                for (var block : text.blocks())
                    for (var line : block.lines())
                        for (var element : line.elements()) {
                            var box = element.box();
                            if (box == null || !closingRitText(element.text())) continue;
                            var token = new PlayingTechniqueDetector.Word(element.text().strip(),
                                    (left + box.left / (float) scale) / width,
                                    (top + box.top / (float) scale) / height,
                                    (left + box.right / (float) scale) / width,
                                    (top + box.bottom / (float) scale) / height);
                            if (!ownsClosingWord(token, dots, width, height) || word != null)
                                return words;
                            word = token;
                        }
                if (word == null) return words;
                if (accepted != null
                        && Math.abs(accepted.left() - word.left()) * width > gap * .35f) return words;
                accepted = word;
            }
            var result = new ArrayList<>(words);
            result.add(accepted);
            return List.copyOf(result);
        } catch (Exception unavailable) {
            return words;
        }
    }

    private static boolean closingRitText(String value) {
        return value != null && value.strip().matches("(?i)(?:rit|ritard|ritardando)\\.?");
    }

    private static boolean ownsClosingWord(
            PlayingTechniqueDetector.Word word, ClosingDots dots, int width, int height) {
        if (word == null || !closingRitText(word.text())) return false;
        float gap = dots.staff.gap();
        float left = word.left() * width, right = word.right() * width;
        return left >= dots.attackX - 1.5f * gap && left <= dots.attackX + .55f * gap
                && right > left && Math.abs(right - dots.left) <= gap * 1.65f
                && word.top() * height <= dots.y
                && Math.abs(word.bottom() * height - dots.y) <= gap * .7f;
    }

    private static ScorePageInterpretation closingDottedRitardando(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        if (words.stream().noneMatch(w -> w != null && closingRitText(w.text()))) return score;
        var candidate = closingDots(score, staffs, gray, width, height);
        if (candidate.isEmpty()) return score;
        var dots = candidate.get();
        var matching = words.stream().filter(w -> ownsClosingWord(w, dots, width, height)).toList();
        if (matching.isEmpty()) return score;
        var word = matching.get(0);
        if (matching.stream().anyMatch(w -> Math.abs(w.left() - word.left()) * width
                > dots.staff.gap() * .45f)) return score;
        var start = new ScoreAnchor(dots.measure, 0);
        var end = new ScoreAnchor(dots.end, 0);
        int count = dots.staff.count();
        var events = new ArrayList<>(score.expressiveEvents());
        events.removeIf(event -> event.kind() == Kind.RITARDANDO && event.staffIndex() == 0
                && event.staffCount() == count && event.evidence().stream().anyMatch(e ->
                        e.sourceId().equals("printed-expression-word") && closingRitText(e.printedText())
                                && Math.abs(e.visualX() - word.left()) * width < dots.staff.gap() * .4f));
        events.add(new ScoreExpressiveEvent("printed-closing-ritardando:" + dots.measure + ":" + count,
                Kind.RITARDANDO, Optional.of(start), Optional.of(end), Scope.SCORE,
                0, count, Optional.empty(), Strength.UNSPECIFIED, "", List.of(
                        new Evidence("printed-expression-word", 0, word.left(), 0, count, word.text()),
                        new Evidence(SOURCE, 0, dots.right / width, 0, count, word.text()))));
        return score.withExpressiveEvents(events);
    }

    private static Optional<ClosingDots> closingDots(ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] gray, int width, int height) {
        if (gray == null || gray.length != (long) width * height || score.measures().size() < 3)
            return Optional.empty();
        int end = score.measures().size() - 1;
        var last = score.measures().get(end);
        var ending = score.expressiveEvents().stream()
                .filter(e -> e.kind() == Kind.FERMATA && e.staffIndex() == 0
                        && ScoreFermataDetector.targetIndices(score, e).stream()
                                .anyMatch(i -> score.notes().get(i).measureIndex() == end))
                .flatMap(e -> e.evidence().stream()).filter(e -> e.sourceId().equals("fermata-raw-ink"))
                .toList();
        if (ending.size() != 1) return Optional.empty();
        var upper = staffs.stream().filter(s -> s.index() == 0 && s.count() == ending.get(0).staffCount()
                && ((s.top() + s.bottom()) * .5f / height) >= last.top()
                && ((s.top() + s.bottom()) * .5f / height) <= last.bottom()).toList();
        if (upper.size() != 1) return Optional.empty();
        var staff = upper.get(0);
        var notes = score.notes().stream().filter(n -> n.staffIndex() == 0
                && n.staffCount() == staff.count() && n.kind() == ScoreNoteEvent.Kind.PITCHED).toList();
        var finalNotes = notes.stream().filter(n -> n.measureIndex() == end).toList();
        if (finalNotes.size() != 1 || finalNotes.get(0).leadingRestBeats() > 0
                || finalNotes.get(0).unbeamedDurationBeats() < 2
                || score.rests().stream().anyMatch(r -> r.measureIndex() == end && r.staffIndex() == 0))
            return Optional.empty();
        float finalX = (last.left() + finalNotes.get(0).positionInMeasure()
                * (last.right() - last.left())) * width;
        float gap = staff.gap();
        if (Math.abs(ending.get(0).visualX() * width - finalX) > gap * .55f
                || !closingBarline(gray, width, height, staff, last.right() * width)) return Optional.empty();
        int rowFirst = end;
        while (rowFirst > 0 && Math.abs(score.measures().get(rowFirst - 1).top() - last.top()) * height
                <= gap) rowFirst--;
        if (end - rowFirst < 2 || gap < 8 || gap > 36) return Optional.empty();
        int left = Math.max(0, Math.round(score.measures().get(rowFirst).left() * width));
        int right = Math.min(width, Math.round(finalX + gap * .5f));
        int top = Math.max(0, Math.round(staff.top() - 7f * gap));
        int bottom = Math.min(height, Math.round(staff.top() - 4.35f * gap));
        int w = right - left, h = bottom - top;
        if (w <= 0 || h <= 0) return Optional.empty();
        byte[] band = new byte[w * h];
        for (int y = 0; y < h; y++)
            System.arraycopy(gray, (top + y) * width + left, band, y * w, w);
        ClosingDots found = null;
        for (var run : PrintedTempoSpanPolicy.detectTempoDots(band, w, h, gap)) {
            float begin = left + run.left() * w;
            float finish = left + run.right() * w;
            if (finish < finalX - gap * 1.3f || finish > finalX + gap * .35f
                    || run.dashes() < 20) continue;
            for (int measure = rowFirst; measure <= end - 2; measure++) {
                var bar = score.measures().get(measure);
                if (begin < bar.left() * width || begin > bar.right() * width) continue;
                int barIndex = measure;
                var first = notes.stream().filter(n -> n.measureIndex() == barIndex)
                        .min(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
                if (first.isEmpty() || first.get().leadingRestBeats() > 0
                        || score.rests().stream().anyMatch(r -> r.measureIndex() == barIndex
                                && r.staffIndex() == 0 && r.positionInMeasure() < first.get().positionInMeasure()))
                    continue;
                float attack = (bar.left() + first.get().positionInMeasure()
                        * (bar.right() - bar.left())) * width;
                if (begin - attack < gap * 1.5f || begin - attack > gap * 3.8f) continue;
                if (found != null) return Optional.empty();
                found = new ClosingDots(measure, end, staff, attack, begin, finish, top + run.y() * h);
            }
        }
        return Optional.ofNullable(found);
    }

    /** An ending uses two separated through-staff rules, the latter visibly thicker. */
    private static boolean closingBarline(byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff staff, float edge) {
        float gap = staff.gap();
        int left = Math.max(0, Math.round(edge - gap * 1.35f));
        int right = Math.min(width - 1, Math.round(edge + gap * 1.65f));
        int top = Math.max(0, Math.round(staff.top() + gap * .15f));
        int bottom = Math.min(height - 1, Math.round(staff.bottom() - gap * .15f));
        var rules = new ArrayList<int[]>();
        int run = -1;
        for (int x = left; x <= right + 1; x++) {
            int ink = 0;
            if (x <= right)
                for (int y = top; y <= bottom; y++)
                    if ((gray[y * width + x] & 255) < 185) ink++;
            if (ink >= (bottom - top + 1) * .88f) {
                if (run < 0) run = x;
            } else if (run >= 0) {
                rules.add(new int[] {run, x - 1});
                run = -1;
            }
        }
        if (rules.size() != 2) return false;
        var thin = rules.get(0);
        var thick = rules.get(1);
        int thinWidth = thin[1] - thin[0] + 1, thickWidth = thick[1] - thick[0] + 1;
        int separation = thick[0] - thin[1] - 1;
        return thinWidth <= gap * .24f && thickWidth >= gap * .22f
                && thickWidth >= thinWidth * 1.7f && thickWidth <= gap * .72f
                && separation >= gap * .2f && separation <= gap * .8f;
    }

    private static Optional<ScoreExpressiveEvent> dottedRestoration(
            ScorePageInterpretation score, ScoreExpressiveEvent event, List<PlayingTechniqueDetector.Word> words,
            List<PrintedDashChains.Run> dots, List<PrintedDashSpan.SystemBand> systems,
            List<PrintedDashSpan.SystemBand> printed, int[] rows, int startBar, float gx, float gy) {
        if (startBar < 0 || startBar >= rows.length || printed == systems) return Optional.empty();
        var start = new ScoreAnchor(startBar, 0);
        if (event.start().isPresent() && !event.start().get().equals(start)) return Optional.empty();
        var region = score.measures().get(startBar);
        var first = score.notes().stream()
                .filter(n -> n.measureIndex() == startBar && n.staffIndex() == event.staffIndex()
                        && n.staffCount() == 1 && n.kind() == ScoreNoteEvent.Kind.PITCHED)
                .min(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        if (first.isEmpty()) return Optional.empty();
        float attack = region.left() + first.get().positionInMeasure() * (region.right() - region.left());
        ScoreExpressiveEvent found = null;
        for (var word : words) {
            if (!"accelerando".equalsIgnoreCase(word.text()) || word.left() < region.left() - gx * .2f
                    || word.left() > Math.min(attack, region.left() + gx)
                    || attack - word.left() > gx
                    || event.evidence().stream().noneMatch(e -> e.sourceId().equals("printed-expression-word")
                            && e.printedText().equals(word.text())
                            && Math.abs(e.visualX() - word.left()) < gx * .25f)) continue;
            var span = PrintedDashSpan.follow(dots, systems,
                    new PrintedDashSpan.WordBox(word.left(), word.right(), word.top(), word.bottom()),
                    gx, gy, printed, rows[startBar]);
            if (span.isEmpty() || span.get().end() != PrintedDashSpan.End.CLOSED
                    || span.get().runs().size() < 2) continue;
            var run = span.get().runs().get(span.get().runs().size() - 1);
            for (var next : score.expressiveEvents()) {
                if (next.kind() != Kind.TEMPO_PRIMO || next.scope() != Scope.SCORE
                        || next.start().isEmpty()) continue;
                var end = next.start().get();
                int target = end.measureIndex();
                if (target <= startBar || target >= rows.length || end.quarterBeatOffset() != 0
                        || rows[target] != span.get().lastSystem() || rows[target - 1] != rows[target])
                    continue;
                var last = score.measures().get(target - 1);
                float x = score.measures().get(target).left();
                if (run.right() < last.left() || run.right() > last.right()
                        || x - run.right() > gx * 4) continue;
                if (found != null) {
                    if (!found.end().get().equals(end)) return Optional.empty();
                    continue;
                }
                var evidence = new ArrayList<>(event.evidence());
                evidence.add(new Evidence(SOURCE, event.evidence().get(0).pageIndex(), run.right(),
                        event.staffIndex(), event.staffCount(), word.text()));
                found = new ScoreExpressiveEvent("printed-dotted-tempo-span:" + event.eventId(),
                        event.kind(), Optional.of(start), Optional.of(end), Scope.SCORE,
                        event.staffIndex(), event.staffCount(), Optional.empty(), event.strength(),
                        event.qualifierText(), evidence);
            }
        }
        return Optional.ofNullable(found);
    }

    private static boolean sameFasterCaption(
            ScoreExpressiveEvent a, ScoreExpressiveEvent b, float gapX) {
        return bareFaster(a) && bareFaster(b) && a.targetEventId().isPresent()
                && a.targetEventId().equals(b.targetEventId())
                && Math.abs(a.evidence().get(0).visualX() - b.evidence().get(0).visualX()) <= gapX;
    }

    /** Bare "faster" is gradual only when the full extension ends at a higher explicit rate. */
    private static boolean increasingNumericSpan(
            ScorePageInterpretation score, ScoreExpressiveEvent source,
            ScoreAnchor start, ScoreAnchor end) {
        ScoreTempoChange previous = null;
        boolean conflictingPrevious = false;
        double target = Double.NaN;
        for (var mark : score.tempoChanges()) {
            if (mark.measureIndex() == end.measureIndex() && mark.positionInMeasure() == 0) {
                if (Double.isFinite(target) && target != mark.bpm()) return false;
                target = mark.bpm();
            } else if (mark.measureIndex() < end.measureIndex()) {
                if (mark.measureIndex() > start.measureIndex()
                        || mark.measureIndex() == start.measureIndex() && mark.positionInMeasure() > 0)
                    return false;
                if (previous == null || mark.measureIndex() > previous.measureIndex()
                        || mark.measureIndex() == previous.measureIndex()
                                && mark.positionInMeasure() > previous.positionInMeasure()) {
                    previous = mark;
                    conflictingPrevious = false;
                } else if (mark.measureIndex() == previous.measureIndex()
                        && mark.positionInMeasure() == previous.positionInMeasure()
                        && mark.bpm() != previous.bpm()) conflictingPrevious = true;
            }
        }
        if (previous == null || conflictingPrevious || !(target > previous.bpm())) return false;
        for (var event : score.expressiveEvents()) {
            if (event == source || !switch (event.kind()) {
                case ACCELERANDO, RITARDANDO, RALLENTANDO, RITENUTO,
                     A_TEMPO, TEMPO_PRIMO, TEMPO_MARKING, METRIC_MODULATION -> true;
                default -> false;
            }) continue;
            int bar = event.start().map(ScoreAnchor::measureIndex)
                    .orElseGet(() -> ExpressionColumns.measureOf(event).orElse(-1));
            if (bar >= start.measureIndex() && bar <= end.measureIndex()) return false;
        }
        return true;
    }

    private static final class FasterText {
        private static final java.util.regex.Pattern PATTERN =
                java.util.regex.Pattern.compile("(?i)\\s*(?:[mpf]{1,3}\\s+)?faster\\s*[-.!]*\\s*");
    }

    static boolean bareFaster(ScoreExpressiveEvent event) {
        return event.kind() == Kind.UNRESOLVED_DIRECTION
                && event.evidence().stream()
                        .anyMatch(
                                e ->
                                        e.sourceId().equals("printed-expression-word")
                                                && (PrintedTempoSpanPolicy.CACHES_QUERIES ? FASTER : FasterText.PATTERN)
                                                        .matcher(e.printedText()).matches());
    }

    private static boolean competingClaim(
            ScoreExpressiveEvent source,
            PrintedDashSpan.Span span,
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PrintedDashChains.Run> runs,
            List<PrintedDashSpan.SystemBand> systems,
            List<PrintedDashSpan.SystemBand> printed,
            int[] row,
            float gx,
            float gy) {
        for (var event : score.expressiveEvents()) {
            if (event == source || sameFasterCaption(source, event, gx)
                    || (!PrintedTempoSpanOwnership.gradual(event.kind()) && !bareFaster(event))) continue;
            var measure = ExpressionColumns.measureOf(event);
            if (measure.isEmpty() || measure.getAsInt() >= row.length) continue;
            for (var word : words) {
                if (event.evidence().stream()
                        .noneMatch(
                                e ->
                                        e.sourceId().equals("printed-expression-word")
                                                && e.printedText().equals(word.text()))) continue;
                var competing =
                        PrintedDashSpan.follow(
                                runs,
                                systems,
                                new PrintedDashSpan.WordBox(
                                        word.left(), word.right(), word.top(), word.bottom()),
                                gx,
                                gy,
                                printed,
                                row[measure.getAsInt()]);
                if (competing.isPresent()
                        && competing.get().runs().stream().anyMatch(span.runs()::contains))
                    return true;
            }
        }
        return false;
    }

    // Measure rectangles include engraving gutters. Only complete independently
    // proved staff rails may narrow ownership; numeric endpoints keep logical bands.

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
        var measure = ExpressionColumns.measureOf(event);
        if (measure.isEmpty() || measure.getAsInt() >= row.length) return null;
        var sourceTexts = new HashSet<String>();
        for (var evidence : event.evidence())
            if (evidence.sourceId().equals("printed-expression-word"))
                sourceTexts.add(evidence.printedText());
        if (sourceTexts.isEmpty()) return null;
        return new Claim(row[measure.getAsInt()], sourceTexts);
    }
}
