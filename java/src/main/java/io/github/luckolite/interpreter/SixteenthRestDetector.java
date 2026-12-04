// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads the two left-facing bulbs and descending diagonal tail from raw score ink. The model often
 * labels this entire glyph as background, so semantic symbol components cannot seed it.
 */
final class SixteenthRestDetector {
    record Staff(
            float top, float bottom, float gap, int index, int count, StaffPitchTrack pitchTrack) {
        Staff(float top, float bottom, float gap, int index, int count) {
            this(top, bottom, gap, index, count, null);
        }
    }

    record RestDot(float x, float y, ScoreRestEvent rest) {}

    record Detection(List<ScoreRestEvent> rests, List<RestDot> dots) {}

    record ContrastViews(byte[] ordinary, byte[] faint) {}

    record InkDot(float x, float y) {}

    /** Optional accepted proposal bounds for one rectified view; recognition is unchanged. */
    private static final ThreadLocal<IsolationMemo> ISOLATION_MEMO = new ThreadLocal<>();

    static IsolationMemo memoizeRestIsolation() {
        var scope = new IsolationMemo(ISOLATION_MEMO.get());
        ISOLATION_MEMO.set(scope);
        return scope;
    }

    /** One reusable isolation plane per page and thread. */
    static final class IsolationMemo implements AutoCloseable {
        private static final int MAX_BYTES = 12 * 1024 * 1024;
        private final IsolationMemo previous;
        private byte[] idleIsolation;

        private IsolationMemo(IsolationMemo previous) {
            this.previous = previous;
        }

        private byte[] borrowIsolation(byte[] source) {
            byte[] buffer = idleIsolation;
            if (buffer == null || buffer.length != source.length) return source.clone();
            idleIsolation = null;
            // The same backing array may be written between detector passes.
            System.arraycopy(source, 0, buffer, 0, source.length);
            return buffer;
        }

        private void recycleIsolation(byte[] buffer) {
            if (buffer != null && buffer.length <= MAX_BYTES
                    && (idleIsolation == null || idleIsolation.length < buffer.length)) {
                idleIsolation = buffer;
            }
        }

        @Override
        public void close() {
            idleIsolation = null;
            if (previous == null) ISOLATION_MEMO.remove();
            else ISOLATION_MEMO.set(previous);
        }
    }

    private static final class ContourRests extends ArrayList<ScoreRestEvent> {
        final java.util.Map<ScoreRestEvent, int[]> bounds;

        ContourRests(java.util.Map<ScoreRestEvent, int[]> bounds) {
            this.bounds = bounds;
        }
    }

    private record Placement(Staff staff, float printedCenter) {}

    static List<ScoreRestEvent> detect(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        return detectWithDots(gray, width, height, measures, staffs, notes).rests();
    }

    static Detection detectWithDots(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        return detectWithDots(
                gray,
                width,
                height,
                measures,
                staffs,
                notes,
                RawWholeRestVoiceEvidence.unknown(notes));
    }

    static List<ScoreRestEvent> detect(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            List<ScoreNoteEvent> classificationNotes) {
        return detectWithDots(gray, width, height, measures, staffs, notes, classificationNotes)
                .rests();
    }

    static Detection detectWithDots(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            List<ScoreNoteEvent> classificationNotes) {
        return detectWithDotsRecovery(
                gray,
                width,
                height,
                measures,
                staffs,
                notes,
                classificationNotes,
                FaintRecovery.open(gray, width, height, measures, staffs, notes));
    }

    static Detection detectWithDotsRecovery(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            List<ScoreNoteEvent> classificationNotes,
            FaintRecovery recovery) {
        var counter = ClosedCounterRestInvocation.open(gray, width, height, notes);
        List<Staff> originalFrames = staffs;
        staffs = PrintedRestFrameEvidence.printedRestFrames(gray, width, height, staffs);
        Detection baseline =
                detectWithDotsReleased(
                        gray, width, height, measures, staffs, notes, recovery, counter);
        List<ScoreRestEvent> combined = new ArrayList<>(baseline.rests());
        List<RestDot> dots = new ArrayList<>(baseline.dots());
        Detection additional =
                PolyphonicHalfRests.detectWithDots(gray, width, height, measures, staffs, notes);
        var candidates = new ArrayList<>(additional.rests());
        var candidateDots = new ArrayList<>(additional.dots());
        for (var staff : staffs)
            if (staff.pitchTrack() != null) {
                var curved =
                        detectOnPrintedStaff(
                                gray, width, height, measures, staff, notes, false, true, true);
                candidates.addAll(curved.rests());
                candidateDots.addAll(curved.dots());
            }
        for (var rest : candidates) {
            boolean duplicate =
                    combined.stream()
                            .anyMatch(
                                    old ->
                                            old.measureIndex() == rest.measureIndex()
                                                    && old.staffIndex() == rest.staffIndex()
                                                    && old.staffCount() == rest.staffCount()
                                                    && Math.abs(
                                                                    old.positionInMeasure()
                                                                            - rest
                                                                                    .positionInMeasure())
                                                            < .025f
                                                    && Math.abs(old.pageY() - rest.pageY())
                                                            < Math.max(
                                                                    .001f,
                                                                    Math.max(
                                                                            old.pageHeight(),
                                                                            rest.pageHeight())));
            if (!duplicate) {
                combined.add(rest);
                for (var dot : candidateDots) if (dot.rest().equals(rest)) dots.add(dot);
            }
        }
        Detection strong =
                ClassifiedWholeRests.apply(
                        collected(combined, dots),
                        gray,
                        width,
                        height,
                        measures,
                        staffs,
                        classificationNotes);
        Detection current = addSupportedCore(strong, gray, width, height, measures, staffs, notes);
        current =
                addOriginalFrameRests(
                        current,
                        gray,
                        width,
                        height,
                        measures,
                        originalFrames,
                        staffs,
                        notes,
                        counter);
        Detection complete =
                RawBeamedTwoBulbRests.add(current, gray, width, height, measures, staffs, notes);
        complete = RawBeamedTwoBulbRests.addDottedNoteRests(complete, gray, width, height, measures, staffs, notes);
        Detection legacy =
                recovery == null
                        ? complete
                        : recovery.finishEighth(recovery.finish(complete), staffs);
        return counter == null ? legacy : counter.finish(legacy);
    }

    /** A supported original frame remains a valid glyph view after quantized rule snapping. */
    private static Detection addOriginalFrameRests(
            Detection current,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> original,
            List<Staff> snapped,
            List<ScoreNoteEvent> notes) {
        return addOriginalFrameRests(
                current, gray, width, height, measures, original, snapped, notes, null);
    }

    private static Detection addOriginalFrameRests(
            Detection current,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> original,
            List<Staff> snapped,
            List<ScoreNoteEvent> notes,
            ClosedCounterRestInvocation counter) {
        if (original == null
                || snapped == null
                || original.size() != snapped.size()
                || original.size() > 64) return current;
        var contrastCache = new FrameContrastCache(gray, width, height);
        var rejected = new java.util.HashSet<ScoreRestEvent>();
        List<ScoreRestEvent> rests = new ArrayList<>();
        List<RestDot> dots = new ArrayList<>();
        for (int i = 0; i < original.size(); i++) {
            Staff frame = original.get(i), mapped = snapped.get(i);
            if (frame == null
                    || mapped == null
                    || frame.pitchTrack() != null
                    || frame.equals(mapped)
                    || !OriginalRestFrameRules.supported(
                            gray, width, height, frame.top(), frame.bottom(), frame.gap()))
                continue;
            Detection found =
                    detectWithDotsReleased(
                            gray, width, height, measures, List.of(frame), notes, null, counter, contrastCache);
            rests.addAll(found.rests());
            dots.addAll(found.dots());
            for (var rest : found.rests()) {
                if (rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != 1) continue;
                var region = measures.get(rest.measureIndex());
                float y = rest.pageY() * height;
                float ownerDistance = Math.max(frame.top() - y, y - frame.bottom()) / frame.gap();
                for (var old : current.rests()) {
                    if (old.measureIndex() != rest.measureIndex()
                            || old.staffCount() != rest.staffCount()
                            || Math.abs(old.staffIndex() - rest.staffIndex()) != 1
                            || old.kind() != rest.kind()
                            || old.durationBeats() != rest.durationBeats()
                            || Math.abs(old.pageHeight() - rest.pageHeight()) * height > 1
                            || Math.abs(old.pageY() - rest.pageY()) * height > 1
                            || Math.abs(old.positionInMeasure() - rest.positionInMeasure())
                                    * (region.right() - region.left()) * width > 1) continue;
                    for (var other : original) {
                        if (other == null || other.index() != old.staffIndex()
                                || other.count() != old.staffCount()
                                || other.top() / height < region.top()
                                || other.bottom() / height > region.bottom()) continue;
                        float distance = Math.max(other.top() - y, y - other.bottom()) / other.gap();
                        if (ownerDistance + .65f < distance) rejected.add(old);
                    }
                }
            }
        }
        if (!rejected.isEmpty())
            current = new Detection(
                    current.rests().stream().filter(rest -> !rejected.contains(rest)).toList(),
                    current.dots().stream().filter(dot -> !rejected.contains(dot.rest())).toList());
        return mergeSupportedCore(current, collected(rests, dots));
    }

    /** Merge only after all released detector phases; no new proposal can replace a released rest. */
    private static Detection addSupportedCore(
            Detection strong,
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        if (gray == null
                || (long) width * height != gray.length
                || width < 3
                || height < 3
                || width > 8192
                || height > 16384
                || measures == null
                || staffs == null
                || notes == null
                || staffs.size() > 64) return strong;
        List<ScoreRestEvent> pending = new ArrayList<>();
        List<RestDot> dots = new ArrayList<>();
        for (Staff staff : staffs) {
            if (staff == null
                    || !Float.isFinite(staff.gap())
                    || staff.gap() < 4
                    || staff.gap() > 64) continue;
            Detection found =
                    staff.pitchTrack() == null
                            ? PrintedRestFrameEvidence.supportedCoreFlat(gray, width, height, measures, staff, notes)
                            : detectOnPrintedStaff(
                                    gray, width, height, measures, staff, notes, false, false,
                                    false, true);
            pending.addAll(found.rests());
            dots.addAll(found.dots());
        }
        return mergeSupportedCore(strong, collected(pending, dots));
    }

    private static Detection mergeSupportedCore(Detection strong, Detection extra) {
        if (extra.rests().isEmpty()) return strong;
        var byMeasure = restsByMeasure(strong.rests());
        var extraDots = dotsByRest(extra.dots());
        List<ScoreRestEvent> rests = null;
        List<RestDot> dots = null;
        for (ScoreRestEvent rest : extra.rests()) {
            var measure = byMeasure.computeIfAbsent(
                    rest.measureIndex(), ignored -> new ArrayList<>());
            if (firstRecoveryMatch(measure, rest, .001f) != null) continue;
            if (rests == null) {
                rests = new ArrayList<>(strong.rests());
                dots = new ArrayList<>(strong.dots());
            }
            // Stable insertion never sorts or reconstructs the released records, including
            // intentional voices.
            int at = 0;
            while (at < rests.size()
                    && (rests.get(at).measureIndex() < rest.measureIndex()
                            || rests.get(at).measureIndex() == rest.measureIndex()
                                    && rests.get(at).positionInMeasure()
                                            <= rest.positionInMeasure())) at++;
            rests.add(at, rest);
            measure.add(rest);
            dots.addAll(extraDots.getOrDefault(rest, List.of()));
        }
        return rests == null ? strong : new Detection(List.copyOf(rests), List.copyOf(dots));
    }

    private static Detection detectWithDotsReleased(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        return detectWithDotsReleased(gray, width, height, measures, staffs, notes, null);
    }

    private static Detection detectWithDotsReleased(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            FaintRecovery recovery) {
        return detectWithDotsReleased(gray, width, height, measures, staffs, notes, recovery, null);
    }

    private static Detection detectWithDotsReleased(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            FaintRecovery recovery,
            ClosedCounterRestInvocation counter) {
        return detectWithDotsReleased(gray, width, height, measures, staffs, notes, recovery, counter, null);
    }

    private static Detection detectWithDotsReleased(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            FaintRecovery recovery,
            ClosedCounterRestInvocation counter,
            FrameContrastCache contrastCache) {
        Detection baseline =
                detectWithDotsStandard(
                        gray, width, height, measures, staffs, notes, recovery, counter, contrastCache);
        Detection contact =
                BeamedHeadQuarterRests.detectWithDots(gray, width, height, measures, staffs, notes);
        List<ScoreRestEvent> candidates = new ArrayList<>(contact.rests());
        List<RestDot> candidateDots = new ArrayList<>(contact.dots());
        for (Staff staff : staffs)
            if (staff.pitchTrack() != null) {
                Detection curved =
                        detectOnPrintedStaff(
                                gray, width, height, measures, staff, notes, false, true);
                candidates.addAll(curved.rests());
                candidateDots.addAll(curved.dots());
            }
        if (candidates.isEmpty()) return collected(baseline.rests(), baseline.dots());
        var byMeasure = restsByMeasure(baseline.rests());
        var dotsByCandidate = dotsByRest(candidateDots);
        List<ScoreRestEvent> combined = new ArrayList<>(baseline.rests());
        List<RestDot> dots = new ArrayList<>(baseline.dots());
        for (ScoreRestEvent rest : candidates) {
            var measure = byMeasure.getOrDefault(rest.measureIndex(), List.of());
            if (firstRecoveryMatch(measure, rest, .001f) == null) {
                combined.add(rest);
                dots.addAll(dotsByCandidate.getOrDefault(rest, List.of()));
            }
        }
        return collected(combined, dots);
    }

    private static Detection detectWithDotsStandard(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        return detectWithDotsStandard(gray, width, height, measures, staffs, notes, null);
    }

    private static Detection detectWithDotsStandard(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            FaintRecovery recovery) {
        return detectWithDotsStandard(gray, width, height, measures, staffs, notes, recovery, null);
    }

    private static Detection detectWithDotsStandard(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            FaintRecovery recovery,
            ClosedCounterRestInvocation counter) {
        return detectWithDotsStandard(gray, width, height, measures, staffs, notes, recovery, counter, null);
    }

    private static Detection detectWithDotsStandard(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            FaintRecovery recovery,
            ClosedCounterRestInvocation counter,
            FrameContrastCache contrastCache) {
        Detection original =
                detectWithDots(
                        gray, width, height, measures, staffs, notes, true, false, null, recovery,
                        null, counter);
        var joined = CompoundShortRestEvidence.joinedEighthRests(gray, width, height, measures, staffs, notes);
        joined.addAll(CompoundShortRestEvidence.independentUpQuarterRests(gray, width, height, measures, staffs, notes));
        joined.addAll(CompoundShortRestEvidence.independentDownQuarterContacts(gray, width, height, measures, staffs, notes));
        if (!joined.isEmpty()) {
            var combined = new ArrayList<>(original.rests());
            combined.addAll(joined);
            original = collected(combined, original.dots());
        }
        float gap = medianStaffGap(staffs);
        var contrast = staffs.isEmpty()
                ? new ContrastViews(gray, gray)
                : contrastCache == null
                        ? contrastedRestInk(gray, width, height, gap)
                        : contrastCache.view(gap);
        byte[] contrasted = contrast.ordinary();
        Detection stable;
        List<ScoreRestEvent> rests;
        List<RestDot> dots;
        if (contrasted != gray) {
            var contrastedNotes =
                    RestFigureOrigins.photometricView(notes, gray, contrasted, width, height);
            Detection additional =
                    detectWithDots(
                                contrasted,
                                width,
                                height,
                                measures,
                                staffs,
                                contrastedNotes,
                                true,
                                false,
                                null,
                                null,
                                null,
                                counter);
            rests = new ArrayList<>(original.rests());
            rests.addAll(additional.rests());
            dots = new ArrayList<>(original.dots());
            dots.addAll(additional.dots());
            stable = collected(rests, dots);
        } else {
            stable = collected(original.rests(), original.dots());
        }
        var paperEstimate = RestPaperTone.estimate(gray, width, height, gap);
        if (paperEstimate != null) {
            byte[] paper = paperEstimate.normalize(340f);
            var paperNotes = RestFigureOrigins.photometricView(notes, gray, paper, width, height);
            Detection isolated =
                    detectWithDots(
                            paper,
                            width,
                            height,
                            measures,
                            staffs,
                            paperNotes,
                            true,
                            false,
                            null,
                            null,
                            null,
                            counter);
            List<ScoreRestEvent> complete = new ArrayList<>(isolated.rests());
            List<RestDot> completeDots = new ArrayList<>(isolated.dots());
            java.util.Set<ScoreRestEvent> localSeeds = new java.util.HashSet<>();
            for (var body : QuarterRestLocalBody.find(paper, gray, width, height, staffs)) {
                List<ScoreRestEvent> local = new ArrayList<>();
                List<RestDot> localDots = new ArrayList<>();
                inspect(
                        paper,
                        width,
                        height,
                        measures,
                        paperNotes,
                        body.staff(),
                        body.top(),
                        body.bottom(),
                        new boolean[body.bottom() - body.top() + 1],
                        body.left(),
                        body.right(),
                        local,
                        localDots,
                        true,
                        false,
                        false,
                        false,
                        false,
                        true,
                        false,
                        (body.staff().top() + body.staff().bottom()) * .5f / height,
                        false);
                for (ScoreRestEvent rest : local)
                    if (seededOrdinaryRest(
                            gray, width, height, measures, List.of(body.staff()), rest)) {
                        complete.add(rest);
                        localSeeds.add(rest);
                        for (RestDot dot : localDots)
                            if (dot.rest().equals(rest)) completeDots.add(dot);
                    }
            }
            isolated = new Detection(complete, completeDots);
            rests = new ArrayList<>(stable.rests());
            dots = new ArrayList<>(stable.dots());
            var byMeasure = restsByMeasure(rests);
            var isolatedDots = dotsByRest(isolated.dots());
            for (ScoreRestEvent rest : isolated.rests()) {
                if (!seededOrdinaryRest(gray, width, height, measures, staffs, rest)
                        && !localSeeds.contains(rest)) continue;
                if (FlaggedRestContourEvidence.continuedRecoveredTail(paper, width, height, measures, staffs, rest)) continue;
                var measure = byMeasure.computeIfAbsent(
                        rest.measureIndex(), ignored -> new ArrayList<>());
                if (firstRecoveryMatch(measure, rest, Float.NEGATIVE_INFINITY) != null) continue;
                measure.add(rest);
                rests.add(rest);
                dots.addAll(isolatedDots.getOrDefault(rest, List.of()));
            }
            stable = collected(rests, dots);
        }
        if (paperEstimate != null) {
            for (float paperLevel : new float[] {220, 230, 250}) {
                byte[] ordinaryPaper = paperEstimate.normalize(paperLevel);
                var ordinaryNotes =
                        RestFigureOrigins.photometricView(
                                notes, gray, ordinaryPaper, width, height);
                Detection ordinary =
                        detectWithDots(
                                ordinaryPaper,
                                width,
                                height,
                                measures,
                                staffs,
                                ordinaryNotes,
                                true,
                                false,
                                null,
                                null,
                                null,
                                counter);
                rests = new ArrayList<>(stable.rests());
                dots = new ArrayList<>(stable.dots());
                var ordinaryDots = dotsByRest(ordinary.dots());
                for (ScoreRestEvent rest : ordinary.rests()) {
                    // Only a complete body in its printed ordinary phase can add silence.
                    // Keep the detector's note/flag owners and reject a continuing shaft.
                    if (!ordinaryPrintedBody(width, height, measures, staffs, rest)
                            || !seededOrdinaryRest(
                                    ordinaryPaper, width, height, measures, staffs, rest)
                            || FlaggedRestContourEvidence.continuedRecoveredTail(
                                    ordinaryPaper, width, height, measures, staffs, rest)) continue;
                    rests.add(rest);
                    dots.addAll(ordinaryDots.getOrDefault(rest, List.of()));
                }
                if (paperLevel == 220)
                    rests.addAll(
                            shadedHalfRests(
                                    ordinaryPaper,
                                    width,
                                    height,
                                    measures,
                                    staffs,
                                    ordinaryNotes,
                                    dots));
                stable = collected(rests, dots);
            }
        }
        byte[] faint = contrast.faint();
        if (faint == gray) return stable;
        var faintNotes = RestFigureOrigins.photometricView(notes, gray, faint, width, height);
        Detection recovered =
                detectWithDots(
                        faint,
                        width,
                        height,
                        measures,
                        staffs,
                        faintNotes,
                        true,
                        true,
                        null,
                        null,
                        null,
                        counter);
        rests = new ArrayList<>(stable.rests());
        dots = new ArrayList<>(stable.dots());
        var byMeasure = restsByMeasure(rests);
        var recoveredDots = dotsByRest(recovered.dots());
        for (ScoreRestEvent rest : recovered.rests()) {
            if (!seededOrdinaryRest(gray, width, height, measures, staffs, rest)) continue;
            var measure = byMeasure.computeIfAbsent(
                    rest.measureIndex(), ignored -> new ArrayList<>());
            ScoreRestEvent duplicate = firstRecoveryMatch(measure, rest, Float.NEGATIVE_INFINITY);
            if (duplicate != null) {
                // A dark lower contour can resemble two rest bulbs before the pale
                // zigzag is recovered. Prefer the proved full quarter only when it
                // encloses that shorter reading; adjacent rests retain their identity.
                if (!QuarterRestRasterEvidence.completeRecoveredQuarter(rest, duplicate)) continue;
                rests.remove(duplicate);
                measure.remove(duplicate);
                dots.removeIf(dot -> dot.rest().equals(duplicate));
            }
            measure.add(rest);
            rests.add(rest);
            dots.addAll(recoveredDots.getOrDefault(rest, List.of()));
        }
        return collected(rests, dots);
    }

