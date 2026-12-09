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
    private static final float HIGH_CLOSING_REST_LIFT = 2.25f;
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

    /** A terminal quarter rest can disappear where its shallow tail meets a sloping rule. */
    static List<ScoreRestEvent> recoverClosingQuarterRests(List<ScoreRestEvent> existing,
            List<ScoreNoteEvent> notes, List<MeasureRegion> bars, List<Staff> staffs,
            byte[] labels, byte[] prepared, byte[] original, int width, int height) {
        if (prepared == null || original == null || prepared == original || labels == null
                || prepared.length != (long) width * height || original.length != prepared.length
                || labels.length != prepared.length) return existing;
        var first = new ScoreNoteEvent[bars.size()];
        var last = new ScoreNoteEvent[bars.size()];
        var attacks = new int[bars.size()];
        var trailing = new ScoreRestEvent[bars.size()];
        for (var note : notes) {
            int m = note.measureIndex();
            if (m < 0 || m >= bars.size() || note.staffCount() != 1 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            attacks[m]++;
            if (first[m] == null || note.positionInMeasure() < first[m].positionInMeasure()) first[m] = note;
            if (last[m] == null || note.positionInMeasure() > last[m].positionInMeasure()) last[m] = note;
        }
        for (var rest : existing) {
            int m = rest.measureIndex();
            if (m >= 0 && m < bars.size() && rest.staffCount() == 1
                    && (trailing[m] == null || rest.positionInMeasure() > trailing[m].positionInMeasure()))
                trailing[m] = rest;
        }
        List<ScoreRestEvent> added = null;
        for (int m = 0; m < bars.size(); m++) {
            var tail = last[m];
            if (tail == null || tail.beamCount() != 0 || tail.augmentationDots() != 0
                    || tail.tupletDivisor() != 1 || tail.unbeamedDurationBeats() != 1) continue;
            var closing = trailing[m];
            float lastRest = closing == null ? 0 : closing.positionInMeasure();
            boolean terminal = attacks[m] >= 3 && tail.positionInMeasure() >= .50f
                    && tail.positionInMeasure() < .90f && tail.positionInMeasure() > lastRest;
            boolean beforeHalf = attacks[m] == 2 && closingQuarterBeforeHalf(existing, m, first[m], tail, closing);
            if (!terminal && !beforeHalf) continue;
            var bar = bars.get(m);
            float attackX = (bar.left() + tail.positionInMeasure() * (bar.right() - bar.left())) * width;
            for (var staff : staffs) {
                if (staff.count() != 1 || staff.index() != tail.staffIndex()) continue;
                float middle = (staff.top() + staff.bottom()) * .5f;
                if (middle < bar.top() * height || middle > bar.bottom() * height) continue;
                float endX = beforeHalf
                        ? (bar.left() + lastRest * (bar.right() - bar.left())) * width - staff.gap() * .30f
                        : bar.right() * width;
                var rest = terminalQuarterRest(labels, prepared, original, width, height,
                        staff, bar, m, attackX, endX, false);
                if (rest == null) continue;
                if (added == null) added = new ArrayList<>(existing);
                added.add(rest);
                break;
            }
        }
        return added == null ? existing : List.copyOf(added);
    }

    /** A closed cross-staff triplet can obscure a quarter rest opposite the last upper octave. */
    static List<ScoreRestEvent> recoverOpposedClosingQuarter(List<ScoreRestEvent> existing,
            List<ScoreNoteEvent> notes, List<MeasureRegion> bars, List<Staff> staffs,
            byte[] labels, byte[] prepared, byte[] original, int width, int height) {
        if (prepared == null || original == null || prepared == original || labels == null
                || prepared.length != (long) width * height || original.length != prepared.length
                || labels.length != prepared.length) return existing;
        var crossed = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : notes)
            if (note.staffCount() == 2 && note.crossStaffBeam() && note.beamCount() == 1
                    && note.tupletDivisor() == 3 && note.tupletNormalNotes() == 2)
                crossed.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>(6)).add(note);
        List<ScoreRestEvent> restored = null;
        for (var entry : crossed.entrySet()) {
            int m = entry.getKey();
            if (m < 1 || m >= bars.size() || !crossedOctaveColumns(entry.getValue())) continue;
            var bar = bars.get(m);
            var preceding = bars.get(m - 1);
            if (!WrittenThreeBeatSpans.sameRow(preceding, bar)) continue;
            float span = (bar.right() - bar.left()) * width;
            for (var staff : staffs) {
                float gap = staff.gap();
                if (staff.index() != 1 || staff.count() != 2 || gap < 12 || gap > 25
                        || span < gap * 10 || span > gap * 24
                        || (staff.top() + staff.bottom()) * .5f / height < bar.top()
                        || (staff.top() + staff.bottom()) * .5f / height > bar.bottom()) continue;
                float tolerance = gap * .65f / span;
                float x = terminalUpperOctave(notes, m, entry.getValue().get(5).positionInMeasure(), tolerance);
                if (!Float.isFinite(x)) continue;
                boolean occupied = false;
                ScoreRestEvent exemplar = null;
                for (var rest : existing) {
                    if (rest.staffIndex() != 1 || rest.staffCount() != 2) continue;
                    if (rest.measureIndex() == m && Math.abs(rest.positionInMeasure() - x) <= tolerance)
                        occupied = true;
                    if (rest.measureIndex() != m - 1 || rest.kind() != ScoreRestEvent.Kind.LITERAL
                            || rest.durationBeats() != 1 || rest.positionInMeasure() < .68f
                            || rest.positionInMeasure() > .88f) continue;
                    if (exemplar != null) {
                        occupied = true;
                        break;
                    }
                    exemplar = rest;
                }
                if (occupied || exemplar == null) continue;
                float sourceX = (preceding.left() + exemplar.positionInMeasure()
                        * (preceding.right() - preceding.left())) * width;
                float target = bar.left() * width + x * span;
                var matched = opposedQuarterInk(labels, prepared, original, width, height,
                        sourceX, exemplar.pageY() * height, target, staff);
                if (matched == null) continue;
                if (restored == null) restored = new ArrayList<>(existing);
                restored.add(new ScoreRestEvent(m, (matched[0] - bar.left() * width) / span,
                        matched[1] / height, matched[2] / height, 1, 2, 1));
                break;
            }
        }
        if (restored == null) return existing;
        restored.sort(java.util.Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure).thenComparingInt(ScoreRestEvent::staffIndex));
        return List.copyOf(restored);
    }

    private static boolean crossedOctaveColumns(List<ScoreNoteEvent> group) {
        if (group.size() != 6) return false;
        group.sort(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
        for (int i = 0; i < 6; i += 2) {
            var a = group.get(i);
            var b = group.get(i + 1);
            int staff = i == 2 ? 0 : 1;
            int stem = i == 2 ? -1 : 1;
            if (a.staffIndex() != staff || b.staffIndex() != staff || a.stemDirection() != stem
                    || b.stemDirection() != stem || Math.abs(a.staffStep() - b.staffStep()) != 7
                    || b.positionInMeasure() - a.positionInMeasure() > .018f
                    || i > 0 && a.positionInMeasure() - group.get(i - 1).positionInMeasure() < .08f)
                return false;
        }
        return true;
    }

    /** The last two written notes form a bare octave on the upper staff. */
    private static float terminalUpperOctave(List<ScoreNoteEvent> notes, int measure, float previous,
            float tolerance) {
        ScoreNoteEvent first = null;
        ScoreNoteEvent second = null;
        for (var note : notes) {
            if (note.measureIndex() != measure || note.positionInMeasure() < previous + .055f) continue;
            if (note.staffIndex() != 0 || note.staffCount() != 2 || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.beamCount() != 0 || note.unbeamedDurationBeats() != 1 || note.augmentationDots() != 0
                    || note.crossStaffBeam() || note.tupletDivisor() != 1 || note.tiedFromPrevious()
                    || (note.articulations() & NoteOrnament.GRACE) != 0 || second != null) return Float.NaN;
            if (first == null) first = note;
            else second = note;
        }
        if (second == null || Math.abs(first.staffStep() - second.staffStep()) != 7
                || Math.abs(first.positionInMeasure() - second.positionInMeasure()) > tolerance) return Float.NaN;
        float x = (first.positionInMeasure() + second.positionInMeasure()) * .5f;
        return x >= .72f && x <= .86f ? x : Float.NaN;
    }

    /** Compare phase-aligned source ink, omitting the printed staff lines in each plane. */
    private static float[] opposedQuarterInk(byte[] labels, byte[] gray, byte[] raw, int width, int height,
            float sourceX, float sourceY, float targetX, Staff staff) {
        var source = PrintedRestFrameEvidence.restFrame(staff, sourceX);
        var target = PrintedRestFrameEvidence.restFrame(staff, targetX);
        float gap = target[1];
        if (Math.abs(source[1] - gap) > gap * .10f) return null;
        var pa = PrintedDirectionStaff.printedRules(gray, width, height, sourceX, source[0], source[1]);
        var pb = PrintedDirectionStaff.printedRules(gray, width, height, targetX, target[0], gap);
        var ra = PrintedDirectionStaff.printedRules(raw, width, height, sourceX, source[0], source[1]);
        var rb = PrintedDirectionStaff.printedRules(raw, width, height, targetX, target[0], gap);
        if (pa == null || pb == null || ra == null || rb == null
                || Math.abs(pa[0] - ra[0]) > gap * .15f || Math.abs(pb[0] - rb[0]) > gap * .15f
                || Math.abs(pa[1] - ra[1]) > gap * .08f || Math.abs(pb[1] - rb[1]) > gap * .08f
                || Math.abs(pa[0] - pa[1] * 2.35f - sourceY) > gap * .48f) return null;
        int shift = Math.round(gap * .28f);
        float best = .83f, found = Float.NaN;
        for (int dx = -shift; dx <= shift; dx++) {
            int x = Math.round(targetX) + dx;
            float prepared = opposedQuarterMatch(labels, gray, width, height, Math.round(sourceX), pa, x, pb, gap);
            if (prepared < best) continue;
            float original = opposedQuarterMatch(labels, raw, width, height, Math.round(sourceX), ra, x, rb, gap);
            float joint = Math.min(prepared, original);
            if (joint < best) continue;
            best = joint;
            found = x;
        }
        return Float.isFinite(found) ? new float[]{found, pb[0] - pb[1] * 2.35f, gap * 2.60f} : null;
    }

    private static float opposedQuarterMatch(byte[] labels, byte[] ink, int width, int height,
            int source, float[] sourceFrame, int target, float[] targetFrame, float gap) {
        int reach = Math.round(gap * .65f);
        if (Math.min(source, target) < reach || Math.max(source, target) + reach >= width) return 0;
        int original = 0, repeated = 0, common = 0, labeled = 0;
        int upper = 0, lower = 0;
        for (int y = 0; y < 58; y++) {
            float phase = .52f + y * (2.70f / 57);
            if (Math.abs(phase - Math.round(phase)) < .18f) continue;
            int a = Math.round(sourceFrame[0] - (4 - phase) * sourceFrame[1]);
            int b = Math.round(targetFrame[0] - (4 - phase) * targetFrame[1]);
            if (Math.min(a, b) < 0 || Math.max(a, b) >= height) return 0;
            for (int dx = -reach; dx <= reach; dx++) {
                int sourcePixel = a * width + source + dx, targetPixel = b * width + target + dx;
                boolean seen = (ink[sourcePixel] & 255) < 161;
                boolean found = (ink[targetPixel] & 255) < 161;
                if (seen) original++;
                if (found) repeated++;
                if (seen && found) {
                    common++;
                    if (phase < 1.8f) upper++;
                    if (phase > 2.2f) lower++;
                    if (labels[targetPixel] == OmrMeasurePostProcessor.STEM_OR_REST) labeled++;
                }
            }
        }
        if (Math.min(original, repeated) < gap * gap * .36f || Math.min(upper, lower) < gap * 2.6f
                || labeled < gap * gap * .055f) return 0;
        return 2f * common / (original + repeated);
    }

    /** Adjacent quarter rests can look like separated bulbs where they cross dark local rules. */
    record ClosingQuarterPairs(List<ScoreRestEvent> rests, List<ScoreNoteEvent> crossedAttacks) {}

    static ClosingQuarterPairs recoverClosingQuarterRestPair(
            List<ScoreRestEvent> existing, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<Staff> staffs, byte[] labels, byte[] prepared, byte[] original, int width, int height,
            List<ScoreNoteEvent> crossedWitnesses) {
        if (prepared == null || original == null || prepared == original || labels == null
                || prepared.length != (long) width * height || original.length != prepared.length
                || labels.length != prepared.length) return new ClosingQuarterPairs(existing, List.of());
        var first = new ScoreNoteEvent[bars.size()];
        var count = new int[bars.size()];
        for (var note : notes) {
            int m = note.measureIndex();
            if (m < 0 || m >= bars.size() || note.staffCount() != 2 || note.staffIndex() != 1
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED) continue;
            var attack = first[m];
            if (note.beamCount() != 0 || note.unbeamedDurationBeats() != 1
                    || note.augmentationDots() != 0 || note.tupletDivisor() != 1
                    || note.crossStaffBeam() || (note.articulations() & NoteOrnament.GRACE) != 0
                    || attack != null && Math.abs(note.positionInMeasure() - attack.positionInMeasure()) > .014f) {
                count[m] = -1;
                continue;
            }
            if (count[m] < 0) continue;
            if (attack == null) first[m] = note;
            count[m]++;
        }
        List<ScoreRestEvent> result = null;
        var crossedAttacks = new ArrayList<ScoreNoteEvent>();
        for (int m = 0; m < bars.size(); m++) {
            var head = first[m];
            boolean crossed = false;
            if (count[m] == 0) {
                for (var witness : crossedWitnesses) {
                    if (witness.measureIndex() != m) continue;
                    if (head != null) {
                        head = null;
                        break;
                    }
                    head = witness;
                }
                crossed = head != null;
            }
            if (!crossed && (count[m] < 2 || count[m] > 4)) continue;
            if (head == null || head.positionInMeasure() > .22f) continue;
            var bar = bars.get(m);
            for (var staff : staffs) {
                if (staff.index() != 1 || staff.count() != 2
                        || staff.bottom() < bar.top() * height || staff.top() > bar.bottom() * height) continue;
                var pair = pairedQuarterBodies(labels, prepared, original, width, height, bar, m, staff, head, crossed);
                if (pair.size() != 2) continue;
                float tolerance = staff.gap() / ((bar.right() - bar.left()) * width);
                List<ScoreRestEvent> aliases = new ArrayList<>();
                boolean occupied = false;
                for (var old : existing) {
                    if (old.measureIndex() != m || old.staffIndex() != 1 || old.staffCount() != 2) continue;
                    if (old.kind() != ScoreRestEvent.Kind.LITERAL || old.durationBeats() > 1
                            || pair.stream().noneMatch(rest ->
                                    Math.abs(rest.positionInMeasure() - old.positionInMeasure()) < tolerance)) {
                        occupied = true;
                        break;
                    }
                    aliases.add(old);
                }
                if (occupied) continue;
                if (result == null) result = new ArrayList<>(existing);
                result.removeAll(aliases);
                result.addAll(pair);
                if (crossed) crossedAttacks.add(head);
                break;
            }
        }
        return new ClosingQuarterPairs(result == null ? existing : List.copyOf(result), crossedAttacks);
    }

    private static List<ScoreRestEvent> pairedQuarterBodies(byte[] labels, byte[] prepared, byte[] original,
            int width, int height, MeasureRegion bar, int measure, Staff staff, ScoreNoteEvent attack,
            boolean crossed) {
        float barWidth = (bar.right() - bar.left()) * width, gap = staff.gap();
        if (gap < 10 || gap > 25 || barWidth < gap * 10 || barWidth > gap * 34) return List.of();
        int left = Math.round(bar.left() * width + attack.positionInMeasure() * barWidth + gap * 2.6f);
        int right = Math.round(bar.right() * width - gap * .75f);
        float[] track = PrintedRestFrameEvidence.restFrame(staff, (left + right) * .5f);
        int top = Math.round(track[0] - track[1] * 4.55f);
        int bottom = Math.round(track[0] + track[1] * .65f);
        if (left < 0 || right >= width || right - left < gap * 5
                || top < 0 || bottom >= height || bottom <= top) return List.of();
        int[] first = new int[right - left + 1], last = new int[first.length];
        int[] count = new int[first.length];
        java.util.Arrays.fill(first, height);
        for (int y = top; y <= bottom; y++) {
            for (int x = left; x <= right; x++) {
                int pixel = y * width + x, col = x - left;
                if (labels[pixel] != OmrMeasurePostProcessor.STEM_OR_REST
                        || (prepared[pixel] & 255) >= 185) continue;
                first[col] = Math.min(first[col], y);
                last[col] = y;
                count[col]++;
            }
        }
        var rests = new ArrayList<ScoreRestEvent>(2);
        for (int col = 0; col < count.length; ) {
            if (count[col] < 2) {
                col++;
                continue;
            }
            int start = col, end = col, y0 = height, y1 = -1, area = 0;
            for (; col < count.length && col - end <= 2; col++) {
                if (count[col] < 2) continue;
                end = col;
                y0 = Math.min(y0, first[col]);
                y1 = Math.max(y1, last[col]);
                area += count[col];
            }
            int w = end - start + 1, h = y1 - y0 + 1;
            if (start == 0 || end == count.length - 1 || w < gap * .72f || w > gap * 1.42f
                    || h < gap * 2.5f || h > gap * 3.35f || area < w * h * .30f) continue;
            int x0 = left + start, x1 = left + end;
            float center = (x0 + x1) * .5f;
            var phase = PrintedRestFrameEvidence.restFrame(staff, center);
            var a = PrintedDirectionStaff.printedRules(prepared, width, height, center, y0 + gap * 3.85f, gap);
            var b = PrintedDirectionStaff.printedRules(original, width, height, center, y0 + gap * 3.85f, gap);
            if (a == null || b == null || Math.abs(a[0] - phase[0]) > gap * 1.15f
                    || Math.abs(a[0] - b[0]) > gap * .16f || Math.abs(a[1] - b[1]) > gap * .10f
                    || !closingQuarterContour(prepared, width, x0, x1, y0, y1, a, crossed)
                    || !closingQuarterContour(original, width, x0, x1, y0, y1, b, crossed)) continue;
            float position = (center - bar.left() * width) / barWidth;
            if (rests.size() == 2 || !rests.isEmpty()
                    && position - rests.get(0).positionInMeasure() < gap * 2.5f / barWidth) return List.of();
            rests.add(new ScoreRestEvent(measure, position, (y0 + y1) * .5f / height,
                    h / (float) height, staff.index(), staff.count(), 1));
        }
        return rests;
    }

    private static boolean closingQuarterContour(byte[] image, int width, int left, int right,
            int first, int last, float[] phase, boolean crossed) {
        return ruleCrossingQuarter(image, width, left, right, first, last, phase)
                || crossed && phasedClosingQuarter(image, width, left, right, first, last, phase);
    }

    /** The complete zigzag opens twice and finishes with a narrow hook on the left. */
    private static boolean ruleCrossingQuarter(byte[] image, int width, int left, int right,
            int first, int last, float[] phase) {
        float gap = phase[1], top = phase[0] - 4 * gap;
        int h = last - first + 1;
        if (first < top - .18f * gap || first > top + .60f * gap
                || last < phase[0] - 1.35f * gap || last > phase[0] - .55f * gap) return false;
        int edge = Math.round(gap * .22f);
        int l = left - edge, r = right + edge;
        if (l - edge * 3 < 0 || r + edge * 3 >= width) return false;
        int[] count = new int[5], widest = new int[5];
        double[] centers = new double[5];
        double upperShoulder = Double.NEGATIVE_INFINITY;
        double lowerShoulder = 0;
        int shoulderRows = 0;
        for (int y = first; y <= last; y++) {
            float rule = top + Math.round((y - top) / gap) * gap;
            if (Math.abs(y - rule) < gap * .16f) continue;
            double fraction = (y - first) / (double) h;
            int band = fraction < .17 ? 0 : fraction < .39 ? 1 : fraction < .59 ? 2 : fraction < .82 ? 3 : 4;
            if (fraction >= .94) continue;
            int row = y * width;
            int flank = 0;
            for (int i = 0; i < edge; i++)
                flank += (image[row + l - edge * 2 - i] & 255) + (image[row + r + edge * 2 + i] & 255);
            int limit = Math.min(177, flank / (2 * edge) - 32);
            int sum = 0, ink = 0;
            for (int x = l; x <= r; x++)
                if ((image[row + x] & 255) < limit) {
                    ink++;
                    sum += x - l;
                }
            if (ink < 3) continue;
            widest[band] = Math.max(widest[band], ink);
            double center = (double) sum / ink;
            centers[band] += center;
            if (band == 1 && ink >= gap * .60f) upperShoulder = Math.max(upperShoulder, center);
            if (band == 3 && ink >= gap * .84f) {
                lowerShoulder += center;
                shoulderRows++;
            }
            count[band]++;
        }
        for (int band = 0; band < count.length; band++) {
            if (count[band] < 2) return false;
            centers[band] /= count[band];
        }
        return shoulderRows >= 2 && widest[0] <= gap * .69f && widest[1] >= gap * .63f
                && widest[1] > widest[0] + gap * .12f && widest[2] <= gap * .67f
                && widest[3] >= gap * .86f && widest[4] <= gap * .69f
                && upperShoulder > centers[2] + gap * .08f && lowerShoulder / shoulderRows > centers[4] + gap * .17f;
    }


    /** Follow the two zigzag turns across the independently aligned rules. */
    private static boolean phasedClosingQuarter(byte[] image, int width, int left, int right,
            int first, int last, float[] phase) {
        float gap = phase[1], top = phase[0] - 4 * gap;
        if (first < top - .2f * gap || first > top + .72f * gap
                || last < phase[0] - 1.3f * gap || last > phase[0] - .55f * gap) return false;
        int edge = Math.round(gap * .21f), l = left - edge, r = right + edge;
        var bands = new float[][] {{.18f,.53f}, {.58f,.90f}, {1.15f,1.46f},
                {1.61f,1.84f}, {2.15f,2.57f}, {2.60f,2.90f}};
        double[] center = new double[bands.length];
        int[] hits = new int[bands.length], largest = new int[bands.length];
        if (l - edge * 3 < 0 || r + edge * 3 >= width) return false;
        for (int i = 0; i < bands.length; i++) {
            int from = Math.round(top + gap * bands[i][0]), to = Math.round(top + gap * bands[i][1]);
            if (from < 0 || to >= image.length / width) return false;
            for (int y = from; y <= to; y++) {
                if (Math.abs((y - top) / gap - Math.round((y - top) / gap)) < .15f) continue;
                int at = y * width, paper = 0;
                for (int x = 0; x < edge; x++)
                    paper += (image[at + l - edge * 2 - x] & 255) + (image[at + r + edge * 2 + x] & 255);
                int cutoff = Math.min(177, paper / (edge * 2) - 32);
                int size = 0, sum = 0;
                for (int x = l; x <= r; x++) {
                    if ((image[at + x] & 255) >= cutoff) continue;
                    size++;
                    sum += x - l;
                }
                if (size < 3 || i == 5 && size > gap * .68f) continue;
                largest[i] = Math.max(largest[i], size);
                center[i] += (double) sum / size;
                hits[i]++;
            }
            if (hits[i] < (i == 0 ? 4 : 2)) return false;
            center[i] /= hits[i];
        }
        return largest[0] <= gap * .64f && largest[2] >= gap * .62f && largest[3] <= gap * .74f
                && largest[4] >= gap * .86f && center[1] - center[0] > gap * .065f
                && center[1] - center[2] > gap * .11f && center[4] - center[5] > gap * .15f;
    }


    record UpperChordRest(List<ScoreNoteEvent> chord, ScoreRestEvent rest, int x, int first, int last, float gap) {}

    /** A raised quarter rest can share its column with a low, separately stemmed accompaniment. */
    static List<UpperChordRest> recoverUpperChordRests(
            List<ScoreRestEvent> existing, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<Staff> staffs, byte[] labels, byte[] prepared, byte[] raw, int width, int height) {
        if (prepared == null || raw == null || prepared == raw || labels == null
                || prepared.length != (long) width * height || raw.length != prepared.length
                || labels.length != prepared.length) return List.of();
        var result = new ArrayList<UpperChordRest>();
        for (int m = 0; m < bars.size(); m++) {
            var bar = bars.get(m);
            int measure = m;
            if (existing.stream().anyMatch(rest -> rest.measureIndex() == measure
                    && rest.staffIndex() == 0 && rest.staffCount() == 2)) continue;
            for (var staff : staffs) {
                float centerY = (staff.top() + staff.bottom()) * .5f, gap = staff.gap();
                if (staff.count() != 2 || staff.index() != 0 || gap < 12 || gap > 24
                        || centerY < bar.top() * height || centerY > bar.bottom() * height) continue;
                float bw = (bar.right() - bar.left()) * width;
                var melody = new ArrayList<ScoreNoteEvent>();
                for (var note : notes) {
                    if (note.measureIndex() != m || note.staffIndex() != 0 || note.staffCount() != 2
                            || note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()
                            || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
                    float x = bar.left() * width + note.positionInMeasure() * bw;
                    float[] phase = PrintedRestFrameEvidence.restFrame(staff, x);
                    if (note.pageY() * height < phase[0] - phase[1] * 1.2f) melody.add(note);
                }
                var chord = terminalUpperQuarterChord(melody, gap / bw);
                if (chord.isEmpty()) continue;
                float x = bar.left() * width + chord.get(0).positionInMeasure() * bw;
                var rest = raisedChordBody(chord, labels, prepared, raw, width, height, bar, m, staff, x);
                if (rest != null) {
                    result.add(rest);
                    break;
                }
            }
        }
        return result;
    }

    private static List<ScoreNoteEvent> terminalUpperQuarterChord(List<ScoreNoteEvent> notes, float gap) {
        for (var attack : notes) {
            if (attack.beamCount() != 0 || attack.unbeamedDurationBeats() != 1 || attack.augmentationDots() != 0
                    || attack.tupletDivisor() != 1 || attack.positionInMeasure() < .32f
                    || attack.positionInMeasure() > .64f) continue;
            var chord = new ArrayList<ScoreNoteEvent>();
            int dotted = 0, shortHeads = 0;
            for (var note : notes) {
                float delta = attack.positionInMeasure() - note.positionInMeasure();
                if (Math.abs(delta) < gap * .25f && note.beamCount() == 0
                        && note.unbeamedDurationBeats() == 1 && note.augmentationDots() == 0
                        && note.tupletDivisor() == 1) chord.add(note);
                if (delta > gap && note.beamCount() == 1 && note.augmentationDots() == 1) dotted++;
                if (delta > gap * .55f && note.beamCount() == 2 && note.augmentationDots() == 0) shortHeads++;
            }
            if (chord.size() == 2 && dotted >= 2 && shortHeads >= 1) return chord;
        }
        return List.of();
    }

    private static UpperChordRest raisedChordBody(List<ScoreNoteEvent> chord, byte[] labels,
            byte[] prepared, byte[] raw, int width, int height, MeasureRegion bar, int measure,
            Staff staff, float attack) {
        float[] hint = PrintedRestFrameEvidence.restFrame(staff, attack);
        float gap = hint[1], top = hint[0] - 4 * gap;
        int left = Math.round(attack + gap * 2.0f);
        int right = Math.round(Math.min(attack + gap * 6.5f, bar.right() * width - gap * .7f));
        int from = Math.round(top - gap * 1.35f), through = Math.round(top + gap * 2.32f);
        if (left < 0 || right >= width || right - left < gap || from < 0 || through >= height) return null;
        int l = right, r = left, count = 0;
        for (int y = from; y <= through; y++) {
            int row = y * width;
            for (int x = left; x <= right; x++) {
                if (labels[row + x] != OmrMeasurePostProcessor.STEM_OR_REST
                        || (prepared[row + x] & 255) >= 185) continue;
                l = Math.min(l, x);
                r = Math.max(r, x);
                count++;
            }
        }
        if (l <= left || r >= right || r - l < gap * .32f || r - l > gap * 1.25f || count < gap * 3) return null;
        int x = Math.round((l + r) * .5f);
        var local = PrintedRestFrameEvidence.restFrame(staff, x);
        var phase = PrintedDirectionStaff.printedRules(prepared, width, height, x, local[0], local[1]);
        if (phase == null || !raisedRestRawRails(raw, width, height, x, phase)
                || !raisedChordContour(prepared, width, height, x, phase)
                || !raisedChordContour(raw, width, height, x, phase)) return null;
        float fittedGap = phase[1], fittedTop = phase[0] - 4 * fittedGap;
        int first = Math.round(fittedTop - fittedGap * .96f), last = Math.round(fittedTop + fittedGap * 2.12f);
        double position = (x / (float) width - bar.left()) / (bar.right() - bar.left());
        var rest = new ScoreRestEvent(measure, (float) position, (first + last) * .5f / height,
                (last - first + 1f) / height, 0, 2, 1);
        return new UpperChordRest(chord, rest, x, first, last, fittedGap);
    }

    private static boolean raisedRestRawRails(byte[] raw, int width, int height, int x, float[] phase) {
        float gap = phase[1];
        int near = Math.round(gap * 1.2f), far = Math.round(gap * 2.2f);
        if (x - far < 0 || x + far >= width) return false;
        int supported = 0;
        for (int line = 0; line < 3; line++) {
            int y = Math.round(phase[0] - (4 - line) * gap);
            int space = Math.round(gap * .40f), radius = Math.round(gap * .20f);
            if (y - space < 0 || y + space >= height) return false;
            int left = raisedRestRuleRow(raw, width, x - far, x - near, y, space, radius);
            int right = raisedRestRuleRow(raw, width, x + near, x + far, y, space, radius);
            if (left >= 0 && right >= 0 && Math.abs(left - right) <= gap * .22f) supported++;
        }
        return supported == 3;
    }

    private static int raisedRestRuleRow(byte[] image, int width, int left, int right,
            int guess, int space, int radius) {
        int paper = Math.min(restMean(image, width, left, right, guess - space),
                restMean(image, width, left, right, guess + space));
        int best = paper - 17, selected = -1;
        for (int y = guess - radius; y <= guess + radius; y++) {
            int value = restMean(image, width, left, right, y);
            if (value < best) {
                best = value;
                selected = y;
            }
        }
        return selected;
    }

    private static int restMean(byte[] gray, int width, int left, int right, int y) {
        int sum = 0, row = y * width;
        for (int x = left; x <= right; x++) sum += gray[row + x] & 255;
        return sum / (right - left + 1);
    }

    private static boolean raisedChordContour(byte[] gray, int width, int height, int x, float[] phase) {
        float gap = phase[1], top = phase[0] - gap * 4;
        int half = Math.round(gap * .73f), near = Math.round(gap * 1.12f), far = Math.round(gap * 1.58f);
        if (x - far < 0 || x + far >= width) return false;
        var bands = new float[][] {{-.91f,-.64f}, {-.53f,-.24f}, {.17f,.58f},
                {.65f,.87f}, {1.19f,1.53f}, {1.67f,1.89f}};
        double[] centers = new double[bands.length];
        int[] widest = new int[bands.length];
        for (int i = 0; i < bands.length; i++) {
            int from = Math.round(top + gap * bands[i][0]), to = Math.round(top + gap * bands[i][1]);
            if (from < 0 || to >= height) return false;
            int hits = 0;
            for (int y = from; y <= to; y++) {
                float phaseY = (y - top) / gap;
                if (phaseY >= 0 && Math.abs(phaseY - Math.round(phaseY)) < .12f) continue;
                int paper = Math.min(restMean(gray, width, x - far, x - near, y),
                        restMean(gray, width, x + near, x + far, y));
                int cutoff = Math.min(179, paper - 28), row = y * width;
                int count = 0, sum = 0;
                for (int dx = -half; dx <= half; dx++)
                    if ((gray[row + x + dx] & 255) < cutoff) {
                        sum += dx;
                        count++;
                    }
                if (count < 3 || count > gap * 1.3f) continue;
                widest[i] = Math.max(widest[i], count);
                centers[i] += (double) sum / count;
                hits++;
            }
            if (hits < 2) return false;
            centers[i] /= hits;
        }
        return widest[0] < gap * .55f && widest[2] >= gap * .70f && widest[4] >= gap * .82f
                && widest[3] + gap * .12f <= widest[2] && widest[3] + gap * .12f <= widest[4]
                && centers[1] - centers[0] >= gap * .09f && centers[1] - centers[2] >= gap * .10f
                && centers[4] - centers[5] >= gap * .11f;
    }


    record RaisedClosingQuarter(ScoreNoteEvent attack, ScoreRestEvent rest) {}

    /** A displaced upper-voice rest can start entirely above its staff. */
    static List<RaisedClosingQuarter> recoverRaisedClosingQuarterRests(
            List<ScoreRestEvent> existing, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<Staff> staffs, byte[] labels, byte[] prepared, byte[] original, int width, int height) {
        if (prepared == null || original == null || prepared == original || labels == null
                || prepared.length != (long) width * height || original.length != prepared.length
                || labels.length != prepared.length) return List.of();
        var upper = new ScoreNoteEvent[bars.size()][3];
        int[] count = new int[bars.size()];
        for (var note : notes) {
            int m = note.measureIndex();
            if (m < 0 || m >= bars.size() || note.staffCount() != 2 || note.staffIndex() != 0
                    || note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            var bar = bars.get(m);
            float y = note.pageY() * height;
            boolean melodyBand = false;
            for (var staff : staffs) {
                if (staff.count() != 2 || staff.index() != 0) continue;
                float mid = (staff.top() + staff.bottom()) * .5f;
                if (mid < bar.top() * height || mid > bar.bottom() * height) continue;
                float x = (bar.left() + note.positionInMeasure() * (bar.right() - bar.left())) * width;
                var frame = PrintedRestFrameEvidence.restFrame(staff, x);
                float middle = frame[0] - frame[1] * 2;
                if (y >= middle - frame[1] * 1.75f && y <= middle + frame[1] * .55f) {
                    melodyBand = true;
                    break;
                }
            }
            if (!melodyBand) continue;
            if (count[m] < 3) upper[m][count[m]] = note;
            count[m]++;
        }
        List<RaisedClosingQuarter> added = new ArrayList<>();
        for (int m = 0; m < bars.size(); m++) {
            if (count[m] != 3) continue;
            java.util.Arrays.sort(upper[m], java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            var first = upper[m][0];
            var shortNote = upper[m][1];
            var quarter = upper[m][2];
            if (first.beamCount() != 1 || first.augmentationDots() < 1 || shortNote.beamCount() != 2
                    || shortNote.augmentationDots() != 0 || quarter.beamCount() != 0
                    || quarter.unbeamedDurationBeats() != 1 || quarter.augmentationDots() != 0
                    || quarter.positionInMeasure() < .35f
                    || quarter.positionInMeasure() > .65f || first.positionInMeasure() >= shortNote.positionInMeasure()
                    || shortNote.positionInMeasure() >= quarter.positionInMeasure()
                    || first.crossStaffBeam() || shortNote.crossStaffBeam() || quarter.crossStaffBeam()
                    || first.tupletDivisor() != 1 || shortNote.tupletDivisor() != 1
                    || quarter.tupletDivisor() != 1) continue;
            boolean alreadyOwned = false;
            for (var rest : existing)
                if (rest.measureIndex() == m && rest.staffCount() == 2 && rest.staffIndex() == 0
                        && rest.positionInMeasure() > quarter.positionInMeasure()) {
                    alreadyOwned = true;
                    break;
                }
            if (alreadyOwned) continue;
            var bar = bars.get(m);
            float attack = (bar.left() + quarter.positionInMeasure() * (bar.right() - bar.left())) * width;
            for (var staff : staffs) {
                if (staff.count() != 2 || staff.index() != 0) continue;
                float middle = (staff.top() + staff.bottom()) * .5f;
                if (middle < bar.top() * height || middle > bar.bottom() * height) continue;
                var rest = terminalQuarterRest(labels, prepared, original, width, height,
                        staff, bar, m, attack, bar.right() * width, true);
                if (rest == null) continue;
                added.add(new RaisedClosingQuarter(quarter, rest));
                break;
            }
        }
        recoverHighClosingQuarterRests(added, existing, notes, bars, staffs, labels,
                prepared, original, width, height);
        return added;
    }

    /** The rest of a high melody may be raised above the rules by more than one staff space. */
    private static void recoverHighClosingQuarterRests(List<RaisedClosingQuarter> added,
            List<ScoreRestEvent> existing, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<Staff> staffs, byte[] labels, byte[] prepared, byte[] original, int width, int height) {
        var upper = new ArrayList<List<ScoreNoteEvent>>(bars.size());
        for (int m = 0; m < bars.size(); m++) upper.add(new ArrayList<>(4));
        for (var note : notes) {
            int m = note.measureIndex();
            if (m >= 0 && m < bars.size() && note.staffCount() == 2
                    && note.staffIndex() == 0 && note.staffStep() >= 8) upper.get(m).add(note);
        }
        for (int m = 0; m < bars.size(); m++) {
            var lane = upper.get(m);
            if (lane.size() != 4) continue;
            lane.sort(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            var tail = highClosingQuarterOwner(lane);
            if (tail == null) continue;
            int measure = m;
            if (existing.stream().anyMatch(rest -> rest.measureIndex() == measure && rest.staffIndex() == 0
                            && rest.staffCount() == 2)
                    || added.stream().anyMatch(rest -> rest.attack().measureIndex() == measure)) continue;
            var bar = bars.get(m);
            float x = (bar.left() + tail.positionInMeasure() * (bar.right() - bar.left())) * width;
            for (var staff : staffs) {
                float middle = (staff.top() + staff.bottom()) * .5f;
                if (staff.count() != 2 || staff.index() != 0 || middle < bar.top() * height
                        || middle > bar.bottom() * height) continue;
                var frame = PrintedRestFrameEvidence.restFrame(staff, x);
                float gap = frame[1], top = frame[0] - 4 * gap;
                if (tail.pageY() * height < top - gap || tail.pageY() * height > top + .35f * gap
                        || lane.subList(0,3).stream().anyMatch(note -> note.pageY() * height > top)) continue;
                float left = bar.left() * width, span = (bar.right() - bar.left()) * width;
                if (span < gap * 12 || span > gap * 27) continue;
                int from = Math.round(Math.max(x + 1.6f * gap, left + .62f * span));
                int to = Math.round(left + .91f * span);
                var rest = terminalQuarterRestWindow(labels, prepared, original, width, height, staff,
                        bar, m, frame, from, to, HIGH_CLOSING_REST_LIFT);
                if (rest == null) continue;
                added.add(new RaisedClosingQuarter(tail, rest));
                break;
            }
        }
    }

    private static ScoreNoteEvent highClosingQuarterOwner(List<ScoreNoteEvent> lane) {
        if (lane.get(0).positionInMeasure() > .20f) return null;
        for (int i = 0; i < 4; i++) {
            var note = lane.get(i);
            int beams = i == 3 ? 0 : i == 0 ? 1 : 2;
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.beamCount() != beams
                    || note.unbeamedDurationBeats() != (i == 3 ? 1 : 0)
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0 || note.crossStaffBeam()
                    || note.leadingRestBeats() != 0 || note.followingRestBeats() != 0
                    || note.stemDirection() < 0 || (note.articulations() & NoteOrnament.GRACE) != 0
                    || i > 0 && note.positionInMeasure() - lane.get(i - 1).positionInMeasure() < .025f) return null;
        }
        var tail = lane.get(3);
        return tail.positionInMeasure() >= .34f
                && tail.positionInMeasure() <= .60f ? tail : null;
    }

    /** Distinguish a missing quarter before an already recognized terminal half rest. */
    private static boolean closingQuarterBeforeHalf(List<ScoreRestEvent> rests, int measure,
            ScoreNoteEvent first, ScoreNoteEvent last, ScoreRestEvent half) {
        if (first == null || half == null || half.kind() != ScoreRestEvent.Kind.LITERAL
                || half.durationBeats() != 2 || half.staffIndex() != last.staffIndex()
                || half.positionInMeasure() <= last.positionInMeasure()
                || first.beamCount() != 0 || first.unbeamedDurationBeats() != 1
                || first.augmentationDots() != 0 || first.tupletDivisor() != 1
                || first.staffIndex() != last.staffIndex()) return false;
        int intervening = 0;
        for (var rest : rests) {
            if (rest.measureIndex() != measure || rest.equals(half)) continue;
            if (rest.staffCount() != 1 || rest.staffIndex() != last.staffIndex()
                    || rest.kind() != ScoreRestEvent.Kind.LITERAL || rest.durationBeats() != 1
                    || rest.positionInMeasure() <= first.positionInMeasure()
                    || rest.positionInMeasure() >= last.positionInMeasure()) return false;
            intervening++;
        }
        return intervening == 1;
    }

    private static ScoreRestEvent terminalQuarterRest(byte[] labels, byte[] prepared, byte[] original,
            int width, int height, Staff staff, MeasureRegion bar, int measure, float attackX, float endX, boolean raised) {
        float[] track = PrintedRestFrameEvidence.restFrame(staff, attackX);
        float gap = track[1];
        int left = Math.round(attackX + gap * 1.6f), right = Math.round(endX - gap * .6f);
        return terminalQuarterRestWindow(labels, prepared, original, width, height, staff, bar,
                measure, track, left, right, raised ? 1.5f : 0);
    }

    private static ScoreRestEvent terminalQuarterRestWindow(byte[] labels, byte[] prepared, byte[] original,
            int width, int height, Staff staff, MeasureRegion bar, int measure, float[] track,
            int left, int right, float lift) {
        float gap = track[1];
        if (gap < 10 || gap > 24) return null;
        boolean raised = lift != 0;
        boolean high = lift == HIGH_CLOSING_REST_LIFT;
        int top = Math.round(track[0] - (raised ? 4 + lift + (high ? .15f : 0) : 4.3f) * gap);
        int bottom = Math.round(track[0] + (raised ? .1f - lift : .25f) * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height
                || right - left < gap || right - left > gap * (raised ? 10 : 7)) return null;
        int x0 = right, x1 = left, y0 = bottom, y1 = top, count = 0;
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) {
                int pixel = y * width + x;
                if (labels[pixel] != OmrMeasurePostProcessor.STEM_OR_REST
                        || (prepared[pixel] & 255) >= 205) continue;
                x0 = Math.min(x0, x); x1 = Math.max(x1, x);
                y0 = Math.min(y0, y); y1 = Math.max(y1, y);
                count++;
            }
        int bodyWidth = x1 - x0 + 1, bodyHeight = y1 - y0 + 1;
        if (x0 <= left || x1 >= right || y0 <= top || y1 >= bottom
                || bodyWidth < gap * .65f || bodyWidth > gap * 1.35f
                || bodyHeight < gap * 2.2f || bodyHeight > gap * 3.4f
                || count < bodyWidth * bodyHeight * .27f) return null;
        float center = (x0 + x1) * .5f;
        int leftEdge = raised ? Math.round(gap * .11f) : 0;
        int rightEdge = raised ? Math.round(gap * .22f) : 0;
        float[] a = PrintedDirectionStaff.printedRules(prepared, width, height, center, track[0], gap);
        float[] b = PrintedDirectionStaff.printedRules(original, width, height, center, track[0], gap);
        if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .16f
                || Math.abs(a[1] - b[1]) > gap * .10f) return null;
        if (high) {
            if (!highQuarterRestContour(labels, prepared, width, x0, x1, y0, y1, a)
                    || !highQuarterRestContour(labels, original, width, x0, x1, y0, y1, b)) return null;
        } else if (!provedTerminalQuarter(prepared, width, height, x0 - leftEdge, x1 + rightEdge, y0, y1, a, raised)
                || !provedTerminalQuarter(original, width, height, x0 - leftEdge, x1 + rightEdge, y0, y1, b, raised)) return null;
        return new ScoreRestEvent(measure, (center / width - bar.left()) / (bar.right() - bar.left()),
                (y0 + y1) * .5f / height, bodyHeight / (float) height, staff.index(), staff.count(), 1);
    }

    /** The lower hook crosses a rule, leaving two dark lobes separated by a thin neck. */
    private static boolean highQuarterRestContour(byte[] labels, byte[] ink, int width,
            int left, int right, int top, int bottom, float[] phase) {
        float gap = phase[1], staffTop = phase[0] - 4 * gap;
        float protrusion = (staffTop - top) / gap, overlap = (bottom - staffTop) / gap;
        if (protrusion < 1.55f || protrusion > 2.20f || overlap < .38f || overlap > 1.20f) return false;
        int[] rowWidth = new int[4], population = new int[4], xSum = new int[4];
        for (int y = top; y <= bottom; y++) {
            float heightPhase = (y - top + .5f) / (bottom - top + 1);
            int band = heightPhase < .13f ? 0 : heightPhase >= .28f && heightPhase <= .49f ? 1
                    : heightPhase >= .63f && heightPhase <= .79f ? 2
                    : heightPhase >= .81f && heightPhase <= .94f ? 3 : -1;
            if (band < 0) continue;
            int count = 0;
            for (int x = left; x <= right; x++) {
                int at = y * width + x;
                if (labels[at] == OmrMeasurePostProcessor.STEM_OR_REST && (ink[at] & 255) < 177) {
                    count++;
                    xSum[band] += x - left;
                }
            }
            population[band] += count;
            rowWidth[band] = Math.max(rowWidth[band], count);
        }
        return population[0] >= gap * .60f && rowWidth[0] <= gap * .34f
                && population[1] >= gap * 3.2f && rowWidth[1] >= gap * .66f
                && population[2] >= gap * .50f && rowWidth[2] <= gap * .38f
                && population[3] >= gap * 1.25f && rowWidth[3] >= gap * .38f
                && xSum[1] / (float) population[1] - xSum[3] / (float) population[3] >= gap * .17f;
    }

    /** Normalize surrounding paper separately on each image while preserving the rail mask. */
    private static boolean provedTerminalQuarter(byte[] image, int width, int height,
            int left, int right, int first, int last, float[] phase, boolean raised) {
        float gap = phase[1], bottom = phase[0], top = bottom - 4 * gap;
        int margin = Math.round(gap * 2.2f);
        int x0 = left - margin, y0 = Math.round(top - gap * (raised ? 1.55f : .9f));
        int w = right - left + 1 + 2 * margin, h = Math.round(bottom + gap) - y0 + 1;
        if (x0 < 0 || x0 + w > width || y0 < 0 || y0 + h > height
                || first < y0 || last >= y0 + h) return false;
        boolean[] rules = new boolean[h];
        int[] histogram = new int[256];
        int count = 0;
        for (int y = 0; y < h; y++) {
            for (int line = 0; line < 5; line++)
                if (Math.abs(y - Math.round(top + line * gap - y0)) <= 1) rules[y] = true;
            if (rules[y]) continue;
            for (int x = 0; x < w; x++)
                if (x < margin / 2 || x >= w - margin / 2) {
                    histogram[image[(y0 + y) * width + x0 + x] & 255]++;
                    count++;
                }
        }
        int cumulative = 0, paper = 0;
        while (paper < 255 && (cumulative += histogram[paper]) < count * .78f) paper++;
        if (paper < 90) return false;
        float scale = 255f / Math.max(85, paper - 5);
        byte[] crop = new byte[w * h];
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++)
                crop[y * w + x] = (byte) Math.min(255,
                        Math.round((image[(y0 + y) * width + x0 + x] & 255) * scale));
        int min = h, max = -1;
        for (int y = first - y0; y <= last - y0; y++)
            if (!rules[y])
                for (int x = left - x0; x <= right - x0; x++)
                    if ((crop[y * w + x] & 255) < 170) {
                        min = Math.min(min, y);
                        max = Math.max(max, y);
                        break;
                    }
        if (min - (first - y0) > gap * .18f || (last - y0) - max > gap * .18f) return false;
        float displacement = raised ? gap * 1.5f : 0;
        var staff = new Staff(top - y0 - displacement, bottom - y0 - displacement, gap, 0, 1);
        return raised
                ? quarterRestMasked(crop, w, staff, 0, rules, left - x0, right - x0, min, max, true)
                : quarterRest(crop, w, staff, 0, rules, left - x0, right - x0, min, max, true);
    }

    /** Recover the terminal sitting rest when the printed middle rule has drifted off the track. */
    /** The half rest sits on the bottom rule below a separately occupied upper voice. */
    static List<ScoreRestEvent> recoverParallelLowerHalfRests(
            List<ScoreRestEvent> existing, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<Staff> staffs, byte[] gray, byte[] raw, int width, int height) {
        if (gray == null || raw == null || gray == raw || gray.length != raw.length
                || gray.length != (long) width * height) return existing;
        List<ScoreRestEvent> result = new ArrayList<>(existing);
        for (var first : notes) {
            if (first.measureIndex() < 0 || first.measureIndex() + 1 != bars.size()
                    || first.staffCount() != 2 || first.staffIndex() != 1
                    || first.positionInMeasure() > .26f || first.staffStep() < 7
                    || first.stemDirection() != 1 || first.beamCount() != 0
                    || first.unbeamedDurationBeats() != 1) continue;
            if (result.stream().anyMatch(r -> r.measureIndex() == first.measureIndex()
                    && r.staffCount() == 2 && r.staffIndex() == 1)) continue;
            var bar = bars.get(first.measureIndex());
            float x = (bar.left() + first.positionInMeasure() * (bar.right() - bar.left())) * width;
            for (var staff : staffs) {
                if (staff.count() != 2 || staff.index() != 1
                        || staff.top() < bar.top() * height - staff.gap()
                        || staff.bottom() > bar.bottom() * height + staff.gap()
                        || staff.gap() < 8 || staff.gap() > 48) continue;
                float[] hint = PrintedRestFrameEvidence.restFrame(staff, x);
                var a = PrintedDirectionStaff.printedRules(gray, width, height, x, hint[0], hint[1]);
                var b = PrintedDirectionStaff.printedRules(raw, width, height, x, hint[0], hint[1]);
                if (a == null || b == null || Math.abs(a[0] - b[0]) > a[1] * .11f
                        || Math.abs(a[1] - b[1]) > a[1] * .10f) continue;
                int left = Math.round(x - a[1] * .78f), right = Math.round(x + a[1] * 1.08f);
                if (left < 0 || right >= width || left < bar.left() * width) continue;
                int top = Math.round(a[0] - a[1] * .48f);
                int end = Math.round(a[0] - a[1] * .24f);
                if (top < 0 || end >= height) continue;
                while (left <= right && !lowerHalfColumn(gray, width, left, top, end)) left++;
                while (right >= left && !lowerHalfColumn(gray, width, right, top, end)) right--;
                if (right < left) continue;
                int[] body = parallelBottomRectangle(gray, width, height, left, right, a[0], a[1]);
                int[] source = parallelBottomRectangle(raw, width, height, left, right, b[0], b[1]);
                if (body == null || source == null || Math.abs(body[0] - source[0]) > a[1] * .15f)
                    continue;
                float position = ((left + right) * .5f / width - bar.left()) / (bar.right() - bar.left());
                var rest = new ScoreRestEvent(first.measureIndex(), position,
                        (source[0] + source[1]) * .5f / height,
                        (source[1] - source[0] + 1f) / height, 1, 2, 2);
                if (!Double.isFinite(RestFermataClock.parallelLowerHalfOnset(rest, notes, 4))) continue;
                result.add(rest);
                break;
            }
        }
        return result.size() == existing.size() ? existing : List.copyOf(result);
    }

    /** A separate lowest voice begins with a sitting ledger rest before its written half note. */
    static List<ScoreRestEvent> recoverLedgerLowerHalfRests(
            List<ScoreRestEvent> existing, List<ScoreNoteEvent> notes, List<MeasureRegion> bars,
            List<PlayingTechniqueDetector.Staff> staffs, byte[] labels, byte[] gray, byte[] raw, int width, int height) {
        if (gray == null || raw == null || gray == raw || labels == null || raw.length != gray.length
                || labels.length != gray.length || gray.length != (long) width * height)
            return existing;
        var lowerByMeasure = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : notes) {
            if (note.staffCount() == 2 && note.staffIndex() == 1
                    && note.measureIndex() >= 0 && note.measureIndex() < bars.size())
                lowerByMeasure.computeIfAbsent(note.measureIndex(), key -> new ArrayList<>(7)).add(note);
        }
        var occupied = new java.util.BitSet(bars.size());
        for (var rest : existing)
            if (rest.staffCount() == 2 && rest.staffIndex() == 1 && rest.measureIndex() >= 0)
                occupied.set(rest.measureIndex());

        List<ScoreRestEvent> result = null;
        for (int m = 0; m < bars.size(); m++) {
            var lower = lowerByMeasure.get(m);
            if (lower == null || occupied.get(m)) continue;
            var voice = RestFermataClock.ledgerHalfVoice(lower);
            if (voice == null) continue;
            var bar = bars.get(m);
            float span = (bar.right() - bar.left()) * width;
            float x = bar.left() * width + voice.opening().positionInMeasure() * span;
            float lowY = voice.low().pageY() * height;
            for (var staff : staffs) {
                if (staff.index() != 1 || staff.count() != 2
                        || staff.top() < bar.top() * height - staff.gap()
                        || staff.bottom() > bar.bottom() * height + staff.gap()) continue;
                float gap = staff.gap();
                if (gap < 9 || gap > 40 || lowY < staff.bottom() + 2.4f * gap
                        || lowY > staff.bottom() + 4.6f * gap) continue;
                var a = ledgerHalfRectangle(gray, labels, width, height, x, lowY, staff.bottom(), gap);
                var b = ledgerHalfRectangle(raw, labels, width, height, x, lowY, staff.bottom(), gap);
                if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .18f
                        || Math.abs(a[1] - b[1]) > gap * .18f || Math.abs(a[2] - b[2]) > gap * .15f
                        || Math.abs(a[3] - b[3]) > gap * .15f) continue;
                var rest = new ScoreRestEvent(m, ((b[0] + b[1]) * .5f - bar.left() * width) / span,
                        (b[2] + b[3]) * .5f / height, (b[3] - b[2] + 1f) / height, 1, 2, 2);
                if (!Double.isFinite(RestFermataClock.ledgerLowerHalfOnset(rest, voice, notes, 4))) continue;
                if (result == null) result = new ArrayList<>(existing);
                result.add(rest);
                break;
            }
        }
        return result == null ? existing : List.copyOf(result);
    }

    private static int[] ledgerHalfRectangle(byte[] gray, byte[] labels, int width, int height,
            float x, float lowY, float floor, float gap) {
        int center = Math.round(x), radius = Math.round(gap * 1.35f);
        int first = Math.round(Math.max(floor + gap * 1.45f, lowY - gap * 1.45f));
        int last = Math.round(lowY - gap * .38f);
        int inset = Math.max(3, Math.round(gap * .33f));
        int extension = Math.max(2, Math.round(gap * .16f));
        if (center - radius < 0 || center + radius >= width
                || first - inset < 0 || last >= height) return null;
        for (int rule = first; rule <= last; rule++) {
            int coreY = (rule - inset) * width;
            int left = center, right = center;
            if ((gray[coreY + center] & 255) >= 170) continue;
            while (left > center - radius && (gray[coreY + left - 1] & 255) < 170) left--;
            while (right < center + radius && (gray[coreY + right + 1] & 255) < 170) right++;
            if (left - extension < center - radius || right + extension > center + radius
                    || right - left + 1 > gap * 1.4f || Math.abs((left + right) * .5f - x) > gap * .48f)
                continue;
            int across = right - left + 1;
            if (lowerHalfRow(gray, width, left - extension, right + extension, rule)
                    < (across + 2 * extension) * .91f
                    || lowerHalfRow(gray, width, left - extension, left - 1, rule) != extension
                    || lowerHalfRow(gray, width, right + 1, right + extension, rule) != extension) continue;
            int[] body = parallelBottomRectangle(gray, width, height, left, right, rule, gap);
            if (body == null) continue;
            int symbol = 0, heads = 0;
            for (int y = body[0]; y <= body[1]; y++)
                for (int col = left; col <= right; col++) {
                    byte label = labels[y * width + col];
                    if (label == OmrMeasurePostProcessor.NOTEHEAD) heads++;
                    if (label == OmrMeasurePostProcessor.SYMBOL || label == OmrMeasurePostProcessor.STEM_OR_REST)
                        symbol++;
                }
            int area = across * (body[1] - body[0] + 1);
            if (symbol < area * .50f || heads > area * .08f) continue;
            return new int[] {left, right, body[0], body[1]};
        }
        return null;
    }

    private static int[] parallelBottomRectangle(
            byte[] gray, int width, int height, int left, int right, float rule, float gap) {
        int across = right - left + 1, bottom = Math.round(rule);
        int flank = Math.max(3, Math.round(gap * .22f));
        int depth = Math.round(gap * .65f);
        if (across < gap * .8f || across > gap * 1.55f
                || left - flank < 0 || right + flank >= width
                || bottom - depth - 2 < 0 || bottom + flank >= height) return null;
        int first = bottom - 1;
        while (bottom - first <= depth
                && lowerHalfRow(gray, width, left, right, first) >= across * .84f) first--;
        first++;
        if (bottom - first < gap * .28f || bottom - first >= depth
                || lowerHalfRow(gray, width, left, right, first - 2) > across * .14f
                || lowerHalfRow(gray, width, left, right, bottom + flank) > across * .16f)
            return null;
        for (int y = first + 1; y < bottom - 2; y++)
            if (lowerHalfRow(gray, width, left - flank, left - 1, y) > 1
                    || lowerHalfRow(gray, width, right + 1, right + flank, y) > 1) return null;
        return new int[] {first, bottom - 1};
    }

    private static int lowerHalfRow(byte[] gray, int width, int left, int right, int y) {
        int ink = 0;
        for (int x = left; x <= right; x++)
            if ((gray[y * width + x] & 255) < 170) ink++;
        return ink;
    }

    private static boolean lowerHalfColumn(byte[] gray, int width, int x, int top, int last) {
        int ink = 0;
        for (int y = top; y <= last; y++)
            if ((gray[y * width + x] & 255) < 165) ink++;
        return ink >= Math.max(2, (last - top + 1) * .6f);
    }

    static List<ScoreRestEvent> recoverClosingHalfRests(List<ScoreRestEvent> existing,
            List<ScoreNoteEvent> notes, List<MeasureRegion> bars, List<Staff> staffs,
            byte[] labels, byte[] gray, byte[] source, int width, int height) {
        if (gray == null || source == null || source == gray || labels == null
                || source.length != gray.length || labels.length != gray.length
                || gray.length != (long) width * height || existing.isEmpty()) return existing;
        var tails = new ScoreRestEvent[bars.size()];
        var lastAttack = new float[bars.size()];
        java.util.Arrays.fill(lastAttack, -1);
        for (var rest : existing) {
            int index = rest.measureIndex();
            if (index >= 0 && index < tails.length && rest.staffCount() == 1
                    && (tails[index] == null || rest.positionInMeasure() > tails[index].positionInMeasure()))
                tails[index] = rest;
        }
        for (var note : notes)
            if (note.measureIndex() >= 0 && note.measureIndex() < lastAttack.length && note.staffCount() == 1)
                lastAttack[note.measureIndex()] = Math.max(lastAttack[note.measureIndex()], note.positionInMeasure());
        List<ScoreRestEvent> result = null;
        for (int m = 0; m < tails.length; m++) {
            var tail = tails[m];
            if (tail == null || tail.kind() != ScoreRestEvent.Kind.LITERAL || tail.durationBeats() != 1
                    || lastAttack[m] < 0 || lastAttack[m] >= tail.positionInMeasure()) continue;
            var bar = bars.get(m);
            float restX = (bar.left() + tail.positionInMeasure() * (bar.right() - bar.left())) * width;
            for (var staff : staffs) {
                if (staff.count() != 1 || staff.index() != tail.staffIndex()) continue;
                float[] track = PrintedRestFrameEvidence.restFrame(staff, restX);
                float middle = track[0] - 2 * track[1];
                if (middle < bar.top() * height || middle > bar.bottom() * height) continue;
                var rest = findClosingHalfRest(labels, gray, source, width, height, staff, bar, m, restX);
                if (rest != null) {
                    if (result == null) result = new ArrayList<>(existing);
                    result.add(result.indexOf(tail) + 1, rest);
                    break;
                }
            }
        }
        return result == null ? existing : List.copyOf(result);
    }

    private static ScoreRestEvent findClosingHalfRest(byte[] labels, byte[] gray, byte[] source,
            int width, int height, Staff staff, MeasureRegion bar, int measure, float previousRestX) {
        float gap = PrintedRestFrameEvidence.restFrame(staff, previousRestX)[1];
        if (gap < 10 || gap > 28) return null;
        int first = Math.round(previousRestX + gap * 1.28f), last = Math.round(bar.right() * width - gap * .45f);
        if (first < gap * 3 || last + gap * 3 >= width || last - first < gap * .8f
                || last - first > gap * 8) return null;
        int start = -1;
        for (int x = first; x <= last + 1; x++) {
            float[] track = PrintedRestFrameEvidence.restFrame(staff, x);
            float middle = track[0] - 2 * track[1];
            int top = Math.round(middle - gap * .9f), bottom = Math.round(middle + gap * .26f), ink = 0;
            if (x <= last && top >= 0 && bottom < height)
                for (int y = top; y <= bottom; y++) {
                    int at = y * width + x;
                    if (labels[at] == OmrMeasurePostProcessor.STEM_OR_REST && (gray[at] & 255) < 170) ink++;
                }
            if (ink >= Math.max(3, Math.round(gap * .23f))) {
                if (start < 0) start = x;
                continue;
            }
            if (start < 0) continue;
            int left = start - 1, right = x - 1;
            start = -1;
            if (right - left + 1 < gap * .73f || right - left + 1 > gap * 1.4f) continue;
            float center = (left + right) * .5f;
            float[] hint = PrintedRestFrameEvidence.restFrame(staff, center);
            if (hint[0] < gap * 5 || hint[0] + gap >= height) continue;
            float witnessX = center - gap * .37f;
            var prepared = PrintedDirectionStaff.printedRules(gray, width, height, witnessX, hint[0], hint[1]);
            var original = PrintedDirectionStaff.printedRules(source, width, height, witnessX, hint[0], hint[1]);
            if (prepared == null || original == null || Math.abs(prepared[0] - hint[0]) > gap * .65f
                    || Math.abs(prepared[0] - original[0]) > gap * .15f
                    || Math.abs(prepared[1] - original[1]) > gap * .10f) continue;
            var a = closingHalfBody(gray, width, height, left, right, prepared);
            var b = closingHalfBody(source, width, height, left, right, original);
            if (a == null || b == null || Math.abs(a[0] - b[0]) > gap * .18f
                    || Math.abs(a[1] - b[1]) > gap * .18f) continue;
            return new ScoreRestEvent(measure, (center / width - bar.left()) / (bar.right() - bar.left()),
                    (b[0] + b[1]) * .5f / height, (b[1] - b[0] + 1f) / height, staff.index(), 1, 2);
        }
        return null;
    }

    private static int[] closingHalfBody(byte[] gray, int width, int height, int left, int right, float[] phase) {
        float bottom = phase[0], gap = phase[1];
        var local = new Staff(bottom - 4 * gap, bottom, gap, 0, 1);
        return sittingRectangle(gray, width, height, local, left, right, phase);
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

    /** Adjudicates paper-correction changes using the ink of the same printed staff. */
    static List<ScoreRestEvent> reconcileIllustratedRests(List<ScoreRestEvent> rests,
            byte[] gray, byte[] source, int width, int height, List<MeasureRegion> measures,
            List<Staff> staffs, List<ScoreNoteEvent> notes) {
        if (source == gray || source == null || source.length != (long) width * height) return rests;
        var corrected = new ArrayList<ScoreRestEvent>(rests.size());
        var sourceByStaff = new java.util.HashMap<Staff, List<ScoreRestEvent>>();
        for (var rest : rests) {
            ScoreRestEvent chosen = rest;
            int bar = rest.measureIndex();
            var region = measures.get(bar);
            float gap = (region.bottom() - region.top()) * height / 8.2f;
            if (rest.staffCount() != 1 || rest.kind() != ScoreRestEvent.Kind.LITERAL
                    || gap < 8 || gap > 32) {
                corrected.add(rest);
                continue;
            }
            float x = (region.left() + rest.positionInMeasure() * (region.right() - region.left())) * width;
            float y = rest.pageY() * height, half = rest.pageHeight() * height * .5f;
            if ((y + half < region.top() * height || y - half > region.bottom() * height)
                    && !darkOriginalRestInk(source, width, height, x, y, half, gap)) continue;
            if (rest.durationBeats() == .25 && half >= gap * 1.25f && half <= gap * 1.8f
                    && rest.positionInMeasure() >= .82f
                    && notes.stream().noneMatch(n -> n.measureIndex() == bar
                            && n.positionInMeasure() > rest.positionInMeasure())) {
                for (var staff : staffs) {
                    if (staff.count() != 1 || staff.index() != rest.staffIndex()
                            || staff.top() < region.top() * height || staff.bottom() > region.bottom() * height)
                        continue;
                    var original = sourceByStaff.computeIfAbsent(staff, key ->
                            detectWithDots(source, width, height, measures, List.of(key), notes).rests());
                    var matches = original.stream().filter(candidate -> candidate.measureIndex() == bar
                            && candidate.staffCount() == 1 && candidate.staffIndex() == rest.staffIndex()
                            && candidate.kind() == ScoreRestEvent.Kind.LITERAL && candidate.durationBeats() == 1
                            && Math.abs(candidate.positionInMeasure() - rest.positionInMeasure())
                                    * (region.right() - region.left()) * width <= gap * .30f
                            && Math.abs(candidate.pageY() - rest.pageY()) * height <= gap * .55f
                            && Math.abs(candidate.pageHeight() - rest.pageHeight()) * height <= gap * .35f).toList();
                    if (matches.size() == 1) chosen = matches.get(0);
                    break;
                }
            }
            corrected.add(chosen);
        }
        return List.copyOf(corrected);
    }

    private static boolean darkOriginalRestInk(
            byte[] gray, int width, int height, float x, float y, float half, float gap) {
        int left = Math.max(0, Math.round(x - gap * .64f)), right = Math.min(width - 1, Math.round(x + gap * .64f));
        int top = Math.max(0, Math.round(y - half)), bottom = Math.min(height - 1, Math.round(y + half));
        for (int row = top; row <= bottom; row++)
            for (int col = left; col <= right; col++)
                if ((gray[row * width + col] & 255) <= 112) return true;
        return false;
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
                if (thirtySecond && quarterBudget == null
                        && closingDividerOwnsShortRest(gray, width, height, staff,
                                left, right, minY, maxY, region.right() * width)) return;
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
    /** A fixed shaft spanning every printed staff space cannot be a wide rest's diagonal tail. */
    static boolean staffSpanningShaft(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            float staffTop,
            float staffBottom) {
        return staffSpanningShaft(gray, width, height, left, right, staffTop, staffBottom, null);
    }

    static boolean staffSpanningShaft(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            float staffTop,
            float staffBottom,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (gray == null
                || gray.length != (long) width * height
                || !Float.isFinite(staffTop)
                || !Float.isFinite(staffBottom)
                || left < 0
                || right >= width
                || right < left
                || staffTop < 0
                || staffBottom >= height
                || staffBottom - staffTop < 16) return false;
        int top = Math.round(staffTop), bottom = Math.round(staffBottom);
        if (top < 0 || bottom >= height) return false;
        float minDark = (bottom - top + 1) * .94f;
        int maxBlank = Math.max(1, Math.round((staffBottom - staffTop) * .03f));
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
        for (int x = left; x <= right; x++) {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            int dark = 0, blank = 0;
            boolean gapTooLong = false;
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = top, at = top * width + x; y <= bottom; y++, at += width) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if ((gray[at] & 255) < 170) {
                    dark++;
                    blank = 0;
                } else if (++blank > maxBlank) {
                    gapTooLong = true;
                    if (quarterBudget == null) break;
                }
            }
            if (!gapTooLong && dark >= minDark) return true;
        }
        return false;
    }

    private static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair) {
        return straightShafts(gray, width, left, right, minY, maxY, line, top, gap, pair, null);
    }

    private static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return straightShafts(
                gray, width, left, right, minY, maxY, line, top, gap, pair, false, quarterBudget);
    }

    /**
     * Faded shaft evidence is allowed only beside an independently recognized sharp. Applying it to
     * unowned rest shapes can erase real paired-bulb rests.
     */
    private static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            boolean faded) {
        return straightShafts(
                gray, width, left, right, minY, maxY, line, top, gap, pair, faded, null);
    }

    private static boolean straightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            boolean faded,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget == null && gray != null && left >= 0 && right < width && minY >= 0
                && width > 0 && maxY < gray.length / width && gap >= 2 && gap <= 128)
            return scanStraightShafts(gray, width, left, right, minY, maxY, line, top, gap, pair, faded);
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int span = Math.round(gap * 1.65f);
        List<Integer> shafts =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        int flank = Math.max(2, Math.round(gap * .25f));
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int x = left; x <= right; x++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int start = minY; start + span <= maxY + 1; start++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int ink = 0, total = 0;
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int y = start; y < start + span; y++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if (y < top || y - top >= line.length || !line[y - top]) {
                                    total++;
                                    int shade = gray[y * width + x] & 255;
                                    boolean contrasted =
                                            faded
                                                    && pair
                                                    && shade < 185
                                                    && x >= flank
                                                    && x + flank < width
                                                    && ((gray[y * width + x - flank] & 255)
                                                                                    + (gray[
                                                                                                    y
                                                                                                                    * width
                                                                                                            + x
                                                                                                            + flank]
                                                                                            & 255))
                                                                            * .5f
                                                                    - shade
                                                            >= 30;
                                    if (shade < 125 || contrasted) ink++;
                                }
                            }
                        }

                        // Broad staff-rule masks can hide over half of a short shaft. Require
                        // a full-space span, but count only the independently visible rows.
                        if (total >= gap * .65f && ink >= total * .9f) {
                            FaintQuarterRestInk.add(
                                    quarterBudget,
                                    shafts,
                                    FaintQuarterRestInk.boxInt(quarterBudget, x));
                            break;
                        }
                    }
                }
            }
        }

        if (!pair) return !shafts.isEmpty();
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (int a : shafts) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                    for (int b : shafts) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (b - a >= gap * .35f && b - a <= gap * .9f) return true;
                    }
                }
            }
        }

        return false;
    }

    /** Count the next window by dropping its first row and adding its new last row. */
    private static boolean scanStraightShafts(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            boolean pair,
            boolean faded) {
        int span = Math.round(gap * 1.65f);
        if (span > maxY - minY + 1) return false;
        int flank = Math.max(2, Math.round(gap * .25f));
        int[] rows = new int[span];
        int firstShaft = 0, nextShaft = 0;
        int[] shafts = pair ? new int[right < left ? 0 : Math.min(right - left + 1,
                (int) Math.ceil(gap * .9f) + 1)] : null;
        // Every qualifying window needs this much ink, even before masked rows
        // and faded-ink contrast are checked.
        int minInk = (int) Math.ceil(Math.ceil(gap * .65f) * .9f);
        for (int x = left; x <= right; x++) {
            boolean contrast = faded && pair && x >= flank && x + flank < width;
            int cutoff = contrast ? 185 : 125;
            int possibleInk = 0;
            for (int y = minY; y <= maxY && possibleInk < minInk; y++)
                if ((gray[y * width + x] & 255) < cutoff) possibleInk++;
            if (possibleInk < minInk) continue;
            int ink = 0, total = 0, oldest = 0;
            for (int y = minY; y <= maxY; y++) {
                int previous = y - minY >= span ? rows[oldest] : 0;
                int current = 0;
                if (y < top || y - top >= line.length || !line[y - top]) {
                    int at = y * width + x, shade = gray[at] & 255;
                    boolean dark = shade < 125 || contrast && shade < 185
                            && ((gray[at - flank] & 255) + (gray[at + flank] & 255)) * .5f
                                    - shade >= 30;
                    current = dark ? 2 : 1;
                }
                rows[oldest] = current;
                if (++oldest == span) oldest = 0;
                total += (current == 0 ? 0 : 1) - (previous == 0 ? 0 : 1);
                ink += (current == 2 ? 1 : 0) - (previous == 2 ? 1 : 0);
                if (y - minY + 1 < span || total < gap * .65f || ink < total * .9f) continue;
                if (!pair) return true;
                while (firstShaft < nextShaft && x - shafts[firstShaft % shafts.length] > gap * .9f)
                    firstShaft++;
                // The oldest remaining shaft has the largest possible separation.
                if (firstShaft < nextShaft && x - shafts[firstShaft % shafts.length] >= gap * .35f)
                    return true;
                shafts[nextShaft++ % shafts.length] = x;
                break;
            }
        }
        return false;
    }

    /** A separate staccato above a lower note must not lengthen the rest above it. */
    private static int withoutFollowingNoteDot(
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int left,
            int right,
            int top,
            int[] ink,
            boolean[] line,
            int minY,
            int maxY) {
        return withoutFollowingNoteDot(
                width, height, measures, notes, staff, left, right, top, ink, line, minY, maxY,
                null);
    }

    private static int withoutFollowingNoteDot(
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int left,
            int right,
            int top,
            int[] ink,
            boolean[] line,
            int minY,
            int maxY,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap();
        if (maxY - minY < gap * 2) return maxY;
        int start = maxY;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (start > minY && (ink[start - 1 - top] > 0 || line[start - 1 - top])) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                start--;
            }
        }

        if (maxY - start + 1 > gap * .6f) return maxY;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = start; y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (ink[y - top] > gap * .6f) return maxY;
            }
        }

        int end = start - 1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (end > minY && ink[end - top] == 0) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                end--;
            }
        }

        if (start - end < gap * .25f
                || start - end > gap * .8f
                || end - minY < gap * 1.3f
                || end - minY > gap * 2.2f) return maxY;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (ScoreNoteEvent note : notes) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                if (note.staffIndex() != staff.index()
                        || note.staffCount() != staff.count()
                        || note.measureIndex() < 0
                        || note.measureIndex() >= measures.size()) continue;
                float y = note.pageY() * height;
                if (y < maxY + gap * .3f || y > maxY + gap * 2) continue;
                MeasureRegion region = measures.get(note.measureIndex());
                float x =
                        (region.left()
                                        + note.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                if (Math.abs(x - (left + right) * .5f) <= gap * .65f) return end;
            }
        }

        return maxY;
    }

    /** A complete rest can interrupt a beam only when both printed shafts support that beam. */
    private static boolean beamedVoiceAroundRest(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            Staff staff,
            int left,
            int right,
            int restTop,
            int restBottom) {
        float gap = staff.gap();
        for (boolean above : new boolean[] {true, false}) {
            ScoreNoteEvent before = null, after = null;
            float beforeX = -1, afterX = width;
            for (ScoreNoteEvent note : notes) {
                if (note.measureIndex() != measure
                        || note.staffIndex() != staff.index()
                        || note.staffCount() != staff.count()
                        || note.beamCount() < 1
                        || (above
                                ? note.pageY() * height < restTop + gap * .65f
                                : note.pageY() * height > restBottom - gap * .65f)) continue;
                float x =
                        (region.left()
                                        + note.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                if (x < left - gap && x > beforeX) {
                    before = note;
                    beforeX = x;
                }
                if (x > right + gap && x < afterX) {
                    after = note;
                    afterX = x;
                }
            }
            if (before == null || after == null || afterX - beforeX > gap * 18) continue;
            int a = Math.round(beforeX + (above ? 1 : -1) * gap * .55f),
                    b = Math.round(afterX + (above ? 1 : -1) * gap * .55f);
            if (a < 0 || b >= width) continue;
            int thickness = Math.max(3, Math.round(gap * .18f));
            int top = Math.max(0, Math.round(above ? restTop - gap * 3 : restBottom + gap * .4f));
            int bottom =
                    Math.min(
                            height - thickness - 1,
                            Math.round(above ? restTop - gap * .4f : restBottom + gap * 3));
            for (int y = top; y <= bottom; y++)
                for (int end = Math.max(top, y - Math.round(gap));
                        end <= Math.min(bottom, y + gap);
                        end++) {
                    if (!beamStemReaches(
                                    gray,
                                    width,
                                    height,
                                    a,
                                    Math.min(y, Math.round(before.pageY() * height)),
                                    Math.max(y, Math.round(before.pageY() * height)),
                                    gap)
                            || !beamStemReaches(
                                    gray,
                                    width,
                                    height,
                                    b,
                                    Math.min(end, Math.round(after.pageY() * height)),
                                    Math.max(end, Math.round(after.pageY() * height)),
                                    gap)) continue;
                    int ink = 0;
                    for (int x = a; x <= b; x++) {
                        int row = Math.round(y + (end - y) * (x - a) / (float) (b - a));
                        int rows = 0;
                        for (int dy = 0; dy < thickness; dy++)
                            if ((gray[(row + dy) * width + x] & 255) < 170) rows++;
                        if (rows == thickness) ink++;
                    }
                    if (ink < (b - a + 1) * .95f) continue;
                    return true;
                }
        }
        return false;
    }

    private static boolean beamStemReaches(
            byte[] gray, int width, int height, int x, int top, int bottom, float gap) {
        if (bottom >= height || bottom - top < gap * 2) return false;
        for (int column = Math.max(0, x - 2); column <= Math.min(width - 1, x + 2); column++) {
            int ink = 0;
            for (int y = top; y <= bottom; y++) if ((gray[y * width + column] & 255) < 170) ink++;
            if (ink >= (bottom - top + 1) * .9f) return true;
        }
        return false;
    }

    /** A displaced lower rest may accompany a moving, independently up-stemmed voice. */
    private static boolean movingVoiceAbove(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap) {
        return movingVoiceStem(gray, width, height, region, note, gap, true);
    }

    /** Printed upper stems connect a moving voice from a held whole note to its raised rest. */
    private static boolean raisedQuarterAfterHeldVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            Staff staff,
            int left,
            int right,
            int minY,
            int maxY,
            float gap) {
        for (ScoreNoteEvent held : notes) {
            if (held.measureIndex() != measure
                    || held.staffIndex() != staff.index()
                    || held.staffCount() != staff.count()
                    || held.crossStaffBeam()
                    || held.beamCount() != 0
                    || held.unbeamedDurationBeats() < 4
                    || (held.articulations() & NoteOrnament.GRACE) != 0) continue;
            float
                    hx =
                            (region.left()
                                            + held.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width,
                    hy = held.pageY() * height;
            if (hx > left - gap * 2
                    || left - hx > gap * 36
                    || hy < maxY + gap * .4f
                    || hy > maxY + gap * 4) continue;
            boolean onset = false, tail = false;
            int moving = 0;
            float lastX = -100000;
            for (ScoreNoteEvent n : notes) {
                if (n.measureIndex() != measure
                        || n.staffIndex() != staff.index()
                        || n.staffCount() != staff.count()
                        || n.crossStaffBeam()
                        || n.beamCount() < 1
                        || n.beamCount() > 3
                        || (n.articulations() & NoteOrnament.GRACE) != 0) continue;
                float
                        x =
                                (region.left()
                                                + n.positionInMeasure()
                                                        * (region.right() - region.left()))
                                        * width,
                        y = n.pageY() * height;
                if (x < hx - gap
                        || x >= left - gap * .4f
                        || y > hy - gap * .4f
                        || y < minY - gap
                        || PrintedStemDirection.detect(gray, width, height, x, y, gap) != 1)
                    continue;
                if (Math.abs(x - lastX) < gap * .5f) continue;
                moving++;
                lastX = x;
                onset |= Math.abs(x - hx) <= gap;
                tail |= left - x <= gap * 3;
            }
            if (moving >= 2 && onset && tail) return true;
        }
        return false;
    }

    /** A full attached beam independently identifies a moving voice below a separate rest. */
    private static boolean connectedUpStemVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            ScoreNoteEvent note,
            float gap) {
        return connectedUpStemVoice(gray, width, height, region, notes, note, gap, null);
    }

    private static boolean connectedUpStemVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            ScoreNoteEvent note,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float nx =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        int direction =
                note.stemDirection() != 0
                        ? note.stemDirection()
                        : PrintedStemDirection.detect(
                                gray, width, height, nx, note.pageY() * height, gap, quarterBudget);
        if (direction != 1
                || note.beamCount() < 1
                || note.beamCount() > 2
                || note.crossStaffBeam()
                || (note.articulations() & NoteOrnament.GRACE) != 0) return false;
        float x =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (var other : notes) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                if (other == note
                        || other.measureIndex() != note.measureIndex()
                        || other.staffIndex() != note.staffIndex()
                        || other.staffCount() != note.staffCount()
                        || other.beamCount() != note.beamCount()
                        || other.crossStaffBeam()
                        || (other.articulations() & NoteOrnament.GRACE) != 0) continue;
                float ox =
                        (region.left()
                                        + other.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                int otherDirection =
                        other.stemDirection() != 0
                                ? other.stemDirection()
                                : PrintedStemDirection.detect(
                                        gray,
                                        width,
                                        height,
                                        ox,
                                        other.pageY() * height,
                                        gap,
                                        quarterBudget);
                if (otherDirection != 1) continue;
                if (Math.abs(ox - x) < gap * .8f || Math.abs(ox - x) > gap * 26) continue;
                if (PrintedTupletBeamOwner.connectedHeads(
                        gray,
                        width,
                        height,
                        Math.min(x, ox),
                        (x < ox ? note.pageY() : other.pageY()) * height,
                        Math.max(x, ox),
                        (x < ox ? other.pageY() : note.pageY()) * height,
                        gap,
                        1,
                        quarterBudget)) return true;
            }
        }

        return false;
    }

    private static boolean movingVoiceBelow(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap) {
        return movingVoiceBelow(gray, width, height, region, note, gap, null);
    }

    private static boolean movingVoiceBelow(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return movingVoiceStem(gray, width, height, region, note, gap, false, quarterBudget);
    }

    private static boolean movingVoiceStem(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap,
            boolean upward) {
        return movingVoiceStem(gray, width, height, region, note, gap, upward, null);
    }

    private static boolean movingVoiceStem(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            ScoreNoteEvent note,
            float gap,
            boolean upward,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float x =
                (region.left() + note.positionInMeasure() * (region.right() - region.left()))
                        * width;
        float y = note.pageY() * height;
        int top = Math.max(0, Math.round(y + gap * (upward ? -2 : .4f))),
                bottom = Math.min(height - 1, Math.round(y + gap * (upward ? -.4f : 2)));
        if (bottom - top < gap * 1.4f) return false;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int col = Math.max(0, Math.round(x + gap * (upward ? .4f : -.85f)));
                    col <= Math.min(width - 1, Math.round(x + gap * (upward ? .85f : -.4f)));
                    col++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int ink = 0, blank = 0, longest = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int row = top; row <= bottom; row++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        if ((gray[row * width + col] & 255) < 170) {
                            ink++;
                            blank = 0;
                        } else longest = Math.max(longest, ++blank);
                    }
                }

                if (ink >= (bottom - top + 1) * .9f
                        && longest <= Math.max(1, Math.round(gap * .15f))) return true;
            }
        }

        return false;
    }

    /** Dots belong to a recognized rest only in the adjacent upper staff space. */

    /** A shifted tracked phase can hide a rest between an opening quarter and a printed run. */
    static List<ScoreRestEvent> recoverLocallyFramedEighths(
            List<ScoreRestEvent> rests, List<ScoreNoteEvent> notes, List<MeasureRegion> measures,
            List<Staff> staffs, byte[] labels, byte[] gray, byte[] source, int width, int height) {
        if (source == null || gray == null || source == gray || source.length != gray.length
                || labels == null || labels.length != gray.length || gray.length != (long) width * height
                || staffs.stream().noneMatch(s -> s.count() == 1 && s.pitchTrack() != null))
            return rests;
        var byMeasure = new java.util.HashMap<Integer, List<ScoreNoteEvent>>();
        for (var note : notes)
            byMeasure.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>()).add(note);
        var occupied = new java.util.HashSet<Integer>();
        for (var rest : rests) occupied.add(rest.measureIndex());
        var recovered = new ArrayList<ScoreRestEvent>();
        for (var entry : byMeasure.entrySet()) {
            int measure = entry.getKey();
            var voice = entry.getValue();
            if (measure < 0 || measure >= measures.size() || occupied.contains(measure)
                    || voice.size() < 4 || voice.stream().anyMatch(n -> n.staffCount() != 1
                            || n.staffIndex() != 0 || n.kind() != ScoreNoteEvent.Kind.PITCHED
                            || n.crossStaffBeam() || n.tupletDivisor() != 1
                            || (n.articulations() & NoteOrnament.GRACE) != 0)) continue;
            voice.sort(java.util.Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure));
            var first = voice.get(0);
            boolean quarterAndRun = plainQuarter(first)
                    && voice.subList(1, voice.size()).stream().allMatch(n ->
                            n.beamCount() == 2 && n.augmentationDots() == 0);
            boolean openingChord = voice.size() == 5
                    && voice.subList(0, 2).stream().allMatch(n ->
                            n.beamCount() == 1 && n.augmentationDots() == 0)
                    && voice.subList(2, 5).stream().allMatch(SixteenthRestDetector::plainQuarter);
            if (!quarterAndRun && !openingChord) continue;
            var bar = measures.get(measure);
            float span = (bar.right() - bar.left()) * width;
            float opening = openingChord
                    ? (first.positionInMeasure() + voice.get(1).positionInMeasure()) * .5f
                    : first.positionInMeasure();
            int following = openingChord ? 2 : 1;
            float distance = (voice.get(following).positionInMeasure() - opening) * span;
            float x = bar.left() * width + opening * span + distance * .5f;
            for (var staff : staffs) {
                float center = (staff.top() + staff.bottom()) * .5f / height;
                if (staff.count() != 1 || staff.index() != 0 || staff.pitchTrack() == null
                        || center < bar.top() || center > bar.bottom()) continue;
                var tracked = PrintedRestFrameEvidence.restFrame(staff, x);
                float gap = tracked[1];
                if (gap < 8 || distance < gap * 5 || distance > gap * 11
                        || openingChord && (voice.get(1).positionInMeasure() - first.positionInMeasure())
                                * span > gap * .26f) continue;
                var a = localFramedEighth(labels, gray, width, height, measures, notes, measure,
                        x, tracked[0], gap, 1, false, !openingChord);
                if (a == null) continue;
                var b = localFramedEighth(labels, source, width, height, measures, notes, measure,
                        x, tracked[0], gap, 1, false, !openingChord);
                if (b != null && Math.abs(a.positionInMeasure() - b.positionInMeasure()) * span <= gap * .16f
                        && Math.abs(a.pageY() - b.pageY()) * height <= gap * .16f) {
                    recovered.add(a);
                    break;
                }
            }
        }
        if (recovered.isEmpty()) return rests;
        recovered.addAll(rests);
        recovered.sort(java.util.Comparator.comparingInt(ScoreRestEvent::measureIndex)
                .thenComparingDouble(ScoreRestEvent::positionInMeasure));
        return List.copyOf(recovered);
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
                var a = localFramedEighth(labels, gray, width, height, measures, notes, m, x, hint, gap, 2, true, false);
                if (a == null) continue;
                var b = source == gray ? a : localFramedEighth(labels, source, width, height, measures, notes, m, x, hint, gap, 2, true, false);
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

    private static boolean plainQuarter(ScoreNoteEvent note) {
        return note.beamCount() == 0 && note.unbeamedDurationBeats() == 1 && note.augmentationDots() == 0;
    }

    private static ScoreRestEvent localFramedEighth(
            byte[] labels, byte[] pixels, int width, int height, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, int measure, float x, float hint, float nominalGap, int staffCount, boolean dotted, boolean requireShift) {
        var frame = PrintedDirectionStaff.printedRules(pixels, width, height, x, hint, nominalGap);
        if (frame == null || Math.abs(frame[0] - hint) > nominalGap * .5f
                || requireShift && Math.abs(frame[0] - hint) < nominalGap * .30f) return null;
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
        var staff = new Staff(top, frame[0], gap, 0, staffCount);
        if (maxY - minY < gap * 1.45f || maxY - minY > gap * 2.05f) return null;
        if (!FlaggedRestContourEvidence.completeFlaggedRestContour(pixels, width, height, measures, notes, staff,
                scanTop, scanBottom, lines, left, right, minY, maxY, gap,
                true, false, false, false, false, false, ink, false, null)) return null;
        var bar = measures.get(measure);
        var dots = augmentationDots(pixels, width, height, staff, right, bar, notes, measure);
        if (dotted ? dots.size() != 1 || dots.get(0).x() - right > gap * 1.25f : !dots.isEmpty())
            return null;
        float position = ((left + right) * .5f / width - bar.left()) / (bar.right() - bar.left());
        return new ScoreRestEvent(measure, position, (minY + maxY) * .5f / height, (maxY - minY + 1f) / height,
                0, staffCount, dotted ? .75 : .5);
    }

    static List<InkDot> augmentationDots(
            byte[] gray,
            int width,
            int height,
            Staff staff,
            int restRight,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure) {
        return augmentationDots(
                gray, width, height, staff, restRight, region, notes, measure, null);
    }

    static List<InkDot> augmentationDots(
            byte[] gray,
            int width,
            int height,
            Staff staff,
            int restRight,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap();
        int left = Math.max(0, restRight + Math.max(2, Math.round(gap * .12f)));
        int right =
                Math.min(
                        width - 1,
                        Math.min(
                                Math.round(region.right() * width) - 1,
                                restRight + Math.round(gap * 2.4f)));
        int top = Math.max(0, Math.round(staff.top() + gap * 1.03f));
        int bottom = Math.min(height - 1, Math.round(staff.top() + gap * 1.97f));
        if (left >= right || top >= bottom)
            return (quarterBudget == null || quarterBudget.allocate(1, 128) ? List.of() : null);
        int w = right - left + 1, h = bottom - top + 1;
        boolean[] seen =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (w * h))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (w * h))))
                        ? new boolean[w * h]
                        : null);
        int[] stack =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (w * h))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (w * h))))
                        ? new int[w * h]
                        : null);
        // A dot can touch the antialiased edge of a thick staff rule. Exclude
        // only long rows at the expected rule height before tracing components;
        // otherwise that small round mark becomes a crop-wide rejected component.
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = top; y <= bottom; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                float nearestLine = staff.top() + Math.round((y - staff.top()) / gap) * gap;
                if (Math.abs(y - nearestLine) > gap * .2f) continue;
                int dark = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = 0; x < width; x++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    }
                }

                if (dark > width * .25f)
                    FaintQuarterRestInk.fill(
                            quarterBudget, seen, (y - top) * w, (y - top + 1) * w, true);
            }
        }

        List<InkDot> dots =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int seed = 0; seed < seen.length; seed++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int sx = seed % w, sy = seed / w;
                if (seen[seed] || (gray[(top + sy) * width + left + sx] & 255) >= 170) continue;
                int size = 0;
                stack[size++] = seed;
                seen[seed] = true;
                int area = 0, minX = w, maxX = -1, minY = h, maxY = -1;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    while (size > 0) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int at = stack[--size], x = at % w, y = at / w;
                        area++;
                        minX = Math.min(minX, x);
                        maxX = Math.max(maxX, x);
                        minY = Math.min(minY, y);
                        maxY = Math.max(maxY, y);
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int dy = -1; dy <= 1; dy++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                {
                                    if (quarterBudget != null)
                                        FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                    for (int dx = -1; dx <= 1; dx++) {
                                        if (quarterBudget != null)
                                            FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                                        int nx = x + dx, ny = y + dy;
                                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                                        int next = ny * w + nx;
                                        if (!seen[next]
                                                && (gray[(top + ny) * width + left + nx] & 255)
                                                        < 170) {
                                            seen[next] = true;
                                            stack[size++] = next;
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                int dw = maxX - minX + 1, dh = maxY - minY + 1;
                if (minX == 0
                        || maxX == w - 1
                        || minY == 0
                        || maxY == h - 1
                        || dw < gap * .16f
                        || dh < gap * .16f
                        || dw > gap * .7f
                        || dh > gap * .7f
                        || dw > dh * 2
                        || dh > dw * 2
                        || area < gap * gap * .025f
                        || area > gap * gap * .32f
                        || area < dw * dh * .5f) continue;
                float x = left + (minX + maxX) * .5f, y = top + (minY + maxY) * .5f;
                if (Math.abs(y - (staff.top() + gap * 1.5f)) > gap * .25f) continue;
                boolean ownedByNote = false;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
                    for (ScoreNoteEvent note : notes) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (note.measureIndex() == measure
                                && note.staffIndex() == staff.index()
                                && note.staffCount() == staff.count()) {
                            float nx =
                                    (region.left()
                                                    + note.positionInMeasure()
                                                            * (region.right() - region.left()))
                                            * width;
                            if (Math.abs(nx - x) < gap * .65f) {
                                ownedByNote = true;
                                break;
                            }
                        }
                    }
                }

                if (!ownedByNote)
                    FaintQuarterRestInk.add(
                            quarterBudget,
                            dots,
                            (quarterBudget == null || quarterBudget.allocate(1, 256)
                                    ? new InkDot(x, y)
                                    : null));
            }
        }

        FaintQuarterRestInk.sort(
                quarterBudget,
                dots,
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? java.util.Comparator.comparingDouble(InkDot::x)
                        : null));
        List<InkDot> accepted =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<>()
                        : null);
        float previous = restRight;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (InkDot dot : dots) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                float distance = dot.x() - previous;
                if (accepted.isEmpty()
                        ? distance < gap * .25f || distance > gap * 1.3f
                        : distance < gap * .4f || distance > gap * 1.1f) continue;
                FaintQuarterRestInk.add(quarterBudget, accepted, dot);
                previous = dot.x();
                if (accepted.size() == 2) break;
            }
        }

        return (quarterBudget == null
                        || quarterBudget.allocate(
                                1L + 4L * (accepted).size(), 128L + 32L * (accepted).size())
                ? List.copyOf(accepted)
                : null);
    }

    /**
     * A half-rest is a filled rectangle sitting on the middle staff rule. Require flat, wide rows:
     * an oval head or thin articulation is not a rest.
     */
    private static boolean halfRest(
            Staff staff,
            int top,
            boolean[] line,
            int[] ink,
            int left,
            int right,
            int minY,
            int maxY) {
        return halfRest(staff, top, line, ink, left, right, minY, maxY, null);
    }

    private static boolean halfRest(
            Staff staff,
            int top,
            boolean[] line,
            int[] ink,
            int left,
            int right,
            int minY,
            int maxY,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap(), middle = staff.top() + 2 * gap;
        int h = maxY - minY + 1, w = right - left + 1;
        // The last retained row lies on an integer raster after line-edge removal.
        // Round its allowed distance up so a fractional staff gap cannot reject
        // an otherwise complete rectangle by less than one pixel.
        if (h < gap * .25f
                || h > gap * .65f
                || minY < middle - gap * .7f
                || maxY > middle
                || middle - maxY > Math.ceil(gap * .25f)) return false;
        int rows = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = minY; y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (!line[y - top]) {
                    if (ink[y - top] < w * .80f) return false;
                    rows++;
                }
            }
        }

        return rows >= Math.max(3, Math.round(gap * .25f));
    }

    /**
     * A whole-rest rectangle hangs below the second rule, unlike a half rest resting above the
     * middle rule. Retain the same flat-row/height proof.
     */
    private static int[] wholeRest(
            byte[] gray, int width, Staff staff, int top, int[] ink, int left, int right) {
        return wholeRest(gray, width, staff, top, ink, left, right, null);
    }

    private static int[] wholeRest(
            byte[] gray,
            int width,
            Staff staff,
            int top,
            int[] ink,
            int left,
            int right,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float gap = staff.gap(), rule = staff.top() + gap;
        int w = right - left + 1, first = ink.length + top, last = -1, outside = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = 0; i < ink.length; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int y = top + i;
                if (y >= rule && y <= rule + gap * .7f && ink[i] >= w * .45f) {
                    first = Math.min(first, y);
                    last = y;
                }
            }
        }

        if (last < first) return null;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = 0; i < ink.length; i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (top + i < first || top + i > last) outside += ink[i];
            }
        }

        // An isolated scan speck is not part of the hanging rectangle; a stem,
        // hook, oval edge or any substantial disconnected ink still rejects it.
        if (outside > Math.max(1, Math.round(gap * .12f))) return null;
        int minY = first, maxY = last, h = maxY - Math.round(rule);
        if (h < gap * .25f
                || h > gap * .65f
                || maxY > rule + gap * .7f
                || minY < rule
                || minY - rule > Math.ceil(gap * .25f)) return null;
        // A detached rectangle between the rules is not a hanging rest. The
        // broad rule mask may hide the join, so inspect the original pixels.
        int blankRows = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = Math.max(0, Math.round(rule) + 1); y < minY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int dark = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = left; x <= right; x++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    }
                }

                if (dark < w * .8f && ++blankRows > 1) return null;
            }
        }

        int rows = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = Math.max(0, Math.round(rule) + 1); y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int dark = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int x = left; x <= right; x++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    }
                }

                if (dark < w * .80f) {
                    if (y >= minY && (y != maxY || dark < w * .45f)) return null;
                } else rows++;
            }
        }

        return rows >= Math.max(3, Math.round(gap * .25f))
                ? (quarterBudget == null
                                || quarterBudget.allocate(
                                        (Math.max(0L, (long) (2))) + 1,
                                        32L * 1 + 8L * (Math.max(0L, (long) (2))))
                        ? new int[] {minY, maxY}
                        : null)
                : null;
    }

    /** One isolated retained pixel cannot extend an otherwise provable quarter-rest contour. */
    static int quarterTailWithoutSpeck(int[] ink, int top, int minY, int maxY, float gap) {
        return quarterTailWithoutSpeck(ink, top, minY, maxY, gap, null);
    }

    static int quarterTailWithoutSpeck(
            int[] ink,
            int top,
            int minY,
            int maxY,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (ink == null
                || !Float.isFinite(gap)
                || gap < 4
                || minY < top
                || maxY - top >= ink.length
                || maxY < minY
                || ink[maxY - top] != 1) return maxY;
        int tail = maxY - 1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (tail >= minY && ink[tail - top] == 0) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                tail--;
            }
        }

        return tail - minY + 1 >= gap * 2.1f && maxY - tail >= Math.ceil(gap * .25f) ? tail : maxY;
    }

    /** A detached narrow remnant immediately below a proved bottom rule is not a rest tail. */
    static int quarterTailWithoutRuleEdge(
            int[] ink, boolean[] line, int top, int minY, int maxY, float gap, float staffBottom) {
        return quarterTailWithoutRuleEdge(ink, line, top, minY, maxY, gap, staffBottom, null);
    }

    static int quarterTailWithoutRuleEdge(
            int[] ink,
            boolean[] line,
            int top,
            int minY,
            int maxY,
            float gap,
            float staffBottom,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (ink == null
                || line == null
                || ink.length != line.length
                || !Float.isFinite(gap)
                || !Float.isFinite(staffBottom)
                || gap < 4
                || minY < top
                || maxY <= minY
                || maxY - top >= ink.length
                || maxY - top < 1
                || ink[maxY - top] < 1
                || ink[maxY - top] > Math.floor(gap * .25f)
                || !line[maxY - top - 1]
                || Math.abs(maxY - staffBottom) > gap * .35f) return maxY;
        int tail = maxY - 1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (tail >= minY && ink[tail - top] == 0) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                tail--;
            }
        }

        return maxY - tail >= Math.ceil(gap * .5f)
                        && tail - minY + 1 >= gap * 2.1f
                        && tail < staffBottom - gap * .35f
                ? tail
                : maxY;
    }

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
    /** Prove a closing divider from its shaft and terminating staff rules. */
    private static boolean closingDividerOwnsShortRest(byte[] ink, int width, int height,
            Staff staff, int left, int right, int minY, int maxY, float closingX) {
        float gap = staff.gap();
        if (gap < 8 || gap > 32 || closingX - (left + right) * .5f > gap * .92f) return false;
        int reach = Math.round(gap * 1.22f), shoulder = Math.round(gap * .36f);
        int outside = Math.round(gap * .65f), tolerance = Math.max(2, Math.round(gap * .20f));
        int top = Math.round(staff.top()), bottom = Math.round(staff.bottom());
        if (top - tolerance < 0 || bottom + tolerance >= height) return false;
        for (int x = Math.max(left, Math.round(closingX - gap * .47f));
                x <= Math.min(right, Math.round(closingX + gap * .25f)); x++) {
            if (x - reach < 0 || x + outside >= width
                    || !RestShaftEvidence.staffSpanningShaft(ink, width, height, x, x, top, bottom - 1)) continue;
            int endingRules = 0;
            for (int line = 0; line < 5; line++) {
                int expected = Math.round(staff.top() + gap * line);
                for (int y = expected - tolerance; y <= expected + tolerance; y++) {
                    int incoming = 0, outgoing = 0;
                    for (int col = x - reach; col <= x - shoulder; col++)
                        if ((ink[y * width + col] & 255) < 172) incoming++;
                    for (int col = x + shoulder; col <= x + outside; col++)
                        if ((ink[y * width + col] & 255) < 172) outgoing++;
                    if (incoming >= (reach - shoulder + 1) * .77f && outgoing <= 1) {
                        endingRules++;
                        break;
                    }
                }
            }
            if (endingRules < 4) continue;
            int branch = 0;
            boolean hasIndependentInk = false;
            for (int y = minY; y <= maxY; y++) {
                float nearest = staff.top() + Math.round((y - staff.top()) / gap) * gap;
                int dark = 0;
                if (Math.abs(y - nearest) > tolerance) {
                    for (int col = left; col <= right; col++) {
                        if (Math.abs(col - x) > shoulder && (ink[y * width + col] & 255) < 168) dark++;
                    }
                }
                branch = dark >= Math.max(3, Math.round(gap * .22f)) ? branch + 1 : 0;
                if (branch >= Math.max(2, Math.round(gap * .12f))) {
                    hasIndependentInk = true;
                    break;
                }
            }
            if (!hasIndependentInk) return true;
        }
        return false;
    }


}
