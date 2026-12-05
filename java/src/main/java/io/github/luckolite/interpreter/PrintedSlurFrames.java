// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Builds page-local arc frames from independently proved raw staff tracks and final note slots. */
final class PrintedSlurFrames {
    record Result<T extends PrintedSlurOwners.Location>(
            List<PrintedSlurPageCapture.Frame<T>> frames,
            Set<Integer> unboundOwners,
            int unprovedStaffs,
            Set<Integer> unprovedStaffSlots) {
        Result(
                List<PrintedSlurPageCapture.Frame<T>> frames,
                Set<Integer> unboundOwners,
                int unprovedStaffs) {
            this(frames, unboundOwners, unprovedStaffs, Set.of());
        }

        Result {
            frames = List.copyOf(frames);
            unboundOwners = Set.copyOf(unboundOwners);
            unprovedStaffSlots = Set.copyOf(unprovedStaffSlots);
        }
    }

    private PrintedSlurFrames() {}

    static <T extends PrintedSlurOwners.Location> Result<T> prepare(
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<ScoreNoteEvent> notes,
            List<T> heads) {
        return prepareInternal(gray, width, height, staffs, notes, heads, null, List.of());
    }

    static <T extends PrintedSlurOwners.Location> Result<T> prepareSupplemental(
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<ScoreNoteEvent> notes,
            List<T> heads,
            Result<?> legacy) {
        return prepareSupplemental(gray, width, height, staffs, notes, heads, legacy, List.of());
    }

    static <T extends PrintedSlurOwners.Location> Result<T> prepareSupplemental(
            byte[] gray, int width, int height, List<PlayingTechniqueDetector.Staff> staffs,
            List<ScoreNoteEvent> notes, List<T> heads, Result<?> legacy, List<MeasureRegion> measures) {
        return prepareInternal(
                gray,
                width,
                height,
                staffs,
                notes,
                heads.stream().filter(h -> legacy.unboundOwners().contains(h.owner())).toList(),
                legacy.unprovedStaffSlots(), measures);
    }

    /** Rebuild an unbound staff from local five-rule observations in both source planes. */
    static <T extends PrintedSlurOwners.Location> List<PrintedSlurPageCapture.Frame<T>> proveDetachedStaffs(
            byte[] raw, byte[] gray, int width, int height, List<PlayingTechniqueDetector.Staff> staffs,
            List<ScoreNoteEvent> notes, List<T> heads, Result<?> prior) {
        var frames = new ArrayList<PrintedSlurPageCapture.Frame<T>>();
        for (int slot : prior.unprovedStaffSlots()) {
            var staff = staffs.get(slot);
            float gap = staff.gap();
            if (staff.count() != 1 || gap < 7 || gap > 36) continue;
            var local = heads.stream().filter(head -> prior.unboundOwners().contains(head.owner())
                            && head.staffCount() == 1
                            && Math.abs(head.y() - staff.bottom()
                                    + notes.get(head.owner()).staffStep() * gap * .5f) <= gap * .65f)
                    .sorted(Comparator.comparingDouble(PrintedSlurOwners.Location::x)).toList();
            if (local.size() < 3) continue;
            float begin = local.get(0).x(), end = local.get(local.size() - 1).x();
            if (end - begin < gap * 4) continue;
            var proof = new ArrayList<float[]>();
            for (int i = 0; i <= 12; i++) {
                float x = begin + (end - begin) * i / 12;
                var sample = detachedStaffSample(raw, gray, width, height, staff, x);
                if (sample == null && (i == 0 || i == 12)) {
                    // A head or beam at a system edge can obscure one sampling column.
                    float inset = Math.min(gap * .72f, (end - begin) / 24);
                    sample = detachedStaffSample(raw, gray, width, height, staff, x + (i == 0 ? inset : -inset));
                    if (sample == null)
                        sample = detachedStaffSample(raw, gray, width, height, staff, x + (i == 0 ? -inset : inset));
                    if (sample == null) {
                        float extended = Math.min(gap * 1.35f, (end - begin) / 24);
                        sample = detachedStaffSample(raw, gray, width, height, staff,
                                x + (i == 0 ? extended : -extended));
                    }
                }
                if (sample != null) proof.add(sample);
            }
            if (proof.size() < 5 || proof.get(proof.size() - 1)[0] - proof.get(0)[0] < (end - begin) * .72f)
                continue;
            var track = StaffPitchTrack.fromVerifiedSamples(proof);
            float left = proof.get(0)[0] - gap * 1.38f, right = proof.get(proof.size() - 1)[0] + gap * 1.38f;
            var bound = local.stream().filter(head -> {
                var at = track.at(head.x());
                return head.x() >= left && head.x() <= right
                        && (track.verifiedAt(head.x())
                                || PrintedSlurOwners.headBody(raw, width, height, head, at[1])
                                && PrintedSlurOwners.headBody(gray, width, height, head, at[1]))
                        && Math.abs(head.y() - at[0]
                                + notes.get(head.owner()).staffStep() * at[1] * .5f) <= at[1] * .40f;
            }).toList();
            if (bound.size() < 3) continue;
            int top = Math.max(0, (int) Math.floor(staff.top() - gap * 9));
            int bottom = Math.min(height - 1, (int) Math.ceil(staff.bottom() + gap * 7));
            frames.add(new PrintedSlurPageCapture.Frame<T>(0, top, width - 1, bottom, track, bound));
        }
        return frames;
    }