    private static java.util.Map<Integer, List<ScoreRestEvent>> restsByMeasure(
            List<ScoreRestEvent> rests) {
        var index = new java.util.HashMap<Integer, List<ScoreRestEvent>>();
        for (ScoreRestEvent rest : rests)
            index.computeIfAbsent(rest.measureIndex(), ignored -> new ArrayList<>()).add(rest);
        return index;
    }

    private static ScoreRestEvent firstRecoveryMatch(
            List<ScoreRestEvent> measure, ScoreRestEvent rest, float minimumHeight) {
        for (ScoreRestEvent old : measure)
            if (old.staffIndex() == rest.staffIndex()
                    && old.staffCount() == rest.staffCount()
                    && Math.abs(old.positionInMeasure() - rest.positionInMeasure()) < .025f
                    && Math.abs(old.pageY() - rest.pageY())
                            < Math.max(minimumHeight, Math.max(old.pageHeight(), rest.pageHeight())))
                return old;
        return null;
    }

    private static java.util.Map<ScoreRestEvent, List<RestDot>> dotsByRest(List<RestDot> dots) {
        if (dots.isEmpty()) return java.util.Map.of();
        var index = new java.util.HashMap<ScoreRestEvent, List<RestDot>>();
        for (RestDot dot : dots)
            index.computeIfAbsent(dot.rest(), ignored -> new ArrayList<>()).add(dot);
        return index;
    }

    /**
     * A shaded sitting rectangle needs its whole body and five printed rules. Sample along the
     * existing track and keep the stricter note-column owner.
     */
    private static List<ScoreRestEvent> shadedHalfRests(
            byte[] paper,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            List<RestDot> restDots) {
        List<ScoreRestEvent> result = new ArrayList<>();
        for (Staff staff : staffs) {
            int start = -1;
            for (int x = 0; x <= width; x++) {
                if (x < width && shadedHalfRestColumn(paper, width, height, staff, x)) {
                    if (start < 0) start = x;
                    continue;
                }
                if (start < 0) continue;
                int left = start, right = x - 1;
                start = -1;
                float center = (left + right) * .5f;
                float[] frame = PrintedRestFrameEvidence.restFrame(staff, center);
                float gap = frame[1];
                int[] body = sittingRectangle(paper, width, height, staff, left, right, frame);
                if (body == null) continue;
                float centerX = center / width, printedCenter = (frame[0] - 2 * gap) / height;
                for (int m = 0; m < measures.size(); m++) {
                    MeasureRegion region = measures.get(m);
                    if (centerX <= region.left()
                            || centerX >= region.right()
                            || printedCenter <= region.top()
                            || printedCenter >= region.bottom()) continue;
                    if (m > 0 && region.equals(measures.get(m - 1))
                            || m + 1 < measures.size() && region.equals(measures.get(m + 1))) break;
                    boolean owned = false;
                    for (ScoreNoteEvent note : notes)
                        if (note.measureIndex() == m
                                && note.staffIndex() == staff.index()
                                && note.staffCount() == staff.count()) {
                            float noteX =
                                    (region.left()
                                                    + note.positionInMeasure()
                                                            * (region.right() - region.left()))
                                            * width;
                            if (noteX >= left - gap * .65f && noteX <= right + gap * .65f) {
                                owned = true;
                                break;
                            }
                        }
                    if (!owned) {
                        Staff local =
                                new Staff(
                                        frame[0] - 4 * gap,
                                        frame[0],
                                        gap,
                                        staff.index(),
                                        staff.count());
                        List<InkDot> augmentation =
                                PrintedRestDotEvidence.augmentationDots(
                                        paper, width, height, local, right, region, notes, m);
                        ScoreRestEvent rest =
                                new ScoreRestEvent(
                                        m,
                                        (centerX - region.left())
                                                / (region.right() - region.left()),
                                        (body[0] + body[1]) * .5f / height,
                                        (body[1] - body[0] + 1f) / height,
                                        staff.index(),
                                        staff.count(),
                                        augmentation.size() == 2
                                                ? 3.5
                                                : augmentation.size() == 1 ? 3 : 2);
                        result.add(rest);
                        for (InkDot dot : augmentation)
                            restDots.add(new RestDot(dot.x(), dot.y(), rest));
                    }
                    break;
                }
            }
        }
        return result;
    }

    private static boolean shadedHalfRestColumn(
            byte[] paper, int width, int height, Staff staff, int x) {
        float bottom = staff.bottom(), gap = staff.gap();
        if (staff.pitchTrack() != null) {
            float[] frame = staff.pitchTrack().at(x);
            bottom = frame[0];
            gap = frame[1];
        }
        if (!Float.isFinite(bottom) || !Float.isFinite(gap) || gap < 4 || gap > height * .25f)
            return false;
        float middle = bottom - 2 * gap;
        int first = Math.max(0, Math.round(middle - gap * .55f));
        int last = Math.min(height - 1, Math.round(middle - gap * .30f));
        int needed = Math.max(3, Math.round(gap * .2f));
        for (int y = first, pixel = first * width + x;
                needed <= last - y + 1; y++, pixel += width)
            if ((paper[pixel] & 255) < 170 && --needed == 0) return true;
        return false;
    }

    private record RestRectangleInk(
            byte[] gray, int width, int height, float bottom, float flatBottom,
            int firstColumn, float[] sourceBottoms) {
        private float sourceBottom(int x) {
            return sourceBottoms == null ? flatBottom : sourceBottoms[x - firstColumn];
        }

        private int pixel(int x, int y, float sourceBottom) {
            int sourceY = Math.round(y + sourceBottom - bottom);
            return sourceY < 0 || sourceY >= height ? 255 : gray[sourceY * width + x] & 255;
        }

        int rowInk(int left, int right, int y) {
            int count = 0;
            for (int x = left; x <= right; x++)
                if (pixel(x, y, sourceBottom(x)) < 170) count++;
            return count;
        }

        boolean supportsRule(int y, int contrast, int first, int last, int needed) {
            for (int x = first; needed <= last - x + 1; x++) {
                float source = sourceBottom(x);
                int ink = pixel(x, y, source);
                if (ink <= 225
                        && pixel(x, y - contrast, source) >= ink + 12
                        && pixel(x, y + contrast, source) >= ink + 12
                        && --needed == 0) return true;
            }
            return false;
        }
    }

    private static int[] sittingRectangle(
            byte[] gray, int width, int height, Staff staff, int left, int right, float[] frame) {
        float bottom = frame[0], gap = frame[1];
        int bodyWidth = right - left + 1;
        if (!Float.isFinite(bottom)
                || !Float.isFinite(gap)
                || gap < 4
                || gap > height * .25f
                || bodyWidth < gap * .7f
                || bodyWidth > gap * 1.6f) return null;
        int reach = Math.max(4, Math.round(gap * 2)), margin = Math.max(2, Math.round(gap * .25f));
        if (left - reach < 0 || right + reach >= width) return null;
        int firstColumn = left - reach;
        float[] sourceBottoms = null;
        if (staff.pitchTrack() != null) {
            sourceBottoms = new float[right + reach - firstColumn + 1];
            for (int i = 0; i < sourceBottoms.length; i++)
                sourceBottoms[i] = staff.pitchTrack().at(firstColumn + i)[0];
        }
        var ink = new RestRectangleInk(
                gray, width, height, bottom, staff.bottom(), firstColumn, sourceBottoms);
        int contrast = Math.max(2, Math.round(gap * .32f)),
                search = Math.max(1, Math.round(gap * .15f));
        int needed = (int) Math.ceil((reach - margin) * .5f);
        for (int line = 0; line < 5; line++) {
            int expected = Math.round(bottom - (4 - line) * gap);
            boolean supported = false;
            for (int y = expected - search; y <= expected + search && !supported; y++) {
                supported = ink.supportsRule(y, contrast, left - reach, left - margin - 1, needed)
                        && ink.supportsRule(y, contrast, right + margin + 1, right + reach, needed);
            }
            if (!supported) return null;
        }
        int rule = Math.round(bottom - 2 * gap), first = rule - 1;
        while (first >= 0
                && rule - first <= gap * .7f
                && ink.rowInk(left, right, first) >= bodyWidth * .8f) first--;
        first++;
        int rows = rule - first;
        if (rows < Math.max(3, Math.round(gap * .25f))
                || rows > gap * .65f
                || ink.rowInk(left, right, first - 1) > bodyWidth * .8f
                || ink.rowInk(left, right, first - 2) > bodyWidth * .25f) return null;
        int ruleEdge = Math.max(2, Math.round(gap * .2f));
        for (int y = first; y < rule - ruleEdge; y++)
            if (ink.rowInk(left - margin, left - 1, y) > 1
                    || ink.rowInk(right + 1, right + margin, y) > 1) return null;
        int outside = 0, outsideLimit = Math.max(2, Math.round(gap * .2f));
        int outsideEnd = Math.round(bottom + gap * .3f);
        for (int y = Math.round(bottom - 4 * gap + gap * .15f); y <= outsideEnd; y++) {
            if (y >= first - 1 && y < rule) continue;
            float nearest = bottom + Math.round((y - bottom) / gap) * gap;
            if (Math.abs(y - nearest) <= ruleEdge) continue;
            outside += ink.rowInk(left, right, y);
            if (outside > outsideLimit) return null;
        }
        return new int[] {first, rule - 1};
    }

    private static boolean ordinaryPrintedBody(
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            ScoreRestEvent rest) {
        if (rest.durationBeats() != .5 && rest.durationBeats() != 1
                || rest.measureIndex() < 0
                || rest.measureIndex() >= measures.size()) return false;
        MeasureRegion region = measures.get(rest.measureIndex());
        float x =
                (region.left() + rest.positionInMeasure() * (region.right() - region.left()))
                        * width;
        float first = (rest.pageY() - rest.pageHeight() * .5f) * height;
        float last = (rest.pageY() + rest.pageHeight() * .5f) * height - 1;
        for (Staff staff : staffs) {
            if (staff.index() != rest.staffIndex() || staff.count() != rest.staffCount()) continue;
            float bottom = staff.bottom(), gap = staff.gap();
            if (staff.pitchTrack() != null) {
                float[] frame = staff.pitchTrack().at(x);
                bottom = frame[0];
                gap = frame[1];
            }
            float top = bottom - 4 * gap;
            if (rest.durationBeats() == .5) {
                if (last >= bottom - gap * 1.5f
                        && last <= bottom - gap * .75f
                        && first >= top + gap * .85f - 1
                        && first <= top + gap * 1.55f + 1) return true;
            } else if (first >= top + gap * .2f - 1
                    && first <= top + gap * 1.1f + 1
                    && last + 1 >= Math.floor(bottom - gap * 1.2f)
                    && last <= bottom - gap * .1f + 1) return true;
        }
        return false;
    }

    /**
     * Recover an occluded eighth-rest bulb only from its separate diagonal tail, a continuing
     * quarter shaft, and an owned printed rest-plus-two-note triplet.
     */

    private static boolean seededOrdinaryRest(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            ScoreRestEvent rest) {
        if (rest.durationBeats() != .25 && rest.durationBeats() != .5 && rest.durationBeats() != 1)
            return false;
        if (rest.measureIndex() < 0 || rest.measureIndex() >= measures.size()) return false;
        MeasureRegion region = measures.get(rest.measureIndex());
        float x =
                (region.left() + rest.positionInMeasure() * (region.right() - region.left()))
                        * width;
        float y = rest.pageY() * height;
        for (Staff staff : staffs) {
            if (staff.index() != rest.staffIndex() || staff.count() != rest.staffCount()) continue;
            float bottom = staff.bottom(), gap = staff.gap();
            if (staff.pitchTrack() != null) {
                float[] frame = staff.pitchTrack().at(x);
                bottom = frame[0];
                gap = frame[1];
            }
            if (y < bottom - gap * 2.25f || y > bottom - gap * .6f) continue;
            int seeds = 0, seedRows = 0;
            int top = Math.max(0, Math.round(y - rest.pageHeight() * height * .5f));
            int end = Math.min(height - 1, Math.round(y + rest.pageHeight() * height * .5f));
            int left = Math.max(0, Math.round(x - gap * .65f));
            int right = Math.min(width - 1, Math.round(x + gap * .65f));
            for (int row = top; row <= end; row++) {
                if (seedRows + (long) end - row + 1 < 3) break;
                float rule = bottom + Math.round((row - bottom) / gap) * gap;
                if (Math.abs(row - rule) <= gap * .25f) continue;
                int count = 0;
                int offset = row * width;
                for (int col = left; col <= right; col++)
                    if ((gray[offset + col] & 255) < 155) count++;
                seeds += count;
                if (count >= 2) seedRows++;
                if (seeds >= 12 && seedRows >= 3) return true;
            }
        }
        return false;
    }

    private static float medianStaffGap(List<Staff> staffs) {
        if (staffs.isEmpty()) return Float.NaN;
        if (staffs.size() == 1) return staffs.get(0).gap();
        float[] gaps = new float[staffs.size()];
        int i = 0;
        for (Staff staff : staffs) gaps[i++] = staff.gap();
        java.util.Arrays.sort(gaps);
        return gaps[gaps.length / 2];
    }

    /** Original frames replay the same pixels, often at the same integer contrast radius. */
    private static final class FrameContrastCache {
        private final byte[] gray;
        private final int width, height;
        private int radius;
        private ContrastViews retained;

        FrameContrastCache(byte[] gray, int width, int height) {
            this.gray = gray;
            this.width = width;
            this.height = height;
        }

        ContrastViews view(float gap) {
            int requestedRadius = Math.max(3, Math.round(gap * .6f));
            if (retained == null || requestedRadius != radius) {
                // Release the previous views before two full-page clones can be allocated.
                retained = null;
                retained = contrastedRestInk(gray, width, height, gap);
                radius = requestedRadius;
            }
            return retained;
        }
    }

    static ContrastViews contrastedRestInk(byte[] gray, int width, int height, float gap) {
        if (gray == null || gray.length != (long) width * height)
            return new ContrastViews(gray, gray);
        int radius = Math.max(3, Math.round(gap * .6f));
        if ((long) radius * 2 >= Math.min(width, height)) return new ContrastViews(gray, gray);
        int vertical = radius * width;
        byte[] ordinary = gray, faint = gray;
        for (int row = vertical, stop = gray.length - vertical; row < stop; row += width) {
            for (int base = row + radius, end = row + width - radius; base < end; base += 8) {
                // The excluded bottom border leaves at least one full word after this row.
                long lanes = PackedGrayInk.restContrastLanes(gray, base);
                if (end - base < 8) lanes &= (1L << (8 * (end - base))) - 1;
                while (lanes != 0) {
                    int at = base + (Long.numberOfTrailingZeros(lanes) >>> 3);
                    lanes &= lanes - 1;
                    int ink = gray[at] & 255;
                    int threshold = ink + 40;
                    int bright = (gray[at - radius] & 255) >= threshold ? 1 : 0;
                    if ((gray[at + radius] & 255) >= threshold) bright++;
                    if (bright < 2) {
                        if ((gray[at - vertical] & 255) >= threshold) bright++;
                        if (bright < 2 && (bright == 0 || (gray[at + vertical] & 255) < threshold))
                            continue;
                    }
                    if (ink < 185) {
                        if (ordinary == gray) {
                            ordinary = gray.clone();
                            if (faint == gray) faint = ordinary;
                        }
                        ordinary[at] = (byte) 169;
                        if (faint == ordinary) continue;
                    } else if (faint == ordinary) {
                        // The views share their ordinary edits until the first
                        // additional faint pixel needs its own raster.
                        faint = ordinary.clone();
                    }
                    faint[at] = (byte) 169;
                }
            }
        }
        return new ContrastViews(ordinary, faint);
    }

