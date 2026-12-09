// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Final page-slot orchestration; physical page and written meter are explicit caller context. */
final class PrintedSlurRecognition {
    record Result(
            ScorePageInterpretation score,
            Map<PrintedSlurOwners.Status, Integer> statuses,
            Set<Integer> unboundOwners,
            int unprovedStaffs,
            boolean limitReached,
            boolean alreadyCaptured,
            PrintedPhraseEndpoints.Pending pending) {
        Result(
                ScorePageInterpretation score,
                Map<PrintedSlurOwners.Status, Integer> statuses,
                Set<Integer> unboundOwners,
                int unprovedStaffs,
                boolean limitReached,
                boolean alreadyCaptured) {
            this(
                    score,
                    statuses,
                    unboundOwners,
                    unprovedStaffs,
                    limitReached,
                    alreadyCaptured,
                    null);
        }

        Result withPending(PrintedPhraseEndpoints.Pending value) {
            return new Result(
                    score,
                    statuses,
                    unboundOwners,
                    unprovedStaffs,
                    limitReached,
                    alreadyCaptured,
                    value);
        }

        Result {
            Objects.requireNonNull(score);
            statuses = Map.copyOf(statuses);
            unboundOwners = Set.copyOf(unboundOwners);
        }
    }

    private PrintedSlurRecognition() {}

    private record TieEnd(int staffIndex, int staffCount, int pitch, long tick) {}

    /** Use only a page's actually retained opening meter; never invent a four-beat context. */
    static Optional<Result> captureObserved(
            ScorePageInterpretation score,
            int physicalPage,
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs) {
        return captureObserved(score, physicalPage, gray, labels, width, height, staffs, null);
    }

    static Optional<Result> captureObserved(
            ScorePageInterpretation score, int physicalPage, byte[] gray, byte[] labels,
            int width, int height, List<PlayingTechniqueDetector.Staff> staffs, byte[] originalInk) {
        Objects.requireNonNull(score);
        if (physicalPage < 0) throw new IllegalArgumentException("Missing physical source page");
        ScoreMeterChange opening = null;
        for (var change : score.meterChanges()) if (change.measureIndex() == 0) opening = change;
        if (opening == null) {
            if (!score.slurSource().spans().isEmpty() || !score.slurSource().candidates().isEmpty())
                return Optional.of(new Result(score, Map.of(), Set.of(), 0, false, true));
            var heads =
                    PrintedSlurContext.geometryHeads(
                            score.notes(), score.measures(), width, height);
            var prepared =
                    PrintedSlurFrames.prepare(gray, width, height, staffs, score.notes(), heads);
            labels =
                    OmrScoreInterpreter.printedSlurLabels(
                            labels, gray, width, height, score.measures(), heads);
            var captured =
                    PrintedSlurPageCapture.captureGeometry(
                            physicalPage,
                            score.notes().size(),
                            gray,
                            labels,
                            width,
                            height,
                            prepared.frames(),
                            score.notes(), score.measures());
            var supplemented =
                    WholeStaffSlurRules.append(
                            physicalPage,
                            score,
                            gray,
                            labels,
                            width,
                            height,
                            staffs,
                            heads,
                            prepared,
                            captured,
                            Set.of(),
                            true);
            captured = CompactClosingSlur.append(physicalPage, score, gray, width, height,
                    staffs, heads, supplemented.unboundOwners(), supplemented.captured(),
                    Set.of(), true);
            captured = appendDetached(captured, physicalPage, score, heads, prepared, staffs, originalInk, gray, width, height);
            var source = captured.limitReached() ? captured.source()
                    : PairedBeamQuartetSlurs.append(captured.source(), score, physicalPage, heads, staffs,
                            prepared, originalInk, gray, width, height, Set.of(), true);
            if (!captured.limitReached())
                source = PairedBeamQuartetSlurs.appendAboveDoubleBeams(source, score, physicalPage, heads,
                        staffs, originalInk, gray, labels, width, height, Set.of(), true);
            if (!captured.limitReached())
                source = LongTerminalPhrase.appendFadedEntrance(source, score, physicalPage, heads, staffs,
                        originalInk, gray, width, height, Set.of());
            var result = captured.limitReached() || source.candidates().isEmpty() && captured.pageEdges().isEmpty()
                    ? score : score.withSlurSource(source);
            return Optional.of(
                    new Result(
                                    withPageEdges(result, captured.pageEdges(), physicalPage),
                                    captured.statuses(),
                                    supplemented.unboundOwners(),
                                    supplemented.unprovedStaffs(),
                                    captured.limitReached(),
                                    false)
                            .withPending(
                                    PrintedPhraseEndpoints.retain(
                                            score, captured, gray, width, height, physicalPage)));
        }
        return Optional.of(
                capture(
                        score,
                        physicalPage,
                        gray,
                        labels,
                        width,
                        height,
                        staffs,
                        new ScoreMeterMap(opening.quarterBeats(), score.meterChanges()),
                        score.keyChanges(), originalInk));
    }

