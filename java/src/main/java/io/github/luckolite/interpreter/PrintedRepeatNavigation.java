// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Converts proved local optical marks only when repeat ownership and pass coverage agree. */
final class PrintedRepeatNavigation {
    record Result(List<ScorePlaybackDirection> directions, List<String> unresolved) {}
    record WrittenBarlines(Set<Integer> forward, Map<Integer, Integer> backward) {}

    private record Region(int start, int end, String id) {}

    private PrintedRepeatNavigation() {}

    static final String CAPTION_ID = "unresolved-repeat-caption:";
    static final String CAPTION_SOURCE = "printed-repeat-caption:v1:";
    static final String UNCLOSED_VOLTA_REPEAT_SOURCE = "printed-repeat-end-unclosed-volta:v1:";
    private static final String UNCLOSED_VOLTA_START_SOURCE = "printed-repeat-start-unclosed-volta:v1:";
    private static final java.util.regex.Pattern CAPTION_SPACES = java.util.regex.Pattern.compile("\\s+");
    private static final java.util.regex.Pattern PLAY_COUNT = java.util.regex.Pattern.compile(
            "play\\s*([1-9][0-9]{0,2})\\s*(?:x|times)", java.util.regex.Pattern.CASE_INSENSITIVE);

    /** A repeat glyph is part of the written score even when its traversal is unresolved. */
    static WrittenBarlines writtenBarlines(ScorePageInterpretation score) {
        Set<Integer> forward = new HashSet<>();
        Map<Integer, Integer> backward = new HashMap<>();
        Set<String> endingGroups = new HashSet<>();
        for (var direction : score.playbackDirections())
            if (direction.kind() == ScorePlaybackDirection.Kind.ENDING)
                endingGroups.add(direction.details().repeatGroupId());
        int count = score.measures().size();
        for (var direction : score.playbackDirections()) {
            var details = direction.details();
            int boundary = direction.measureBoundary();
            boolean opening = direction.kind() == ScorePlaybackDirection.Kind.REPEAT_START;
            if ((!opening && direction.kind() != ScorePlaybackDirection.Kind.REPEAT_END)
                    || details.quarterBeatOffset() != 0 || !hasWrittenRepeatEvidence(details, opening)) continue;
            if (opening && boundary < count)
                forward.add(boundary);
            if (!opening && boundary > 0 && boundary <= count)
                backward.put(boundary, endingGroups.contains(details.repeatGroupId()) ? 2 : details.totalPlays());
        }
        for (var event : score.expressiveEvents()) {
            String id = event.eventId();
            if (!isRepeatBarlineWitness(event)) continue;
            int boundary = event.start().orElseThrow().measureIndex();
            for (var evidence : event.evidence()) {
                if (boundary < count && evidence.sourceId().equals("printed-repeat-start:v1:" + id))
                    forward.add(boundary);
                if (boundary > 0 && boundary <= count && evidence.sourceId().equals("printed-repeat-end:v1:" + id))
                    backward.putIfAbsent(boundary, 2);
            }
        }
        return new WrittenBarlines(Set.copyOf(forward), Map.copyOf(backward));
    }

    static boolean isRepeatBarlineWitness(ScoreExpressiveEvent event) {
        String id = event.eventId();
        return id.startsWith("unresolved-printed-repeat:")
                && event.kind() == ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                && event.scope() == ScoreExpressiveEvent.Scope.UNRESOLVED && event.end().isEmpty()
                && event.start().filter(a -> a.quarterBeatOffset() == 0).isPresent()
                && event.evidence().stream().anyMatch(e -> e.sourceId().equals("printed-repeat-start:v1:" + id)
                        || e.sourceId().equals("printed-repeat-end:v1:" + id));
    }

    private static boolean hasWrittenRepeatEvidence(ScorePlaybackDirection.Details details, boolean opening) {
        String id = details.eventId();
        if (id.startsWith("printed-repeat:"))
            return details.evidence().stream().anyMatch(e -> e.sourceId().equals(id));
        if (!id.startsWith("document:printed-repeat:")) return false;
        String witness = opening ? "printed-repeat-start:v1:" : "printed-repeat-end:v1:";
        return details.evidence().stream().anyMatch(e -> e.sourceId().startsWith(witness));
    }

    static ScorePlaybackDirection.Kind captionKind(String text) {
        if (text == null) return null;
        return switch (CAPTION_SPACES.matcher(text.strip()).replaceAll(" ").toUpperCase(Locale.ROOT)) {
            case "REPEAT START" -> ScorePlaybackDirection.Kind.REPEAT_START;
            case "REPEAT END" -> ScorePlaybackDirection.Kind.REPEAT_END;
            case "ENDING" -> ScorePlaybackDirection.Kind.ENDING;
            default -> null;
        };
    }

    private record Caption(int measure,
            PlayingTechniqueDetector.Word word, PlayingTechniqueDetector.Staff staff, float inset) {}