    private static Detection detectWithDots(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            boolean refineSymbols) {
        return detectWithDots(gray, width, height, measures, staffs, notes, refineSymbols, false);
    }

    private static Detection detectWithDots(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            boolean refineSymbols,
            boolean faintShapes) {
        return detectWithDots(
                gray, width, height, measures, staffs, notes, refineSymbols, faintShapes, null);
    }

    private static Detection detectWithDots(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            boolean refineSymbols,
            boolean faintShapes,
            java.util.Map<ScoreRestEvent, int[]> bounds) {
        return detectWithDots(
                gray,
                width,
                height,
                measures,
                staffs,
                notes,
                refineSymbols,
                faintShapes,
                bounds,
                null,
                null);
    }

    private static Detection detectWithDots(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            boolean refineSymbols,
            boolean faintShapes,
            java.util.Map<ScoreRestEvent, int[]> bounds,
            FaintRecovery recovery,
            FaintView view) {
        return detectWithDots(
                gray,
                width,
                height,
                measures,
                staffs,
                notes,
                refineSymbols,
                faintShapes,
                bounds,
                recovery,
                view,
                null);
    }

    private static Detection detectWithDots(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes,
            boolean refineSymbols,
            boolean faintShapes,
            java.util.Map<ScoreRestEvent, int[]> bounds,
            FaintRecovery recovery,
            FaintView view,
            ClosedCounterRestInvocation counter) {
        if (gray == null || gray.length != width * height)
            return new Detection(List.of(), List.of());
        if (staffs.stream().anyMatch(staff -> staff.pitchTrack() != null)) {
            List<Staff> straight = new ArrayList<>();
            for (Staff staff : staffs) if (staff.pitchTrack() == null) straight.add(staff);
            Detection plain =
                    detectWithDots(
                            gray,
                            width,
                            height,
                            measures,
                            straight,
                            notes,
                            refineSymbols,
                            faintShapes,
                            null,
                            recovery,
                            view,
                            counter);
            List<ScoreRestEvent> combined = new ArrayList<>(plain.rests());
            List<RestDot> dots = new ArrayList<>(plain.dots());
            for (Staff staff : staffs)
                if (staff.pitchTrack() != null) {
                    Detection curved =
                            detectOnPrintedStaff(
                                    gray,
                                    width,
                                    height,
                                    measures,
                                    staff,
                                    notes,
                                    faintShapes,
                                    false,
                                    false,
                                    false,
                                    recovery,
                                    counter);
                    combined.addAll(curved.rests());
                    dots.addAll(curved.dots());
                }
            return collected(combined, dots);
        }
        List<ScoreRestEvent> result = bounds == null ? new ArrayList<>() : new ContourRests(bounds);
        List<RestDot> restDots = new ArrayList<>();
        List<Runnable> componentReads = new ArrayList<>();
        final byte[][] isolatedInk = new byte[1][];
        IsolationMemo isolationMemo = ISOLATION_MEMO.get();
        List<Placement> placements = new ArrayList<>();
        for (Staff s : staffs) placements.add(new Placement(s, (s.top() + s.bottom()) * .5f));
        // In polyphonic engraving rests for the upper voice move one space above their
        // usual centre to clear the simultaneously held lower voice.
        for (Staff s : staffs)
            for (int offset = 1; offset <= 6; offset++)
                placements.add(
                        new Placement(
                                new Staff(
                                        s.top() - offset * s.gap(),
                                        s.bottom() - offset * s.gap(),
                                        s.gap(),
                                        s.index(),
                                        s.count()),
                                (s.top() + s.bottom()) * .5f));
        for (Staff s : staffs)
            for (int offset = 1; offset <= 6; offset++)
                placements.add(
                        new Placement(
                                new Staff(
                                        s.top() + offset * s.gap(),
                                        s.bottom() + offset * s.gap(),
                                        s.gap(),
                                        s.index(),
                                        s.count()),
                                (s.top() + s.bottom()) * .5f));
        var componentScratch = new SeparatedRestInk.Scratch(gray, width, height);
        byte[] componentOriginal = null;
        boolean componentOriginalResolved = false;
        RestColumnProjection projection = null;
        RestStaffRuleEdge.OrdinaryRuns ordinaryRuleRuns = null;
        int[] rowDark = null, rowLongest = null;
        for (Placement placement : placements) {
            Staff staff = placement.staff();
            float gap = staff.gap();
            float tolerance = gap * .1f, maximumShift = gap * 6.1f;
            boolean ordinary = false, deepVoice = false, shallowLowered = false, lowered = false;
            boolean highVoice = false, farRaised = false;
            for (Staff printed : staffs) {
                if (printed.index() != staff.index() || printed.count() != staff.count()) continue;
                float down = staff.top() - printed.top(), up = printed.top() - staff.top();
                ordinary |= Math.abs(up) < tolerance;
                deepVoice |= down > gap * 1.9f && down < maximumShift;
                lowered |= down > gap * .9f && down < maximumShift;
                shallowLowered |= Math.abs(down - gap) < tolerance;
                highVoice |= Math.abs(down - gap * 2) < tolerance;
                farRaised |= up > gap * 2.9f && up < maximumShift;
            }
            int top = Math.max(0, Math.round(staff.top() + gap * .25f));
            final boolean ordinaryPlacement = ordinary, deepPlacement = deepVoice, farPlacement = farRaised;
            int bottom =
                    Math.min(height - 1, Math.round(staff.bottom() + (highVoice ? 0 : gap * .3f)));
            if (bottom < top) continue;
            final boolean loweredPlacement = lowered;
            boolean[] line = new boolean[bottom - top + 1];
            boolean[] narrowLine = new boolean[line.length];
            // Remove only long horizontal ink rows, including a line's antialiased edge.
            // Raw row counts are shared; each placement still builds its own staff mask.
            if (rowDark == null) {
                rowDark = new int[height];
                rowLongest = new int[height];
                java.util.Arrays.fill(rowDark, -1);
                projection = new RestColumnProjection(gray, width, height, rowDark);
                ordinaryRuleRuns = new RestStaffRuleEdge.OrdinaryRuns(gray, width, rowLongest);
            }
            for (int y = top; y <= bottom; y++) {
                if (rowDark[y] < 0) projection.readRow(y, rowLongest);
                int dark = rowDark[y], longest = rowLongest[y];
                float nearestLine = staff.top() + Math.round((y - staff.top()) / gap) * gap;
                // Rectification can leave only a local antialiased edge of a rule.
                // A continuous five-gap segment still establishes line ink; rest
                // bulbs are far narrower and cannot satisfy this support.
                boolean longInk = dark > width * .25f || longest >= gap * 5;
                narrowLine[y - top] = Math.abs(y - nearestLine) <= gap * .2f && longInk;
                line[y - top] = Math.abs(y - nearestLine) <= gap * .35f && longInk;
            }
            // A broad line halo can clean a warped rule but also erase a real
            // rest bulb. Read both masks, sharing the expensive raw-row counts.
            boolean[] edgeLine =
                    RestStaffRuleEdge.extend(
                            gray, width, height, top, staff.top(), gap, narrowLine, ordinaryRuleRuns);
            boolean sameMask = java.util.Arrays.equals(narrowLine, line);
            boolean[][] masks =
                    edgeLine == narrowLine
                            ? (sameMask
                                    ? new boolean[][] {line}
                                    : new boolean[][] {narrowLine, line})
                            : (sameMask
                                    ? new boolean[][] {line, edgeLine}
                                    : new boolean[][] {narrowLine, line, edgeLine});
            boolean[] contrasted =
                    ordinary
                            ? RestStaffRuleEdge.extendContrasted(
                                    gray, width, height, top, staff.top(), gap, narrowLine)
                            : narrowLine;
            if (contrasted != narrowLine && !java.util.Arrays.equals(contrasted, edgeLine)) {
                masks = java.util.Arrays.copyOf(masks, masks.length + 1);
                masks[masks.length - 1] = contrasted;
            }
            for (boolean[] baseMask : masks) {
                // A detached beam above a rest can join unrelated columns in a full-height
                // projection. A second, bulb-only band excludes that beam without clipping
                // an eighth or sixteenth rest; it cannot classify cropped quarter rectangles.
                for (int pass = 0;
                        pass < (ordinary || deepVoice ? 3 : shallowLowered || farRaised ? 2 : 1);
                        pass++) {
                    boolean quarterOnly = deepVoice && pass == 1;
                    int scanTop =
                            deepVoice && pass != 1
                                    ? Math.max(top, Math.round(staff.top() + gap * .75f))
                                    : (ordinary
                                                            || shallowLowered
                                                            || farRaised
                                                            || deepVoice && pass == 2)
                                                    && pass > 0
                                            ? Math.max(top, Math.round(staff.top() + gap * .85f))
                                            : top;
                    int scanBottom =
                            deepVoice && pass == 0 || farRaised && pass > 0 || ordinary && pass == 2
                                    ? Math.min(bottom, Math.round(staff.bottom() - gap * .7f))
                                    : bottom;
                    if (scanTop > scanBottom) continue;
                    boolean[] mask =
                            scanTop == top && scanBottom == bottom
                                    ? baseMask
                                    : java.util.Arrays.copyOfRange(
                                            baseMask, scanTop - top, scanBottom - top + 1);
                    int[] columnInk = projection.restBandCounts(scanTop, scanBottom, mask);
                    if (columnInk == null) continue;
                    for (int x = 0; x < width; ) {
                        while (x < width && columnInk[x] < 2) x++;
                        if (x == width) break;
                        int start = x++;
                        while (x < width && columnInk[x] >= 2) x++;
                        if (recovery != null && ordinary && pass == 0 && baseMask == line)
                            recovery.capture(
                                    view,
                                    gray,
                                    height,
                                    measures,
                                    notes,
                                    staff,
                                    scanTop,
                                    scanBottom,
                                    mask,
                                    start,
                                    x - 1,
                                    columnInk);
                        int previousRestCount = result.size();
                        inspectCounter(
                                gray,
                                width,
                                height,
                                measures,
                                notes,
                                staff,
                                scanTop,
                                scanBottom,
                                mask,
                                start,
                                x - 1,
                                result,
                                restDots,
                                ordinary,
                                loweredPlacement,
                                deepVoice,
                                baseMask != line && baseMask != narrowLine,
                                (ordinary
                                                || shallowLowered
                                                || farRaised
                                                || deepVoice && pass == 2)
                                        && pass > 0,
                                quarterOnly,
                                farRaised,
                                placement.printedCenter() / height,
                                faintShapes,
                                counter);
                        if (result.size() == previousRestCount
                                && x - start >= staff.gap() * .7f) {
                            if (!componentOriginalResolved) {
                                componentOriginal = RestComponentRuleDomain.originalPlane(
                                        notes, gray, width, height);
                                componentOriginalResolved = true;
                            }
                            var componentDomain =
                                    RestComponentRuleDomain.bindResolved(
                                            gray,
                                            width,
                                            height,
                                            start,
                                            x - 1,
                                            scanTop,
                                            scanBottom,
                                            mask,
                                            placement.printedCenter(),
                                            staff.gap(),
                                            componentOriginal);
                            for (var body :
                                    componentDomain == null
                                            ? List.<SeparatedRestInk.Body>of()
                                            : SeparatedRestInk.find(
                                                    gray,
                                                    width,
                                                    height,
                                                    componentDomain.left(),
                                                    componentDomain.right(),
                                                    scanTop,
                                                    scanBottom,
                                                    componentDomain.line(),
                                                    staff.gap(),
                                                    componentScratch)) {
                                int bodyTop = Math.max(scanTop, body.top() - 1);
                                int bodyBottom = Math.min(scanBottom, body.bottom() + 1);
                                boolean[] bodyMask =
                                        java.util.Arrays.copyOfRange(
                                                componentDomain.line(),
                                                bodyTop - scanTop,
                                                bodyBottom - scanTop + 1);
                                boolean componentBulbOnly =
                                        (ordinary
                                                        || shallowLowered
                                                        || farRaised
                                                        || deepVoice && pass == 2)
                                                && pass > 0;
                                componentReads.add(
                                        () -> {
                                            if (SeparatedRestInk.represented(
                                                    body, staff, measures, result, width,
                                                    height)) return;
                                            if (isolatedInk[0] == null)
                                                isolatedInk[0] = isolationMemo == null
                                                        ? gray.clone() : isolationMemo.borrowIsolation(gray);
                                            try {
                                                inspectOwnedCounter(
                                                        body.owned(
                                                                gray,
                                                                isolatedInk[0],
                                                                width,
                                                                height,
                                                                bodyMask,
                                                                bodyTop),
                                                        gray,
                                                        width,
                                                        height,
                                                        measures,
                                                        notes,
                                                        staff,
                                                        bodyTop,
                                                        bodyBottom,
                                                        bodyMask,
                                                        body.left(),
                                                        body.right(),
                                                        result,
                                                        restDots,
                                                        ordinaryPlacement,
                                                        loweredPlacement,
                                                        deepPlacement,
                                                        baseMask != line
                                                                && baseMask != narrowLine,
                                                        componentBulbOnly,
                                                        quarterOnly,
                                                        farPlacement,
                                                        placement.printedCenter() / height,
                                                        faintShapes,
                                                        counter);
                                            } finally {
                                                body.restore(
                                                        isolatedInk[0], gray, width, height);
                                            }
                                        });
                            }
                        }
                    }
                }
            }
        }
        if (refineSymbols)
            for (Staff staff : staffs) {
                StaffPitchTrack track =
                        StaffPitchTrack.detectForSymbols(
                                gray, width, height, staff.top(), staff.bottom(), staff.gap());
                if (track == null) continue;
                float localGap = track.at(width * .5f)[1];
                Staff calibrated =
                        new Staff(
                                staff.bottom() - 4 * localGap,
                                staff.bottom(),
                                localGap,
                                staff.index(),
                                staff.count(),
                                track);
                Detection additional =
                        detectOnPrintedStaff(
                                gray,
                                width,
                                height,
                                measures,
                                calibrated,
                                notes,
                                faintShapes,
                                false,
                                false,
                                false,
                                null,
                                counter);
                result.addAll(additional.rests());
                restDots.addAll(additional.dots());
            }
        Detection standard = collected(result, restDots);
        result.clear();
        result.addAll(standard.rests());
        restDots.clear();
        restDots.addAll(standard.dots());
        try {
            for (Runnable read : componentReads) read.run();
        } finally {
            if (isolationMemo != null) isolationMemo.recycleIsolation(isolatedInk[0]);
        }
        return collected(result, restDots);
    }

    static Detection collected(List<ScoreRestEvent> result, List<RestDot> restDots) {
        if (result.isEmpty()) return new Detection(List.of(), List.of());
        var byMeasure = new java.util.HashMap<Integer, List<ScoreRestEvent>>();
        for (ScoreRestEvent rest : result) {
            // Keep insertion order within each measure for the first-match rule.
            List<ScoreRestEvent> measure = byMeasure.computeIfAbsent(
                    rest.measureIndex(), ignored -> new ArrayList<>());
            int duplicate = -1;
            for (int i = 0; i < measure.size(); i++) {
                ScoreRestEvent r = measure.get(i);
                if (r.staffIndex() == rest.staffIndex()
                        && r.staffCount() == rest.staffCount()
                        && Math.abs(r.positionInMeasure() - rest.positionInMeasure()) < .018f
                        && Math.abs(r.pageY() - rest.pageY())
                                < Math.max(
                                        .001f, Math.max(r.pageHeight(), rest.pageHeight()) * .5f)) {
                    duplicate = i;
                    break;
                }
            }
            if (duplicate < 0) measure.add(rest);
            // A shifted crop may see only the lower bulb of a complete sixteenth rest.
            // Prefer the taller complete glyph, not the crop with a slightly earlier x.
            else if (rest.pageHeight() > measure.get(duplicate).pageHeight() * 1.1f)
                measure.set(duplicate, rest);
        }
        // Original staff/full-glyph passes precede shifted crops. A subpixel x
        // difference must not give a later, cropped interpretation priority.
        List<Integer> measureOrder = new ArrayList<>(byMeasure.keySet());
        measureOrder.sort(Integer::compare);
        List<ScoreRestEvent> unique = new ArrayList<>();
        for (int index : measureOrder) {
            var measure = byMeasure.get(index);
            measure.sort(java.util.Comparator.comparingDouble(ScoreRestEvent::positionInMeasure));
            unique.addAll(measure);
        }
        if (restDots.isEmpty()) return new Detection(List.copyOf(unique), List.of());
        List<RestDot> selectedDots = new ArrayList<>();
        for (RestDot dot : restDots) {
            ScoreRestEvent rest = dot.rest();
            if (rest == null) continue;
            var measure = byMeasure.get(rest.measureIndex());
            if (measure != null && measure.contains(rest)) selectedDots.add(dot);
        }
        return new Detection(List.copyOf(unique), List.copyOf(selectedDots));
    }

    /**
     * Translate columns in a narrow staff band; map results back to the source page. Keep glyph
     * height intact: small local spacing errors must not stretch the rest and leave partial staff
     * rules connected to its hook.
     */
    private static Detection detectOnPrintedStaff(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes,
            boolean faintShapes) {
        return detectOnPrintedStaff(
                gray, width, height, measures, staff, notes, faintShapes, false);
    }

    private static Detection detectOnPrintedStaff(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes,
            boolean faintShapes,
            boolean contactOnly) {
        return detectOnPrintedStaff(
                gray, width, height, measures, staff, notes, faintShapes, contactOnly, false);
    }

    private static Detection detectOnPrintedStaff(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes,
            boolean faintShapes,
            boolean contactOnly,
            boolean halfOnly) {
        return detectOnPrintedStaff(
                gray,
                width,
                height,
                measures,
                staff,
                notes,
                faintShapes,
                contactOnly,
                halfOnly,
                false);
    }

    private static Detection detectOnPrintedStaff(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes,
            boolean faintShapes,
            boolean contactOnly,
            boolean halfOnly,
            boolean supportedCoreOnly) {
        return detectOnPrintedStaff(
                gray,
                width,
                height,
                measures,
                staff,
                notes,
                faintShapes,
                contactOnly,
                halfOnly,
                supportedCoreOnly,
                null);
    }

    private static Detection detectOnPrintedStaff(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes,
            boolean faintShapes,
            boolean contactOnly,
            boolean halfOnly,
            boolean supportedCoreOnly,
            FaintRecovery recovery) {
        return detectOnPrintedStaff(
                gray,
                width,
                height,
                measures,
                staff,
                notes,
                faintShapes,
                contactOnly,
                halfOnly,
                supportedCoreOnly,
                recovery,
                null);
    }