    private static float[] detachedStaffSample(byte[] raw, byte[] gray, int width, int height,
            PlayingTechniqueDetector.Staff staff, float x) {
        float gap = staff.gap();
        if (x < 0 || x >= width) return null;
        var prepared = PrintedDirectionStaff.printedRules(gray, width, height, x, staff.bottom(), gap);
        if (prepared == null || Math.abs(prepared[0] - staff.bottom()) > gap * .24f
                || Math.abs(prepared[1] - gap) > gap * .07f) return null;
        var source = PrintedDirectionStaff.printedRules(raw, width, height, x, staff.bottom(), gap);
        if (source == null || Math.abs(source[0] - prepared[0]) > gap * .13f
                || Math.abs(source[1] - prepared[1]) > gap * .06f) return null;
        return new float[] {x, (source[0] + prepared[0]) * .5f, (source[1] + prepared[1]) * .5f};
    }

    private static MeasureRegion lastMeasure(List<MeasureRegion> measures,
            PlayingTechniqueDetector.Staff staff, int height) {
        if (staff.count() != 1) return null;
        MeasureRegion last = null;
        for (var measure : measures) {
            if (measure.top() * height > staff.top() || measure.bottom() * height < staff.bottom())
                continue;
            if (last == null || measure.right() > last.right()) last = measure;
        }
        return last;
    }

    private static float[] provedTerminalHeadFrame(byte[] gray, int width, int height, float x,
            MeasureRegion terminal, float[] surrounding) {
        float gap = surrounding[1];
        if (gap < 10 || gap > 24) return null;
        float[] rules = PrintedDirectionStaff.printedRules(gray, width, height, x, surrounding[0], gap);
        if (rules == null) rules = TerminalDirectionRails.read(gray, width, height, x,
                surrounding[0], gap, terminal.left(), terminal.right());
        return rules != null && Math.abs(rules[0] - surrounding[0]) <= gap * .15f
                && Math.abs(rules[1] - gap) <= gap * .05f ? rules : null;
    }