    private static List<ScoreExpressiveEvent> captions(
            List<PlayingTechniqueDetector.Word> words, List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, int width, int height, int page) {
        if (words == null || staffs == null || width <= 0 || height <= 0) return List.of();
        var captions = new LinkedHashMap<String, Caption>();
        for (var word : words) {
            var kind = captionKind(word.text());
            if (kind == null || word.left() < 0 || word.right() > 1 || word.top() < 0
                    || word.bottom() > 1 || word.left() >= word.right() || word.top() >= word.bottom())
                continue;
            PlayingTechniqueDetector.Staff owner = null;
            float distance = Float.POSITIVE_INFINITY;
            for (var staff : staffs) {
                float relative = (staff.top() - word.bottom() * height) / staff.gap();
                if (relative >= -.2f && relative <= 6 && Math.abs(relative) < distance) {
                    owner = staff;
                    distance = Math.abs(relative);
                }
            }
            if (owner == null || owner.index() != 0) continue;
            for (int bar = 0; bar < measures.size(); bar++) {
                var region = measures.get(bar);
                float inset = Math.abs(word.left() - region.left()) * width / owner.gap();
                if (owner.top() < region.top() * height - owner.gap() * .5f
                        || owner.top() >= region.bottom() * height || inset > 1.35f
                        || word.right() > region.right() + .25f * owner.gap() / width) continue;
                var caption = new Caption(bar, word, owner, inset);
                String key = kind.name() + ":" + bar;
                var existing = captions.get(key);
                if (existing == null || inset < existing.inset()) captions.put(key, caption);
            }
        }
        var result = new ArrayList<ScoreExpressiveEvent>();
        for (var entry : captions.entrySet()) {
            var caption = entry.getValue();
            var staff = caption.staff();
            var word = caption.word();
            String id = CAPTION_ID + page + ":" + entry.getKey();
            result.add(unresolved(id, word.text(), caption.measure(), -1, CAPTION_SOURCE,
                    evidence(id, page, word.left(), staff.index(), staff.count(), word.text())));
        }
        return List.copyOf(result);
    }

    private static Map<Integer, List<ScoreExpressiveEvent.Evidence>> afterDsCaptions(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, List<PrintedRepeatGlyphs.Mark> repeats,
            int width, int height, int page) {
        if (words == null || repeats.isEmpty()) return Map.of();
        var proof = new HashMap<Integer, List<ScoreExpressiveEvent.Evidence>>();
        for (var word : words) {
            if (!OpeningPartTempo.valid(word) || !ScoreNavigationTraversal.afterDsCaption(word.text())) continue;
            int boundary = -1;
            PlayingTechniqueDetector.Staff owner = null;
            for (var mark : repeats) {
                if (!mark.outgoing() || mark.boundary() <= 0 || mark.boundary() > score.measures().size()
                        || score.playbackDirections().stream().noneMatch(d -> d.kind() == ScorePlaybackDirection.Kind.FINE
                            && d.measureBoundary() == mark.boundary() && d.details().quarterBeatOffset() == 0))
                    continue;
                var last = score.measures().get(mark.boundary() - 1);
                if (word.right() < last.left() || word.left() >= last.right()) continue;
                for (var staff : staffs) {
                    float gap = staff.gap();
                    float distance = staff.top() - word.bottom() * height;
                    float center = (staff.top() + staff.bottom()) * .5f / height;
                    if (staff.index() != mark.staffIndex() || staff.count() != mark.staffCount()
                            || center < last.top() || center > last.bottom() || !(gap >= 5)
                            || distance < -.35f * gap || distance > 7 * gap
                            || (word.right() - mark.x()) * width > 2 * gap) continue;
                    if (boundary != -1 && boundary != mark.boundary()) {
                        owner = null;
                        break;
                    }
                    boundary = mark.boundary();
                    owner = staff;
                }
                if (boundary != -1 && owner == null) break;
            }
            if (owner != null) {
                var item = evidence(ScoreNavigationTraversal.AFTER_DS_PROOF + page + ":" + boundary, page, word.left(),
                        owner.index(), owner.count(), word.text());
                var items = proof.computeIfAbsent(boundary, ignored -> new ArrayList<>());
                if (!items.contains(item)) items.add(item);
            }
        }
        return proof;
    }

    private static ScorePlaybackDirection withCaptionEvidence(
            ScorePlaybackDirection direction, List<ScoreExpressiveEvent.Evidence> captions) {
        var d = direction.details();
        var proof = new ArrayList<>(d.evidence());
        proof.addAll(captions);
        return new ScorePlaybackDirection(direction.measureBoundary(), direction.kind(),
                new ScorePlaybackDirection.Details(d.quarterBeatOffset(), d.eventId(), d.targetId(),
                        d.codaTargetId(), d.repeatGroupId(), d.totalPlays(), d.passes(), d.end(),
                        d.afterJumpRepeats(), d.printedText(), proof));
    }

    static ScorePageInterpretation apply(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            int width,
            int height,
            int physicalPage) {
        return apply(score, words, staffs, gray, gray, width, height, physicalPage);
    }

    static ScorePageInterpretation apply(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            byte[] annotationGray,
            int width,
            int height,
            int physicalPage) {
        return apply(score, words, staffs, gray, annotationGray, null, width, height, physicalPage, null, null);
    }

    static ScorePageInterpretation apply(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            byte[] annotationGray,
            byte[] labels,
            int width,
            int height,
            int physicalPage) {
        return apply(score, words, staffs, gray, annotationGray, labels, width, height, physicalPage, null, null);
    }