    private static Detection detectOnPrintedStaff(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes,
            boolean faintShapes,
            boolean contactOnly,
            boolean halfOnly,
            boolean supportedCoreOnly,
            FaintRecovery recovery,
            ClosedCounterRestInvocation counter) {
        int first = Math.max(0, (int) Math.floor(staff.top() - staff.gap() * 6));
        int last = Math.min(height, (int) Math.ceil(staff.bottom() + staff.gap() * 6.4f));
        if (last <= first) return new Detection(List.of(), List.of());
        int bandHeight = last - first;
        byte[] flat = new byte[width * bandHeight];
        float[] originBottoms = null;
        if (width > 0 && height > 0 && gray != null && (long) width * height <= gray.length) {
            originBottoms = staff.pitchTrack().columnBottoms(width);
            StaffBandRows.rectify(gray, width, height, first, staff.bottom(), originBottoms, flat);
        } else {
            for (int x = 0; x < width; x++) {
                float[] local = staff.pitchTrack().at(x);
                for (int y = 0; y < bandHeight; y++) {
                    int sourceY = Math.round(local[0] + (first + y - staff.bottom()));
                    flat[y * width + x] =
                            sourceY >= 0 && sourceY < height
                                    ? gray[sourceY * width + x]
                                    : (byte) 255;
                }
            }
        }
        List<MeasureRegion> mappedMeasures = new ArrayList<>();
        for (MeasureRegion region : measures) {
            float x = (region.left() + region.right()) * .5f * width;
            mappedMeasures.add(
                    new MeasureRegion(
                            region.left(),
                            region.right(),
                            (PrintedRestFrameEvidence.flatY(staff, x, region.top() * height) - first) / bandHeight,
                            (PrintedRestFrameEvidence.flatY(staff, x, region.bottom() * height) - first) / bandHeight));
        }
        List<ScoreNoteEvent> mappedNotes = new ArrayList<>();
        List<ScoreNoteEvent> mappedSources = new ArrayList<>();
        for (ScoreNoteEvent n : notes) {
            if (n.measureIndex() < 0 || n.measureIndex() >= measures.size()) continue;
            MeasureRegion region = measures.get(n.measureIndex());
            float x =
                    (region.left() + n.positionInMeasure() * (region.right() - region.left()))
                            * width;
            float y = (PrintedRestFrameEvidence.flatY(staff, x, n.pageY() * height) - first) / bandHeight;
            mappedNotes.add(
                    new ScoreNoteEvent(
                                    n.measureIndex(),
                                    n.positionInMeasure(),
                                    n.staffStep(),
                                    n.staffIndex(),
                                    n.staffCount(),
                                    y,
                                    n.tiedFromPrevious(),
                                    n.augmentationDots(),
                                    n.beamCount(),
                                    n.writtenAccidental(),
                                    n.unbeamedDurationBeats(),
                                    n.tupletDivisor(),
                                    n.followingRestBeats(),
                                    n.articulations(),
                                    n.clefBottomDiatonic(),
                                    n.crossStaffBeam(),
                                    n.leadingRestBeats(),
                                    n.compactOpening(),
                                    n.octaveShift(),
                                    n.boundaryTies(),
                                    n.tupletNormalNotes())
                            .withStemDirection(n.stemDirection())
                            .withTupletRatio(n.tupletDivisor(), n.tupletNormalNotes())
                            .withKind(n.kind())
                            .withVisualSize(n.visualSize())
                            .withHarmonicSemitones(n.harmonicSemitones())
                            .withOpenStringTouch(n.openStringTouch()));
            mappedSources.add(n);
        }
        mappedNotes =
                RestFigureOrigins.rectified(
                        notes,
                        mappedNotes,
                        mappedSources,
                        gray,
                        width,
                        height,
                        flat,
                        bandHeight,
                        originBottoms,
                        first,
                        staff.bottom());
        Staff rectified =
                new Staff(
                        staff.top() - first,
                        staff.bottom() - first,
                        staff.gap(),
                        staff.index(),
                        staff.count());
        FaintView view =
                recovery == null
                        ? null
                        : recovery.rectified(
                                flat,
                                bandHeight,
                                mappedMeasures,
                                mappedNotes,
                                mappedSources,
                                rectified,
                                staff,
                                first,
                                originBottoms);
        var contourBounds = new java.util.HashMap<ScoreRestEvent, int[]>();
        Detection detected =
                supportedCoreOnly
                        ? PrintedRestFrameEvidence.supportedCoreFlat(
                                flat, width, bandHeight, mappedMeasures, rectified, mappedNotes)
                        : halfOnly
                                ? PolyphonicHalfRests.detectWithDots(
                                        flat,
                                        width,
                                        bandHeight,
                                        mappedMeasures,
                                        List.of(rectified),
                                        mappedNotes)
                                : contactOnly
                                        ? BeamedHeadQuarterRests.detectWithDots(
                                                flat,
                                                width,
                                                bandHeight,
                                                mappedMeasures,
                                                List.of(rectified),
                                                mappedNotes)
                                        : detectWithDots(
                                                flat,
                                                width,
                                                bandHeight,
                                                mappedMeasures,
                                                List.of(rectified),
                                                mappedNotes,
                                                false,
                                                faintShapes,
                                                contourBounds,
                                                recovery,
                                                view,
                                                counter);
        List<ScoreRestEvent> rests = new ArrayList<>();
        List<RestDot> dots = new ArrayList<>();
        var rejectedViewRests = new java.util.HashSet<ScoreRestEvent>();
        for (ScoreRestEvent rest : detected.rests()) {
            ScoreRestEvent mapped =
                    PrintedRestFrameEvidence.sourceCounterRest(
                            rest, staff, measures, width, height, first, bandHeight, counter);
            int[] contour = contourBounds.get(rest);
            if (contour != null
                    && mapped.durationBeats() == 1
                    && mapped.kind() == ScoreRestEvent.Kind.LITERAL
                    && mapped.measureIndex() >= 0
                    && mapped.measureIndex() < measures.size()) {
                float originalTop = Float.POSITIVE_INFINITY,
                        originalBottom = Float.NEGATIVE_INFINITY;
                for (int x = contour[0]; x <= contour[1]; x++) {
                    originalTop = Math.min(originalTop, PrintedRestFrameEvidence.sourceY(staff, x, first + contour[2]));
                    originalBottom =
                            Math.max(originalBottom, PrintedRestFrameEvidence.sourceY(staff, x, first + contour[3]));
                }
                // Classify the exact transported proposal in the original raster, not an
                // estimated box around the event or the rectified contour that admitted it.
                if (PrintedBoundaryRestInk.owns(
                        gray,
                        width,
                        height,
                        measures.get(mapped.measureIndex()),
                        mapped,
                        staff.gap(),
                        contour[0],
                        contour[1],
                        (int) Math.floor(originalTop),
                        (int) Math.ceil(originalBottom))) {
                    rejectedViewRests.add(rest);
                    continue;
                }
            }
            rests.add(mapped);
        }
        for (RestDot dot : detected.dots()) {
            if (rejectedViewRests.contains(dot.rest())) continue;
            dots.add(
                    new RestDot(
                            dot.x(),
                            PrintedRestFrameEvidence.sourceY(staff, dot.x(), first + dot.y()),
                            PrintedRestFrameEvidence.sourceCounterRest(
                                    dot.rest(),
                                    staff,
                                    measures,
                                    width,
                                    height,
                                    first,
                                    bandHeight,
                                    counter)));
        }
        return new Detection(List.copyOf(rests), List.copyOf(dots));
    }

    static void inspect(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            List<ScoreRestEvent> result,
            List<RestDot> restDots,
            boolean ordinary,
            boolean lowered,
            boolean deepLowered,
            boolean edgeFallback,
            boolean bulbOnly,
            boolean quarterOnly,
            boolean farRaised,
            float printedStaffCenter,
            boolean faintShapes) {
        var counter =
                deepLowered ? ClosedCounterRestInvocation.open(gray, width, height, notes) : null;
        inspectCounter(
                gray,
                width,
                height,
                measures,
                notes,
                staff,
                top,
                bottom,
                line,
                left,
                right,
                result,
                restDots,
                ordinary,
                lowered,
                deepLowered,
                edgeFallback,
                bulbOnly,
                quarterOnly,
                farRaised,
                printedStaffCenter,
                faintShapes,
                counter);
        if (counter != null) {
            var committed = counter.finish(new Detection(result, restDots));
            if (committed.rests() != result) {
                result.clear();
                result.addAll(committed.rests());
                restDots.clear();
                restDots.addAll(committed.dots());
            }
        }
    }

    private static void inspectCounter(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            List<ScoreRestEvent> result,
            List<RestDot> restDots,
            boolean ordinary,
            boolean lowered,
            boolean deepLowered,
            boolean edgeFallback,
            boolean bulbOnly,
            boolean quarterOnly,
            boolean farRaised,
            float printedStaffCenter,
            boolean faintShapes,
            ClosedCounterRestInvocation counter) {
        inspectOwnedCounter(
                gray,
                gray,
                width,
                height,
                measures,
                notes,
                staff,
                top,
                bottom,
                line,
                left,
                right,
                result,
                restDots,
                ordinary,
                lowered,
                deepLowered,
                edgeFallback,
                bulbOnly,
                quarterOnly,
                farRaised,
                printedStaffCenter,
                faintShapes,
                counter);
    }

    private static void inspectOwned(
            byte[] gray,
            byte[] ownershipGray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            List<ScoreRestEvent> result,
            List<RestDot> restDots,
            boolean ordinary,
            boolean lowered,
            boolean deepLowered,
            boolean edgeFallback,
            boolean bulbOnly,
            boolean quarterOnly,
            boolean farRaised,
            float printedStaffCenter,
            boolean faintShapes) {
        inspectOwnedCounter(
                gray,
                ownershipGray,
                width,
                height,
                measures,
                notes,
                staff,
                top,
                bottom,
                line,
                left,
                right,
                result,
                restDots,
                ordinary,
                lowered,
                deepLowered,
                edgeFallback,
                bulbOnly,
                quarterOnly,
                farRaised,
                printedStaffCenter,
                faintShapes,
                null);
    }

    private static void inspectOwnedCounter(
            byte[] gray,
            byte[] ownershipGray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            List<ScoreRestEvent> result,
            List<RestDot> restDots,
            boolean ordinary,
            boolean lowered,
            boolean deepLowered,
            boolean edgeFallback,
            boolean bulbOnly,
            boolean quarterOnly,
            boolean farRaised,
            float printedStaffCenter,
            boolean faintShapes,
            ClosedCounterRestInvocation counter) {
        inspectOwnedModeCounter(
                gray,
                ownershipGray,
                width,
                height,
                measures,
                notes,
                staff,
                top,
                bottom,
                line,
                left,
                right,
                result,
                restDots,
                ordinary,
                lowered,
                deepLowered,
                edgeFallback,
                bulbOnly,
                quarterOnly,
                farRaised,
                printedStaffCenter,
                faintShapes,
                null,
                null,
                counter);
    }

    static void inspectOwnedMode(
            byte[] gray,
            byte[] ownershipGray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            List<ScoreRestEvent> result,
            List<RestDot> restDots,
            boolean ordinary,
            boolean lowered,
            boolean deepLowered,
            boolean edgeFallback,
            boolean bulbOnly,
            boolean quarterOnly,
            boolean farRaised,
            float printedStaffCenter,
            boolean faintShapes,
            int[] supportedCoreBounds) {
        inspectOwnedMode(
                gray,
                ownershipGray,
                width,
                height,
                measures,
                notes,
                staff,
                top,
                bottom,
                line,
                left,
                right,
                result,
                restDots,
                ordinary,
                lowered,
                deepLowered,
                edgeFallback,
                bulbOnly,
                quarterOnly,
                farRaised,
                printedStaffCenter,
                faintShapes,
                supportedCoreBounds,
                null);
    }

    static void inspectOwnedMode(
            byte[] gray,
            byte[] ownershipGray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            List<ScoreRestEvent> result,
            List<RestDot> restDots,
            boolean ordinary,
            boolean lowered,
            boolean deepLowered,
            boolean edgeFallback,
            boolean bulbOnly,
            boolean quarterOnly,
            boolean farRaised,
            float printedStaffCenter,
            boolean faintShapes,
            int[] supportedCoreBounds,
            FaintQuarterRestInk.Budget quarterBudget) {
        inspectOwnedModeCounter(
                gray,
                ownershipGray,
                width,
                height,
                measures,
                notes,
                staff,
                top,
                bottom,
                line,
                left,
                right,
                result,
                restDots,
                ordinary,
                lowered,
                deepLowered,
                edgeFallback,
                bulbOnly,
                quarterOnly,
                farRaised,
                printedStaffCenter,
                faintShapes,
                supportedCoreBounds,
                quarterBudget,
                null);
    }