    static Result capture(
            ScorePageInterpretation score,
            int physicalPage,
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            ScoreMeterMap meter,
            List<ScoreKeyChange> keys) {
        return capture(score, physicalPage, gray, labels, width, height, staffs, meter, keys, null);
    }

    private static Result capture(
            ScorePageInterpretation score, int physicalPage, byte[] gray, byte[] labels,
            int width, int height, List<PlayingTechniqueDetector.Staff> staffs,
            ScoreMeterMap meter, List<ScoreKeyChange> keys, byte[] originalInk) {
        Objects.requireNonNull(score);
        Objects.requireNonNull(meter);
        Objects.requireNonNull(keys);
        if (physicalPage < 0
                || width <= 0
                || height <= 0
                || gray == null
                || gray.length != (long) width * height
                || labels != null && labels.length != gray.length)
            throw new IllegalArgumentException("Invalid explicit printed page source");
        // A retained or edited source already owns its immutable spans. Never replace it
        // by reinterpreting the same pixels with a new selection order or musical context.
        if (!score.slurSource().spans().isEmpty() || !score.slurSource().candidates().isEmpty())
            return new Result(score, Map.of(), Set.of(), 0, false, true);
        var written = ScorePlacementMap.resolveWritten(score.notes(), meter);
        var pitches = PrintedSlurContext.soundingPitches(score.notes(), keys);
        var heads =
                PrintedSlurContext.heads(
                        score.notes(),
                        score.measures(),
                        written,
                        meter,
                        Map.of(),
                        pitches,
                        width,
                        height);
        var prepared = PrintedSlurFrames.prepare(gray, width, height, staffs, score.notes(), heads);
        var ties = retainedTies(score.notes(), written, heads);
        labels =
                OmrScoreInterpreter.printedSlurLabels(
                        labels, gray, width, height, score.measures(), heads);
        var captured =
                PrintedSlurPageCapture.capture(
                        physicalPage,
                        score.notes().size(),
                        gray,
                        labels,
                        width,
                        height,
                        prepared.frames(),
                        ties,
                        score.notes(), score.measures());
        // The bounded scanner discards all partial spans if its admission/run cap is reached.
        if (captured.limitReached())
            return new Result(
                    score,
                    captured.statuses(),
                    prepared.unboundOwners(),
                    prepared.unprovedStaffs(),
                    true,
                    false);
        var supplemented =
                WholeStaffSlurRules.append(
                        physicalPage,
                        score,
                        gray,
                        labels,
                        width,
                        height,
                        staffs,
                        heads,
                        prepared,
                        captured,
                        ties,
                        false);
        captured = CompactClosingSlur.append(physicalPage, score, gray, width, height,
                staffs, heads, supplemented.unboundOwners(), supplemented.captured(), ties, false);
        var pairedFrames = captured.limitReached() ? prepared.frames()
                : detachedFrames(score, heads, prepared, staffs, originalInk, gray, width, height);
        captured = appendDetached(captured, physicalPage, score, pairedFrames, originalInk, gray, width, height, ties);
        var source = recoverShortRuleCrossings(captured.source(), score.notes(), physicalPage,
                gray, originalInk, labels, width, height, prepared.frames());
        source = ShortLowerSlurs.append(source, physicalPage, score, heads, originalInk,
                gray, labels, width, height);
        source = CalibratedGraceSlurs.appendLowerGraceTrios(source, score, physicalPage, heads, staffs,
                originalInk, gray, labels, width, height, ties);
        source = DetachedLedgerSlurComponents.recoverSingleBeamedTrios(source, score.notes(), physicalPage,
                gray, originalInk, width, height, prepared.frames(), ties);
        source = DetachedLedgerSlurComponents.recoverLedgerPairs(source, score.notes(), physicalPage,
                gray, originalInk, width, height, prepared.frames(), ties);
        source = LocalBeamSlurs.append(source, physicalPage, score, heads, originalInk, gray, labels,
                width, height, ties);
        source = StaffCrossingPhraseSlurs.append(source, score, physicalPage, heads,
                originalInk, gray, labels, width, height, ties);
        source = OuterRuleSlurInk.append(source, score, physicalPage, originalInk, gray, labels,
                width, height, prepared.frames(), ties);
        source = InclinedStaffSlurs.append(source, score, physicalPage, heads, staffs,
                originalInk, gray, labels, width, height, ties);
        source = ShortInclinedStaffSlurs.append(source, score, physicalPage, heads, staffs,
                originalInk, gray, labels, width, height, ties);
        source = ShortRisingSlurs.append(source, score, physicalPage, heads, staffs,
                originalInk, gray, labels, width, height, ties);
        source = CalibratedGraceSlurs.appendUpperGraceTrios(source, score, physicalPage, heads, staffs,
                originalInk, gray, labels, width, height, ties);
        source = PairedBeamQuartetSlurs.append(source, score, physicalPage, heads, staffs, prepared,
                originalInk, gray, width, height, ties, false);
        source = PairedBeamQuartetSlurs.appendAboveDoubleBeams(source, score, physicalPage, heads,
                staffs, originalInk, gray, labels, width, height, ties, false);
        var ownedPhrases = promoteEqualPitchPhrases(
                source, score.notes(), physicalPage, written, pitches, ties);
        ownedPhrases = BeamedPairSlurs.append(ownedPhrases, score, physicalPage, heads, prepared.frames(),
                originalInk, gray, labels, width, height, ties);
        ownedPhrases = ShortStaffCapSlurs.append(ownedPhrases, score, physicalPage, prepared.frames(),
                originalInk, gray, labels, width, height, ties);
        if (!captured.limitReached())
            ownedPhrases = ShortStaffCapSlurs.appendInner(ownedPhrases, score, physicalPage, pairedFrames,
                    originalInk, gray, labels, width, height, ties);
        ownedPhrases = LongTerminalPhrase.appendFadedEntrance(ownedPhrases, score, physicalPage,
                heads, staffs, originalInk, gray, width, height, ties);
        ownedPhrases = LongTerminalPhrase.append(ownedPhrases, score, physicalPage, prepared.frames(),
                originalInk, gray, width, height, ties);
        ownedPhrases = OpposedChordSlurs.append(ownedPhrases, score, physicalPage, heads, staffs,
                originalInk, gray, width, height, ties);
        if (!captured.limitReached())
            ownedPhrases = PrintedSystemSlurJoins.appendSeparatedPortato(
                    ownedPhrases, score, physicalPage, staffs, gray, originalInk, width, height, ties);
        var result = recoverDynamicContact(score, ownedPhrases, physicalPage, gray,
                width, height, prepared.frames());
        return new Result(
                        withPageEdges(result, captured.pageEdges(), physicalPage),
                        captured.statuses(),
                        supplemented.unboundOwners(),
                        supplemented.unprovedStaffs(),
                        false,
                        false)
                .withPending(
                        PrintedPhraseEndpoints.retain(
                                score, captured, gray, width, height, physicalPage));
    }