    static ScorePageInterpretation apply(
            ScorePageInterpretation score,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            byte[] gray,
            byte[] annotationGray,
            byte[] labels,
            int width,
            int height,
            int physicalPage,
            CaptionedRepeatRecovery.Ocr repeatOcr,
            TieShoulder tieShoulder) {
        score = RepeatBarlineNoteAliases.remove(score, staffs, gray, annotationGray, width, height);
        var repeats = new ArrayList<>(PrintedRepeatGlyphs.detect(gray, width, height, staffs, score.measures()));
        if (score.firstMeasureNumber() <= 1 && score.playbackDirections().isEmpty()) {
            var loops = PrintedNumberedRowLoops.resolve(repeats, words, staffs, score.measures(),
                    annotationGray, width, height, Math.max(0, physicalPage));
            if (!loops.isEmpty() && (score.firstMeasureNumber() == 1 || physicalPage == 0
                    || PrintedNumberedRowLoops.openingHeading(score, words, annotationGray, width, height)))
                return score.withPlaybackDirections(loops);
        }
        var endings = new ArrayList<>(PrintedEndingBrackets.detect(
                gray, width, height, staffs, score.measures(), words, repeats));
        var pendingEndings = new ArrayList<PrintedRepeatGlyphs.Mark>();
        var recovered = RepeatBarlineNoteAliases.recoverOutgoing(
                score.measures(), staffs, repeats, gray, annotationGray, width, height);
        for (var closure : recovered) {
            var mark = closure.mark();
            if (!closure.endingRoof() || mark.staffIndex() != 0 || endsAtBoundary(endings, mark)) continue;
            var first = ClosedVoltaFirstEnding.recover(mark, score.measures(), staffs,
                    gray, annotationGray, width, height);
            if (first != null) endings.add(first);
        }
        for (var closure : recovered) {
            var mark = closure.mark();
            if (closure.endingRoof() && !endsAtBoundary(endings, mark)) pendingEndings.add(mark);
            else repeats.add(mark);
        }
        int pageIndex = Math.max(0, physicalPage);
        // Unnumbered first bars use zero. A known continuation still needs its printed repeat start.
        boolean scoreBeginning = physicalPage == 0 && score.firstMeasureNumber() <= 1;
        var found = assemble(repeats, endings, pageIndex, scoreBeginning);
        // Normalization can interrupt a thin roof. Use the source raster to fill gaps in the
        // evidence while keeping already proved selector positions and their span.
        if (annotationGray != null && annotationGray != gray
                && (!found.unresolved().isEmpty() || !pendingEndings.isEmpty())) {
            int before = endings.size();
            for (var alternate : PrintedEndingBrackets.detect(
                    annotationGray, width, height, staffs, score.measures(), words, repeats))
                if (endings.stream().noneMatch(e -> e.start() < alternate.end() && alternate.start() < e.end()
                        && e.staffIndex() == alternate.staffIndex()
                        && e.staffCount() == alternate.staffCount())) endings.add(alternate);
            if (endings.size() != before) {
                pendingEndings.removeIf(mark -> {
                    if (!endsAtBoundary(endings, mark)) return false;
                    repeats.add(mark);
                    return true;
                });
                found = assemble(repeats, endings, pageIndex, scoreBeginning);
            }
        }
        if (!pendingEndings.isEmpty()) {
            int firstPending = pendingEndings.stream().mapToInt(PrintedRepeatGlyphs.Mark::boundary).min().orElseThrow();
            pendingEndings.addAll(isolatePendingRepeatStarts(repeats, pendingEndings));
            found = assemble(repeats, endings, pageIndex, scoreBeginning, firstPending);
        }
        score = captionedOpening(score, words, staffs, repeats, endings, annotationGray,
                width, height, pageIndex, repeatOcr);
        var captions = captions(words, staffs, score.measures(), width, height, pageIndex);
        if (found.directions().isEmpty() && found.unresolved().isEmpty() && captions.isEmpty()
                && pendingEndings.isEmpty()) return score;
        var postReturn = afterDsCaptions(score, words, staffs, repeats, width, height, pageIndex);
        var directions = new ArrayList<>(score.playbackDirections());
        for (var direction : withPrintedPlayCounts(
                found.directions(), words, staffs, score.measures(), width, height)) {
            var proof = postReturn.get(direction.measureBoundary());
            directions.add(proof != null && direction.kind() == ScorePlaybackDirection.Kind.REPEAT_END
                    ? withCaptionEvidence(direction, proof) : direction);
        }
        var expressions = new ArrayList<>(score.expressiveEvents());
        for (var caption : captions) addUnresolved(expressions, caption);
        for (var mark : pendingEndings) {
            String old = "unresolved-printed-repeat:" + physicalPage + ":" + mark.boundary() + ":" + mark.outgoing();
            expressions.removeIf(event -> event.eventId().equals(old));
            String id = "observed-repeat-unclosed-volta:" + pageIndex + ":" + mark.boundary() + ":" + mark.outgoing();
            // Document assembly must not pair an observed repeat until the missing volta is resolved.
            String source = mark.outgoing() ? UNCLOSED_VOLTA_REPEAT_SOURCE : UNCLOSED_VOLTA_START_SOURCE;
            addUnresolved(expressions, unresolved(id, "Printed repeat needs verified ending coverage",
                    mark.boundary(), -1, source,
                    evidence(id, pageIndex, mark.x(), mark.staffIndex(), mark.staffCount(), "")));
        }
        for (var mark : repeats) {
            var kind =
                    mark.outgoing()
                            ? ScorePlaybackDirection.Kind.REPEAT_END
                            : ScorePlaybackDirection.Kind.REPEAT_START;
            if (found.directions().stream()
                    .anyMatch(d -> d.kind() == kind && d.measureBoundary() == mark.boundary()))
                continue;
            String id =
                    "unresolved-printed-repeat:"
                            + physicalPage
                            + ":"
                            + mark.boundary()
                            + ":"
                            + mark.outgoing();
            var witness = unresolved(id, "Printed repeat needs document-level ownership",
                    mark.boundary(), -1,
                    mark.outgoing() ? "printed-repeat-end:v1:" : "printed-repeat-start:v1:",
                    evidence(id, physicalPage, mark.x(), mark.staffIndex(), mark.staffCount(), ""));
            if (mark.outgoing() && postReturn.containsKey(mark.boundary())) {
                var proof = new ArrayList<>(witness.evidence());
                proof.addAll(postReturn.get(mark.boundary()));
                witness = new ScoreExpressiveEvent(witness.eventId(), witness.kind(), witness.start(),
                        witness.end(), witness.scope(), witness.staffIndex(), witness.staffCount(),
                        witness.targetEventId(), witness.strength(), witness.qualifierText(), proof);
            }
            addUnresolved(expressions, witness);
        }
        for (var mark : endings) {
            if (found.directions().stream()
                    .anyMatch(
                            d ->
                                    d.kind() == ScorePlaybackDirection.Kind.ENDING
                                            && d.measureBoundary() == mark.start())) continue;
            String id =
                    "unresolved-printed-ending:"
                            + physicalPage
                            + ":"
                            + mark.start()
                            + ":"
                            + mark.text();
            addUnresolved(
                    expressions,
                    unresolved(
                            id,
                            "Printed ending needs unambiguous repeat ownership: " + mark.text(),
                            mark.start(),
                            mark.end(),
                            "printed-ending-span:v1:"
                                    + mark.openRight()
                                    + ":"
                                    + mark.precedingRoof()
                                    + ":",
                            evidence(
                                    id,
                                    physicalPage,
                                    mark.x(),
                                    mark.staffIndex(),
                                    mark.staffCount(),
                                    mark.text())));
        }
        if (tieShoulder != null)
            retainEndingTies(expressions, score, endings, repeats, staffs, labels, annotationGray,
                    width, height, pageIndex, tieShoulder);
        return score.withPlaybackDirections(directions).withExpressiveEvents(expressions);
    }