    private static int counterRowInk(
            byte[] gray, int start, int end, FaintQuarterRestInk.Budget quarterBudget) {
        int count = 0;
        if (quarterBudget != null
                && !(start >= 0 && end >= start && end <= gray.length
                        && quarterBudget.tryPrepayLocal(1L + end - start))) {
            // Keep the original charge sequence for linked or insufficient budgets.
            FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int at = start; at < end; at++) {
                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if ((gray[at] & 255) < 170) count++;
            }
            return count;
        }
        int at = start;
        if (end - at >= 16 && at >= 0 && end <= gray.length) {
            for (int wordEnd = end - Long.BYTES; at <= wordEnd; at += Long.BYTES) {
                long word = (long) CounterInkWords.PIXELS.get(gray, at);
                // Guard the high bit of every byte so subtraction cannot borrow between bytes.
                long bright = ((word | CounterInkWords.HIGH_BITS) - CounterInkWords.CUTOFF)
                        & word & CounterInkWords.HIGH_BITS;
                count += Long.BYTES - Long.bitCount(bright);
            }
        }
        for (; at < end; at++) {
            if ((gray[at] & 255) < 170) count++;
        }
        return count;
    }

    private static final class CounterInkWords {
        static final java.lang.invoke.VarHandle PIXELS = java.lang.invoke.MethodHandles.byteArrayViewVarHandle(
                long[].class, java.nio.ByteOrder.nativeOrder());
        static final long HIGH_BITS = 0x8080808080808080L;
        static final long CUTOFF = 0x0101010101010101L * (170 - 128);
    }

    private static void inspectOwnedModeCounter(
            byte[] gray,
            byte[] ownershipGray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int top,
            int bottom,
            boolean[] line,
            int left,
            int right,
            List<ScoreRestEvent> result,
            List<RestDot> restDots,
            boolean ordinary,
            boolean lowered,
            boolean deepLowered,
            boolean edgeFallback,
            boolean bulbOnly,
            boolean quarterOnly,
            boolean farRaised,
            float printedStaffCenter,
            boolean faintShapes,
            int[] supportedCoreBounds,
            FaintQuarterRestInk.Budget quarterBudget,
            ClosedCounterRestInvocation counter) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
        if (quarterBudget != null
                && (!ordinary
                        || lowered
                        || deepLowered
                        || edgeFallback
                        || bulbOnly
                        || (!quarterOnly
                                && !(result instanceof EighthContours e
                                        && e.notes == notes
                                        && e.regions == measures
                                        && e.proof.binds(
                                                ownershipGray,
                                                width,
                                                height,
                                                staff,
                                                left,
                                                right,
                                                quarterBudget)))
                        || farRaised
                        || supportedCoreBounds != null)) throw new FaintQuarterRestInk.Refusal();

        float gap = staff.gap();
        if (right - left + 1 < gap * .7f || right - left + 1 > gap * 2f) return;
        int minY = bottom + 1, maxY = top - 1;
        int[] ink =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (bottom - top + 1))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (bottom - top + 1))))
                        ? new int[bottom - top + 1]
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            int rowWidth = right - left + 1;
            for (int y = top, at = top * width + left; y <= bottom; y++, at += width) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (line[y - top]) continue;
                int count = counterRowInk(gray, at, at + rowWidth, quarterBudget);
                ink[y - top] = count;
                if (count > 0) {
                    minY = Math.min(minY, y);
                    maxY = y;
                }
            }
        }

        int firstInk = minY;
        int fullBottom = maxY;
        // Budgeted calls charge at the same point. Others snapshot the mask on demand.
        RestFigureOrigins.ProposalOrigin finiteProposal =
                (quarterBudget != null
                                && quarterBudget.allocate(
                                        1L + (line == null ? 0 : line.length),
                                        256L + 8L * (line == null ? 0 : line.length))
                        ? new RestFigureOrigins.ProposalOrigin(
                                gray,
                                ownershipGray,
                                width,
                                height,
                                top,
                                bottom,
                                line,
                                left,
                                right,
                                minY,
                                fullBottom)
                        : null);
        maxY =
                PrintedRestDotEvidence.withoutFollowingNoteDot(
                        width,
                        height,
                        measures,
                        notes,
                        staff,
                        left,
                        right,
                        top,
                        ink,
                        line,
                        minY,
                        maxY,
                        quarterBudget);
        boolean noteDotRemoved = maxY < fullBottom;
        boolean wideContour = right - left + 1 > gap * 1.6f && !noteDotRemoved;
        if (wideContour
                && RestShaftEvidence.staffSpanningShaft(
                        ownershipGray,
                        width,
                        height,
                        left,
                        right,
                        staff.top(),
                        staff.bottom(),
                        quarterBudget)) return;
        // Shifted voices need the complete raw rectangle and supporting rule;
        // a masked beam fragment can otherwise resemble a half or whole rest.
        boolean half =
                !bulbOnly
                        && !quarterOnly
                        && ordinary
                        && RectangularRestEvidence.halfRest(staff, top, line, ink, left, right, minY, maxY, quarterBudget);
        if (!bulbOnly && !quarterOnly && !half) {
            int[] bounds =
                    HalfRestRuleBody.find(
                            gray,
                            width,
                            height,
                            staff.top(),
                            gap,
                            left,
                            right,
                            top,
                            ink,
                            quarterBudget);
            if (bounds == null && supportedCoreBounds != null) bounds = supportedCoreBounds;
            if (bounds != null) {
                half = true;
                minY = bounds[0];
                maxY = bounds[1];
            }
        }
        int[] wholeBounds =
                !bulbOnly && !quarterOnly && ordinary
                        ? RectangularRestEvidence.wholeRest(gray, width, staff, top, ink, left, right, quarterBudget)
                        : null;
        if (!bulbOnly && !quarterOnly && wholeBounds == null)
            wholeBounds =
                    HalfRestRuleBody.hanging(
                            gray,
                            width,
                            height,
                            staff.top(),
                            gap,
                            left,
                            right,
                            top,
                            ink,
                            quarterBudget);
        boolean whole = wholeBounds != null;
        if (whole) {
            minY = wholeBounds[0];
            maxY = wholeBounds[1];
        }
        // Three regularly spaced bulbs prove a flagged rest, even when its zigzag
        // silhouette also resembles a quarter rest. Read the complete glyph first.
        boolean thirtySecond =
                !quarterOnly
                        && !half
                        && !whole
                        && maxY - minY >= gap * 2.9f
                        && maxY - minY <= gap * 4.25f
                        && Math.abs(maxY - staff.bottom()) <= gap * .55f
                        && FlaggedRestContourEvidence.restBulbs(ink, line, top, minY, maxY, gap, faintShapes, quarterBudget)
                                        .size()
                                == 3;
        boolean quarter =
                !thirtySecond
                        && !bulbOnly
                        && (!deepLowered || quarterOnly)
                        && quarterRest(
                                gray,
                                width,
                                staff,
                                top,
                                line,
                                left,
                                right,
                                minY,
                                maxY,
                                faintShapes,
                                quarterBudget);
        if (quarterOnly && !quarter) return;
        if (!bulbOnly && !quarter && !half && !whole && !thirtySecond && ordinary) {
            int tail = QuarterRestRasterEvidence.quarterTailWithoutSpeck(ink, top, minY, maxY, gap, quarterBudget);
            if (tail == maxY)
                tail =
                        QuarterRestRasterEvidence.quarterTailWithoutRuleEdge(
                                ink, line, top, minY, maxY, gap, staff.bottom(), quarterBudget);
            if (tail < maxY
                    && quarterRest(
                            gray,
                            width,
                            staff,
                            top,
                            line,
                            left,
                            right,
                            minY,
                            tail,
                            faintShapes,
                            quarterBudget)) {
                quarter = true;
                maxY = tail;
            }
        }
        if (deepLowered && (minY <= top || maxY >= bottom)) return;
        if (lowered
                && !half
                && (quarter
                        ? RestShaftEvidence.straightShafts(
                                gray,
                                width,
                                left,
                                right,
                                minY,
                                maxY,
                                line,
                                top,
                                gap,
                                true,
                                quarterBudget)
                        : QuarterRestRasterEvidence.parallelSpines(
                                gray,
                                width,
                                left,
                                right,
                                minY,
                                maxY,
                                line,
                                top,
                                gap,
                                quarterBudget))) return;
        if (!half
                && !whole
                && !QuarterRestRasterEvidence.hasContrastedInk(
                        gray, width, left, right, minY, maxY, line, top, gap, quarterBudget))
            return;
        boolean eighth =
                maxY - minY >= gap * 1.3f
                        && maxY - minY <= gap * 2.2f
                        && Math.abs(maxY - (staff.bottom() - gap)) <= gap * .4f;
        boolean sixteenth =
                (!deepLowered || bulbOnly)
                        && maxY - minY >= (faintShapes ? Math.round(gap * 2.35f) : gap * 2.35f)
                        && maxY - minY <= gap * 3.25f
                        && Math.abs(maxY - staff.bottom()) <= gap * .35f;
        // Complete repeated bulbs and their tail disambiguate coarse quarter-rest centers.
        // Require the original direct-ink proposal, with no trimmed bounds.
        boolean completeSixteenth =
                quarter
                        && sixteenth
                        && !eighth
                        && !thirtySecond
                        && !half
                        && !whole
                        && !quarterOnly
                        && !noteDotRemoved
                        && supportedCoreBounds == null
                        && gray == ownershipGray
                        && minY == firstInk
                        && maxY == fullBottom
                        && !RestShaftEvidence.straightShafts(
                                gray,
                                width,
                                left,
                                right,
                                minY,
                                maxY,
                                line,
                                top,
                                gap,
                                true,
                                quarterBudget)
                        && FlaggedRestContourEvidence.completeFlaggedRestContour(
                                gray,
                                width,
                                height,
                                measures,
                                notes,
                                staff,
                                top,
                                bottom,
                                line,
                                left,
                                right,
                                minY,
                                maxY,
                                gap,
                                eighth,
                                sixteenth,
                                thirtySecond,
                                lowered,
                                deepLowered,
                                noteDotRemoved,
                                ink,
                                faintShapes,
                                quarterBudget);
        if (completeSixteenth) quarter = false;

        // The new full-depth bulb-only view is restricted to a complete two-bulb
        // rest. It cannot reinterpret existing deep eighth or quarter phases.
        if (deepLowered && bulbOnly && (!sixteenth || thirtySecond)) return;
        // Only complete two-bulb rests may exceed the ordinary contour width.
        if (wideContour && (!sixteenth || quarter || half || whole || thirtySecond)) return;
        if (sixteenth
                && !quarter
                && !half
                && !whole
                && !completeSixteenth
                && RestShaftEvidence.straightShafts(
                        gray, width, left, right, minY, maxY, line, top, gap, true, quarterBudget)
                && (!ordinary || lowered || deepLowered || gray != ownershipGray || quarterBudget != null
                        || FlaggedRestContourEvidence.sharedShaftWindow(gray, width, left, right, minY, maxY, line, top, gap)))
            return;
        if (!quarter
                && !half
                && !whole
                && !completeSixteenth
                && !FlaggedRestContourEvidence.completeFlaggedRestContour(
                        gray,
                        width,
                        height,
                        measures,
                        notes,
                        staff,
                        top,
                        bottom,
                        line,
                        left,
                        right,
                        minY,
                        maxY,
                        gap,
                        eighth,
                        sixteenth,
                        thirtySecond,
                        lowered,
                        deepLowered,
                        noteDotRemoved,
                        ink,
                        faintShapes,
                        quarterBudget)) return;

        // Component isolation is only for contour classification. Printed-note,
        // voice, text and augmentation-dot ownership still use all original ink.
        boolean isolatedContour = gray != ownershipGray;
        gray = ownershipGray;
        if (eighth
                && deepLowered
                && ForteRestGuard.owns(gray, width, height, left, right, minY, maxY, gap)) return;
        if (eighth
                && deepLowered
                && FlaggedRestContourEvidence.eighthRestLetterRow(gray, width, height, left, right, minY, maxY, gap, false)) return;
        float centerX = (left + right) * .5f / width;
        float centerY = (minY + maxY) * .5f / height;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int m = 0; m < measures.size(); m++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                MeasureRegion region = measures.get(m);
                if (centerX <= region.left()
                        || centerX >= region.right()
                        || printedStaffCenter < region.top()
                        || printedStaffCenter > region.bottom()) continue;
                if ((m > 0 && region.equals(measures.get(m - 1)))
                        || (m + 1 < measures.size() && region.equals(measures.get(m + 1)))) return;
                if (farRaised) {
                    boolean heldBelow = false;
                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                        for (ScoreNoteEvent note : notes) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            if (note.measureIndex() == m
                                    && note.staffIndex() == staff.index()
                                    && note.staffCount() == staff.count()
                                    && (ScoreNoteTiming.hasIndependentSustain(note)
                                            || quarter
                                                    && (ShortRestVoiceEvidence.movingVoiceBelow(
                                                                    gray,
                                                                    width,
                                                                    height,
                                                                    region,
                                                                    note,
                                                                    gap,
                                                                    quarterBudget)
                                                            || ShortRestVoiceEvidence.connectedUpStemVoice(
                                                                    gray,
                                                                    width,
                                                                    height,
                                                                    region,
                                                                    notes,
                                                                    note,
                                                                    gap,
                                                                    quarterBudget)))
                                    && note.pageY() * height > maxY + gap * .65f
                                    && Math.abs(
                                                    (region.left()
                                                                            + note
                                                                                            .positionInMeasure()
                                                                                    * (region
                                                                                                    .right()
                                                                                            - region
                                                                                                    .left()))
                                                                    * width
                                                            - (left + right) * .5f)
                                            < gap * .9f) {
                                heldBelow = true;
                                break;
                            }
                        }
                    }

                    if (!heldBelow && quarter)
                        heldBelow =
                                ShortRestVoiceEvidence.raisedQuarterAfterHeldVoice(
                                        gray, width, height, region, notes, m, staff, left, right,
                                        minY, maxY, gap);
                    if (!heldBelow) continue;
                }
                if (lowered && !half && !whole) {
                    boolean heldAbove = false;
                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                        for (ScoreNoteEvent note : notes) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            if (note.measureIndex() == m
                                    && note.staffIndex() == staff.index()
                                    && note.staffCount() == staff.count()
                                    && note.pageY() * height < minY - gap * .7f
                                    && (ScoreNoteTiming.hasIndependentSustain(note)
                                            || ShortRestVoiceEvidence.movingVoiceAbove(
                                                    gray, width, height, region, note, gap)
                                            || quarter
                                                    && Math.abs(
                                                                    (region.left()
                                                                                            + note
                                                                                                            .positionInMeasure()
                                                                                                    * (region
                                                                                                                    .right()
                                                                                                            - region
                                                                                                                    .left()))
                                                                                    * width
                                                                            - (left + right) * .5f)
                                                            > gap * 1.8f)) {
                                heldAbove = true;
                                break;
                            }
                        }
                    }

                    if (!heldAbove
                            && !(quarter
                                    && StackedVoiceRestEvidence.above(
                                            result,
                                            m,
                                            staff.index(),
                                            staff.count(),
                                            region,
                                            width,
                                            height,
                                            left,
                                            right,
                                            minY,
                                            gap))
                            && !((eighth || sixteenth)
                                    && ShortRestVoiceEvidence.beamedVoiceAroundRest(
                                            gray, width, height, region, notes, m, staff, left,
                                            right, minY, maxY))
                            && !(isolatedContour
                                    && eighth
                                    && ShortRestVoiceEvidence.adjacentBeamedVoice(
                                            gray, width, height, region, notes, m, staff, left,
                                            right, minY))) continue;
                }
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                    for (ScoreNoteEvent note : notes) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (eighth && !quarter && !half && !whole && !thirtySecond
                                && note.measureIndex() == m
                                && note.staffCount() == staff.count()
                                && Math.abs(note.staffIndex() - staff.index()) == 1
                                && note.kind() == ScoreNoteEvent.Kind.PITCHED
                                && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                                && note.pageY() * height >= minY
                                && note.pageY() * height <= maxY
                                && Math.abs((region.left() + note.positionInMeasure()
                                        * (region.right() - region.left())) - centerX) * width
                                        <= gap * .25f) return;
                        if (note.measureIndex() == m
                                && note.staffIndex() == staff.index()
                                && note.staffCount() == staff.count()) {
                            float noteX =
                                    (region.left()
                                                    + note.positionInMeasure()
                                                            * (region.right() - region.left()))
                                            * width;
                            if ((eighth || sixteenth)
                                    && AccentedHeadRestOwnership.owns(
                                            gray,
                                            width,
                                            height,
                                            notes,
                                            note,
                                            left,
                                            right,
                                            minY,
                                            maxY,
                                            line,
                                            top,
                                            gap,
                                            quarterBudget)) return;
                            if (lowered
                                    && !ScoreNoteTiming.hasIndependentSustain(note)
                                    && (RestStaffRuleEdge.noteStem(
                                                    gray,
                                                    width,
                                                    height,
                                                    left,
                                                    right,
                                                    minY,
                                                    gap,
                                                    noteX,
                                                    note.pageY() * height)
                                            || FaintRestStemInk.owns(
                                                    gray,
                                                    width,
                                                    height,
                                                    notes,
                                                    note,
                                                    left,
                                                    right,
                                                    minY,
                                                    gap,
                                                    noteX,
                                                    note.pageY() * height,
                                                    quarterBudget))) return;
                            if (!ordinary
                                    && !lowered
                                    && !ScoreNoteTiming.hasIndependentSustain(note)
                                    && RestStaffRuleEdge.noteStemAbove(
                                            gray,
                                            width,
                                            height,
                                            left,
                                            right,
                                            maxY,
                                            gap,
                                            noteX,
                                            note.pageY() * height)) return;
                            if (noteX >= left - gap * .65f && noteX <= right + gap * .65f) {
                                // A rest may share an attack column with a separate held voice.
                                // Keep
                                // rejecting note fragments unless the whole rest is clear of its
                                // head.
                                float noteY = note.pageY() * height;
                                float restColumnOffset = noteX - (left + right) * .5f;
                                if (farRaised && eighth && !sixteenth && !thirtySecond && !quarter && !half && !whole
                                        && note.kind() == ScoreNoteEvent.Kind.PITCHED
                                        && note.visualSize() == ScoreNoteEvent.VisualSize.FULL
                                        && note.unbeamedDurationBeats() == 2 && note.beamCount() == 0
                                        && noteY - maxY > gap * 2.5f
                                        && (Math.abs(restColumnOffset) <= gap * .25f
                                            && DetachedAnnotationInk.downBowRest(
                                                    gray, width, height, left, minY, right, maxY, gap)
                                            || restColumnOffset > gap * .25f
                                                    && restColumnOffset <= gap * 1.1f
                                                    && FlaggedRestContourEvidence.raisedEighthRestInitial(
                                                            gray, width, height, left, right, minY, maxY, gap))) return;
                                boolean independentMovingVoice =
                                        !ordinary
                                                        && (lowered
                                                                || noteY > maxY + gap * .65f
                                                                        && ShortRestVoiceEvidence.movingVoiceBelow(
                                                                                gray,
                                                                                width,
                                                                                height,
                                                                                region,
                                                                                note,
                                                                                gap,
                                                                                quarterBudget)
                                                                || quarter
                                                                        && noteY > maxY + gap * .65f
                                                                        && ShortRestVoiceEvidence.connectedUpStemVoice(
                                                                                gray,
                                                                                width,
                                                                                height,
                                                                                region,
                                                                                notes,
                                                                                note,
                                                                                gap,
                                                                                quarterBudget))
                                                || ordinary
                                                        && noteY > maxY + gap * .65f
                                                        && (ShortRestVoiceEvidence.movingVoiceBelow(
                                                                        gray,
                                                                        width,
                                                                        height,
                                                                        region,
                                                                        note,
                                                                        gap,
                                                                        quarterBudget)
                                                                || quarter
                                                                        && ShortRestVoiceEvidence.connectedUpStemVoice(
                                                                                gray,
                                                                                width,
                                                                                height,
                                                                                region,
                                                                                notes,
                                                                                note,
                                                                                gap,
                                                                                quarterBudget));
                                if (!ScoreNoteTiming.hasIndependentSustain(note)
                                                && !independentMovingVoice
                                        || noteY >= minY - gap * .65f && noteY <= maxY + gap * .65f)
                                    return;
                            }
                            if (note.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY
                                    && noteX > right
                                    && noteX < right + gap * 1.8f
                                    && note.pageY() * height >= minY
                                    && note.pageY() * height <= maxY
                                    && (!sixteenth
                                            || QuarterRestRasterEvidence.parallelSpines(
                                                    gray,
                                                    width,
                                                    left,
                                                    right,
                                                    minY,
                                                    maxY,
                                                    line,
                                                    top,
                                                    gap,
                                                    quarterBudget)
                                            || note.writtenAccidental()
                                                            == ScoreNoteEvent.ACCIDENTAL_SHARP
                                                    && RestShaftEvidence.straightShafts(
                                                            gray,
                                                            width,
                                                            left,
                                                            right,
                                                            minY,
                                                            maxY,
                                                            line,
                                                            top,
                                                            gap,
                                                            true,
                                                            true,
                                                            quarterBudget))) return;
                        }
                    }
                }

                if (quarter && lowered && !half && !whole) {
                    if (finiteProposal == null) {
                        finiteProposal = new RestFigureOrigins.ProposalOrigin(
                                gray, ownershipGray, width, height, top, bottom,
                                line, left, right, firstInk, fullBottom);
                    }
                    if (FiniteBeamQuarterOwnership.proposalOwnership(
                                        gray,
                                        width,
                                        height,
                                        region,
                                        notes,
                                        m,
                                        staff.index(),
                                        staff.count(),
                                        printedStaffCenter,
                                        gap,
                                        left,
                                        right,
                                        minY,
                                        maxY,
                                        finiteProposal)
                                == FiniteBeamQuarterOwnership.ProposalResult.OWNED) return;
                }
                List<InkDot> dots =
                        PrintedRestDotEvidence.augmentationDots(
                                gray, width, height, staff, right, region, notes, m, quarterBudget);
                double duration =
                        (whole
                                        ? 4
                                        : half
                                                ? 2
                                                : quarter
                                                        ? 1
                                                        : thirtySecond ? .125 : eighth ? .5 : .25)
                                * (dots.size() == 2 ? 1.75 : dots.size() == 1 ? 1.5 : 1);
                ScoreRestEvent rest =
                        (quarterBudget == null || quarterBudget.allocate(1, 256)
                                ? new ScoreRestEvent(
                                        m,
                                        (centerX - region.left())
                                                / (region.right() - region.left()),
                                        centerY,
                                        (maxY - minY + 1f) / height,
                                        staff.index(),
                                        staff.count(),
                                        duration)
                                : null);
                ScoreRestEvent previousEdgeRest = null;
                if (edgeFallback) {
                    for (var candidate : result) {
                        if (candidate.measureIndex() != rest.measureIndex()
                                || candidate.staffIndex() != rest.staffIndex()
                                || candidate.staffCount() != rest.staffCount()
                                || Math.abs(candidate.positionInMeasure() - rest.positionInMeasure()) >= .018f)
                            continue;
                        if (previousEdgeRest != null) return;
                        previousEdgeRest = candidate;
                    }
                    if (previousEdgeRest != null) {
                        if (quarterBudget != null || !ordinary) return;
                        if (finiteProposal == null)
                            finiteProposal = new RestFigureOrigins.ProposalOrigin(
                                    gray, ownershipGray, width, height, top, bottom,
                                    line, left, right, firstInk, fullBottom);
                        if (!finiteProposal.direct
                                || !QuarterRestRasterEvidence.quarterOwnsRuleEdgeCrop(rest, previousEdgeRest, height,
                                        (region.right() - region.left()) * width, gap,
                                        staff.bottom(), top, line)) return;
                        result.remove(previousEdgeRest);
                        ScoreRestEvent removed = previousEdgeRest;
                        restDots.removeIf(dot -> dot.rest().equals(removed));
                    }
                }
                if (counter != null) {
                    if (finiteProposal == null) {
                        finiteProposal = new RestFigureOrigins.ProposalOrigin(
                                gray, ownershipGray, width, height, top, bottom,
                                line, left, right, firstInk, fullBottom);
                    }
                    if (counter.disproves(
                                eighth,
                                deepLowered,
                                ownershipGray,
                                width,
                                height,
                                notes,
                                finiteProposal,
                                left,
                                right,
                                minY,
                                maxY,
                                gap)) counter.record(rest);
                }
                if (rest.durationBeats() == 1 && result instanceof ContourRests contours)
                    FaintQuarterRestInk.putAbsent(
                            quarterBudget,
                            contours.bounds,
                            rest,
                            (quarterBudget == null
                                            || quarterBudget.allocate(
                                                    (Math.max(0L, (long) (4))) + 1,
                                                    32L * 1 + 8L * (Math.max(0L, (long) (4))))
                                    ? new int[] {left, right, minY, maxY}
                                    : null));
                if (quarterBudget != null
                        && rest.durationBeats() == .5
                        && result instanceof EighthContours e) {
                    FaintQuarterRestInk.charge(quarterBudget, 5, 64);
                    FaintQuarterRestInk.putAbsent(
                            quarterBudget, e.bounds, rest, new int[] {left, right, minY, maxY});
                }
                FaintQuarterRestInk.add(quarterBudget, result, rest);
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                    for (InkDot dot : dots) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        FaintQuarterRestInk.add(
                                quarterBudget,
                                restDots,
                                (quarterBudget == null || quarterBudget.allocate(1, 256)
                                        ? new RestDot(dot.x(), dot.y(), rest)
                                        : null));
                    }
                }

                return;
            }
        }
    }

    /**
     * An italic descender can resemble a lowered eighth rest. Three separately bounded outline
     * letters with a shared baseline establish the text row.
     */

    /** A sharp has two straight shafts; rest tails do not keep two fixed ink columns. */

    /** Quarter rests have a narrow zigzag above a left-facing lower hook. */
    private static boolean quarterRest(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY) {
        return quarterRest(gray, width, staff, top, line, left, right, minY, maxY, null);
    }

    private static boolean quarterRest(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return quarterRest(
                gray, width, staff, top, line, left, right, minY, maxY, false, quarterBudget);
    }

    private static boolean quarterRest(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY,
            boolean pairedContours) {
        return quarterRest(
                gray, width, staff, top, line, left, right, minY, maxY, pairedContours, null);
    }

    private static boolean quarterRest(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY,
            boolean pairedContours,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (quarterBudget == null) {
            // Contrast requires the original height to fit, and trimming can only
            // shrink it. An oversized body is rejected before any trimming.
            int bodyHeight = maxY - minY + 1;
            float gap = staff.gap();
            if (bodyHeight < gap * 2.1f || bodyHeight > gap * 3.6f) return false;
        }

        if (quarterRestMasked(
                gray,
                width,
                staff,
                top,
                line,
                left,
                right,
                minY,
                maxY,
                pairedContours,
                quarterBudget)) return true;
        var contrast =
                QuarterRestRuleContrast.view(
                        gray,
                        width,
                        gray.length / width,
                        staff,
                        left,
                        right,
                        minY,
                        maxY,
                        top,
                        line,
                        quarterBudget);
        if (contrast != null
                && quarterRestMasked(
                        contrast.gray(),
                        contrast.width(),
                        (quarterBudget == null || quarterBudget.allocate(1, 256)
                                ? new Staff(
                                        contrast.top(),
                                        contrast.bottom(),
                                        contrast.gap(),
                                        staff.index(),
                                        staff.count())
                                : null),
                        0,
                        (quarterBudget == null
                                        || quarterBudget.allocate(
                                                (Math.max(0L, (long) (contrast.height()))) + 1,
                                                32L * 1
                                                        + 8L
                                                                * (Math.max(
                                                                        0L,
                                                                        (long)
                                                                                (contrast
                                                                                        .height()))))
                                ? new boolean[contrast.height()]
                                : null),
                        contrast.left(),
                        contrast.right(),
                        contrast.first(),
                        contrast.last(),
                        pairedContours,
                        quarterBudget)) return true;
        float gap = staff.gap();
        int height = gray.length / width, margin = Math.max(4, Math.round(gap * 2));
        if (left - margin < 0 || right + margin >= width) return false;
        boolean budgeted = quarterBudget != null;
        float minimumFlankInk = margin * .8f;
        boolean[] local =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (line.length))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (line.length))))
                        ? new boolean[line.length]
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int rule = 0; rule < 5; rule++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                float expected = staff.top() + rule * gap;
                boolean found = false;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = Math.max(0, (int) Math.floor(expected - gap * .35f));
                            y <= Math.min(height - 1, (int) Math.ceil(expected + gap * .35f));
                            y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int row = y * width;
                        boolean both;
                        // A successful local reservation pays both original setup and pixel costs.
                        boolean prepaid = budgeted && row + left - margin >= 0
                                && row + (long) right + margin < gray.length
                                && right >= 0 && left <= width
                                && quarterBudget.tryPrepayLocal(2L * (margin + 1L));
                        if (budgeted && !prepaid) {
                            int ln = 0, rn = 0;
                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int x = left - margin; x < left; x++) {
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if ((gray[row + x] & 255) < 170) ln++;
                            }
                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int x = right + 1; x <= right + margin; x++) {
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if ((gray[row + x] & 255) < 170) rn++;
                            }
                            both = ln >= minimumFlankInk && rn >= minimumFlankInk;
                        } else {
                            both = quarterRuleFlank(gray, row + left - margin, margin, minimumFlankInk)
                                    && quarterRuleFlank(gray, row + right + 1, margin, minimumFlankInk);
                        }

                        if (both) {
                            found = true;
                            if (y >= top && y - top < local.length) local[y - top] = true;
                        }
                    }
                }

                if (!found) return false;
            }
        }

        if (quarterRestMasked(
                gray,
                width,
                staff,
                top,
                local,
                left,
                right,
                minY,
                maxY,
                pairedContours,
                quarterBudget)) return true;
        // Ownership uses the outer bounds: a trimmed core cannot authorize an oversized glyph.
        if (maxY - minY + 1 > gap * 3.6f) return false;
        int cw = right - left + 1 + 2 * margin, ch = line.length;
        byte[] core =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (cw * ch))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (cw * ch))))
                        ? new byte[cw * ch]
                        : null);
        int accepted = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (int threshold :
                    (quarterBudget == null
                                    || quarterBudget.allocate(
                                            (Math.max(0L, (long) (3))) + 1,
                                            32L * 1 + 8L * (Math.max(0L, (long) (3))))
                            ? new int[] {140, 115, 90}
                            : null)) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (!budgeted && threshold == 90 && accepted == 0) return false;

                if (threshold == 140
                        && !QuarterRestRasterEvidence.isolatedQuarterContour(
                                gray,
                                width,
                                left,
                                right,
                                minY,
                                maxY,
                                local,
                                top,
                                gap,
                                quarterBudget)) continue;
                boolean[] coreRules =
                        (quarterBudget == null
                                        || quarterBudget.allocate(
                                                (Math.max(0L, (long) (ch))) + 1,
                                                32L * 1 + 8L * (Math.max(0L, (long) (ch))))
                                ? new boolean[ch]
                                : null);
                int lo = ch, hi = -1;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = 0; y < ch; y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int ln = 0, rn = 0;
                        boolean bodyInk = false;
                        if (budgeted) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        int start = (y + top) * width + left - margin;
                        int target = y * cw;
                        boolean prepaid = !budgeted || (start >= 0 && cw >= 0
                                && start + (long) cw <= gray.length
                                && target >= 0 && target + (long) cw <= core.length
                                && quarterBudget.tryPrepayLocal(cw));
                        for (int x = 0, source = start, pixel = target; x < cw;
                                x++, source++, pixel++) {
                            if (!prepaid) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            int value = gray[source] & 255;
                            core[pixel] = (byte) (value < threshold ? value : 255);
                            if (value < threshold) {
                                if (x < margin) ln++;
                                if (x >= cw - margin) rn++;
                                else if (x >= margin) bodyInk = true;
                            }
                        }

                        coreRules[y] = ln >= minimumFlankInk && rn >= minimumFlankInk;
                        if (!coreRules[y] && y + top >= minY && y + top <= maxY) {
                            if (budgeted) {
                                // The threshold pass already measured the body. Preserve the
                                // original debits, including incremental parent and refusal paths.
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                int columns = Math.max(0, cw - 2 * margin);
                                if (!quarterBudget.tryPrepayLocal(columns))
                                    for (int x = 0; x < columns; x++)
                                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            }
                            if (bodyInk) {
                                lo = Math.min(lo, y);
                                hi = Math.max(hi, y);
                            }
                        }
                    }
                }

                if (lo <= hi
                        && quarterRestMasked(
                                core,
                                cw,
                                (quarterBudget == null || quarterBudget.allocate(1, 256)
                                        ? new Staff(
                                                staff.top() - top,
                                                staff.bottom() - top,
                                                gap,
                                                staff.index(),
                                                staff.count())
                                        : null),
                                0,
                                coreRules,
                                margin,
                                cw - margin - 1,
                                lo,
                                hi,
                                pairedContours,
                                quarterBudget)) {
                    accepted++;
                    if (!budgeted && accepted == 2) return true;
                }
            }
        }

        return accepted >= 2;
    }

    private static boolean quarterRuleFlank(byte[] gray, int start, int length, float minimumInk) {
        int end = start + length, ink = 0;
        for (int at = start; at < end; at++) {
            if ((gray[at] & 255) < 170 && ++ink >= minimumInk) return true;
            if (ink + end - at - 1 < minimumInk) return false;
        }
        return false;
    }

    private static boolean quarterRestMasked(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY) {
        return quarterRestMasked(gray, width, staff, top, line, left, right, minY, maxY, null);
    }

    private static boolean quarterRestMasked(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return quarterRestMasked(
                gray, width, staff, top, line, left, right, minY, maxY, false, quarterBudget);
    }

    private static boolean quarterRestMasked(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY,
            boolean pairedContours) {
        return quarterRestMasked(
                gray, width, staff, top, line, left, right, minY, maxY, pairedContours, null);
    }

    private static boolean quarterRestMasked(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            boolean[] line,
            int left,
            int right,
            int minY,
            int maxY,
            boolean pairedContours,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap();
        int h = maxY - minY + 1;
        if (h < gap * 2.1f
                || h > gap * 3.6f
                || minY < staff.top() + gap * .2f
                || minY > staff.top() + gap * 1.1f
                || maxY + 1 < Math.floor(staff.bottom() - gap * 1.2f)
                || maxY > staff.bottom() - gap * .1f) return false;
        double[] centers =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (h))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (h))))
                        ? new double[h]
                        : null);
        FaintQuarterRestInk.fill(quarterBudget, centers, Double.NaN);
        double[]
                leftEdges =
                        (quarterBudget == null
                                        || quarterBudget.allocate(
                                                (Math.max(0L, (long) (h))) + 1,
                                                32L * 1 + 8L * (Math.max(0L, (long) (h))))
                                ? new double[h]
                                : null),
                rightEdges =
                        (quarterBudget == null
                                        || quarterBudget.allocate(
                                                (Math.max(0L, (long) (h))) + 1,
                                                32L * 1 + 8L * (Math.max(0L, (long) (h))))
                                ? new double[h]
                                : null);
        FaintQuarterRestInk.fill(quarterBudget, leftEdges, Double.NaN);
        FaintQuarterRestInk.fill(quarterBudget, rightEdges, Double.NaN);
        boolean[] observedRows =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (h))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (h))))
                        ? new boolean[h]
                        : null);
        int widest = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = minY; y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (!line[y - top]) {
                    int n = 0;
                    double sum = 0;
                    {
                        int row = y * width + left;
                        long rowWidth = (long) right - left + 1;
                        boolean prepaid = quarterBudget == null || (row >= 0 && rowWidth >= 0
                                && row + rowWidth <= gray.length
                                && quarterBudget.tryPrepayLocal(1 + rowWidth));
                        if (!prepaid) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        for (int x = left; x <= right; x++, row++) {
                            if (!prepaid) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            if ((gray[row] & 255) < 170) {
                                if (n == 0) leftEdges[y - minY] = x - left;
                                rightEdges[y - minY] = x - left;
                                n++;
                                sum += x - left;
                            }
                        }
                    }

                    if (n > 0) {
                        centers[y - minY] = sum / n;
                        observedRows[y - minY] =
                                rightEdges[y - minY] - leftEdges[y - minY] + 1 == n;
                    }
                    widest = Math.max(widest, n);
                }
            }
        }

        if (widest < gap * .65f) return false;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            int nextObserved = 0;
            for (int i = 0; i < h; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (!Double.isFinite(centers[i])) {
                    int a = i - 1, b = i + 1;
                    boolean prepaid = false;
                    if (quarterBudget == null && a < 0) return false;
                    if (quarterBudget == null || (a >= 0 && Double.isFinite(centers[a])
                            && quarterBudget.canPrepayLocal(2L + h - b))) {
                        if (nextObserved <= i) {
                            nextObserved = b;
                            while (nextObserved < h && !Double.isFinite(centers[nextObserved]))
                                nextObserved++;
                        }
                        // The old lookahead charges once per skipped row and once per search.
                        prepaid = quarterBudget == null
                                || quarterBudget.tryPrepayLocal(2L + nextObserved - b);
                        if (prepaid) b = nextObserved;
                    }
                    if (quarterBudget != null && !prepaid) {
                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        while (a >= 0 && !Double.isFinite(centers[a])) {
                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            a--;
                        }
                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        while (b < h && !Double.isFinite(centers[b])) {
                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            b++;
                        }
                    }

                    if (a < 0 || b >= h) return false;
                    centers[i] = centers[a] + (centers[b] - centers[a]) * (i - a) / (b - a);
                    leftEdges[i] = leftEdges[a] + (leftEdges[b] - leftEdges[a]) * (i - a) / (b - a);
                    rightEdges[i] =
                            rightEdges[a] + (rightEdges[b] - rightEdges[a]) * (i - a) / (b - a);
                }
            }
        }

        double a = QuarterRestRasterEvidence.bandCenter(centers, 0, .18, quarterBudget),
                b = QuarterRestRasterEvidence.bandCenter(centers, .22, .38, quarterBudget),
                c = QuarterRestRasterEvidence.bandCenter(centers, .43, .58, quarterBudget),
                d = QuarterRestRasterEvidence.bandCenter(centers, .62, .73, quarterBudget),
                e = QuarterRestRasterEvidence.bandCenter(centers, .80, .91, quarterBudget),
                f = QuarterRestRasterEvidence.bandCenter(centers, .94, 1, quarterBudget);
        if (b - a > gap * .10
                && b > c
                && b - c + .5 > gap * .055
                && d > c
                && d - c + .5 > gap * .055
                && d - e > gap * .12
                && f - e > gap * .10) return true;
        // Some engravings end the lower hook with a straight downstroke, without a curled foot.
        double hookRight = -Double.MAX_VALUE, hookLeft = Double.MAX_VALUE;
        int window = Math.max(2, Math.round(gap * .18f));
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = (int) (h * .58); i + window <= h * .80; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                double mean = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int j = 0; j < window; j++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        mean += centers[i + j];
                    }
                }

                hookRight = Math.max(hookRight, mean / window);
            }
        }

        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = (int) (h * .78); i + window <= h * .94; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                double mean = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int j = 0; j < window; j++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        mean += centers[i + j];
                    }
                }

                hookLeft = Math.min(hookLeft, mean / window);
            }
        }

        return b - a > gap * .10
                        && b - c > gap * .055
                        && hookRight - c > gap * .08
                        && hookRight - hookLeft > gap * .18
                        && f - hookLeft >= -gap * .06
                        && f - hookLeft < gap * .15
                || QuarterRestRasterEvidence.shortQuarterHook(a, b, c, hookRight, hookLeft, f, gap, quarterBudget)
                        && QuarterRestRasterEvidence.hasContrastedInk(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                        && !QuarterRestRasterEvidence.parallelSpines(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                || (CompactQuarterRestContour.matches(centers, gap, quarterBudget)
                                || (CompactQuarterRestContour.matchesNarrow(
                                                centers, gap, quarterBudget)
                                        && QuarterRestRasterEvidence.isolatedQuarterContour(
                                                gray,
                                                width,
                                                left,
                                                right,
                                                minY,
                                                maxY,
                                                line,
                                                top,
                                                gap,
                                                quarterBudget))
                                || CompactQuarterRestContour.leftSilhouette(
                                        leftEdges, rightEdges, gap, quarterBudget))
                        && QuarterRestRasterEvidence.hasContrastedInk(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                || pairedContours
                        && CompactQuarterRestContour.pairedSilhouette(
                                leftEdges, rightEdges, observedRows, gap, quarterBudget)
                        && CompactQuarterRestContour.connectedInk(
                                gray, width, left, right, minY, maxY, quarterBudget)
                        && QuarterRestRasterEvidence.isolatedQuarterContour(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                        && QuarterRestRasterEvidence.hasContrastedInk(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                        && !QuarterRestRasterEvidence.parallelSpines(
                                gray,
                                width,
                                left,
                                right,
                                minY,
                                maxY,
                                line,
                                top,
                                gap,
                                quarterBudget);
    }

    /** One optional invocation, with no authority beyond its actual caller descriptors. */
    private static final class FaintRecovery {
        final byte[] raw;
        final int width, height;
        final List<MeasureRegion> measures;
        final List<ScoreNoteEvent> notes;
        final FaintQuarterRestInk.Budget budget;
        final ArrayList<FaintView> views;
        final ArrayList<FaintPending> pending;
        boolean aborted;

        static FaintRecovery open(
                byte[] raw,
                int width,
                int height,
                List<MeasureRegion> measures,
                List<Staff> staffs,
                List<ScoreNoteEvent> notes) {
            if (raw == null
                    || width <= 0
                    || width > 8192
                    || height <= 0
                    || (long) width * height > 20_000_000
                    || raw.length != (long) width * height
                    || measures == null
                    || staffs == null
                    || notes == null
                    || measures.size() > 4096
                    || staffs.size() > 64
                    || notes.size() > 4096) return null;
            // Fixed meter bootstrap is bounded before allocation by these constant limits.
            var budget = new FaintQuarterRestInk.Budget(64_000_000, 64_000_000);
            if (!budget.prepay(16, 1024)) return null;
            return new FaintRecovery(raw, width, height, measures, notes, budget);
        }

        FaintRecovery(
                byte[] raw,
                int width,
                int height,
                List<MeasureRegion> measures,
                List<ScoreNoteEvent> notes,
                FaintQuarterRestInk.Budget budget) {
            this.raw = raw;
            this.width = width;
            this.height = height;
            this.measures = measures;
            this.notes = notes;
            this.budget = budget;
            views = new ArrayList<>();
            pending = new ArrayList<>();
        }

        void pay(long work, long bytes) {
            FaintQuarterRestInk.charge(budget, work, bytes);
        }

        void abort() {
            aborted = true;
        }

        // Called once from the actual existing rectifier, after its genuine identity binding.
        FaintView rectified(
                byte[] flat,
                int flatHeight,
                List<MeasureRegion> mappedMeasures,
                List<ScoreNoteEvent> mappedNotes,
                List<ScoreNoteEvent> mappedSources,
                Staff frame,
                Staff source,
                int first,
                float[] originBottoms) {
            if (aborted) return null;
            try {
                pay(8, 0);
                if (views.size() >= 64
                        || originBottoms == null
                        || originBottoms.length != width
                        || mappedNotes.size() > 4096
                        || mappedMeasures.size() != measures.size()
                        || mappedSources == null
                        || mappedNotes.size() != notes.size()
                        || mappedSources.size() != notes.size()) {
                    abort();
                    return null;
                }
                // The existing rectifier may filter invalid measure indices. Such an owner
                // must remain a rival: require its actual ordered source-ordinal receipt,
                // including duplicate occurrences, rather than trusting the filtered view.
                pay(1, 0);
                for (int ordinal = 0; ordinal < notes.size(); ordinal++) {
                    pay(1, 0);
                    if (mappedSources.get(ordinal) != notes.get(ordinal)) {
                        abort();
                        return null;
                    }
                }
                // This storage was already allocated by the legacy rectifier. Its NEW retention
                // includes the worst original per-head bottoms clone and identity metadata.
                pay(
                        32L + mappedNotes.size() + mappedMeasures.size(),
                        1024L
                                + flat.length
                                + 8L * width
                                + (512L + 8L * width) * mappedNotes.size()
                                + 128L * mappedMeasures.size());
                var view =
                        new FaintView(
                                flat,
                                flatHeight,
                                mappedMeasures,
                                mappedNotes,
                                frame,
                                source,
                                first,
                                originBottoms);
                FaintQuarterRestInk.add(budget, views, view);
                return view;
            } catch (FaintQuarterRestInk.Refusal refusal) {
                abort();
                return null;
            }
        }

        FaintView straight(
                byte[] input,
                int h,
                List<MeasureRegion> regions,
                List<ScoreNoteEvent> heads,
                Staff staff) {
            for (int i = 0; i < views.size(); i++) {
                pay(1, 0);
                var view = views.get(i);
                if (view.raw == input && view.frame == staff) return view;
            }
            if (views.size() >= 64) {
                abort();
                return null;
            }
            pay(16, 512);
            var view = new FaintView(input, h, regions, heads, staff, null, 0, null);
            FaintQuarterRestInk.add(budget, views, view);
            return view;
        }

        void capture(
                FaintView view,
                byte[] input,
                int h,
                List<MeasureRegion> regions,
                List<ScoreNoteEvent> heads,
                Staff staff,
                int top,
                int bottom,
                boolean[] mask,
                int left,
                int right,
                int[] columns) {
            if (aborted) return;
            try {
                pay(16, 0);
                if (right - left + 1 < staff.gap() * .35f || right - left + 1 > staff.gap() * 2f)
                    return;
                if (view == null) view = straight(input, h, regions, heads, staff);
                if (view == null) return;
                if (view.raw != input
                        || view.frame != staff
                        || view.notes != heads
                        || view.measures != regions) {
                    abort();
                    return;
                }
                if (!view.opened) {
                    view.opened = true;
                    view.scan =
                            FaintQuarterRestInk.open(
                                    input,
                                    width,
                                    h,
                                    staff.top(),
                                    staff.bottom(),
                                    staff.gap(),
                                    budget);
                }
                if (budget.exhausted) {
                    abort();
                    return;
                }
                if (view.scan == null) return;
                var seed = view.scan.seed(left, right, top, bottom, mask, columns);
                if (budget.exhausted) {
                    abort();
                    return;
                }
                if (seed == null) return;
                if (pending.size() >= 4096) {
                    abort();
                    return;
                }
                pay(4, 128);
                FaintQuarterRestInk.add(budget, pending, new FaintPending(view, seed));
            } catch (FaintQuarterRestInk.Refusal refusal) {
                abort();
            }
        }

        Detection finish(Detection legacy) {
            if (aborted || budget.exhausted || pending.isEmpty()) return legacy;
            try {
                if (legacy.rests().size() > 4096) return legacy;
                pay(16, 256);
                var accepted = new ArrayList<ScoreRestEvent>();
                for (int index = 0; index < pending.size(); index++) {
                    pay(1, 0);
                    var proposal = pending.get(index);
                    var view = proposal.view;
                    var candidate = view.scan.candidate(proposal.seed);
                    if (budget.exhausted) throw new FaintQuarterRestInk.Refusal();
                    if (candidate == null) continue;
                    int left = candidate.left + candidate.x0, right = candidate.left + candidate.x1;
                    int top = candidate.top + candidate.y0, bottom = candidate.top + candidate.y1;
                    var frame =
                            QuarterRestLocalBody.frame(
                                    view.raw, width, view.height, left, right, view.frame, budget);
                    if (frame == null
                            || Math.abs(frame[0] - view.frame.bottom()) > view.frame.gap() * .2f
                            || Math.abs(frame[1] - view.frame.gap()) > view.frame.gap() * .12f)
                        continue;
                    // Full actual same-call head roster. Projection is veto-only, never ownership.
                    boolean rival = false;
                    for (int n = 0; n < view.notes.size(); n++) {
                        pay(1, 0);
                        var head = view.notes.get(n);
                        if (head.measureIndex() < 0
                                || head.measureIndex() >= view.measures.size()) {
                            rival = true;
                            break;
                        }
                        var region = view.measures.get(head.measureIndex());
                        float x =
                                (region.left()
                                                + head.positionInMeasure()
                                                        * (region.right() - region.left()))
                                        * width;
                        float y = head.pageY() * view.height;
                        if (!Float.isFinite(x) || !Float.isFinite(y)) {
                            rival = true;
                            break;
                        }
                        if (x >= left - view.frame.gap() * .3f
                                && x <= right + view.frame.gap() * .3f
                                && y >= top - view.frame.gap() * .5f
                                && y <= bottom + view.frame.gap() * .5f) {
                            rival = true;
                            break;
                        }
                    }
                    if (rival) continue;
                    var promoted = candidate.promotedView();
                    var line = candidate.ruleRowsCopy();
                    if (promoted == null || line == null) throw new FaintQuarterRestInk.Refusal();
                    pay(16, 1024);
                    var bounds = new java.util.HashMap<ScoreRestEvent, int[]>();
                    var rests = new ContourRests(bounds);
                    var dots = new ArrayList<RestDot>();
                    inspectOwnedMode(
                            promoted,
                            view.raw,
                            width,
                            view.height,
                            view.measures,
                            view.notes,
                            view.frame,
                            candidate.top,
                            candidate.top + candidate.height - 1,
                            line,
                            left,
                            right,
                            rests,
                            dots,
                            true,
                            false,
                            false,
                            false,
                            false,
                            true,
                            false,
                            (view.frame.top() + view.frame.bottom()) * .5f / view.height,
                            false,
                            null,
                            budget);
                    if (rests.size() != 1 || !dots.isEmpty()) continue;
                    var rest = rests.get(0);
                    var contour = bounds.get(rest);
                    if (rest.durationBeats() != 1
                            || rest.kind() != ScoreRestEvent.Kind.LITERAL
                            || contour == null
                            || rest.measureIndex() < 0
                            || rest.measureIndex() >= measures.size()) continue;
                    ScoreRestEvent mapped = rest;
                    float originalTop = contour[2], originalBottom = contour[3];
                    if (view.source != null) {
                        mapped =
                                PrintedRestFrameEvidence.sourceRest(
                                        rest,
                                        view.source,
                                        measures,
                                        width,
                                        height,
                                        view.first,
                                        view.height,
                                        budget);
                        originalTop = Float.POSITIVE_INFINITY;
                        originalBottom = Float.NEGATIVE_INFINITY;
                        for (int x = contour[0]; x <= contour[1]; x++) {
                            pay(1, 0);
                            originalTop =
                                    Math.min(
                                            originalTop,
                                            PrintedRestFrameEvidence.sourceY(
                                                    view.source,
                                                    x,
                                                    view.first + contour[2],
                                                    budget));
                            originalBottom =
                                    Math.max(
                                            originalBottom,
                                            PrintedRestFrameEvidence.sourceY(
                                                    view.source,
                                                    x,
                                                    view.first + contour[3],
                                                    budget));
                        }
                    }
                    if (PrintedBoundaryRestInk.owns(
                            raw,
                            width,
                            height,
                            measures.get(mapped.measureIndex()),
                            mapped,
                            view.frame.gap(),
                            contour[0],
                            contour[1],
                            (int) Math.floor(originalTop),
                            (int) Math.ceil(originalBottom),
                            budget)) continue;
                    if (overlaps(mapped, legacy.rests(), view.frame.gap())) continue;
                    // Distinct complete proposals may not contend; no accepted prefix on ambiguity.
                    if (overlaps(mapped, accepted, view.frame.gap())) return legacy;
                    FaintQuarterRestInk.add(budget, accepted, mapped);
                }
                if (accepted.isEmpty()) return legacy;
                pay(
                        16L + 4L * legacy.rests().size() + accepted.size(),
                        256L + 32L * (legacy.rests().size() + accepted.size()));
                var merged = new ArrayList<ScoreRestEvent>(legacy.rests());
                for (int i = 0; i < accepted.size(); i++) {
                    pay(1, 0);
                    FaintQuarterRestInk.add(budget, merged, accepted.get(i));
                }
                pay(1, 128);
                return new Detection(merged, legacy.dots());
            } catch (FaintQuarterRestInk.Refusal refusal) {
                abort();
                return legacy;
            }
        }

        /** Optional eighth pass spends only the same invocation's post-quarter remainder. */
        Detection finishEighth(Detection prior, List<Staff> staffs) {
            if (aborted || budget.exhausted) return prior;
            try {
                pay(16, 512);
                if (staffs == null || staffs.size() > 64 || prior.rests().size() > 4096)
                    return prior;
                pay(1, 0);
                for (int ri = 0; ri < prior.rests().size(); ri++) {
                    pay(1, 0);
                    var old = prior.rests().get(ri);
                    if (old == null
                            || old.measureIndex() < 0
                            || old.measureIndex() >= measures.size()
                            || old.staffCount() <= 0
                            || old.staffIndex() < 0
                            || old.staffIndex() >= old.staffCount()
                            || !Float.isFinite(old.positionInMeasure())
                            || !Float.isFinite(old.pageY())
                            || !Float.isFinite(old.pageHeight())
                            || !Double.isFinite(old.durationBeats())
                            || old.durationBeats() <= 0) return prior;
                }
                var accepted = new ArrayList<ScoreRestEvent>();
                var completed = new ArrayList<FaintEighthRestInk.Proof>();
                pay(1, 0);
                for (int si = 0; si < staffs.size(); si++) {
                    pay(1, 0);
                    Staff source = staffs.get(si);
                    FaintView view = null;
                    if (source == null) throw new FaintQuarterRestInk.Refusal();
                    pay(1, 0);
                    for (int vi = 0; vi < views.size(); vi++) {
                        pay(1, 0);
                        var candidate = views.get(vi);
                        if (source.pitchTrack() != null
                                ? candidate.source == source
                                : candidate.raw == raw && candidate.frame == source) {
                            view = candidate;
                            break;
                        }
                    }
                    if (view == null) {
                        if (source.pitchTrack() != null) throw new FaintQuarterRestInk.Refusal();
                        view = straight(raw, height, measures, notes, source);
                    }
                    if (view == null
                            || view.notes.size() != notes.size()
                            || view.measures.size() != measures.size())
                        throw new FaintQuarterRestInk.Refusal();
                    if (!view.opened) {
                        view.opened = true;
                        view.scan =
                                FaintQuarterRestInk.open(
                                        view.raw,
                                        width,
                                        view.height,
                                        view.frame.top(),
                                        view.frame.bottom(),
                                        view.frame.gap(),
                                        budget);
                    }
                    if (budget.exhausted) throw new FaintQuarterRestInk.Refusal();
                    if (view.scan == null) continue;
                    FaintQuarterRestFloodEvidence.Seed seed = null;
                    pay(1, 0);
                    for (int pi = 0; pi < pending.size(); pi++) {
                        pay(1, 0);
                        var proposal = pending.get(pi);
                        if (proposal.view == view && proposal.seed.belongsTo(view.scan, budget)) {
                            seed = proposal.seed;
                            break;
                        }
                    }
                    final int top;
                    final boolean[] narrow;
                    if (seed != null) {
                        top = seed.bandTop(budget);
                        narrow = seed.narrowRows(budget);
                    } else {
                        float gap = view.frame.gap();
                        boolean highVoice = false;
                        // A rectified legacy invocation has a singleton ordinary staff roster.
                        if (view.source == null) {
                            pay(1, 0);
                            for (int sj = 0; sj < staffs.size(); sj++) {
                                pay(1, 0);
                                var other = staffs.get(sj);
                                if (other == null) throw new FaintQuarterRestInk.Refusal();
                                if (other.pitchTrack() == null
                                        && other.index() == view.frame.index()
                                        && other.count() == view.frame.count()
                                        && Math.abs(other.top() - view.frame.top() - gap * 2)
                                                < gap * .1f) highVoice = true;
                            }
                        }
                        top = Math.max(0, Math.round(view.frame.top() + gap * .25f));
                        int bottom =
                                Math.min(
                                        view.height - 1,
                                        Math.round(
                                                view.frame.bottom() + (highVoice ? 0 : gap * .3f)));
                        if (bottom < top) continue;
                        pay(1L + bottom - top + 1, 32L + 8L * (bottom - top + 1));
                        narrow = new boolean[bottom - top + 1];
                        pay(1, 0);
                        for (int y = top; y <= bottom; y++) {
                            pay(1, 0);
                            int dark = 0, longest = 0, run = 0;
                            pay(1, 0);
                            for (int x = 0; x < width; x++) {
                                pay(1, 0);
                                if ((view.raw[y * width + x] & 255) < 170) {
                                    dark++;
                                    longest = Math.max(longest, ++run);
                                } else run = 0;
                            }
                            float nearest =
                                    view.frame.top()
                                            + Math.round((y - view.frame.top()) / gap) * gap;
                            narrow[y - top] =
                                    Math.abs(y - nearest) <= gap * .2f
                                            && (dark > width * .25f || longest >= gap * 5);
                        }
                    }
                    if (top < 0 || top + narrow.length > view.height)
                        throw new FaintQuarterRestInk.Refusal();
                    boolean[] rules = view.scan.rawRuleRows(budget);
                    pay(1L + width, 32L + 8L * width);
                    int[] columns = new int[width];
                    pay(1, 0);
                    for (int y = top; y < top + narrow.length; y++) {
                        pay(1, 0);
                        if (narrow[y - top]) continue;
                        pay(1, 0);
                        for (int x = 0; x < width; x++) {
                            pay(1, 0);
                            if ((view.raw[y * width + x] & 255) < 170) columns[x]++;
                        }
                    }
                    byte[] scratch = null;
                    pay(1, 0);
                    for (int cursor = 0; cursor < width; cursor++) {
                        pay(1, 0);
                        if (columns[cursor] < 2) continue;
                        int left = cursor;
                        pay(1, 0);
                        while (cursor + 1 < width && columns[cursor + 1] >= 2) {
                            pay(1, 0);
                            cursor++;
                        }
                        int right = cursor;
                        if (right - left + 1 < view.frame.gap() * .35f
                                || right - left + 1 > view.frame.gap() * 2) continue;
                        if (!eighthDarkMotif(view, left, right, top, narrow)) continue;
                        var proof =
                                FaintEighthRestInk.prove(
                                        view.raw,
                                        width,
                                        view.height,
                                        view.frame,
                                        left,
                                        right,
                                        top,
                                        narrow,
                                        rules,
                                        budget);
                        if (proof == null) continue;
                        var physical =
                                QuarterRestLocalBody.frame(
                                        view.raw,
                                        width,
                                        view.height,
                                        proof.l,
                                        proof.r,
                                        view.frame,
                                        budget);
                        if (physical == null
                                || Math.abs(physical[0] - view.frame.bottom())
                                        > view.frame.gap() * .2f
                                || Math.abs(physical[1] - view.frame.gap())
                                        > view.frame.gap() * .12f) continue;
                        if (eighthHeadRival(view, proof)) continue;
                        if (scratch == null) {
                            pay(1L + view.raw.length, 32L + 8L * view.raw.length);
                            scratch = view.raw.clone();
                        }
                        int area = proof.w * proof.h;
                        pay(3L + 2L * area + proof.h, 96L + 16L * area + 8L * proof.h);
                        int[] indices = new int[area];
                        byte[] oldValues = new byte[area];
                        boolean[] line = new boolean[proof.h];
                        int changed =
                                FaintEighthRestInk.classify(
                                        proof, scratch, indices, oldValues, line, budget);
                        pay(16, 1024);
                        var bounds = new java.util.HashMap<ScoreRestEvent, int[]>();
                        var rests = new EighthContours(proof, view.notes, view.measures, bounds);
                        var dots = new ArrayList<RestDot>();
                        inspectOwnedMode(
                                scratch,
                                view.raw,
                                width,
                                view.height,
                                view.measures,
                                view.notes,
                                view.frame,
                                proof.first,
                                proof.first + proof.h - 1,
                                line,
                                proof.l,
                                proof.r,
                                rests,
                                dots,
                                true,
                                false,
                                false,
                                false,
                                false,
                                false,
                                false,
                                (view.frame.top() + view.frame.bottom()) * .5f / view.height,
                                false,
                                null,
                                budget);
                        FaintEighthRestInk.restore(scratch, indices, oldValues, changed, budget);
                        if (rests.size() != 1 || !dots.isEmpty()) continue;
                        var rest = rests.get(0);
                        var contour = bounds.get(rest);
                        if (rest.durationBeats() != .5
                                || rest.kind() != ScoreRestEvent.Kind.LITERAL
                                || contour == null
                                || contour[0] != proof.l
                                || contour[1] != proof.r
                                || contour[2] != proof.t
                                || contour[3] != proof.b
                                || rest.measureIndex() < 0
                                || rest.measureIndex() >= measures.size()) continue;
                        ScoreRestEvent mapped = rest;
                        float originalTop = contour[2], originalBottom = contour[3];
                        if (view.source != null) {
                            mapped =
                                    PrintedRestFrameEvidence.sourceRest(
                                            rest,
                                            view.source,
                                            measures,
                                            width,
                                            height,
                                            view.first,
                                            view.height,
                                            budget);
                            originalTop = Float.POSITIVE_INFINITY;
                            originalBottom = Float.NEGATIVE_INFINITY;
                            pay(1, 0);
                            for (int x = contour[0]; x <= contour[1]; x++) {
                                pay(1, 0);
                                originalTop =
                                        Math.min(
                                                originalTop,
                                                PrintedRestFrameEvidence.sourceY(
                                                        view.source,
                                                        x,
                                                        view.first + contour[2],
                                                        budget));
                                originalBottom =
                                        Math.max(
                                                originalBottom,
                                                PrintedRestFrameEvidence.sourceY(
                                                        view.source,
                                                        x,
                                                        view.first + contour[3],
                                                        budget));
                            }
                        }
                        if (PrintedBoundaryRestInk.owns(
                                raw,
                                width,
                                height,
                                measures.get(mapped.measureIndex()),
                                mapped,
                                view.frame.gap(),
                                contour[0],
                                contour[1],
                                (int) Math.floor(originalTop),
                                (int) Math.ceil(originalBottom),
                                budget)) continue;
                        if (overlaps(mapped, prior.rests(), view.frame.gap())) continue;
                        boolean duplicate = false;
                        pay(1, 0);
                        for (int ci = 0; ci < completed.size(); ci++) {
                            pay(1, 0);
                            if (proof.same(completed.get(ci), budget)) {
                                duplicate = true;
                                break;
                            }
                        }
                        if (duplicate) continue;
                        if (overlaps(mapped, accepted, view.frame.gap())) return prior;
                        if (accepted.size() >= 4096) throw new FaintQuarterRestInk.Refusal();
                        FaintQuarterRestInk.add(budget, accepted, mapped);
                        FaintQuarterRestInk.add(budget, completed, proof);
                    }
                }
                if (accepted.isEmpty()) return prior;
                pay(
                        16L + 4L * prior.rests().size() + accepted.size(),
                        256L + 32L * (prior.rests().size() + accepted.size()));
                var merged = new ArrayList<ScoreRestEvent>(prior.rests());
                pay(1, 0);
                for (int i = 0; i < accepted.size(); i++) {
                    pay(1, 0);
                    FaintQuarterRestInk.add(budget, merged, accepted.get(i));
                }
                pay(1, 128);
                return new Detection(merged, prior.dots());
            } catch (FaintQuarterRestInk.Refusal refusal) {
                abort();
                return prior;
            }
        }

        boolean eighthDarkMotif(FaintView view, int left, int right, int top, boolean[] narrow) {
            // Necessary literal motif already required by prove; this is not a shape owner.
            pay(2, 0); // Method entry and first loop header.
            for (int y = top; y + 1 < top + narrow.length; y++) {
                pay(1, 0);
                if (narrow[y - top] || narrow[y + 1 - top]) continue;
                pay(1, 0);
                for (int x = left; x < right; x++) {
                    pay(1, 0);
                    int at = y * width + x;
                    if ((view.raw[at] & 255) < 155
                            && (view.raw[at + 1] & 255) < 155
                            && (view.raw[at + width] & 255) < 155
                            && (view.raw[at + width + 1] & 255) < 155) return true;
                }
            }
            return false;
        }

        boolean eighthHeadRival(FaintView view, FaintEighthRestInk.Proof proof) {
            pay(2, 0); // Method entry and first loop header.
            for (int n = 0; n < view.notes.size(); n++) {
                pay(1, 0);
                var head = view.notes.get(n);
                if (head == null
                        || head.measureIndex() < 0
                        || head.measureIndex() >= view.measures.size()) return true;
                var region = view.measures.get(head.measureIndex());
                float x =
                        (region.left()
                                        + head.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                float y = head.pageY() * view.height;
                if (!Float.isFinite(x) || !Float.isFinite(y)) return true;
                if (x >= proof.l - view.frame.gap() * .3f
                        && x <= proof.r + view.frame.gap() * .3f
                        && y >= proof.t - view.frame.gap() * .5f
                        && y <= proof.b + view.frame.gap() * .5f) return true;
            }
            return false;
        }

        boolean overlaps(ScoreRestEvent rest, List<ScoreRestEvent> roster, float gap) {
            var region = measures.get(rest.measureIndex());
            for (int i = 0; i < roster.size(); i++) {
                pay(1, 0);
                var old = roster.get(i);
                if (old.measureIndex() < 0 || old.measureIndex() >= measures.size()) return true;
                if (old.measureIndex() != rest.measureIndex()
                        || old.staffIndex() != rest.staffIndex()
                        || old.staffCount() != rest.staffCount()) continue;
                if (old.kind() != ScoreRestEvent.Kind.LITERAL) return true;
                if (!Float.isFinite(old.positionInMeasure())
                        || !Float.isFinite(old.pageY())
                        || !Float.isFinite(old.pageHeight())) return true;
                if (Math.abs(old.positionInMeasure() - rest.positionInMeasure())
                                        * (region.right() - region.left())
                                        * width
                                < gap
                        && Math.abs(old.pageY() - rest.pageY()) * height
                                <= (old.pageHeight() + rest.pageHeight()) * .5f * height
                                        + gap * .5f) return true;
            }
            return false;
        }
    }

    private static final class FaintView {
        final byte[] raw;
        final int height, first;
        final List<MeasureRegion> measures;
        final List<ScoreNoteEvent> notes;
        final Staff frame, source;
        final float[] originBottoms;
        boolean opened;
        FaintQuarterRestInk.Scan scan;

        FaintView(
                byte[] raw,
                int height,
                List<MeasureRegion> measures,
                List<ScoreNoteEvent> notes,
                Staff frame,
                Staff source,
                int first,
                float[] originBottoms) {
            this.raw = raw;
            this.height = height;
            this.measures = measures;
            this.notes = notes;
            this.frame = frame;
            this.source = source;
            this.first = first;
            this.originBottoms = originBottoms;
        }
    }

    private record FaintPending(FaintView view, FaintQuarterRestFloodEvidence.Seed seed) {}

    private static final class EighthContours extends ArrayList<ScoreRestEvent> {
        final FaintEighthRestInk.Proof proof;
        final List<ScoreNoteEvent> notes;
        final List<MeasureRegion> regions;
        final java.util.Map<ScoreRestEvent, int[]> bounds;

        EighthContours(
                FaintEighthRestInk.Proof proof,
                List<ScoreNoteEvent> notes,
                List<MeasureRegion> regions,
                java.util.Map<ScoreRestEvent, int[]> bounds) {
            this.proof = proof;
            this.notes = notes;
            this.regions = regions;
            this.bounds = bounds;
        }
    }

    /** A lowered bulb can generate a compact false notehead while its tail crosses the last rule. */
    static ScoreRestEvent loweredLeadingEighth(
            byte[] gray, int width, int height, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, Staff staff, ScoreNoteEvent head, float headX) {
        int measure = head.measureIndex();
        MeasureRegion region = measures.get(measure);
        float[] frame = PrintedRestFrameEvidence.restFrame(staff, headX);
        float bottom = frame[0], gap = frame[1];
        float headY = head.pageY() * height;
        if (!Float.isFinite(bottom) || gap < 6 || gap > 64
                || headY < bottom - gap * .95f || headY > bottom - gap * .15f) return null;
        float span = (region.right() - region.left()) * width;
        float firstX = Float.POSITIVE_INFINITY, lastX = Float.POSITIVE_INFINITY;
        ScoreNoteEvent first = null, last = null;
        for (var note : notes) {
            if (note.measureIndex() != measure || note.staffIndex() != head.staffIndex()
                    || note.staffCount() != head.staffCount() || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.crossStaffBeam() || note.beamCount() != 1
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            float x = region.left() * width + note.positionInMeasure() * span;
            float y = note.pageY() * height;
            if (x - headX < gap * 1.7f || x - headX > gap * 5.8f
                    || y < headY + gap * .25f || y > headY + gap * 2.4f) continue;
            if (x < firstX) {
                last = first;
                lastX = firstX;
                first = note;
                firstX = x;
            } else if (x < lastX) {
                last = note;
                lastX = x;
            }
        }
        if (first == null || last == null || firstX - headX > gap * 3.2f
                || lastX - firstX < gap * 1.35f || lastX - firstX > gap * 3.2f
                || !PrintedTupletBeamOwner.connectedHeads(gray, width, height, firstX,
                        first.pageY() * height, lastX, last.pageY() * height, gap, -1)) return null;

        int scanLeft = Math.round(headX - gap * .8f), scanRight = Math.round(headX + gap * 1.2f);
        int top = Math.round(bottom - gap * 1.28f), end = Math.round(bottom + gap * 1.45f);
        int leftRule = Math.round(headX - gap * 1.9f), rightRule = Math.round(headX + gap * 1.9f);
        if (leftRule < 0 || rightRule >= width || top <= 0 || end >= height) return null;
        int[] ink = new int[end - top + 1];
        boolean[] rule = new boolean[ink.length];
        boolean[] ruleCore = new boolean[ink.length];
        boolean[] ruleFringe = new boolean[ink.length];
        int left = width, right = 0, minY = height, maxY = 0, ruleRows = 0;
        boolean bothRuleTails = false;
        for (int y = top; y <= end; y++) {
            int row = y * width;
            boolean nearBottomRule = Math.abs(y - bottom) <= gap * .24f;
            if (nearBottomRule || Math.abs(y - (bottom - gap)) <= gap * .24f) {
                int leftTail = restRuleTailInk(gray, row + leftRule, row + scanLeft);
                int rightTail = restRuleTailInk(gray, row + scanRight, row + rightRule + 1);
                ruleCore[y - top] = leftTail >= (scanLeft - leftRule) * .85f
                        && rightTail >= (rightRule - scanRight + 1) * .85f;
                ruleFringe[y - top] = leftTail >= (scanLeft - leftRule) * .18f
                        || rightTail >= (rightRule - scanRight + 1) * .18f;
                bothRuleTails |= nearBottomRule && ruleCore[y - top];
            }
        }
        for (int y = top; y <= end; y++) {
            int at = y - top;
            if (ruleCore[at] || ruleFringe[at] && at > 0 && at + 1 < rule.length
                    && (ruleCore[at - 1] || ruleCore[at + 1])) {
                rule[at] = true;
                if (Math.abs(y - bottom) <= gap * .24f) ruleRows++;
                continue;
            }
            int row = y * width;
            for (int x = scanLeft; x <= scanRight; x++) {
                if ((gray[row + x] & 255) >= 170) continue;
                if (x == scanLeft || x == scanRight || y == top || y == end) return null;
                ink[y - top]++;
                left = Math.min(left, x);
                right = Math.max(right, x);
                minY = Math.min(minY, y);
                maxY = y;
            }
        }
        if (!bothRuleTails || ruleRows > gap * .34f || minY > headY || maxY < bottom + gap * .75f
                || maxY > bottom + gap * 1.25f || maxY - minY < gap * 1.3f
                || maxY - minY > gap * 2.2f || right - left < gap * .85f
                || right - left > gap * 1.65f) return null;
        var lowered = new Staff(bottom - 2 * gap, bottom + 2 * gap, gap, staff.index(), staff.count());
        if (!FlaggedRestContourEvidence.completeFlaggedRestContour(gray, width, height, measures, notes, lowered, top, end,
                rule, left, right, minY, maxY, gap, true, false, false, true, true, false,
                ink, false, null)) return null;
        return new ScoreRestEvent(measure, head.positionInMeasure(), (minY + maxY) * .5f / height,
                (maxY - minY + 1f) / height, staff.index(), staff.count(), .5);
    }

    private static int restRuleTailInk(byte[] gray, int start, int end) {
        int count = 0;
        for (int at = start; at < end; at++)
            if ((gray[at] & 255) < 170) count++;
        return count;
    }

    /** A separated eighth rest above a simultaneous lower rest needs both printed dot and body. */
    static List<ScoreRestEvent> recoverAlignedDottedEighths(
            List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            List<Staff> staffs, byte[] labels, byte[] gray, byte[] source, int width, int height) {
        if (source == null || gray == null || source.length != gray.length
                || labels == null || labels.length != gray.length || gray.length != (long) width * height)
            return rests;
        List<ScoreRestEvent> recovered = new ArrayList<>();
        for (var lower : rests) {
            int m = lower.measureIndex();
            if (lower.staffCount() != 2 || lower.staffIndex() != 1 || lower.kind() != ScoreRestEvent.Kind.LITERAL
                    || lower.durationBeats() != .5 || m < 0 || m >= measures.size()) continue;
            var bar = measures.get(m);
            float span = (bar.right() - bar.left()) * width;
            float x = bar.left() * width + lower.positionInMeasure() * span;
            for (var staff : staffs) {
                if (staff.index() != 0 || staff.count() != 2 || staff.bottom() / height < bar.top()
                        || staff.top() / height >= bar.bottom()) continue;
                float gap = staff.gap();
                if (gap < 10 || gap > 24 || rests.stream().anyMatch(r -> r.measureIndex() == m
                        && r.staffCount() == 2 && r.staffIndex() == 0
                        && Math.abs(r.positionInMeasure() - lower.positionInMeasure()) * span < gap))
                    continue;
                if (rests.stream().noneMatch(r -> r.staffIndex() == 0 && r.staffCount() == 2
                        && r.kind() == ScoreRestEvent.Kind.LITERAL && r.durationBeats() == .75
                        && Math.abs(r.pageY() * height - (staff.top() + staff.bottom()) * .5f) <= gap * 2))
                    continue;
                var upperNotes = notes.stream().filter(n -> n.measureIndex() == m && n.staffIndex() == 0
                        && n.staffCount() == 2).toList();
                if (upperNotes.stream().anyMatch(note ->
                        Math.abs(note.positionInMeasure() - lower.positionInMeasure()) * span < gap)) continue;
                float first = Float.POSITIVE_INFINITY;
                for (var note : upperNotes)
                    if (note.positionInMeasure() > lower.positionInMeasure())
                        first = Math.min(first, note.positionInMeasure());
                float nextDistance = (first - lower.positionInMeasure()) * span;
                if (nextDistance < gap * 2 || nextDistance > gap * 6) continue;
                ScoreNoteEvent anchor = null;
                int owners = 0;
                for (var note : upperNotes) {
                    if (Math.abs(note.positionInMeasure() - first) * span > gap * .3) continue;
                    if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.beamCount() != 2
                            || note.tupletDivisor() != 1 || note.crossStaffBeam()
                            || (note.articulations() & NoteOrnament.GRACE) != 0) {
                        owners = 0;
                        break;
                    }
                    anchor = note;
                    owners++;
                }
                if (owners < 2 || anchor == null) continue;
                float hint = anchor.pageY() * height + anchor.staffStep() * gap * .5f;
                var a = localDottedEighth(labels, gray, width, height, measures, notes, m, x, hint, gap);
                if (a == null) continue;
                var b = source == gray ? a : localDottedEighth(labels, source, width, height, measures, notes, m, x, hint, gap);
                if (b != null && Math.abs(a.positionInMeasure() - b.positionInMeasure()) * span <= gap * .16
                        && Math.abs(a.pageY() - b.pageY()) * height <= gap * .16)
                    recovered.add(a);
            }
        }
        if (recovered.isEmpty()) return rests;
        recovered.addAll(rests);
        recovered.sort(java.util.Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return List.copyOf(recovered);
    }

    private static ScoreRestEvent localDottedEighth(
            byte[] labels, byte[] pixels, int width, int height, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, int measure, float x, float hint, float nominalGap) {
        var frame = PrintedDirectionStaff.printedRules(pixels, width, height, x, hint, nominalGap);
        if (frame == null || Math.abs(frame[0] - hint) > nominalGap * .5f) return null;
        float gap = frame[1], top = frame[0] - gap * 4;
        int scanTop = Math.max(0, Math.round(top + gap * .25f)),
                scanBottom = Math.min(height - 1, Math.round(frame[0] + gap * .3f));
        int first = Math.max(1, Math.round(x - gap * 1.15f)), last = Math.min(width - 2, Math.round(x + gap * 1.15f));
        int left = last, right = first;
        int bodyTop = Math.max(0, Math.round(top + gap * .8f));
        int bodyBottom = Math.min(height - 1, Math.round(top + gap * 3.4f));
        for (int column = first; column <= last; column++) {
            int ink = 0;
            for (int y = bodyTop; y <= bodyBottom; y++)
                if (labels[y * width + column] == OmrMeasurePostProcessor.STEM_OR_REST
                        && (pixels[y * width + column] & 255) < 175) ink++;
            if (ink >= 2) {
                left = Math.min(left, column);
                right = Math.max(right, column);
            }
        }
        if (right - left < gap * .65f || right - left > gap * 1.3f
                || left == first || right == last || Math.abs((left + right) * .5f - x) > gap * .45f)
            return null;
        // Bounds from classified dark body pixels exclude the staff rule and the separated dot.
        boolean[] lines = new boolean[scanBottom - scanTop + 1];
        for (int y = scanTop; y <= scanBottom; y++) {
            float offset = (y - top) / gap;
            lines[y - scanTop] = Math.abs(offset - Math.round(offset)) <= .16f;
        }
        int[] ink = new int[lines.length];
        int minY = scanBottom, maxY = scanTop;
        for (int y = scanTop; y <= scanBottom; y++) {
            for (int column = left; column <= right; column++) {
                if (labels[y * width + column] == OmrMeasurePostProcessor.STEM_OR_REST
                        && (pixels[y * width + column] & 255) < 175) ink[y - scanTop]++;
            }
            if (ink[y - scanTop] >= 2) {
                minY = Math.min(minY, y);
                maxY = Math.max(maxY, y);
            }
        }
        var staff = new Staff(top, frame[0], gap, 0, 2);
        if (maxY - minY < gap * 1.45f || maxY - minY > gap * 2.05f) return null;
        if (!FlaggedRestContourEvidence.completeFlaggedRestContour(pixels, width, height, measures, notes, staff,
                scanTop, scanBottom, lines, left, right, minY, maxY, gap,
                true, false, false, false, false, false, ink, false, null)) return null;
        var bar = measures.get(measure);
        var dots = PrintedRestDotEvidence.augmentationDots(pixels, width, height, staff, right, bar, notes, measure);
        if (dots.size() != 1 || dots.get(0).x() - right > gap * 1.25f) return null;
        float position = ((left + right) * .5f / width - bar.left()) / (bar.right() - bar.left());
        return new ScoreRestEvent(measure, position, (minY + maxY) * .5f / height, (maxY - minY + 1f) / height,
                0, 2, .75);
    }
}