    private static List<float[]> soundingHints(PlayingTechniqueDetector.Staff staff,
            List<? extends PrintedSlurOwners.Location> heads, List<ScoreNoteEvent> notes,
            List<MeasureRegion> measures, int height) {
        if (staff.count() != 1 || measures.isEmpty()) return List.of();
        var hints = new ArrayList<float[]>();
        var terminal = lastMeasure(measures, staff, height);
        float center = (staff.top() + staff.bottom()) * .5f / height;
        for (var head : heads) {
            if (head.staffIndex() != staff.index() || head.staffCount() != staff.count()
                    || head.grace() || head.owner() >= notes.size()) continue;
            var note = notes.get(head.owner());
            if (note.kind() != ScoreNoteEvent.Kind.PITCHED || note.crossStaffBeam()
                    || note.measureIndex() >= measures.size()) continue;
            var bar = measures.get(note.measureIndex());
            if (center < bar.top() || center > bar.bottom()) continue;
            float floor = head.y() + note.staffStep() * staff.gap() * .5f;
            // A terminal staff can curve away from the nominal row. These are only hints:
            // the caller must still trace all five unique rules around the written heads.
            float shift = Math.abs(floor - staff.bottom());
            if (shift > staff.gap() * 1.5f
                    && (bar != terminal || shift > staff.gap() * 2.1f)) continue;
            hints.add(new float[] {head.x(), floor});
        }
        hints.sort(Comparator.comparingDouble(h -> h[0]));
        var distinct = new ArrayList<float[]>();
        for (var hint : hints) {
            if (distinct.isEmpty() || hint[0] - distinct.get(distinct.size() - 1)[0] >= staff.gap() * .45f) {
                distinct.add(hint);
                continue;
            }
            var shared = distinct.get(distinct.size() - 1);
            // A vertically aligned chord supplies one independent floor witness.
            if (Math.abs(hint[1] - shared[1]) > staff.gap() * .29f) return List.of();
        }
        return distinct;
    }