    @FunctionalInterface
    interface TieShoulder {
        int read(byte[] labels, byte[] gray, int width, int height,
                ScoreNoteEvent note, MeasureRegion region, float gap, boolean outgoing);
    }

    /** Preserve branch-specific shoulders only at a printed pair of alternative endings. */
    private static void retainEndingTies(List<ScoreExpressiveEvent> expressions,
            ScorePageInterpretation score, List<PrintedEndingBrackets.Mark> endings,
            List<PrintedRepeatGlyphs.Mark> repeats, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] labels, byte[] gray, int width, int height, int page, TieShoulder tieShoulder) {
        if (labels == null || endings.size() < 2 || repeats.isEmpty()) return;
        var notes = score.notes();
        for (var first : endings) {
            if (first.start() <= 0 || first.end() >= score.measures().size()
                    || !first.passes().equals(List.of(1))
                    || repeats.stream().noneMatch(r -> r.boundary() == first.end() && r.outgoing()
                        && r.staffIndex() == first.staffIndex() && r.staffCount() == first.staffCount()))
                continue;
            for (var second : endings) {
                if (second.start() != first.end() || !second.passes().equals(List.of(2))
                        || second.staffIndex() != first.staffIndex() || second.staffCount() != first.staffCount())
                    continue;
                var body = score.measures().get(first.start() - 1);
                var opening = score.measures().get(second.start());
                if (body.bottom() >= opening.top()) continue;
                float outGap = endingStaffGap(body, first, staffs, height);
                float inGap = endingStaffGap(opening, second, staffs, height);
                if (!(outGap >= 5 && inGap >= 5)) continue;
                for (int i = 0; i < notes.size(); i++) {
                    var target = notes.get(i);
                    if (target.measureIndex() != second.start() || target.tiedFromPrevious()
                            || target.kind() != ScoreNoteEvent.Kind.PITCHED
                            || target.staffIndex() != second.staffIndex() || target.staffCount() != second.staffCount()
                            || target.leadingRestBeats() > 0 || !atTieEdge(notes, target, false)) continue;
                    int previous = uniqueEndingTieNote(notes, target, first.start() - 1, true);
                    int firstEnding = uniqueEndingTieNote(notes, target, first.start(), false);
                    if (previous < 0 || firstEnding < 0 || !notes.get(firstEnding).tiedFromPrevious()) continue;
                    var source = notes.get(previous);
                    if (source.followingRestBeats() > 0 || notes.get(firstEnding).leadingRestBeats() > 0)
                        continue;
                    int outgoing = tieShoulder.read(
                            labels, gray, width, height, source, body, outGap, true);
                    if (outgoing == 0) continue;
                    int side = outgoing & tieShoulder.read(
                            labels, gray, width, height, target, opening, inGap, false);
                    if (Integer.bitCount(side) != 1) continue;
                    var proof = PrintedEndingTie.proof(source, target, page,
                            body.left() + source.positionInMeasure() * (body.right() - body.left()),
                            opening.left() + target.positionInMeasure() * (opening.right() - opening.left()));
                    if (!expressions.contains(proof)) expressions.add(proof);
                }
            }
        }
    }

    private static float endingStaffGap(MeasureRegion measure, PrintedEndingBrackets.Mark ending,
            List<PlayingTechniqueDetector.Staff> staffs, int height) {
        for (var staff : staffs) {
            float center = (staff.top() + staff.bottom()) * .5f / height;
            if (staff.index() == ending.staffIndex() && staff.count() == ending.staffCount()
                    && center >= measure.top() && center <= measure.bottom()) return staff.gap();
        }
        return 0;
    }

    private static int uniqueEndingTieNote(List<ScoreNoteEvent> notes, ScoreNoteEvent target,
            int measure, boolean outgoing) {
        int found = -1;
        for (int i = 0; i < notes.size(); i++) {
            var candidate = notes.get(i);
            if (candidate.measureIndex() != measure || candidate.kind() != ScoreNoteEvent.Kind.PITCHED
                    || candidate.staffIndex() != target.staffIndex() || candidate.staffCount() != target.staffCount()
                    || candidate.clefBottomDiatonic() == ScoreNoteEvent.CLEF_UNKNOWN
                    || target.clefBottomDiatonic() == ScoreNoteEvent.CLEF_UNKNOWN
                    || candidate.diatonicPitchIdentity() != target.diatonicPitchIdentity()
                    || candidate.writtenAccidental() != target.writtenAccidental()
                    || candidate.octaveShift() != target.octaveShift()
                    || !atTieEdge(notes, candidate, outgoing)) continue;
            if (found >= 0) return -1;
            found = i;
        }
        return found;
    }

    private static boolean atTieEdge(List<ScoreNoteEvent> notes, ScoreNoteEvent target, boolean outgoing) {
        for (var other : notes)
            if (other.measureIndex() == target.measureIndex()
                    && other.staffIndex() == target.staffIndex() && other.staffCount() == target.staffCount()
                    && (other.positionInMeasure() - target.positionInMeasure()) * (outgoing ? 1 : -1) > .018f)
                return false;
        return true;
    }

    private record PlayCount(int plays, PlayingTechniqueDetector.Word word) {}

    static int playCount(String text) {
        if (text == null) return 0;
        var match = PLAY_COUNT.matcher(text.strip());
        if (!match.matches()) return 0;
        int plays = Integer.parseInt(match.group(1));
        return plays >= 2 && plays <= 128 ? plays : 0;
    }

    private static ScorePageInterpretation captionedOpening(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs, List<PrintedRepeatGlyphs.Mark> repeats,
            List<PrintedEndingBrackets.Mark> endings, byte[] original, int width, int height, int page,
            CaptionedRepeatRecovery.Ocr ocr) {
        CaptionedRepeatRecovery.Opening opening;
        try {
            opening = CaptionedRepeatRecovery.prove(score, words, staffs, repeats, original, width, height, ocr);
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            return score;
        } catch (Exception unavailable) {
            return score;
        }
        if (opening == null) return score;
        var proof = opening.repeat();
        var pair = assemble(List.of(proof.start(), proof.end()), List.of(), page);
        if (pair.directions().size() != 2 || !pair.unresolved().isEmpty()
                || endings.stream().anyMatch(e -> e.start() < proof.end().boundary()
                        && e.end() > proof.start().boundary())) return score;
        int plays = playCount(opening.caption().text());
        if (plays == 0) return score;
        var count = new PlayCount(plays, opening.caption());
        var directions = new ArrayList<>(score.playbackDirections());
        for (var direction : pair.directions()) directions.add(withPlayCount(direction, count));
        var meters = new ArrayList<>(score.meterChanges());
        if (!meters.contains(opening.meter())) meters.add(opening.meter());
        meters.sort(Comparator.comparingInt(ScoreMeterChange::measureIndex));
        return score.withMeterChanges(meters).withPlaybackDirections(directions);
    }

    static List<ScorePlaybackDirection> withPrintedPlayCounts(
            List<ScorePlaybackDirection> directions,
            List<PlayingTechniqueDetector.Word> words,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures, int width, int height) {
        if (directions.isEmpty() || words == null || staffs == null || width <= 0 || height <= 0)
            return directions;
        var counts = new ArrayList<PlayCount>();
        for (var word : words) {
            int plays = playCount(word.text());
            if (plays != 0) counts.add(new PlayCount(plays, word));
        }
        if (counts.isEmpty()) return directions;
        var owned = new HashMap<String, PlayCount>();
        for (var direction : directions) {
            String group = direction.details().repeatGroupId();
            if (direction.kind() != ScorePlaybackDirection.Kind.REPEAT_END || group.isEmpty()
                    || group.contains(":implicit:") || direction.details().evidence().isEmpty()
                    || direction.measureBoundary() <= 0 || direction.measureBoundary() > measures.size()
                    || directions.stream().anyMatch(d -> d.kind() == ScorePlaybackDirection.Kind.ENDING
                            && d.details().repeatGroupId().equals(group))) continue;
            var bar = measures.get(direction.measureBoundary() - 1);
            var proof = direction.details().evidence().get(0);
            PlayCount accepted = null;
            for (var count : counts) {
                if (!ownsClosingCaption(count.word(), proof, bar, staffs, width, height)) continue;
                if (accepted != null && accepted.plays() != count.plays()) {
                    accepted = null;
                    break;
                }
                accepted = count;
            }
            if (accepted != null) owned.put(group, accepted);
        }
        return owned.isEmpty() ? directions : directions.stream()
                .map(d -> withPlayCount(d, owned.get(d.details().repeatGroupId()))).toList();
    }

    private static boolean ownsClosingCaption(
            PlayingTechniqueDetector.Word word, ScoreExpressiveEvent.Evidence proof,
            MeasureRegion bar, List<PlayingTechniqueDetector.Staff> staffs, int width, int height) {
        if (word.left() < bar.left() || word.left() >= word.right() || word.top() >= word.bottom())
            return false;
        for (var staff : staffs) {
            if (staff.index() != proof.staffIndex() || staff.count() != proof.staffCount()) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            float above = (staff.top() - word.bottom() * height) / staff.gap();
            if (center >= bar.top() && center <= bar.bottom() && above >= 0 && above <= 4.5f
                    && Math.abs(word.right() - proof.visualX()) * width <= 2 * staff.gap())
                return true;
        }
        return false;
    }

    private static ScorePlaybackDirection withPlayCount(ScorePlaybackDirection direction, PlayCount count) {
        if (count == null) return direction;
        var details = direction.details();
        String printedText = details.printedText();
        var proofs = new ArrayList<>(details.evidence());
        if (direction.kind() == ScorePlaybackDirection.Kind.REPEAT_END) {
            var end = proofs.get(0);
            var word = count.word();
            printedText = word.text();
            proofs.add(evidence(details.eventId() + ":play-count", end.pageIndex(),
                    (word.left() + word.right()) * .5f, end.staffIndex(), end.staffCount(), printedText));
        }
        return new ScorePlaybackDirection(direction.measureBoundary(), direction.kind(),
                new ScorePlaybackDirection.Details(details.quarterBeatOffset(), details.eventId(),
                        details.targetId(), details.codaTargetId(), details.repeatGroupId(),
                        count.plays(), details.passes(), details.end(), details.afterJumpRepeats(),
                        printedText, proofs));
    }

    private static boolean endsAtBoundary(List<PrintedEndingBrackets.Mark> endings, PrintedRepeatGlyphs.Mark repeat) {
        return endings.stream().anyMatch(ending -> ending.end() == repeat.boundary()
                && ending.staffCount() == repeat.staffCount() && ending.staffIndex() == 0);
    }

    private static List<PrintedRepeatGlyphs.Mark> isolatePendingRepeatStarts(
            List<PrintedRepeatGlyphs.Mark> repeatMarks, List<PrintedRepeatGlyphs.Mark> heldEnds) {
        var ordered = new ArrayList<>(repeatMarks);
        ordered.addAll(heldEnds);
        ordered.sort(Comparator.comparingInt(PrintedRepeatGlyphs.Mark::boundary).thenComparing(m -> !m.outgoing()));
        var heldBoundaries = new BitSet();
        heldEnds.forEach(mark -> heldBoundaries.set(mark.boundary()));
        var suspended = new BitSet();
        var starts = new ArrayDeque<Integer>();
        var seen = new HashSet<String>();
        for (var mark : ordered) {
            if (!seen.add(mark.boundary() + ":" + mark.outgoing())) continue;
            if (!mark.outgoing()) starts.push(mark.boundary());
            else if (!starts.isEmpty()) {
                int start = starts.pop();
                if (heldBoundaries.get(mark.boundary())) suspended.set(start);
            }
        }
        var result = repeatMarks.stream().filter(mark -> !mark.outgoing() && suspended.get(mark.boundary())).toList();
        repeatMarks.removeAll(result);
        return result;
    }

    /** Repeated staff witnesses describe one unresolved logical sign; retain every witness. */
    static void addUnresolved(List<ScoreExpressiveEvent> events, ScoreExpressiveEvent event) {
        for (int i = 0; i < events.size(); i++) {
            var old = events.get(i);
            if (!old.eventId().equals(event.eventId())) continue;
            if (old.kind() != ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION
                    || event.kind() != old.kind()
                    || event.scope() != old.scope()
                    || event.scope() != ScoreExpressiveEvent.Scope.UNRESOLVED
                    || !event.start().equals(old.start())
                    || !event.end().equals(old.end())
                    || !event.targetEventId().equals(old.targetEventId())
                    || event.strength() != old.strength()
                    || event.staffCount() != old.staffCount()
                    || !event.qualifierText().equals(old.qualifierText()))
                throw new IllegalArgumentException("Conflicting unresolved printed sign identity");
            var evidence = new ArrayList<>(old.evidence());
            for (var witness : event.evidence())
                if (!evidence.contains(witness)) evidence.add(witness);
            events.set(
                    i,
                    new ScoreExpressiveEvent(
                            old.eventId(),
                            old.kind(),
                            old.start(),
                            old.end(),
                            old.scope(),
                            old.staffIndex(),
                            old.staffCount(),
                            old.targetEventId(),
                            old.strength(),
                            old.qualifierText(),
                            evidence));
            return;
        }
        events.add(event);
    }

    private static ScoreExpressiveEvent unresolved(
            String id,
            String text,
            int start,
            int end,
            String sourceKind,
            ScoreExpressiveEvent.Evidence evidence) {
        return new ScoreExpressiveEvent(
                id,
                ScoreExpressiveEvent.Kind.UNRESOLVED_DIRECTION,
                Optional.of(new ScoreAnchor(start, 0)),
                end < 0 ? Optional.empty() : Optional.of(new ScoreAnchor(end, 0)),
                ScoreExpressiveEvent.Scope.UNRESOLVED,
                evidence.staffIndex(),
                evidence.staffCount(),
                Optional.empty(),
                ScoreExpressiveEvent.Strength.UNSPECIFIED,
                text,
                List.of(
                        new ScoreExpressiveEvent.Evidence(
                                sourceKind + evidence.sourceId(),
                                evidence.pageIndex(),
                                evidence.visualX(),
                                evidence.staffIndex(),
                                evidence.staffCount(),
                                evidence.printedText())));
    }

    private static ScoreExpressiveEvent.Evidence evidence(
            String id, int page, float x, int staff, int count, String text) {
        return new ScoreExpressiveEvent.Evidence(id, Math.max(0, page), x, staff, count, text);
    }

    private static boolean completeInteriorEndings(
            List<PrintedEndingBrackets.Mark> interior, int plays) {
        var group = new HashSet<Integer>();
        int previousEnd = -1;
        int count = 0;
        for (var ending : interior) {
            if (ending.start() < previousEnd || !group.isEmpty() && ending.start() != previousEnd)
                return false;
            for (int pass : ending.passes())
                if (pass < 1 || pass > plays || !group.add(pass)) return false;
            previousEnd = ending.end();
            count++;
            if (group.size() == plays) {
                if (count < 2) return false;
                group.clear();
                count = 0;
            }
        }
        return group.isEmpty();
    }

    static Result assemble(
            List<PrintedRepeatGlyphs.Mark> repeats,
            List<PrintedEndingBrackets.Mark> endings,
            int pageIndex) {
        return assemble(repeats, endings, pageIndex, false);
    }

    /** An implicit opening requires caller proof that boundary zero is the score beginning. */
    static Result assemble(
            List<PrintedRepeatGlyphs.Mark> repeats,
            List<PrintedEndingBrackets.Mark> endings,
            int pageIndex,
            boolean scoreBeginning) {
        return assemble(repeats, endings, pageIndex, scoreBeginning, Integer.MAX_VALUE);
    }

    private static Result assemble(
            List<PrintedRepeatGlyphs.Mark> repeats, List<PrintedEndingBrackets.Mark> endings,
            int pageIndex, boolean scoreBeginning, int implicitOpeningLimit) {
        var directions = new ArrayList<ScorePlaybackDirection>();
        var unresolved = new ArrayList<String>();
        var ordered = new ArrayList<>(repeats);
        ordered.sort(
                Comparator.comparingInt(PrintedRepeatGlyphs.Mark::boundary)
                        .thenComparing(m -> !m.outgoing()));
        var seen = new HashSet<String>();
        var starts = new ArrayDeque<PrintedRepeatGlyphs.Mark>();
        var regions = new ArrayList<Region>();
        var closingEdges = new HashMap<String, List<Integer>>();
        for (var mark : ordered) {
            if (!seen.add(mark.boundary() + ":" + mark.outgoing())) continue;
            if (!mark.outgoing()) {
                starts.push(mark);
                continue;
            }
            var continuation = new ArrayList<Region>();
            for (var region : regions) {
                var edges = closingEdges.get(region.id());
                int prior = edges.get(edges.size() - 1);
                boolean initialEnding =
                        endings.stream()
                                .anyMatch(
                                        e ->
                                                e.start() >= region.start()
                                                        && e.start() < region.end()
                                                        && e.end() == region.end());
                boolean linkedEnding =
                        endings.stream()
                                .anyMatch(e -> e.start() == prior && e.end() == mark.boundary());
                if (initialEnding
                        && linkedEnding
                        && (starts.isEmpty() || starts.peek().boundary() < region.start()))
                    continuation.add(region);
            }
            if (continuation.size() == 1) {
                closingEdges.get(continuation.get(0).id()).add(mark.boundary());
                continue;
            }
            if (continuation.size() > 1) {
                unresolved.add("Ambiguous alternate backward edge at " + mark.boundary());
                continue;
            }
            if (starts.isEmpty()) {
                if (scoreBeginning && regions.isEmpty() && mark.boundary() > 0
                        && mark.boundary() < implicitOpeningLimit) {
                    var region =
                            new Region(
                                    0,
                                    mark.boundary(),
                                    "printed-repeat:"
                                            + pageIndex
                                            + ":implicit:0:"
                                            + mark.boundary());
                    regions.add(region);
                    closingEdges.put(region.id(), new ArrayList<>(List.of(mark.boundary())));
                } else {
                    unresolved.add(
                            "Repeat end at " + mark.boundary() + " has no proved local start");
                }
                continue;
            }
            var start = starts.pop();
            if (start.boundary() >= mark.boundary()) {
                unresolved.add("Empty repeat at " + mark.boundary());
                continue;
            }
            var region =
                    new Region(
                            start.boundary(),
                            mark.boundary(),
                            "printed-repeat:"
                                    + pageIndex
                                    + ":"
                                    + start.boundary()
                                    + ":"
                                    + mark.boundary());
            regions.add(region);
            closingEdges.put(region.id(), new ArrayList<>(List.of(mark.boundary())));
        }
        for (var start : starts)
            unresolved.add(
                    "Repeat start at " + start.boundary() + " continues outside local proof");
        var uniqueEndings = new ArrayList<PrintedEndingBrackets.Mark>();
        for (var ending : endings)
            if (uniqueEndings.stream()
                    .noneMatch(
                            e ->
                                    e.start() == ending.start()
                                            && e.end() == ending.end()
                                            && e.passes().equals(ending.passes())))
                uniqueEndings.add(ending);
        var used = new HashSet<PrintedEndingBrackets.Mark>();
        regions.sort(Comparator.comparingInt(r -> r.end() - r.start()));
        for (var region : regions) {
            var owned = new ArrayList<PrintedEndingBrackets.Mark>();
            for (var ending : uniqueEndings)
                if (!used.contains(ending)
                        && ending.start() >= region.start()
                        && ending.start() < region.end()
                        && ending.end() == region.end()) owned.add(ending);
            if (owned.size() > 1) {
                unresolved.add("Conflicting closing endings for " + region.id());
                continue;
            }
            int plays = 2;
            if (!owned.isEmpty()) {
                int next = region.end();
                boolean conflict = false;
                while (true) {
                    final int boundary = next;
                    var following =
                            uniqueEndings.stream()
                                    .filter(e -> !used.contains(e) && e.start() == boundary)
                                    .collect(java.util.stream.Collectors.toList());
                    if (following.isEmpty()) break;
                    if (following.size() != 1) {
                        conflict = true;
                        break;
                    }
                    var ending = following.get(0);
                    owned.add(ending);
                    next = ending.end();
                }
                var passes = new HashSet<Integer>();
                for (var ending : owned)
                    for (int pass : ending.passes()) if (!passes.add(pass)) conflict = true;
                plays = passes.stream().mapToInt(Integer::intValue).max().orElse(0);
                for (int pass = 1; pass <= plays; pass++)
                    if (!passes.contains(pass)) conflict = true;
                var finalPasses = owned.get(owned.size() - 1).passes();
                if (plays < 2 || owned.size() < 2 || !finalPasses.contains(plays)
                        || Collections.min(finalPasses) != plays - finalPasses.size() + 1)
                    conflict = true;
                var edges = closingEdges.get(region.id());
                if (edges.size() != owned.size() - 1) conflict = true;
                for (int i = 0; i < owned.size(); i++) {
                    var ending = owned.get(i);
                    if (i == owned.size() - 1) {
                        if (edges.contains(ending.end()))
                            conflict = true;
                    } else if (!edges.contains(ending.end()) || ending.passes().contains(plays))
                        conflict = true;
                }
                if (conflict) {
                    unresolved.add("Incomplete or conflicting ending coverage for " + region.id());
                    continue;
                }
                // Adjacent interior alternatives must rejoin before the closing ending.
                int terminalStart = owned.get(0).start();
                var interior = uniqueEndings.stream()
                        .filter(e -> !used.contains(e) && e.start() > region.start()
                                && e.end() <= terminalStart)
                        .sorted(Comparator.comparingInt(PrintedEndingBrackets.Mark::start))
                        .toList();
                if (!completeInteriorEndings(interior, plays)) {
                    unresolved.add("Incomplete interior ending coverage for " + region.id());
                    continue;
                }
                owned.addAll(interior);
            } else if (uniqueEndings.stream()
                    .anyMatch(
                            e ->
                                    !used.contains(e)
                                            && e.start() >= region.start()
                                            && e.start() <= region.end())) {
                unresolved.add("Ending span has no proved closing edge for " + region.id());
                continue;
            }
            directions.add(
                    direction(
                            region.start(),
                            ScorePlaybackDirection.Kind.REPEAT_START,
                            region.id() + ":start",
                            region.id(),
                            plays,
                            List.of(),
                            Optional.empty(),
                            ""));
            for (int edge : closingEdges.get(region.id()))
                directions.add(
                        direction(
                                edge,
                                ScorePlaybackDirection.Kind.REPEAT_END,
                                region.id() + ":end" + (edge == region.end() ? "" : ":" + edge),
                                region.id(),
                                plays,
                                List.of(),
                                Optional.empty(),
                                ""));
            for (var ending : owned) {
                directions.add(
                        direction(
                                ending.start(),
                                ScorePlaybackDirection.Kind.ENDING,
                                region.id() + ":ending:" + ending.start(),
                                region.id(),
                                plays,
                                ending.passes(),
                                Optional.of(new ScoreAnchor(ending.end(), 0)),
                                ending.text()));
                used.add(ending);
            }
        }
        for (var ending : uniqueEndings)
            if (!used.contains(ending))
                unresolved.add(
                        "Unresolved printed ending at " + ending.start() + ": " + ending.text());
        for (int i = 0; i < directions.size(); i++) {
            var direction = directions.get(i);
            var details = direction.details();
            ScoreExpressiveEvent.Evidence proof;
            if (direction.kind() == ScorePlaybackDirection.Kind.ENDING) {
                var mark =
                        uniqueEndings.stream()
                                .filter(
                                        e ->
                                                e.start() == direction.measureBoundary()
                                                        && e.passes().equals(details.passes()))
                                .findFirst()
                                .orElseThrow();
                proof =
                        evidence(
                                details.eventId(),
                                pageIndex,
                                mark.x(),
                                mark.staffIndex(),
                                mark.staffCount(),
                                mark.text());
            } else {
                boolean outgoing = direction.kind() == ScorePlaybackDirection.Kind.REPEAT_END;
                boolean implicitStart = !outgoing && details.repeatGroupId().contains(":implicit:");
                var mark =
                        ordered.stream()
                                .filter(
                                        m ->
                                                implicitStart
                                                        ? m.outgoing()
                                                                && details.repeatGroupId()
                                                                        .endsWith(
                                                                                ":" + m.boundary())
                                                        : m.boundary()
                                                                        == direction
                                                                                .measureBoundary()
                                                                && m.outgoing() == outgoing)
                                .findFirst()
                                .orElseThrow();
                proof =
                        evidence(
                                (implicitStart ? "implicit-score-beginning:" : "")
                                        + details.eventId(),
                                pageIndex,
                                mark.x(),
                                mark.staffIndex(),
                                mark.staffCount(),
                                "");
            }
            directions.set(
                    i,
                    new ScorePlaybackDirection(
                            direction.measureBoundary(),
                            direction.kind(),
                            new ScorePlaybackDirection.Details(
                                    details.quarterBeatOffset(),
                                    details.eventId(),
                                    details.targetId(),
                                    details.codaTargetId(),
                                    details.repeatGroupId(),
                                    details.totalPlays(),
                                    details.passes(),
                                    details.end(),
                                    details.afterJumpRepeats(),
                                    details.printedText(),
                                    List.of(proof))));
        }
        directions.sort(
                Comparator.comparingInt(ScorePlaybackDirection::measureBoundary)
                        .thenComparingInt(d -> d.kind().wireId()));
        return new Result(List.copyOf(directions), List.copyOf(unresolved));
    }

    private static ScorePlaybackDirection direction(
            int boundary,
            ScorePlaybackDirection.Kind kind,
            String id,
            String group,
            int plays,
            List<Integer> passes,
            Optional<ScoreAnchor> end,
            String text) {
        return new ScorePlaybackDirection(
                boundary,
                kind,
                new ScorePlaybackDirection.Details(
                        0,
                        id,
                        "",
                        "",
                        group,
                        plays,
                        passes,
                        end,
                        ScorePlaybackDirection.AfterJumpRepeats.DEFAULT,
                        text,
                        List.of()));
    }
}