    private static <T extends PrintedSlurOwners.Location> PrintedSlurPageCapture.Result appendDetached(
            PrintedSlurPageCapture.Result captured, int page, ScorePageInterpretation score,
            List<T> heads, PrintedSlurFrames.Result<T> prepared, List<PlayingTechniqueDetector.Staff> staffs,
            byte[] raw, byte[] gray, int width, int height) {
        if (captured.limitReached()) return captured;
        return appendDetached(captured, page, score,
                detachedFrames(score, heads, prepared, staffs, raw, gray, width, height), raw, gray, width, height, Set.of());
    }

    private static <T extends PrintedSlurOwners.Location> List<PrintedSlurPageCapture.Frame<T>> detachedFrames(
            ScorePageInterpretation score, List<T> heads, PrintedSlurFrames.Result<T> prepared,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] raw, byte[] gray, int width, int height) {
        if (raw == null || raw == gray || raw.length != gray.length || prepared.unboundOwners().isEmpty())
            return prepared.frames();
        var frames = new ArrayList<>(prepared.frames());
        var extra = PrintedSlurFrames.prepareSupplemental(gray, width, height, staffs,
                score.notes(), heads, prepared, score.measures());
        frames.addAll(extra.frames());
        frames.addAll(PrintedSlurFrames.proveDetachedStaffs(
                raw, gray, width, height, staffs, score.notes(), heads, prepared));
        return frames;
    }

    private static <T extends PrintedSlurOwners.Location> PrintedSlurPageCapture.Result appendDetached(
            PrintedSlurPageCapture.Result captured, int page, ScorePageInterpretation score,
            List<PrintedSlurPageCapture.Frame<T>> frames, byte[] raw, byte[] gray, int width, int height,
            Set<PrintedSlurOwners.Tie> ties) {
        if (captured.limitReached() || raw == null || raw == gray || raw.length != gray.length) return captured;
        var withDetached = DetachedPhraseBows.add(
                captured, page, frames, score.notes(), raw, gray, width, height, score.measures(), ties);
        return PrintedTripletBracket.exclude(withDetached, page, frames, raw, gray, width, height);
    }

    /** Trace a short descending bow in the source when the prepared rail splits its contour. */
    private static ScoreSlurSource recoverShortRuleCrossings(
            ScoreSlurSource slurs, List<ScoreNoteEvent> notes, int page,
            byte[] preparedInk, byte[] originalInk, byte[] labels, int width, int height,
            List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames) {
        if (originalInk == null || originalInk == preparedInk
                || originalInk.length != (long) width * height || labels == null) return slurs;
        var additions = new ArrayList<ScoreSlurPages.Span>();
        var recoveredStarts = new HashSet<Integer>();
        long remaining = 1_000_000L;
        for (var frame : frames) {
            var lane = frame.heads().stream().sorted(Comparator.comparingDouble(PrintedSlurOwners.Head::x)).toList();
            for (int i = 1; i < lane.size(); i++) {
                var a = lane.get(i - 1);
                var b = lane.get(i);
                var first = notes.get(a.owner());
                var last = notes.get(b.owner());
                if (recoveredStarts.contains(a.owner()) || a.grace() || b.grace() || a.staffCount() != 1 || b.staffCount() != 1
                        || a.soundingPitch() < 0 || b.soundingPitch() < 0 || a.soundingPitch() <= b.soundingPitch()
                        || first.measureIndex() != last.measureIndex() || last.tiedFromPrevious()
                        || first.stemDirection() != -1 || last.stemDirection() != 1
                        || first.beamCount() != 0 || last.beamCount() != 0
                        || first.unbeamedDurationBeats() != 2 || last.unbeamedDurationBeats() != 1
                        || first.augmentationDots() != 0 || last.augmentationDots() != 0
                        || first.staffStep() < 6 || first.staffStep() > 9
                        || last.staffStep() < 1 || last.staffStep() > 4) continue;
                float gap = frame.track().at((a.x() + b.x()) * .5f)[1];
                if (b.x() - a.x() < gap * 3 || b.x() - a.x() > gap * 5.75f
                        || b.y() - a.y() < gap * 1.4f || b.y() - a.y() > gap * 3.25f
                        || slurs.spans().stream().anyMatch(span -> span.start().pageIndex() == page
                                && span.start().noteIndex() == a.owner() && span.end().noteIndex() == b.owner()))
                    continue;
                int left = Math.max(frame.left(), Math.round(a.x() - gap * .45f));
                int right = Math.min(frame.right(), Math.round(b.x() + gap * .6f));
                int top = Math.max(frame.top(), Math.round(a.y() - gap * 2.8f));
                int bottom = Math.min(frame.bottom(), Math.round(b.y() - gap * 1.1f));
                if (left >= right || top >= bottom) continue;
                remaining -= (long) (right - left + 1) * (bottom - top + 1);
                if (remaining < 0) return slurs;
                remaining -= 7L * Math.round(49 * gap * gap);
                if (remaining < 0) return slurs;
                var samples = new ArrayList<float[]>();
                int stride = Math.max(1, (right - left) / 6);
                for (int x = left; x <= right; x += stride) {
                    var nominal = frame.track().at(x);
                    var rules = PrintedDirectionStaff.printedRules(
                            preparedInk, width, height, x, nominal[0], nominal[1]);
                    if (rules != null && Math.abs(rules[0] - nominal[0]) <= gap * .35f
                            && Math.abs(rules[1] - gap) <= gap * .095f)
                        samples.add(new float[] {x, rules[0], rules[1]});
                }
                if (samples.size() < 6) continue;
                var track = StaffPitchTrack.fromVerifiedSamples(samples);
                var heads = PrintedSlurOwners.headEvidence(lane, originalInk, width, height, track);
                var scan = PrintedSlurContours.findOuterRuleCrossing(
                        originalInk, labels, width, height, left, top, right, bottom, track, heads);
                if (scan.limitReached()) continue;
                ScoreSlurPages.Span confirmed = null;
                for (var bow : scan.bows()) {
                    if (!bow.above() || bow.asymmetric() || bow.rmsInGaps() > .065f || bow.bendInGaps() < .48f
                            || Math.abs(bow.start().x() - a.x()) > gap * .4f
                            || Math.abs(bow.end().x() - b.x()) > gap * .4f
                            || topRuleOffset(bow.start(), track) > -gap * .25f
                            || topRuleOffset(bow.end(), track) < gap * .25f
                            || !corroborateShortCrossing(bow, preparedInk, width, height, track))
                        continue;
                    var binding = PrintedSlurOwners.bind("printed-page-" + page + "-source-rail-" + a.owner(),
                            page, bow, lane, originalInk, width, height, track);
                    var span = binding.span().orElse(null);
                    if (span == null || span.start().noteIndex() != a.owner() || span.end().noteIndex() != b.owner())
                        continue;
                    if (confirmed != null) {
                        confirmed = null;
                        break;
                    }
                    confirmed = span;
                }
                if (confirmed != null) {
                    additions.add(confirmed);
                    recoveredStarts.add(a.owner());
                }
            }
        }
        if (additions.isEmpty()) return slurs;
        var spans = new ArrayList<>(slurs.spans());
        spans.addAll(additions);
        return ScoreSlurSource.capture(spans, slurs.candidates(),
                List.of(new ScoreSlurPages.Page(page, notes.size())));
    }

    private static float topRuleOffset(PrintedSlurContours.Point point, StaffPitchTrack track) {
        var rule = track.at(point.x());
        return point.y() - (rule[0] - 4 * rule[1]);
    }

    private static boolean corroborateShortCrossing(PrintedSlurContours.Bow bow,
            byte[] prepared, int width, int height, StaffPitchTrack track) {
        int[] count = new int[2], supported = new int[2];
        for (var point : bow.points()) {
            float offset = topRuleOffset(point, track);
            if (Math.abs(offset) < track.at(point.x())[1] * .16f) continue;
            int side = offset < 0 ? 0 : 1;
            count[side]++;
            int y = Math.round(point.y()), x = point.x();
            for (int yy = Math.max(0, y - 1); yy <= Math.min(height - 1, y + 1); yy++)
                if ((prepared[yy * width + x] & 255) <= 145) {
                    supported[side]++;
                    break;
                }
        }
        return count[0] >= 12 && count[1] >= 4
                && supported[0] >= count[0] * .88f && supported[1] >= count[1] * .88f;
    }

    /** Two distinct, intervening attacks in one proved lane distinguish an arc from a tie. */
    static ScoreSlurSource promoteEqualPitchPhrases(
            ScoreSlurSource source, List<ScoreNoteEvent> notes, int page,
            Map<Integer, ScoreNoteTiming.WrittenPlacement> written, Map<Integer, Integer> pitches,
            Set<PrintedSlurOwners.Tie> ties) {
        List<ScoreSlurPages.Span> promoted = null;
        Map<Integer, List<Integer>> measures = null;
        for (var span : source.candidates()) {
            if (span.start().pageIndex() != page || span.end().pageIndex() != page
                    || span.evidence().isEmpty()) continue;
            int a = span.start().noteIndex(), b = span.end().noteIndex();
            if (a >= notes.size() || b >= notes.size() || a == b
                    || ties.contains(new PrintedSlurOwners.Tie(a, b))) continue;
            int pitch = pitches.getOrDefault(a, -1);
            if (pitch < 0 || pitch != pitches.getOrDefault(b, -1)) continue;
            var first = notes.get(a);
            var last = notes.get(b);
            if (first.staffCount() != 1 || last.staffCount() != 1
                    || first.measureIndex() != last.measureIndex() || last.tiedFromPrevious()
                    || first.clefBottomDiatonic() != last.clefBottomDiatonic()
                    || first.staffStep() != last.staffStep()
                    || first.positionInMeasure() >= last.positionInMeasure()) continue;
            if (measures == null) {
                measures = new HashMap<>();
                for (int i = 0; i < notes.size(); i++)
                    measures.computeIfAbsent(notes.get(i).measureIndex(), ignored -> new ArrayList<>()).add(i);
                for (var indices : measures.values())
                    indices.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            }
            if (!provesSingleLanePhrase(
                    notes, measures.get(first.measureIndex()), written, pitches, a, b, pitch))
                continue;
            if (promoted == null) promoted = new ArrayList<>();
            promoted.add(span);
        }
        if (promoted == null) return source;
        var spans = new ArrayList<>(source.spans());
        spans.addAll(promoted);
        var candidates = new ArrayList<>(source.candidates());
        candidates.removeAll(promoted);
        return new ScoreSlurSource(spans, source.noteOrigins(), candidates);
    }

    private static boolean provesSingleLanePhrase(
            List<ScoreNoteEvent> notes, List<Integer> lane,
            Map<Integer, ScoreNoteTiming.WrittenPlacement> written, Map<Integer, Integer> pitches,
            int a, int b, int pitch) {
        double previousEnd = Double.NEGATIVE_INFINITY;
        float previousX = Float.NEGATIVE_INFINITY;
        boolean within = false;
        int firstInterior = -1, secondInterior = -1;
        for (int i : lane) {
            var note = notes.get(i);
            var at = written.get(i);
            int sounding = pitches.getOrDefault(i, -1);
            if (at == null || at.grace() || sounding < 0 || note.crossStaffBeam()
                    || note.staffCount() != 1 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || !(at.durationBeats() > 0)
                    || at.onsetBeats() < previousEnd - 1e-6
                    || note.positionInMeasure() <= previousX) return false;
            if (within) {
                if (Math.abs(at.onsetBeats() - previousEnd) > 1e-6) return false;
                if (i == b) within = false;
                else if (sounding == pitch) return false;
                else if (firstInterior < 0) firstInterior = sounding;
                else if (sounding != firstInterior) secondInterior = sounding;
            } else if (i == a) within = true;
            else if (i == b) return false;
            previousEnd = at.onsetBeats() + at.durationBeats();
            previousX = note.positionInMeasure();
        }
        return !within && secondInterior >= 0;
    }

    private static ScorePageInterpretation withPageEdges(
            ScorePageInterpretation score, List<ScoreExpressiveEvent> edges, int page) {
        if (edges.isEmpty()) return score;
        var source = score.slurSource();
        if (source.noteOrigins().stream().allMatch(Optional::isEmpty)) {
            var origins = new ArrayList<Optional<ScoreSlurPages.Anchor>>();
            for (int i = 0; i < score.notes().size(); i++)
                origins.add(Optional.of(new ScoreSlurPages.Anchor(page, i)));
            score = score.withSlurSource(new ScoreSlurSource(source.spans(), origins, source.candidates()));
        }
        var events = new ArrayList<>(score.expressiveEvents());
        events.addAll(edges);
        return score.withExpressiveEvents(events);
    }
    private static ScorePageInterpretation recoverDynamicContact(
            ScorePageInterpretation score, ScoreSlurSource source, int page, byte[] gray,
            int width, int height, List<PrintedSlurPageCapture.Frame<PrintedSlurOwners.Head>> frames) {
        var dynamics = new ArrayList<>(score.dynamicChanges());
        var levels = new HashMap<ScoreTechniqueChange.Attack, Integer>();
        for (int i = 0; i < dynamics.size(); i++) {
            var d = dynamics.get(i);
            if (d.direction() == 0 && (d.decibels() == ScoreDynamicsDetector.level("mf")
                    || d.decibels() == ScoreDynamicsDetector.level("m"))
                    && !d.sharedStaffs())
                levels.merge(new ScoreTechniqueChange.Attack(d.measureIndex(),
                        Float.floatToIntBits(d.positionInMeasure()), d.staffIndex(), d.staffCount()),
                        i, (a, b) -> -1);
        }
        if (levels.isEmpty()) {
            return source.spans().isEmpty() && source.candidates().isEmpty()
                    ? score : score.withSlurSource(source);
        }
        var candidates = new ArrayList<>(source.candidates());
        for (var frame : frames) {
            var heads = frame.heads().stream()
                    .sorted(Comparator.comparingDouble(PrintedSlurOwners.Head::x)).toList();
            for (int i = 0; i + 2 < heads.size(); i++) {
                var a = heads.get(i);
                var b = heads.get(i + 1);
                var c = heads.get(i + 2);
                var first = score.notes().get(a.owner());
                Integer level = levels.get(ScoreTechniqueChange.attackOf(first));
                if (level == null || level < 0
                        || !eligibleDynamicHeads(score, a, b, c)) continue;
                var bow = dynamicRidge(gray, width, height, a, c, frame.track());
                if (bow == null || bow.above()) continue;
                var bound = PrintedSlurOwners.bind("printed-page-" + page + "-dynamic-arc-" + a.owner(),
                        page, bow, frame.heads(), gray, width, height, frame.track());
                if (bound.span().isEmpty()) continue;
                var span = bound.span().orElseThrow();
                if (span.start().noteIndex() != a.owner() || span.end().noteIndex() != c.owner()
                        || candidates.stream().anyMatch(old -> sameOwners(old, span))
                        || source.spans().stream().anyMatch(old -> sameOwners(old, span))) continue;
                candidates.add(span);
                var d = dynamics.get(level);
                if (d.decibels() == ScoreDynamicsDetector.level("m")
                        && joinedForte(gray, width, height, bow, frame.track()))
                    dynamics.set(level, new ScoreDynamicChange(d.measureIndex(), d.positionInMeasure(),
                            d.staffIndex(), d.staffCount(), d.endMeasureIndex(), d.endPosition(),
                            ScoreDynamicsDetector.level("mf"), 0, d.sharedStaffs(),
                            d.fixedTarget(), d.sharedTiming()));
            }
        }
        var slurs = new ScoreSlurSource(source.spans(), source.noteOrigins(), candidates);
        if (dynamics.equals(score.dynamicChanges()))
            return slurs.spans().isEmpty() && slurs.candidates().isEmpty()
                    ? score : score.withSlurSource(slurs);
        return new ScorePageInterpretation(score.measures(), score.notes(), score.firstMeasureNumber(),
                score.keyChanges(), score.tempoChanges(), score.meterChanges(), score.rests(),
                score.techniqueChanges(), dynamics, score.playbackDirections(), score.expressiveEvents(),
                slurs, score.openingPickup(), score.tremoloSource(), score.multiRestGroups(),
                score.beamSource(), score.clockContextSource());
    }

    /** The underside of an owned bow must retain a crossed shaft and a separate returning foot. */
    private static boolean joinedForte(
            byte[] gray, int width, int height, PrintedSlurContours.Bow bow, StaffPitchTrack track) {
        float gap = track.at(bow.start().x())[1];
        int deepest = 0, shaft = -1, top = -1;
        for (var point : bow.points()) {
            int x = point.x(), y = Math.round(point.y()), end = y;
            while (end < height && end - y < 2 * gap && (gray[end * width + x] & 255) < 140)
                end++;
            if (end - y > deepest) {
                deepest = end - y;
                shaft = x;
                top = y;
            }
        }
        if (deepest < gap * 1.35f || shaft - 2 * gap < 1 || shaft + gap >= width - 1) return false;
        int left = shaft - Math.round(gap * 1.25f), right = shaft + Math.round(gap * .85f);
        int y0 = top + Math.round(gap * .34f);
        int[] lows = new int[Math.round(gap * 2.6f)], highs = lows.clone();
        if (y0 + lows.length >= height) return false;
        int n = 0;
        for (int y = y0; n < lows.length; y++) {
            int row = y * width, x = shaft;
            while (x >= left && (gray[row + x] & 255) >= 140) x--;
            if (x < left || shaft - x > 2) break;
            int lo = x, hi = x;
            while (lo > left && (gray[row + lo - 1] & 255) < 140) lo--;
            while (hi < right && (gray[row + hi + 1] & 255) < 140) hi++;
            if (lo == left || hi == right) return false;
            lows[n] = lo;
            highs[n++] = hi;
            shaft = (lo + hi + 1) / 2;
        }
        if (n < gap * 1.8f || n > gap * 2.35f) return false;
        int mid = n / 2, stem = highs[mid] - lows[mid] + 1;
        if (stem < gap * .3f || stem > gap * .7f
                || highs[mid] - highs[n - 3] < gap * .35f) return false;
        int crossbars = 0, returnRows = 0;
        for (int i = 0; i < n; i++) {
            int w = highs[i] - lows[i] + 1;
            if (i >= gap * .15f && i < gap * .5f && w >= stem * 1.6f
                    && highs[i] >= highs[i + 4] + 1 && lows[i] <= lows[i + 4] - 1)
                crossbars++;
            if (i >= n * .68f && i < n - 3) {
                int row = (y0 + i) * width, x = lows[i] - 1;
                while (x > lows[i] - gap * .65f && (gray[row + x] & 255) >= 140) x--;
                if (x > lows[i] - gap * .65f && x <= lows[i] - 2
                        && (gray[row + x - 2] & 255) < 140) returnRows++;
            }
        }
        return crossbars >= 2 && returnRows >= 3
                && lows[n - 3] < lows[n - 7] - gap * .25f;
    }

    private static boolean sameOwners(ScoreSlurPages.Span a, ScoreSlurPages.Span b) {
        return a.start().equals(b.start()) && a.end().equals(b.end())
                && a.placement() == b.placement();
    }

    private static boolean eligibleDynamicHeads(
            ScorePageInterpretation score, PrintedSlurOwners.Head a, PrintedSlurOwners.Head b,
            PrintedSlurOwners.Head c) {
        var first = score.notes().get(a.owner());
        if (!(a.y() > b.y() && b.y() > c.y()) || !(a.x() < b.x() && b.x() < c.x())) return false;
        for (var h : List.of(a, b, c)) {
            var n = score.notes().get(h.owner());
            if (h.grace() || h.staffIndex() != a.staffIndex() || h.staffCount() != a.staffCount()
                    || n.measureIndex() != first.measureIndex() || n.stemDirection() != 1
                    || n.beamCount() != 1 || n.crossStaffBeam()) return false;
        }
        return true;
    }

    /** Keep a thin upper edge where one bounded letter branch joins its underside. */
    private static PrintedSlurContours.Bow dynamicRidge(
            byte[] gray, int width, int height, PrintedSlurOwners.Head a, PrintedSlurOwners.Head c,
            StaffPitchTrack track) {
        float gap = track.at((a.x() + c.x()) * .5f)[1];
        float span = c.x() - a.x();
        if (gap < 8 || gap > 32 || span < gap * 2.5f || span > gap * 5
                || a.y() - c.y() < gap * .65f || a.y() - c.y() > gap * 1.5f) return null;
        int left = Math.round(a.x() + gap * .35f), right = Math.round(c.x() - gap * .35f);
        if (left < 1 || right >= width - 1) return null;
        var columns = new ArrayList<PrintedSlurContours.ForeignRun>();
        int thick = 0, deep = 0, shaded = 0, previous = -1;
        for (int x = left; x <= right; x++) {
            float headLine = a.y() + (c.y() - a.y()) * (x - a.x()) / span;
            int floor = Math.round(headLine + gap * .68f);
            int limit = Math.round(headLine + gap * 1.6f);
            if (floor < 1 || limit + gap * 2 >= height) return null;
            int y = floor;
            while (y < limit && (gray[y * width + x] & 255) >= 140) y++;
            if (y == limit || previous >= 0 && Math.abs(y - previous) > 2) return null;
            previous = y;
            int tail = y;
            while (tail < y + gap * 2 && (gray[tail * width + x] & 255) < 140) tail++;
            if (tail - y > gap * .38f) {
                if (x <= left + gap * .5f || x >= right - gap * .5f) return null;
                thick++;
                if (tail - y >= gap) deep++;
            }
            int paper = gray[(y - 1) * width + x] & 255;
            if (paper >= 145 && paper <= 229) shaded++;
            columns.add(new PrintedSlurContours.ForeignRun(
                    x, List.of(new PrintedSlurContours.RawBand(y, y))));
        }
        if (deep < 2 || thick > columns.size() * .3f || shaded < columns.size() * .6f) return null;
        return PrintedSlurContours.fitPixelCells(columns, track);
    }

    private static Set<PrintedSlurOwners.Tie> retainedTies(
            List<ScoreNoteEvent> notes,
            Map<Integer, ScoreNoteTiming.WrittenPlacement> written,
            List<PrintedSlurOwners.Head> heads) {
        // Index exact ordinary endings once; a long page must not compare every pair.
        // A collision preserves ambiguity rather than choosing a voice or note owner.
        var endings = new HashMap<TieEnd, Integer>();
        for (var head : heads) {
            var placement = written.get(head.owner());
            if (head.soundingPitch() < 0 || placement.grace()) continue;
            long duration = Math.round(placement.durationBeats() * 10080);
            if (duration <= 0 || head.attack() > Long.MAX_VALUE - duration) continue;
            var key =
                    new TieEnd(
                            head.staffIndex(),
                            head.staffCount(),
                            head.soundingPitch(),
                            head.attack() + duration);
            endings.merge(key, head.owner(), (a, b) -> -1);
        }
        var ties = new HashSet<PrintedSlurOwners.Tie>();
        for (var current : heads) {
            if (!notes.get(current.owner()).tiedFromPrevious()
                    || current.soundingPitch() < 0
                    || written.get(current.owner()).grace()) continue;
            int prior =
                    endings.getOrDefault(
                            new TieEnd(
                                    current.staffIndex(),
                                    current.staffCount(),
                                    current.soundingPitch(),
                                    current.attack()),
                            -1);
            if (prior >= 0 && prior != current.owner())
                ties.add(new PrintedSlurOwners.Tie(prior, current.owner()));
        }
        return Set.copyOf(ties);
    }
}