    static <T extends PrintedSlurOwners.Location> Result<T> prepareInternal(
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<ScoreNoteEvent> notes,
            List<T> heads,
            Set<Integer> supplementalSlots, List<MeasureRegion> measures) {
        if (width <= 0 || height <= 0 || gray == null || gray.length != (long) width * height)
            throw new IllegalArgumentException("Invalid printed frame raster");
        Objects.requireNonNull(staffs);
        Objects.requireNonNull(notes);
        Objects.requireNonNull(heads);
        if (staffs.size() > 512)
            throw new IllegalArgumentException("Too many printed staff frames");
        var tracks = new ArrayList<StaffPitchTrack>();
        var groups = new ArrayList<List<T>>();
        var soundingRegions = new ArrayList<WholeStaffSlurRules.SoundingRegion>();
        int unproved = 0;
        var unprovedSlots = new HashSet<Integer>();
        var optionalProof =
                supplementalSlots == null
                        ? null
                        : new WholeStaffSlurRules.Page(gray, width, height);
        for (var staff : staffs) {
            if (staff.index() < 0 || staff.count() < 1 || staff.index() >= staff.count())
                throw new IllegalArgumentException("Invalid physical staff identity");
            var track =
                    supplementalSlots == null
                            ? StaffPitchTrack.forPrintedSlurs(
                                    gray, width, height, staff.top(), staff.bottom(), staff.gap())
                            : supplementalSlots.contains(tracks.size())
                                    ? optionalProof.prove(gray, width, height, staff)
                                    : null;
            WholeStaffSlurRules.SoundingRegion sounding = null;
            if (track == null && optionalProof != null && supplementalSlots.contains(tracks.size())) {
                var range = WholeStaffSlurRules.afterLeadingRest(staff, measures, width, height);
                if (range != null) {
                    track = optionalProof.proveSoundingRegion(staff, range);
                    if (track != null) sounding = range;
                }
            }
            tracks.add(track);
            soundingRegions.add(sounding);
            groups.add(new ArrayList<>());
            if (track == null) {
                unproved++;
                unprovedSlots.add(tracks.size() - 1);
            }
        }
        // Revalidate the source only if there are supplemental tracks that could be retained.
        if (optionalProof != null && unproved < staffs.size() && !optionalProof.finish()) {
            Collections.fill(tracks, null);
            unproved = staffs.size();
            for (int i = 0; i < staffs.size(); i++) unprovedSlots.add(i);
        }
        // The note-guided fallback owns its budget. Its refusal cannot discard any
        // of the existing whole-staff or leading-multirest proofs above.
        if (optionalProof != null && !unprovedSlots.isEmpty()) {
            var noteProof = new WholeStaffSlurRules.Page(gray, width, height);
            var phases = new LinkedHashMap<Integer, WholeStaffSlurRules.LocalPhase>();
            for (int slot : supplementalSlots.stream().sorted().toList()) {
                if (!unprovedSlots.contains(slot)) continue;
                var staff = staffs.get(slot);
                var phase = noteProof.proveSoundingNotes(
                        staff, soundingHints(staff, heads, notes, measures, height));
                if (phase != null) phases.put(slot, phase);
            }
            if (!phases.isEmpty() && noteProof.finish()) {
                for (var entry : phases.entrySet()) {
                    int slot = entry.getKey();
                    var phase = entry.getValue();
                    tracks.set(slot, phase.track());
                    soundingRegions.set(slot, phase.region());
                    unprovedSlots.remove(slot);
                    unproved--;
                }
            }
        }
        var seen = new HashSet<Integer>();
        var unbound = new HashSet<Integer>();
        int terminalChecks = 0;
        for (var head : heads) {
            if (head.owner() >= notes.size()
                    || !seen.add(head.owner())
                    || head.x() >= width
                    || head.y() >= height)
                throw new IllegalArgumentException("Stale or duplicate printed head ownership");
            var note = notes.get(head.owner());
            if (note.staffIndex() != head.staffIndex() || note.staffCount() != head.staffCount())
                throw new IllegalArgumentException(
                        "Printed head differs from its retained staff identity");
            int owner = -1;
            for (int i = 0; i < staffs.size(); i++) {
                var staff = staffs.get(i);
                var track = tracks.get(i);
                if (track == null
                        || staff.index() != head.staffIndex()
                        || staff.count() != head.staffCount()
                        || soundingRegions.get(i) != null && !track.verifiedAt(head.x())) continue;
                float[] local = track.at(head.x());
                float predicted = local[0] - note.staffStep() * local[1] * .5f;
                float offset = head.y() - predicted;
                if (Math.abs(offset) > local[1] * .45f) {
                    if (supplementalSlots == null || staff.count() != 1
                            || offset < 0 || offset > local[1] * .80f) continue;
                    if (!track.verifiedAt(head.x())) {
                        if (terminalChecks >= 8 || note.staffStep() < 13
                                || note.measureIndex() < 0 || note.measureIndex() >= measures.size())
                            continue;
                        var last = lastMeasure(measures, staff, height);
                        if (last == null || last != measures.get(note.measureIndex())
                                || head.x() < last.left() * width || head.x() > last.right() * width)
                            continue;
                        terminalChecks++;
                        local = provedTerminalHeadFrame(gray, width, height, head.x(), last, local);
                        if (local == null) continue;
                    }
                    if (!OmrScoreInterpreter.compressedLedgerBeamPhase(gray, width, height,
                            head.x(), head.y(), local[0], local[1], note.staffStep())) continue;
                }
                if (owner >= 0) {
                    owner = -2;
                    break;
                }
                owner = i;
            }
            if (owner < 0) unbound.add(head.owner());
            else groups.get(owner).add(head);
        }
        var frames = new ArrayList<PrintedSlurPageCapture.Frame<T>>();
        for (int i = 0; i < staffs.size(); i++) {
            var group = groups.get(i);
            if (group.isEmpty()) continue;
            var staff = staffs.get(i);
            float top = staff.top() - staff.gap() * 6, bottom = staff.bottom() + staff.gap() * 6;
            for (var head : group) {
                float gap = tracks.get(i).at(head.x())[1];
                top = Math.min(top, head.y() - gap * 8);
                bottom = Math.max(bottom, head.y() + gap * 8);
            }
            int first = Math.max(0, (int) Math.floor(top)),
                    last = Math.min(height - 1, (int) Math.ceil(bottom));
            if (last <= first) throw new IllegalArgumentException("Empty printed staff scan frame");
            var sounding = soundingRegions.get(i);
            int left = sounding == null ? 0 : sounding.left();
            int right = sounding == null ? width - 1 : sounding.right() - 1;
            frames.add(
                    new PrintedSlurPageCapture.Frame<T>(
                            left, first, right, last, tracks.get(i), group));
        }
        return new Result<>(frames, unbound, unproved, unprovedSlots);
    }
}
