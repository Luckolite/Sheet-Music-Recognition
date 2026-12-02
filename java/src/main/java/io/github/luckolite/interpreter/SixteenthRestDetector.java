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
        staffs = printedRestFrames(gray, width, height, staffs);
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
                            ? supportedCoreFlat(gray, width, height, measures, staff, notes)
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

    /** Ordinary standing plates only. These seeds do not bypass any original inspectOwned guard. */
    private static Detection supportedCoreFlat(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            Staff staff,
            List<ScoreNoteEvent> notes) {
        float gap = staff.gap();
        if (!Float.isFinite(staff.top())
                || !Float.isFinite(staff.bottom())
                || gap < 4
                || gap > 64
                || staff.index() < 0
                || staff.count() <= staff.index()) return new Detection(List.of(), List.of());
        int top = Math.max(0, Math.round(staff.top() + gap * .25f));
        int bottom = Math.min(height - 1, Math.round(staff.bottom() + gap * .3f));
        if (bottom < top || bottom - top + 1 > Math.ceil(4.5d * gap) + 4)
            return new Detection(List.of(), List.of());
        boolean[] narrow = new boolean[bottom - top + 1], wide = new boolean[narrow.length];
        for (int y = top; y <= bottom; y++) {
            int dark = 0, longest = 0, run = 0;
            for (int x = 0; x < width; x++)
                if ((gray[y * width + x] & 255) < 170) {
                    dark++;
                    longest = Math.max(longest, ++run);
                } else run = 0;
            float nearest = staff.top() + Math.round((y - staff.top()) / gap) * gap;
            boolean supported = dark > width * .25f || longest >= gap * 5;
            narrow[y - top] = Math.abs(y - nearest) <= gap * .2f && supported;
            wide[y - top] = Math.abs(y - nearest) <= gap * .35f && supported;
        }
        List<boolean[]> masks = new ArrayList<>();
        masks.add(narrow);
        if (!java.util.Arrays.equals(narrow, wide)) masks.add(wide);
        boolean[] edge =
                RestStaffRuleEdge.extend(gray, width, height, top, staff.top(), gap, narrow);
        if (!java.util.Arrays.equals(edge, narrow) && !java.util.Arrays.equals(edge, wide))
            masks.add(edge);
        boolean[] contrast =
                RestStaffRuleEdge.extendContrasted(
                        gray, width, height, top, staff.top(), gap, narrow);
        if (masks.stream().noneMatch(mask -> java.util.Arrays.equals(mask, contrast)))
            masks.add(contrast);
        // Complete maximal raw row runs in the union of the existing rule and body-height search
        // bounds.
        int first = Math.max(top, (int) Math.ceil(staff.top() + 2 * gap - gap * .90f));
        int last = Math.min(bottom, (int) Math.floor(staff.top() + 2 * gap + gap * .25f));
        java.util.Set<Long> seen = new java.util.HashSet<>();
        List<int[]> proposals = new ArrayList<>();
        for (int y = first; y <= last; y++)
            for (int x = 0; x < width; ) {
                if ((gray[y * width + x] & 255) >= 170) {
                    x++;
                    continue;
                }
                int left = x;
                while (x < width && (gray[y * width + x] & 255) < 170) x++;
                int right = x - 1, count = right - left + 1;
                if (left == 0 || right == width - 1 || count < gap * .7f || count > gap * 1.6f)
                    continue;
                long key = ((long) left << 32) | (right & 0xffffffffL);
                if (seen.add(key)) {
                    if (proposals.size() == 256) return new Detection(List.of(), List.of());
                    proposals.add(new int[] {left, right});
                }
            }
        List<ScoreRestEvent> rests = new ArrayList<>();
        List<RestDot> dots = new ArrayList<>();
        for (boolean[] mask : masks)
            for (int[] proposal : proposals) {
                int left = proposal[0], right = proposal[1];
                int[] ink = new int[bottom - top + 1];
                for (int y = top; y <= bottom; y++)
                    if (!mask[y - top])
                        for (int x = left; x <= right; x++)
                            if ((gray[y * width + x] & 255) < 170) ink[y - top]++;
                int[] core =
                        HalfRestRuleBody.findSupportedCore(
                                gray, width, height, staff.top(), gap, left, right, top, ink);
                if (core == null) continue;
                inspectOwnedMode(
                        gray,
                        gray,
                        width,
                        height,
                        measures,
                        notes,
                        staff,
                        top,
                        bottom,
                        mask,
                        left,
                        right,
                        rests,
                        dots,
                        true,
                        false,
                        false,
                        true,
                        false,
                        false,
                        false,
                        (staff.top() + staff.bottom()) * .5f / height,
                        false,
                        core);
            }
        return collected(rests, dots);
    }

    /** Keep rest masks aligned to five actual raster rules, independently of pitch fitting. */
    private static List<Staff> printedRestFrames(
            byte[] gray, int width, int height, List<Staff> staffs) {
        if (gray == null || gray.length != (long) width * height || staffs == null) return staffs;
        var printed = RawStaffLineDetector.detect(gray, width, height);
        var result = new ArrayList<Staff>();
        for (var staff : staffs) {
            if (staff.pitchTrack() != null && !FlatRestRulePlane.trackFitsSeed(staff, width)) {
                result.add(staff);
                continue;
            }
            RawStaffLineDetector.StaffLines match = null;
            boolean ambiguous = false;
            for (var candidate : printed) {
                if (Math.abs(candidate.gap() - staff.gap()) > staff.gap() * .05f
                        || Math.abs(candidate.top() - staff.top()) > staff.gap() * .15f
                        || Math.abs(candidate.bottom() - staff.bottom()) > staff.gap() * .15f)
                    continue;
                boolean complete = true;
                for (int y : candidate.rows()) {
                    int ink = 0;
                    for (int x = 0; x < width; x++) if ((gray[y * width + x] & 255) < 170) ink++;
                    if (ink < Math.max(24, width * .25f)) complete = false;
                }
                if (!complete) continue;
                if (staff.pitchTrack() != null
                        && !FlatRestRulePlane.proved(
                                gray, width, height, candidate.rows(), candidate.gap())) continue;
                if (match != null) {
                    ambiguous = true;
                    break;
                }
                match = candidate;
            }
            result.add(
                    match == null || ambiguous
                            ? staff
                            : new Staff(
                                    match.top(),
                                    match.bottom(),
                                    match.gap(),
                                    staff.index(),
                                    staff.count()));
        }
        return List.copyOf(result);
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
        var joined = joinedEighthRests(gray, width, height, measures, staffs, notes);
        joined.addAll(independentUpQuarterRests(gray, width, height, measures, staffs, notes));
        joined.addAll(independentDownQuarterContacts(gray, width, height, measures, staffs, notes));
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
                if (continuedRecoveredTail(paper, width, height, measures, staffs, rest)) continue;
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
                            || continuedRecoveredTail(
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
                if (!completeRecoveredQuarter(rest, duplicate)) continue;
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
                float[] frame = restFrame(staff, center);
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
                                augmentationDots(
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

    private static float[] restFrame(Staff staff, float x) {
        return staff.pitchTrack() == null
                ? new float[] {staff.bottom(), staff.gap()}
                : staff.pitchTrack().at(x);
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

    private static boolean completeRecoveredQuarter(ScoreRestEvent full, ScoreRestEvent cropped) {
        if (full.durationBeats() != 1
                || (cropped.durationBeats() != .25 && cropped.durationBeats() != .5)
                || full.pageHeight() <= cropped.pageHeight() * 1.1f) return false;
        float fullTop = full.pageY() - full.pageHeight() * .5f;
        float fullBottom = full.pageY() + full.pageHeight() * .5f;
        float croppedTop = cropped.pageY() - cropped.pageHeight() * .5f;
        float croppedBottom = cropped.pageY() + cropped.pageHeight() * .5f;
        return fullTop <= croppedTop + .000001f && fullBottom >= croppedBottom - .000001f;
    }

    /**
     * Recover an occluded eighth-rest bulb only from its separate diagonal tail, a continuing
     * quarter shaft, and an owned printed rest-plus-two-note triplet.
     */

    /** A lowered bulb can generate a compact false notehead while its tail crosses the last rule. */
    static ScoreRestEvent loweredLeadingEighth(
            byte[] gray, int width, int height, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, Staff staff, ScoreNoteEvent head, float headX) {
        int measure = head.measureIndex();
        MeasureRegion region = measures.get(measure);
        float[] frame = restFrame(staff, headX);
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
        if (!completeFlaggedRestContour(gray, width, height, measures, notes, lowered, top, end,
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

    /** A separately proved quarter shaft cannot own a complete eighth-rest body beside it. */
    private static List<ScoreRestEvent> independentUpQuarterRests(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        var found = new ArrayList<ScoreRestEvent>();
        if (gray == null || (long) width * height != gray.length || notes == null) return found;
        for (var owner : notes) {
            if (owner == null
                    || owner.kind() != ScoreNoteEvent.Kind.PITCHED
                    || owner.beamCount() != 0
                    || owner.unbeamedDurationBeats() != 1
                    || owner.augmentationDots() != 0
                    || owner.tupletDivisor() != 1
                    || owner.tupletNormalNotes() != 1
                    || owner.crossStaffBeam()
                    || owner.tiedFromPrevious()
                    || (owner.articulations() & NoteOrnament.GRACE) != 0
                    || owner.measureIndex() < 0
                    || owner.measureIndex() >= measures.size()
                    || !Float.isFinite(owner.positionInMeasure())
                    || owner.positionInMeasure() < 0
                    || owner.positionInMeasure() > 1
                    || !Float.isFinite(owner.pageY())) continue;
            var region = measures.get(owner.measureIndex());
            float
                    hx =
                            (region.left()
                                            + owner.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width,
                    hy = owner.pageY() * height;
            if (!Float.isFinite(hx) || !Float.isFinite(hy)) continue;
            for (var staff : staffs) {
                if (staff.index() != owner.staffIndex() || staff.count() != owner.staffCount())
                    continue;
                float[] frame = restFrame(staff, hx);
                float gap = frame[1];
                if (!Float.isFinite(gap)
                        || gap < 4
                        || gap > height * .25f
                        || !Float.isFinite(frame[0])
                        || hy < frame[0] - 6 * gap
                        || hy > frame[0] + 2 * gap
                        || PrintedStemDirection.detect(gray, width, height, hx, hy, gap) != 1)
                    continue;
                int shaftTop = Math.round(hy - gap * 2.8f),
                        shaftBottom = Math.round(hy - gap * .45f);
                if (shaftTop < 0 || shaftBottom >= height) continue;
                int stemLeft = -1, stemRight = -1;
                for (int x = Math.max(0, Math.round(hx + gap * .4f));
                        x <= Math.min(width - 1, Math.round(hx + gap * .85f));
                        x++) {
                    int dark = 0;
                    for (int y = shaftTop; y <= shaftBottom; y++)
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    if (dark >= (shaftBottom - shaftTop + 1) * .9f) {
                        if (stemLeft < 0) stemLeft = x;
                        stemRight = x;
                    }
                }
                if (stemLeft < 0 || stemRight - stemLeft + 1 > gap * .25f) continue;
                int left = Math.max(0, Math.round(hx - gap * 1.1f));
                int right = stemLeft - Math.max(2, Math.round(gap * .12f));
                int top = Math.max(0, Math.round(hy - gap * 2.65f));
                int bottom = Math.min(height - 1, Math.round(hy - gap * .35f));
                if (right <= left
                        || top >= bottom
                        || bottom > region.bottom() * height
                        || top < region.top() * height
                        || left < region.left() * width
                        || right > region.right() * width) continue;
                boolean[] line = new boolean[bottom - top + 1];
                float printedTop = frame[0] - 4 * gap;
                for (int y = top; y <= bottom; y++)
                    for (int j = 0; j < 5; j++)
                        if (Math.abs(y - (printedTop + j * gap)) <= Math.max(1, gap * .12f))
                            line[y - top] = true;

                // A bare quarter shaft needs no page-sized scratch plane.
                // Any accepted rounded bulb must first have visible width away from its head.
                boolean bulbSeed = false;
                for (int y = top; y <= Math.min(bottom, Math.round(hy - gap * .9f)); y++) {
                    if (line[y - top]) continue;
                    int dark = 0;
                    for (int x = left; x <= right; x++)
                        if ((gray[y * width + x] & 255) < 170) dark++;
                    if (dark >= Math.max(2, Math.round(gap * .4f))) {
                        bulbSeed = true;
                        break;
                    }
                }
                if (!bulbSeed) continue;
                // Remove only the physically continuous independent shaft from a local copy.
                // The known lower head is excluded from this local component plane;
                // the upper glyph must still pass every bulb/tail contour check;
                // the caller plane and all other owners survive.
                byte[] separate = gray.clone();
                for (int y = shaftTop; y <= shaftBottom; y++)
                    for (int x = stemLeft; x <= stemRight; x++)
                        separate[y * width + x] = (byte) 255;
                for (int y = Math.max(0, (int) Math.ceil(hy - gap * .7f));
                        y <= Math.min(height - 1, Math.round(hy + gap * .6f));
                        y++)
                    for (int x = Math.max(0, Math.round(hx - gap * .9f));
                            x <= Math.min(width - 1, Math.round(hx + gap * .9f));
                            x++) separate[y * width + x] = (byte) 255;

                var kept = new ArrayList<>(notes);
                kept.remove(owner);

                int inkLeft = right + 1,
                        inkRight = left - 1,
                        inkTop = bottom + 1,
                        inkBottom = top - 1;
                for (int y = top; y <= bottom; y++)
                    if (!line[y - top])
                        for (int x = left; x <= right; x++)
                            if ((separate[y * width + x] & 255) < 170) {
                                inkLeft = Math.min(inkLeft, x);
                                inkRight = Math.max(inkRight, x);
                                inkTop = Math.min(inkTop, y);
                                inkBottom = Math.max(inkBottom, y);
                            }
                if (inkLeft > inkRight
                        || inkTop > inkBottom
                        || inkTop <= top
                        || inkBottom >= bottom) continue;
                // Existing complete-bulb/tail checks can bridge verified ruled-row gaps.
                // Component flood fill need not join an occluding ruled row to a note owner.
                for (var body :
                        List.of(new SeparatedRestInk.Body(inkLeft, inkRight, inkTop, inkBottom))) {

                    if (body.bottom() - body.top() < gap * 1.3f
                            || body.bottom() - body.top() > gap * 2.2f
                            || body.right() - body.left() < gap * .7f
                            || body.right() - body.left() > gap * 1.6f) continue;
                    var local =
                            new Staff(
                                    body.top() - gap,
                                    body.top() + 3 * gap,
                                    gap,
                                    staff.index(),
                                    staff.count());
                    List<ScoreRestEvent> candidates = new ArrayList<>();
                    inspect(
                            separate,
                            width,
                            height,
                            measures,
                            kept,
                            local,
                            top,
                            bottom,
                            line,
                            body.left(),
                            body.right(),
                            candidates,
                            new ArrayList<>(),
                            true,
                            false,
                            false,
                            false,
                            true,
                            false,
                            false,
                            (frame[0] - 2 * gap) / height,
                            false);
                    for (var rest : candidates)
                        if (rest.durationBeats() == .5
                                && rest.measureIndex() == owner.measureIndex()
                                && rest.staffIndex() == owner.staffIndex()
                                && rest.staffCount() == owner.staffCount()) found.add(rest);
                }
            }
        }
        return found;
    }

    /** A separate downward quarter can occlude the lower foot of another voice's rest. */
    private static List<ScoreRestEvent> independentDownQuarterContacts(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        var found = new ArrayList<ScoreRestEvent>();
        if (gray == null || gray.length != (long) width * height || notes == null) return found;
        for (var owner : notes) {
            if (owner == null
                    || owner.kind() != ScoreNoteEvent.Kind.PITCHED
                    || owner.beamCount() != 0
                    || owner.unbeamedDurationBeats() != 1
                    || owner.augmentationDots() != 0
                    || owner.tupletDivisor() != 1
                    || owner.tupletNormalNotes() != 1
                    || owner.crossStaffBeam()
                    || owner.tiedFromPrevious()
                    || (owner.articulations() & NoteOrnament.GRACE) != 0
                    || owner.measureIndex() < 0
                    || owner.measureIndex() >= measures.size()
                    || !Float.isFinite(owner.positionInMeasure())
                    || owner.positionInMeasure() < 0
                    || owner.positionInMeasure() > 1
                    || !Float.isFinite(owner.pageY())) continue;
            var region = measures.get(owner.measureIndex());
            float hx =
                    (region.left() + owner.positionInMeasure() * (region.right() - region.left()))
                            * width;
            float hy = owner.pageY() * height;
            for (var staff : staffs) {
                if (staff.index() != owner.staffIndex() || staff.count() != owner.staffCount())
                    continue;
                float[] frame = restFrame(staff, hx);
                float gap = frame[1], printedTop = frame[0] - 4 * gap;
                if (!Float.isFinite(gap)
                        || gap < 4
                        || gap > height * .25f
                        || !Float.isFinite(frame[0])
                        || !Float.isFinite(hx)
                        || !Float.isFinite(hy)
                        || PrintedStemDirection.detect(gray, width, height, hx, hy, gap) != -1)
                    continue;
                int left = Math.max(0, Math.round(hx - gap * 1.1f));
                int right = Math.min(width - 1, Math.round(hx + gap * .9f));
                int top = Math.max(0, Math.round(hy - gap * 2.8f)),
                        bottom = Math.min(height - 1, Math.round(hy + gap * .6f));
                if (left < region.left() * width
                        || right > region.right() * width
                        || top < region.top() * height
                        || bottom > region.bottom() * height) continue;
                boolean[] line = new boolean[bottom - top + 1];
                for (int y = top; y <= bottom; y++)
                    for (int j = 0; j < 5; j++)
                        if (Math.abs(y - (printedTop + j * gap)) <= Math.max(1, gap * .12f))
                            line[y - top] = true;
                int[] counts = new int[line.length],
                        ls = new int[line.length],
                        rs = new int[line.length];
                java.util.Arrays.fill(ls, right + 1);
                java.util.Arrays.fill(rs, left - 1);
                for (int y = top; y <= bottom; y++)
                    if (!line[y - top])
                        for (int x = left; x <= right; x++)
                            if ((gray[y * width + x] & 255) < 170) {
                                counts[y - top]++;
                                ls[y - top] = Math.min(ls[y - top], x);
                                rs[y - top] = Math.max(rs[y - top], x);
                            }
                int headTop = -1, headRows = 0;
                for (int y = Math.max(top, Math.round(hy - gap * .65f)); y <= bottom; y++)
                    if (!line[y - top]) {
                        if (headTop < 0 && counts[y - top] >= gap * .35f) headTop = y;
                        if (Math.abs(y - hy) < gap * .45f
                                && counts[y - top] >= gap
                                && counts[y - top] <= gap * 1.85f) headRows++;
                    }
                if (headTop < 0
                        || headRows < 3
                        || headTop > hy - gap * .2f
                        || headTop < hy - gap * .65f) continue;
                int inkTop = headTop,
                        inkBottom = top - 1,
                        inkLeft = right + 1,
                        inkRight = left - 1,
                        peak = -1,
                        peakCount = 0;
                for (int y = top; y < headTop; y++)
                    if (!line[y - top] && counts[y - top] > 0) {
                        inkTop = Math.min(inkTop, y);
                        inkBottom = y;
                        inkLeft = Math.min(inkLeft, ls[y - top]);
                        inkRight = Math.max(inkRight, rs[y - top]);
                        if (counts[y - top] > peakCount) {
                            peakCount = counts[y - top];
                            peak = y;
                        }
                    }
                if (peak >= 0) {
                    int plateauLast = peak;
                    for (int y = peak + 1; y < headTop; y++) {
                        if (line[y - top]) continue;
                        if (counts[y - top] != peakCount) break;
                        plateauLast = y;
                    }
                    peak = (peak + plateauLast) / 2;
                }
                if (inkTop <= top
                        || inkBottom < headTop - 3
                        || peak < 0
                        || peakCount < gap * .6f
                        || peakCount > gap * 1.3f
                        || inkRight - inkLeft < gap * .7f
                        || inkRight - inkLeft > gap * 1.6f
                        || inkBottom - inkTop < gap
                        || inkBottom - inkTop > gap * 1.8f
                        || peak - inkTop < gap * .2f
                        || peak - inkTop > gap * .65f
                        || inkBottom - peak < gap * .55f
                        || inkBottom - peak > gap * 1.35f) continue;
                int tailFirst = -1, tailLast = -1, tailRows = 0;
                boolean bad = false;
                for (int y = peak + Math.max(2, Math.round(gap * .3f)); y < headTop; y++)
                    if (!line[y - top]) {
                        if (counts[y - top] < 1 || counts[y - top] > gap * .35f) {
                            bad = true;
                            break;
                        }
                        if (tailFirst < 0) tailFirst = y;
                        tailLast = y;
                        tailRows++;
                        if (tailFirst != y) {
                            float before = (ls[tailFirst - top] + rs[tailFirst - top]) * .5f;
                            float now = (ls[y - top] + rs[y - top]) * .5f;
                            if (now > before + gap * .1f) {
                                bad = true;
                                break;
                            }
                        }
                    }
                if (bad || tailRows < Math.max(3, Math.round(gap * .3f)) || tailLast < 0) continue;
                float lastX = (ls[tailLast - top] + rs[tailLast - top]) * .5f;
                float firstX = (ls[tailFirst - top] + rs[tailFirst - top]) * .5f;
                // A rest tail descends leftward. A straight shaft is not that evidence.
                if (firstX - lastX < Math.max(1, gap * .1f)) continue;
                // Prove leftward motion before the occluding head's rounded rim.
                // Its first few pixels must not provide the diagonal evidence.
                int interiorLast = -1;
                for (int y = tailFirst; y <= headTop - Math.max(2, Math.round(gap * .25f)); y++)
                    if (!line[y - top]) interiorLast = y;
                if (interiorLast <= tailFirst) continue;
                float interiorX = (ls[interiorLast - top] + rs[interiorLast - top]) * .5f;
                if (firstX - interiorX < Math.max(1, gap * .06f)) continue;
                if (inkRight - lastX < gap * .2f || Math.abs(lastX - hx) > gap * .65f) continue;
                // The last independently visible tail pixel must enter the measured head body.
                boolean contact = false;
                for (int x = Math.max(left, Math.round(lastX) - 1);
                        x <= Math.min(right, Math.round(lastX) + 1);
                        x++) if ((gray[headTop * width + x] & 255) < 170) contact = true;
                if (!contact) continue;
                boolean otherOwner = false;
                for (var n : notes)
                    if (n != owner && n.measureIndex() == owner.measureIndex()) {
                        float
                                x =
                                        (region.left()
                                                        + n.positionInMeasure()
                                                                * (region.right() - region.left()))
                                                * width,
                                y = n.pageY() * height;
                        if (Math.abs(x - (inkLeft + inkRight) * .5f) < gap * .8f
                                && y >= inkTop - gap * .5f
                                && y <= inkBottom + gap * .5f) {
                            otherOwner = true;
                            break;
                        }
                    }
                if (otherOwner) continue;
                float centerX = (inkLeft + inkRight) * .5f / width;
                found.add(
                        new ScoreRestEvent(
                                owner.measureIndex(),
                                (centerX - region.left()) / (region.right() - region.left()),
                                (inkTop + inkBottom) * .5f / height,
                                (inkBottom - inkTop + 1f) / height,
                                owner.staffIndex(),
                                owner.staffCount(),
                                .5));
            }
        }
        return found;
    }

    private static List<ScoreRestEvent> joinedEighthRests(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            List<ScoreNoteEvent> notes) {
        var result = new ArrayList<ScoreRestEvent>();
        if (gray == null || (long) width * height != gray.length || notes == null) return result;
        for (var owner : notes) {
            if (owner.beamCount() != 0
                    || owner.unbeamedDurationBeats() != 1
                    || owner.augmentationDots() != 0
                    || owner.crossStaffBeam()
                    || (owner.articulations() & NoteOrnament.GRACE) != 0
                    || owner.measureIndex() < 0
                    || owner.measureIndex() >= measures.size()) continue;
            var region = measures.get(owner.measureIndex());
            float hx =
                    (region.left() + owner.positionInMeasure() * (region.right() - region.left()))
                            * width;
            float hy = owner.pageY() * height;
            for (var staff : staffs) {
                if (staff.index() != owner.staffIndex() || staff.count() != owner.staffCount())
                    continue;
                float[] frame =
                        staff.pitchTrack() == null
                                ? new float[] {staff.bottom(), staff.gap()}
                                : staff.pitchTrack().at(hx);
                float gap = frame[1], top = frame[0] - gap * 4;
                if (gap < 4 || !Float.isFinite(gap)) continue;
                boolean independentUp =
                        independentUpQuarterHead(gray, width, height, owner, hx, hy, gap, top);
                for (int level = 0; level <= (independentUp ? 5 : 4); level++) {
                    int foot = Math.round(top + level * gap);
                    if (foot - hy < gap * .8f || foot - hy > gap * 2.3f) continue;
                    int
                            start =
                                    Math.max(
                                            Math.round(hy + gap * (independentUp ? .6f : .5f)),
                                            foot - Math.round(gap * .9f)),
                            end = foot - 2;
                    if (start < 0 || end >= height || end - start < gap * .7f) continue;
                    float tail = joinedRestTail(gray, width, height, hx, start, end, gap);
                    if (!Float.isFinite(tail)
                            || !(independentUp
                                    || continuingQuarterShaft(
                                            gray, width, height, hx, hy, tail, foot, gap)))
                        continue;
                    float x = tail / width,
                            pos = (x - region.left()) / (region.right() - region.left());
                    if (pos < 0 || pos > 1) continue;
                    var candidate =
                            new ScoreRestEvent(
                                    owner.measureIndex(),
                                    pos,
                                    (foot - gap * .925f) / height,
                                    gap * 1.85f / height,
                                    owner.staffIndex(),
                                    owner.staffCount(),
                                    .5);
                    boolean duplicate =
                            result.stream()
                                    .anyMatch(
                                            r ->
                                                    r.measureIndex() == candidate.measureIndex()
                                                            && r.staffIndex()
                                                                    == candidate.staffIndex()
                                                            && r.staffCount()
                                                                    == candidate.staffCount()
                                                            && Math.abs(r.positionInMeasure() - pos)
                                                                    < .018f);
                    if (duplicate) continue;
                    var rhythm =
                            TripletRhythmDetector.withRests(
                                    notes, List.of(candidate), measures, gray, width, height);
                    if (Math.abs(rhythm.rests().get(0).durationBeats() - 1. / 3) > .00001) continue;
                    var following = new ArrayList<ScoreNoteEvent>();
                    for (int i = 0; i < notes.size(); i++) {
                        var n = notes.get(i);
                        var marked = rhythm.notes().get(i);
                        if (n.measureIndex() == owner.measureIndex()
                                && n.staffIndex() == owner.staffIndex()
                                && n.staffCount() == owner.staffCount()
                                && n.beamCount() == 1
                                && n.positionInMeasure() > pos + .018f
                                && marked.tupletDivisor() == 3
                                && marked.tupletNormalNotes() == 2) following.add(n);
                        if (n.measureIndex() == owner.measureIndex()
                                && n.staffIndex() == owner.staffIndex()
                                && n.staffCount() == owner.staffCount()
                                && n.beamCount() == 0
                                && Math.abs(n.positionInMeasure() - pos) < .018f
                                && marked.tupletDivisor() != n.tupletDivisor()) {
                            following.clear();
                            break;
                        }
                    }
                    following.sort(
                            java.util.Comparator.comparingDouble(
                                    ScoreNoteEvent::positionInMeasure));
                    ScoreNoteEvent a = null, b = null;
                    for (var n : following)
                        if (a == null) a = n;
                        else if (n.positionInMeasure() > a.positionInMeasure() + .012f) {
                            b = n;
                            break;
                        }
                    if (a == null || b == null) continue;
                    float ax =
                            (region.left()
                                            + a.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width;
                    float bx =
                            (region.left()
                                            + b.positionInMeasure()
                                                    * (region.right() - region.left()))
                                    * width;
                    int direction =
                            PrintedStemDirection.detect(
                                    gray, width, height, ax, a.pageY() * height, gap);
                    if (direction == 0
                            || PrintedStemDirection.detect(
                                            gray, width, height, bx, b.pageY() * height, gap)
                                    != direction
                            || !PrintedTupletBeamOwner.connectedHeads(
                                    gray,
                                    width,
                                    height,
                                    ax,
                                    a.pageY() * height,
                                    bx,
                                    b.pageY() * height,
                                    gap,
                                    direction)) continue;
                    result.add(candidate);
                }
            }
        }
        return result;
    }

    /** The quarter's actual upward shaft and broad head are independent of the tail below it. */
    private static boolean independentUpQuarterHead(
            byte[] gray,
            int width,
            int height,
            ScoreNoteEvent note,
            float hx,
            float hy,
            float gap,
            float staffTop) {
        if (note.kind() != ScoreNoteEvent.Kind.PITCHED
                || note.beamCount() != 0
                || note.unbeamedDurationBeats() != 1
                || note.augmentationDots() != 0
                || note.tupletDivisor() != 1
                || note.tupletNormalNotes() != 1
                || note.crossStaffBeam()
                || note.tiedFromPrevious()
                || (note.articulations() & NoteOrnament.GRACE) != 0
                || !Float.isFinite(hx)
                || !Float.isFinite(hy)
                || PrintedStemDirection.detect(gray, width, height, hx, hy, gap) != 1) return false;
        int rows = 0, upperRows = 0;
        for (int y = Math.max(0, Math.round(hy - gap * .35f));
                y <= Math.min(height - 1, Math.round(hy + gap * .15f));
                y++) {
            boolean line = false;
            for (int j = 0; j < 5; j++)
                if (Math.abs(y - (staffTop + j * gap)) <= Math.max(1, gap * .12f)) line = true;
            if (line) continue;
            int ink = 0;
            for (int x = Math.max(0, Math.round(hx - gap * .9f));
                    x <= Math.min(width - 1, Math.round(hx + gap * .9f));
                    x++) if ((gray[y * width + x] & 255) < 170) ink++;
            if (ink >= gap * .75f && ink <= gap * 1.85f) {
                rows++;
                if (y <= hy - gap * .1f) upperRows++;
            }
        }
        return rows >= 3 && upperRows >= 2;
    }

    private static float joinedRestTail(
            byte[] gray, int width, int height, float hx, int start, int end, float gap) {
        int left = Math.max(1, Math.round(hx - gap * 1.25f)),
                right = Math.min(width - 2, Math.round(hx + gap * .4f));
        for (int x = left; x <= right; x++) {
            if ((gray[start * width + x] & 255) >= 170 || (gray[start * width + x - 1] & 255) < 170)
                continue;
            int last = x;
            while (last + 1 <= right && (gray[start * width + last + 1] & 255) < 170) last++;
            if (last - x + 1 < 2 || last - x + 1 > gap * .34f) continue;
            float initial = (x + last) * .5f, previous = initial;
            boolean complete = true;
            for (int y = start + 1; y <= end; y++) {
                int seed = Math.round(previous);
                int lo = seed - 2, hi = seed + 2, found = -1;
                for (int px = Math.max(left, lo); px <= Math.min(right, hi); px++)
                    if ((gray[y * width + px] & 255) < 170) {
                        found = px;
                        break;
                    }
                if (found < 0) {
                    complete = false;
                    break;
                }
                int a = found, b = found;
                while (a > left && (gray[y * width + a - 1] & 255) < 170) a--;
                while (b < right && (gray[y * width + b + 1] & 255) < 170) b++;
                float middle = (a + b) * .5f;
                if (b - a + 1 < 2 || b - a + 1 > gap * .34f || Math.abs(middle - previous) > 1.1f) {
                    complete = false;
                    break;
                }
                previous = middle;
            }
            if (complete && initial - previous >= gap * .2f && initial - previous <= gap * .65f) {
                int continued = 0;
                for (int y = end + 5; y <= Math.min(height - 1, end + Math.round(gap * .6f)); y++) {
                    boolean ink = false;
                    for (int px = Math.max(left, Math.round(previous - gap * .18f));
                            px <= Math.min(right, Math.round(previous + gap * .18f));
                            px++) ink |= (gray[y * width + px] & 255) < 170;
                    if (ink) continued++;
                }
                if (continued <= 1) return (initial + previous) * .5f;
            }
        }
        return Float.NaN;
    }

    private static boolean continuingQuarterShaft(
            byte[] gray,
            int width,
            int height,
            float hx,
            float hy,
            float tail,
            int foot,
            float gap) {
        int start = Math.max(0, Math.round(hy + gap * .55f)),
                end = Math.min(height - 1, Math.round(foot + gap));
        if (end - start < gap * 1.4f) return false;
        for (int x = Math.max(1, Math.round(hx - gap * 1.35f));
                x <= Math.min(width - 2, Math.round(hx + gap * .1f));
                x++) {
            if (tail - x < gap * .25f || tail - x > gap * 1.2f) continue;
            int ink = 0;
            for (int y = start; y <= end; y++)
                if ((gray[y * width + x] & 255) < 170
                        && ((gray[y * width + x - 1] & 255) < 170
                                || (gray[y * width + x + 1] & 255) < 170)) ink++;
            if (ink >= (end - start + 1) * .85f) return true;
        }
        return false;
    }

    /** A cropped crossed head must retain the connected stem below its putative foot. */
    private static boolean continuedRecoveredTail(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<Staff> staffs,
            ScoreRestEvent rest) {
        if (rest.durationBeats() != .5) return false;
        MeasureRegion region = measures.get(rest.measureIndex());
        float centerX =
                (region.left() + rest.positionInMeasure() * (region.right() - region.left()))
                        * width;
        int end = Math.round((rest.pageY() + rest.pageHeight() * .5f) * height) - 1;
        for (Staff staff : staffs)
            if (staff.index() == rest.staffIndex() && staff.count() == rest.staffCount()) {
                float gap =
                        staff.pitchTrack() == null
                                ? staff.gap()
                                : staff.pitchTrack().at(centerX)[1];
                int left = Math.max(0, Math.round(centerX - gap * .9f));
                int right = Math.min(width - 1, Math.round(centerX + gap * .9f));
                if (continuedRestTail(gray, width, height, left, right, end, gap)) return true;
            }
        return false;
    }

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

    private static Detection collected(List<ScoreRestEvent> result, List<RestDot> restDots) {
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
                            (flatY(staff, x, region.top() * height) - first) / bandHeight,
                            (flatY(staff, x, region.bottom() * height) - first) / bandHeight));
        }
        List<ScoreNoteEvent> mappedNotes = new ArrayList<>();
        List<ScoreNoteEvent> mappedSources = new ArrayList<>();
        for (ScoreNoteEvent n : notes) {
            if (n.measureIndex() < 0 || n.measureIndex() >= measures.size()) continue;
            MeasureRegion region = measures.get(n.measureIndex());
            float x =
                    (region.left() + n.positionInMeasure() * (region.right() - region.left()))
                            * width;
            float y = (flatY(staff, x, n.pageY() * height) - first) / bandHeight;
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
                        ? supportedCoreFlat(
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
                    sourceCounterRest(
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
                    originalTop = Math.min(originalTop, sourceY(staff, x, first + contour[2]));
                    originalBottom =
                            Math.max(originalBottom, sourceY(staff, x, first + contour[3]));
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
                            sourceY(staff, dot.x(), first + dot.y()),
                            sourceCounterRest(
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

    private static float flatY(Staff staff, float x, float sourceY) {
        return flatY(staff, x, sourceY, null);
    }

    private static float flatY(
            Staff staff, float x, float sourceY, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float[] local = staff.pitchTrack().at(x, quarterBudget);
        return staff.bottom() + (sourceY - local[0]);
    }

    private static float sourceY(Staff staff, float x, float flatY) {
        return sourceY(staff, x, flatY, null);
    }

    private static float sourceY(
            Staff staff, float x, float flatY, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        float[] local = staff.pitchTrack().at(x, quarterBudget);
        return local[0] + (flatY - staff.bottom());
    }

    /** Exact producer transport; also called separately for a dot's linked rest. */
    private static ScoreRestEvent sourceCounterRest(
            ScoreRestEvent rest,
            Staff staff,
            List<MeasureRegion> measures,
            int width,
            int height,
            int first,
            int bandHeight,
            ClosedCounterRestInvocation counter) {
        var mapped = sourceRest(rest, staff, measures, width, height, first, bandHeight);
        return counter == null ? mapped : counter.mapped(rest, mapped);
    }

    private static ScoreRestEvent sourceRest(
            ScoreRestEvent rest,
            Staff staff,
            List<MeasureRegion> measures,
            int width,
            int height,
            int first,
            int bandHeight) {
        return sourceRest(rest, staff, measures, width, height, first, bandHeight, null);
    }

    private static ScoreRestEvent sourceRest(
            ScoreRestEvent rest,
            Staff staff,
            List<MeasureRegion> measures,
            int width,
            int height,
            int first,
            int bandHeight,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        MeasureRegion region = measures.get(rest.measureIndex());
        float x =
                (region.left() + rest.positionInMeasure() * (region.right() - region.left()))
                        * width;
        float y = sourceY(staff, x, first + rest.pageY() * bandHeight, quarterBudget) / height;
        float h = rest.pageHeight() * bandHeight / height;
        return (quarterBudget == null || quarterBudget.allocate(1, 256)
                ? new ScoreRestEvent(
                        rest.measureIndex(),
                        rest.positionInMeasure(),
                        y,
                        h,
                        rest.staffIndex(),
                        rest.staffCount(),
                        rest.durationBeats(),
                        rest.kind())
                : null);
    }

    private static void inspect(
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

    private static void inspectOwnedMode(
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

    private static void inspectOwnedMode(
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
                withoutFollowingNoteDot(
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
                && staffSpanningShaft(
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
                        && halfRest(staff, top, line, ink, left, right, minY, maxY, quarterBudget);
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
                        ? wholeRest(gray, width, staff, top, ink, left, right, quarterBudget)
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
                        && restBulbs(ink, line, top, minY, maxY, gap, faintShapes, quarterBudget)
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
            int tail = quarterTailWithoutSpeck(ink, top, minY, maxY, gap, quarterBudget);
            if (tail == maxY)
                tail =
                        quarterTailWithoutRuleEdge(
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
                        ? straightShafts(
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
                        : CompactQuarterRestContour.parallelSpines(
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
                && !CompactQuarterRestContour.hasContrastedInk(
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
                        && !straightShafts(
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
                        && completeFlaggedRestContour(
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
                && straightShafts(
                        gray, width, left, right, minY, maxY, line, top, gap, true, quarterBudget)
                && (!ordinary || lowered || deepLowered || gray != ownershipGray || quarterBudget != null
                        || sharedShaftWindow(gray, width, left, right, minY, maxY, line, top, gap)))
            return;
        if (!quarter
                && !half
                && !whole
                && !completeSixteenth
                && !completeFlaggedRestContour(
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
                && eighthRestLetterRow(gray, width, height, left, right, minY, maxY, gap, false)) return;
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
                                                    && (movingVoiceBelow(
                                                                    gray,
                                                                    width,
                                                                    height,
                                                                    region,
                                                                    note,
                                                                    gap,
                                                                    quarterBudget)
                                                            || connectedUpStemVoice(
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
                                raisedQuarterAfterHeldVoice(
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
                                            || movingVoiceAbove(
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
                                    && beamedVoiceAroundRest(
                                            gray, width, height, region, notes, m, staff, left,
                                            right, minY, maxY))
                            && !(isolatedContour
                                    && eighth
                                    && adjacentBeamedVoice(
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
                                                    && raisedEighthRestInitial(
                                                            gray, width, height, left, right, minY, maxY, gap))) return;
                                boolean independentMovingVoice =
                                        !ordinary
                                                        && (lowered
                                                                || noteY > maxY + gap * .65f
                                                                        && movingVoiceBelow(
                                                                                gray,
                                                                                width,
                                                                                height,
                                                                                region,
                                                                                note,
                                                                                gap,
                                                                                quarterBudget)
                                                                || quarter
                                                                        && noteY > maxY + gap * .65f
                                                                        && connectedUpStemVoice(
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
                                                        && (movingVoiceBelow(
                                                                        gray,
                                                                        width,
                                                                        height,
                                                                        region,
                                                                        note,
                                                                        gap,
                                                                        quarterBudget)
                                                                || quarter
                                                                        && connectedUpStemVoice(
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
                                            || CompactQuarterRestContour.parallelSpines(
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
                                                    && straightShafts(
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
                        augmentationDots(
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
                                || !quarterOwnsRuleEdgeCrop(rest, previousEdgeRest, height,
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

    /** A complete quarter may disown an overlapping crop that stops on the lower staff rule. */
    static boolean quarterOwnsRuleEdgeCrop(ScoreRestEvent quarter, ScoreRestEvent crop,
            int height, float barWidth, float gap, float staffBottom, int top, boolean[] rules) {
        if (quarter.durationBeats() != 1 || crop.durationBeats() != .25
                || Math.abs(quarter.positionInMeasure() - crop.positionInMeasure()) * barWidth > gap * .18f)
            return false;
        float quarterTop = (quarter.pageY() - quarter.pageHeight() * .5f) * height;
        float quarterBottom = (quarter.pageY() + quarter.pageHeight() * .5f) * height;
        float cropTop = (crop.pageY() - crop.pageHeight() * .5f) * height;
        float cropBottom = (crop.pageY() + crop.pageHeight() * .5f) * height;
        float raised = cropTop - quarterTop, dropped = cropBottom - quarterBottom;
        if (quarterBottom - cropTop < gap * 2.1f || raised < gap * .30f || raised > gap * .78f
                || dropped < gap * .35f || dropped > gap * .85f
                || Math.abs(cropBottom - staffBottom) > gap * .19f) return false;
        int near = Math.round(cropBottom - .5f) - top;
        for (int row = Math.max(0, near - 2); row <= Math.min(rules.length - 1, near + 1); row++)
            if (rules[row]) return true;
        return false;
    }

    /** Both accidental shafts must coexist on the same independently visible rows. */
    private static boolean sharedShaftWindow(
            byte[] gray, int width, int left, int right, int minY, int maxY,
            boolean[] line, int top, float gap) {
        int span = Math.round(gap * 1.65f);
        int minimum = (int) Math.ceil(gap * .35f);
        int maximum = (int) Math.floor(gap * .9f);
        for (int start = minY; start + span <= maxY + 1; start++) {
            for (int x = left; x + minimum <= right; x++) {
                for (int second = x + minimum; second <= Math.min(right, x + maximum); second++) {
                    int visible = 0, paired = 0;
                    for (int row = start; row < start + span; row++) {
                        if (line[row - top]) continue;
                        visible++;
                        if ((gray[row * width + x] & 255) < 125
                                && (gray[row * width + second] & 255) < 125) paired++;
                    }
                    if (visible >= gap * .65f && paired >= visible * .9f) return true;
                }
            }
        }
        return false;
    }

    /** Complete flagged-rest contour proof shared by ordinary reads and quarter conflicts. */
    private static boolean completeFlaggedRestContour(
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
            int minY,
            int maxY,
            float gap,
            boolean eighth,
            boolean sixteenth,
            boolean thirtySecond,
            boolean lowered,
            boolean deepLowered,
            boolean noteDotRemoved,
            int[] ink,
            boolean faintShapes,
            FaintQuarterRestInk.Budget quarterBudget) {

        if (eighth
                && PrintedFlatGlyph.matches(
                        gray, width, height, left, minY, right, maxY, gap, quarterBudget))
            return false;
        if (eighth
                && straightShafts(
                        gray,
                        width,
                        left,
                        right,
                        Math.max(0, minY - Math.round(gap)),
                        maxY,
                        line,
                        top,
                        gap,
                        false,
                        quarterBudget)
                && !(lowered
                        && separatedUpQuarterAboveRest(
                                gray, width, height, measures, notes, staff, left, right, minY,
                                maxY, line, top, gap))) return false;
        // Three rest bulbs also reverse their row centres five times. The
        // complete bulb count, spacing and diagonal foot below adjudicate
        // those glyphs; a wave silhouette alone must not erase them.
        if (!thirtySecond
                && RestVerticalWave.crosses(
                        gray, width, height, left, right, minY, maxY, gap, quarterBudget))
            return false;
        if ((!eighth && !sixteenth && !thirtySecond)
                || minY
                        < Math.round(
                                staff.top()
                                        + gap * (thirtySecond ? .15f : deepLowered ? .8f : .85f))
                || minY > staff.top() + gap * 1.55f) return false;
        List<Integer> lobes =
                restBulbs(ink, line, top, minY, maxY, gap, faintShapes, quarterBudget);
        if (thirtySecond
                ? lobes.size() != 3
                        || lobes.get(1) - lobes.get(0) < gap * .7f
                        || lobes.get(1) - lobes.get(0) > gap * 1.3f
                        || lobes.get(2) - lobes.get(1) < gap * .7f
                        || lobes.get(2) - lobes.get(1) > gap * 1.3f
                        || maxY - lobes.get(2) < gap * .8f
                : eighth
                        ? lobes.size() != 1 || maxY - lobes.get(0) < gap * .8f
                        : lobes.size() != 2
                                || lobes.get(1) - lobes.get(0) < gap * .7f
                                || lobes.get(1) - lobes.get(0) > gap * 1.3f
                                || maxY - lobes.get(1) < gap * .8f) return false;
        // Below the second bulb only a narrow tail remains. Its foot slopes left of the tip;
        // accidentals, paired dots and isolated note flags do not have this geometry.
        int footRight = -1;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = maxY - Math.round(gap * .45f); y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (!line[y - top]) {
                    if (ink[y - top] > gap * .50f) {
                        // A thin antialiased edge of the next verified staff rule can join
                        // the tail for one row without widening the printed rest itself.
                        boolean ruleEdge = false;
                        int reach = noteDotRemoved ? Math.max(1, Math.round(gap * .2f)) : 1;
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int dy = 1; dy <= reach && y + dy <= bottom; dy++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if (line[y + dy - top]) {
                                    ruleEdge = true;
                                    break;
                                }
                            }
                        }

                        if (ruleEdge) continue;
                        return false;
                    }
                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        for (int x = left; x <= right; x++) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            if ((gray[y * width + x] & 255) < 170)
                                footRight = Math.max(footRight, x);
                        }
                    }
                }
            }
        }

        if (footRight < 0 || right - footRight < gap * .15f) return false;
        if (RestDiagonalContinuation.crosses(
                gray, width, left, right, minY, maxY, gap, quarterBudget)) return false;
        if (eighth && deepLowered && continuedRestTail(gray, width, height, left, right, maxY, gap))
            return false;

        return true;
    }
    /** A separate upward quarter shaft cannot be the tail of the complete rest below it. */
    private static boolean separatedUpQuarterAboveRest(
            byte[] gray,
            int width,
            int height,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes,
            Staff staff,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap) {
        if (straightShafts(gray, width, left, right, minY, maxY, line, top, gap, false))
            return false;
        for (var note : notes) {
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED
                    || note.staffIndex() != staff.index()
                    || note.staffCount() != staff.count()
                    || note.measureIndex() < 0
                    || note.measureIndex() >= measures.size()
                    || note.beamCount() != 0
                    || note.unbeamedDurationBeats() != 1
                    || note.augmentationDots() != 0
                    || note.tupletDivisor() != 1
                    || note.tupletNormalNotes() != 1
                    || note.crossStaffBeam()
                    || note.tiedFromPrevious()
                    || (note.articulations() & NoteOrnament.GRACE) != 0) continue;
            var measure = measures.get(note.measureIndex());
            float x =
                    (measure.left() + note.positionInMeasure() * (measure.right() - measure.left()))
                            * width;
            float y = note.pageY() * height;
            if (!Float.isFinite(x)
                    || !Float.isFinite(y)
                    || note.positionInMeasure() < 0
                    || note.positionInMeasure() > 1
                    || x < left - gap * .65f
                    || x > right + gap * .65f
                    || minY - y < gap * .65f
                    || minY - y > gap * 2.3f
                    || minY < measure.top() * height
                    || minY > measure.bottom() * height
                    || PrintedStemDirection.detect(gray, width, height, x, y, gap) != 1) continue;
            int blank = 0;
            for (int row = Math.max(0, Math.round(y + gap * .35f)); row < minY; row++) {
                boolean empty = true;
                for (int col = left; col <= right; col++)
                    if ((gray[row * width + col] & 255) < 170) {
                        empty = false;
                        break;
                    }
                blank = empty ? blank + 1 : 0;
                if (blank >= Math.max(2, Math.round(gap * .12f))) return true;
            }
        }
        return false;
    }

    /** Count rounded flag bulbs without letting suppressed staff rows split them. */
    private static List<Integer> restBulbs(
            int[] source,
            boolean[] line,
            int top,
            int minY,
            int maxY,
            float gap,
            boolean faintShapes) {
        return restBulbs(source, line, top, minY, maxY, gap, faintShapes, null);
    }

    private static List<Integer> restBulbs(
            int[] source,
            boolean[] line,
            int top,
            int minY,
            int maxY,
            float gap,
            boolean faintShapes,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int[] ink =
                (quarterBudget == null
                                || quarterBudget.allocate(
                                        1L + (source == null ? 0 : (source).length),
                                        32L + 8L * (source == null ? 0 : (source).length))
                        ? source.clone()
                        : null);
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = minY; y <= maxY; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (line[y - top]) {
                    int before = y - 1, after = y + 1;
                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        while (before >= minY && line[before - top]) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            before--;
                        }
                    }

                    {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        while (after <= maxY && line[after - top]) {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            after++;
                        }
                    }

                    if (before >= minY && after <= maxY)
                        ink[y - top] = Math.round((ink[before - top] + ink[after - top]) * .5f);
                }
            }
        }

        var lobes =
                (quarterBudget == null || quarterBudget.allocate(1, 256)
                        ? new ArrayList<Integer>()
                        : null);
        int run = 0, start = 0;
        int bulbWidth = Math.max(2, Math.round(gap * (faintShapes ? .50f : .58f)));
        int bulbRows = Math.max(2, Math.round(gap * .22f));
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = minY; y <= maxY + 1; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                boolean bulb =
                        y <= maxY
                                && (ink[y - top] >= bulbWidth
                                        || y > minY
                                                && y < maxY
                                                && ink[y - top] == bulbWidth - 1
                                                && ink[y - 1 - top] >= bulbWidth
                                                && ink[y + 1 - top] >= bulbWidth);
                if (bulb) {
                    if (run++ == 0) start = y;
                } else {
                    if (run >= bulbRows)
                        appendRestBulbs(
                                lobes,
                                ink,
                                line,
                                top,
                                start,
                                y - 1,
                                gap,
                                bulbRows,
                                false,
                                quarterBudget);
                    run = 0;
                }
            }
        }

        return lobes;
    }

    /**
     * A broad mask can keep the valley above the width threshold. Separately rounded, visible peaks
     * still prove two flags at the printed spacing.
     */
    private static void appendRestBulbs(
            List<Integer> lobes,
            int[] ink,
            boolean[] line,
            int top,
            int start,
            int end,
            float gap,
            int bulbRows,
            boolean refined) {
        appendRestBulbs(lobes, ink, line, top, start, end, gap, bulbRows, refined, null);
    }

    private static void appendRestBulbs(
            List<Integer> lobes,
            int[] ink,
            boolean[] line,
            int top,
            int start,
            int end,
            float gap,
            int bulbRows,
            boolean refined,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int reach = Math.max(2, Math.round(gap * 1.25f));
        int prominence = Math.max(2, (int) Math.ceil(gap * .18f));
        int support = Math.max(1, Math.round(gap * .22f));
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int valley = start + bulbRows; valley <= end - bulbRows; valley++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int left = -1, right = -1;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = Math.max(start, valley - reach); y < valley; y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (left < 0 || ink[y - top] >= ink[left - top]) left = y;
                    }
                }

                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = valley + 1; y <= Math.min(end, valley + reach); y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (right < 0 || ink[y - top] > ink[right - top]) right = y;
                    }
                }

                if (left < 0
                        || right < 0
                        || right - left < gap * .7f
                        || right - left > gap * 1.3f
                        || Math.min(ink[left - top], ink[right - top]) - ink[valley - top]
                                < prominence) continue;
                int visibleLeft = 0, visibleRight = 0;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = Math.max(start, left - support);
                            y <= Math.min(valley - 1, left + support);
                            y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (!line[y - top] && ink[y - top] >= ink[left - top] - 2) visibleLeft++;
                    }
                }

                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int y = Math.max(valley + 1, right - support);
                            y <= Math.min(end, right + support);
                            y++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        if (!line[y - top] && ink[y - top] >= ink[right - top] - 2) visibleRight++;
                    }
                }

                if (visibleLeft < bulbRows || visibleRight < bulbRows) continue;
                appendRestBulbs(
                        lobes, ink, line, top, start, valley, gap, bulbRows, true, quarterBudget);
                appendRestBulbs(
                        lobes, ink, line, top, valley + 1, end, gap, bulbRows, true, quarterBudget);
                return;
            }
        }

        int peak = start;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = start + 1; y <= end; y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if (ink[y - top] > ink[peak - top]) peak = y;
            }
        }

        FaintQuarterRestInk.add(
                quarterBudget,
                lobes,
                FaintQuarterRestInk.boxInt(quarterBudget, refined ? peak : (start + end) / 2));
    }

    /**
     * An italic descender can resemble a lowered eighth rest. Three separately bounded outline
     * letters with a shared baseline establish the text row.
     */
    /** A looped text initial leads at least three closely spaced lowercase letter bodies. */
    static boolean raisedEighthRestInitial(byte[] gray, int width, int height,
            int left, int right, int minY, int maxY, float gap) {
        int glyphWidth = right - left + 1, glyphHeight = maxY - minY + 1;
        if (glyphWidth < .8f * gap || glyphWidth > 1.4f * gap
                || glyphHeight < 1.1f * gap || glyphHeight > 1.65f * gap) return false;
        // The same upper-bowl pocket must be bounded both ways across several rows.
        int threshold = 155, middleX = left + glyphWidth * 5 / 8;
        int lastY = minY + glyphHeight / 2;
        int pocketRows = 0, upperInk = 0, lowerInk = 0;
        for (int y = minY; y <= lastY; y++) {
            boolean ink = (gray[y * width + middleX] & 255) < threshold;
            if (ink && pocketRows == 0) upperInk++;
            else if (ink) lowerInk++;
            else if (upperInk >= 2 && lowerInk == 0) {
                int l = middleX, r = middleX;
                while (l > left && (gray[y * width + l - 1] & 255) >= threshold) l--;
                while (r < right && (gray[y * width + r + 1] & 255) >= threshold) r++;
                if (l <= left || r >= right || r - l + 1 < gap * .16f) continue;
                pocketRows++;
            }
        }
        if (pocketRows < gap * .18f || lowerInk < 2) return false;
        // An ordinary rest's diagonal occupies this lower-right corridor; a P-like
        // initial leaves it clear and visibly continues to the left-hand baseline.
        int footRows = 0, interiorRight = right - Math.max(1, Math.round(gap * .14f));
        for (int y = minY + glyphHeight * 2 / 3; y <= maxY; y++) {
            boolean stem = false;
            for (int x = left; x <= interiorRight; x++) {
                if ((gray[y * width + x] & 255) >= threshold) continue;
                if (x >= middleX) return false;
                stem = true;
            }
            if (stem) footRows++;
        }
        return footRows >= gap * .3f
                && eighthRestLetterRow(gray, width, height, left, right, minY, maxY, gap, true);
    }

    private static boolean eighthRestLetterRow(
            byte[] gray,
            int width,
            int height,
            int left,
            int right,
            int minY,
            int maxY,
            float gap,
            boolean raisedWord) {
        int x0 = Math.max(0, Math.round(left - gap * 5)),
                x1 = Math.min(width - 1, Math.round(right + gap * 5));
        int y0 = Math.max(0, Math.round(minY - gap * .55f)),
                y1 = Math.min(height - 1, Math.round(maxY + gap * (raisedWord ? .62f : .15f)));
        int w = x1 - x0 + 1, h = y1 - y0 + 1;
        int threshold = raisedWord ? 155 : 170;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        List<int[]> letters = new ArrayList<>();
        for (int origin = 0; origin < seen.length; origin++) {
            if (seen[origin] || (gray[(y0 + origin / w) * width + x0 + origin % w] & 255) >= threshold)
                continue;
            int take = 0, size = 1, area = 0, a = x1, b = x0, c = y1, d = y0;
            queue[0] = origin;
            seen[origin] = true;
            while (take < size) {
                int at = queue[take++], x = x0 + at % w, y = y0 + at / w;
                area++;
                a = Math.min(a, x);
                b = Math.max(b, x);
                c = Math.min(c, y);
                d = Math.max(d, y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int xx = x + dx, yy = y + dy;
                        if (xx < x0 || xx > x1 || yy < y0 || yy > y1) continue;
                        int next = (yy - y0) * w + xx - x0;
                        if (!seen[next] && (gray[yy * width + xx] & 255) < threshold) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            int glyphWidth = b - a + 1, glyphHeight = d - c + 1;
            if (a == x0
                    || b == x1
                    || c == y0
                    || d == y1
                    || (raisedWord ? a < right : a <= right && b >= left)
                    || glyphWidth < gap * .35f
                    || glyphWidth > gap * 1.4f
                    || glyphHeight < gap * .65f
                    || glyphHeight > gap * 1.65f
                    || (raisedWord
                            ? Math.abs(c - minY) > gap * .6f
                                    || d < maxY - gap * .12f || d > maxY + gap * .52f
                            : Math.abs(c - minY) > gap * .4f || d > maxY - gap * .25f)
                    || area < gap * gap * .10f
                    || area > glyphWidth * glyphHeight * .72f) continue;
            letters.add(new int[] {a, b, d});
        }
        if (raisedWord) {
            letters.sort(java.util.Comparator.comparingInt(glyph -> glyph[0]));
            int count = 0, cursor = right;
            for (int[] glyph : letters) {
                if (glyph[0] > cursor + gap * .42f) break;
                if (glyph[0] < cursor - gap * .18f) continue;
                if (count < 2 && Math.abs(glyph[2] - maxY) > gap * .12f) continue;
                cursor = glyph[1];
                count++;
                if (count >= 3 && cursor - left >= 3 * gap) return true;
            }
            return false;
        }
        for (int[] seed : letters) {
            int count = 0, first = right, last = left;
            for (int[] glyph : letters)
                if (Math.abs(glyph[2] - seed[2]) <= gap * .22f) {
                    count++;
                    first = Math.min(first, glyph[0]);
                    last = Math.max(last, glyph[1]);
                }
            if (count >= 3 && last - first >= gap * 3) return true;
        }
        return false;
    }

    /** A staff mask must not turn a longer connected glyph into an eighth rest. */
    private static boolean continuedRestTail(
            byte[] gray, int width, int height, int left, int right, int end, float gap) {
        int above = Math.max(3, Math.round(gap * .5f)), below = Math.max(4, Math.round(gap * .65f));
        if (end - above < 0 || end + below >= height) return false;
        int insideNeeded = (int) Math.ceil((above + 1) * .85f);
        int outsideNeeded = (int) Math.ceil(below * .85f);
        for (int origin = left; origin <= right; origin++)
            for (int step = 2; step <= 12; step++) {
                float slope = -step * .1f;
                if (tailSectionHasInk(gray, width, origin, end, slope, -above, 0, insideNeeded)
                        && tailSectionHasInk(
                                gray, width, origin, end, slope, 1, below, outsideNeeded))
                    return true;
            }
        return false;
    }

    private static boolean tailSectionHasInk(
            byte[] gray, int width, int origin, int end, float slope,
            int first, int last, int needed) {
        int row = (end + first) * width;
        for (int dy = first; needed <= last - dy + 1; dy++, row += width) {
            int x = Math.round(origin + slope * dy);
            if (x < 1 || x >= width - 1) continue;
            int pixel = row + x;
            if ((gray[pixel] & 255) < 170
                    && ((gray[pixel - 1] & 255) < 170 || (gray[pixel + 1] & 255) < 170)
                    && --needed == 0) return true;
        }
        return false;
    }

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
        if (!completeFlaggedRestContour(pixels, width, height, measures, notes, staff,
                scanTop, scanBottom, lines, left, right, minY, maxY, gap,
                true, false, false, false, false, false, ink, false, null)) return null;
        var bar = measures.get(measure);
        var dots = augmentationDots(pixels, width, height, staff, right, bar, notes, measure);
        if (dots.size() != 1 || dots.get(0).x() - right > gap * 1.25f) return null;
        float position = ((left + right) * .5f / width - bar.left()) / (bar.right() - bar.left());
        return new ScoreRestEvent(measure, position, (minY + maxY) * .5f / height, (maxY - minY + 1f) / height,
                0, 2, .75);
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
                        && !isolatedQuarterContour(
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

        double a = bandCenter(centers, 0, .18, quarterBudget),
                b = bandCenter(centers, .22, .38, quarterBudget),
                c = bandCenter(centers, .43, .58, quarterBudget),
                d = bandCenter(centers, .62, .73, quarterBudget),
                e = bandCenter(centers, .80, .91, quarterBudget),
                f = bandCenter(centers, .94, 1, quarterBudget);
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
                || shortQuarterHook(a, b, c, hookRight, hookLeft, f, gap, quarterBudget)
                        && CompactQuarterRestContour.hasContrastedInk(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                        && !CompactQuarterRestContour.parallelSpines(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                || (CompactQuarterRestContour.matches(centers, gap, quarterBudget)
                                || (CompactQuarterRestContour.matchesNarrow(
                                                centers, gap, quarterBudget)
                                        && isolatedQuarterContour(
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
                        && CompactQuarterRestContour.hasContrastedInk(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                || pairedContours
                        && CompactQuarterRestContour.pairedSilhouette(
                                leftEdges, rightEdges, observedRows, gap, quarterBudget)
                        && CompactQuarterRestContour.connectedInk(
                                gray, width, left, right, minY, maxY, quarterBudget)
                        && isolatedQuarterContour(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                        && CompactQuarterRestContour.hasContrastedInk(
                                gray, width, left, right, minY, maxY, line, top, gap, quarterBudget)
                        && !CompactQuarterRestContour.parallelSpines(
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

    /** A compressed zigzag must be a whole glyph, not a cropped continuation of meter or other ink. */
    private static boolean isolatedQuarterContour(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap) {
        return isolatedQuarterContour(gray, width, left, right, minY, maxY, line, top, gap, null);
    }

    private static boolean isolatedQuarterContour(
            byte[] gray,
            int width,
            int left,
            int right,
            int minY,
            int maxY,
            boolean[] line,
            int top,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        int height = gray.length / width;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 64);
            for (int direction :
                    (quarterBudget == null
                                    || quarterBudget.allocate(
                                            (Math.max(0L, (long) (2))) + 1,
                                            32L * 1 + 8L * (Math.max(0L, (long) (2))))
                            ? new int[] {-1, 1}
                            : null)) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                int checked = 0, start = direction < 0 ? minY : maxY;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int dy = 1; dy <= Math.ceil(gap * .75f) && checked < 2; dy++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                        int y = start + direction * dy;
                        if (y < 0 || y >= height) return false;
                        if (y - top >= 0 && y - top < line.length && line[y - top]) continue;
                        int ink = 0;
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int x = left; x <= right; x++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if ((gray[y * width + x] & 255) < 170
                                        && ++ink > 1 && quarterBudget == null) return false;
                            }
                        }

                        if (ink > 1) return false;
                        checked++;
                    }
                }

                if (checked < 2) return false;
            }
        }

        return true;
    }

    /** Full zigzag with a short lower hook; allow half a raster pixel at its rounded turns. */
    static boolean shortQuarterHook(
            double start,
            double peak,
            double valley,
            double hookRight,
            double hookLeft,
            double foot,
            float gap) {
        return shortQuarterHook(start, peak, valley, hookRight, hookLeft, foot, gap, null);
    }

    static boolean shortQuarterHook(
            double start,
            double peak,
            double valley,
            double hookRight,
            double hookLeft,
            double foot,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        return Float.isFinite(gap)
                && gap >= 4
                && peak - start + .5 > gap * .14
                && peak - valley + .5 > gap * .18
                && hookRight - valley + .5 > gap * .08
                && hookRight - hookLeft + .5 > gap * .10
                && foot - hookLeft >= -gap * .06
                && foot - hookLeft < gap * .15;
    }

    private static double bandCenter(double[] rows, double from, double to) {
        return bandCenter(rows, from, to, null);
    }

    private static double bandCenter(
            double[] rows, double from, double to, FaintQuarterRestInk.Budget quarterBudget) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        double sum = 0;
        int n = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int i = (int) (from * (rows.length - 1));
                    i <= Math.min(rows.length - 1, (int) (to * (rows.length - 1)));
                    i++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

                sum += rows[i];
                n++;
            }
        }

        return sum / Math.max(1, n);
    }

    /** Two real attached down-stemmed heads can follow or precede a complete displaced rest. */
    private static boolean adjacentBeamedVoice(
            byte[] gray,
            int width,
            int height,
            MeasureRegion region,
            List<ScoreNoteEvent> notes,
            int measure,
            Staff staff,
            int left,
            int right,
            int restTop) {
        float gap = staff.gap();
        for (ScoreNoteEvent first : notes) {
            if (first.measureIndex() != measure
                    || first.staffIndex() != staff.index()
                    || first.staffCount() != staff.count()
                    || first.crossStaffBeam()
                    || first.beamCount() < 1
                    || first.beamCount() > 2
                    || (first.articulations() & NoteOrnament.GRACE) != 0
                    || first.pageY() * height >= restTop - gap * .65f) continue;
            float x =
                    (region.left() + first.positionInMeasure() * (region.right() - region.left()))
                            * width;
            int side = x > right + gap * .65f ? 1 : x < left - gap * .65f ? -1 : 0;
            if (side == 0 || Math.min(Math.abs(x - left), Math.abs(x - right)) > gap * 26) continue;
            int direction =
                    first.stemDirection() != 0
                            ? first.stemDirection()
                            : PrintedStemDirection.detect(
                                    gray, width, height, x, first.pageY() * height, gap);
            if (direction != -1) continue;
            for (ScoreNoteEvent second : notes) {
                if (second == first
                        || second.measureIndex() != measure
                        || second.staffIndex() != staff.index()
                        || second.staffCount() != staff.count()
                        || second.crossStaffBeam()
                        || second.beamCount() != first.beamCount()
                        || (second.articulations() & NoteOrnament.GRACE) != 0
                        || second.pageY() * height >= restTop - gap * .65f) continue;
                float ox =
                        (region.left()
                                        + second.positionInMeasure()
                                                * (region.right() - region.left()))
                                * width;
                if (side == 1 ? ox <= right + gap * .65f : ox >= left - gap * .65f) continue;
                int otherDirection =
                        second.stemDirection() != 0
                                ? second.stemDirection()
                                : PrintedStemDirection.detect(
                                        gray, width, height, ox, second.pageY() * height, gap);
                if (otherDirection != -1) continue;
                if (PrintedTupletBeamOwner.connectedHeads(
                        gray,
                        width,
                        height,
                        Math.min(x, ox),
                        (x < ox ? first.pageY() : second.pageY()) * height,
                        Math.max(x, ox),
                        (x < ox ? second.pageY() : first.pageY()) * height,
                        gap,
                        -1)) return true;
            }
        }
        return false;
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
                                sourceRest(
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
                                            sourceY(
                                                    view.source,
                                                    x,
                                                    view.first + contour[2],
                                                    budget));
                            originalBottom =
                                    Math.max(
                                            originalBottom,
                                            sourceY(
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
                    FaintQuarterRestInk.Seed seed = null;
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
                                    sourceRest(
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
                                                sourceY(
                                                        view.source,
                                                        x,
                                                        view.first + contour[2],
                                                        budget));
                                originalBottom =
                                        Math.max(
                                                originalBottom,
                                                sourceY(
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

    private record FaintPending(FaintView view, FaintQuarterRestInk.Seed seed) {}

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
}
