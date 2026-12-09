// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** A complete written bass lane from three separately beamed groups of 32nd notes. */
final class RepeatedTripleRailBass {
    private static final int GROUP_SIZE = 6;
    private static final int NOTE_COUNT = 3 * GROUP_SIZE;
    static final double WRITTEN_SPAN = NOTE_COUNT / 8.0;
    private static final List<Integer> TRIPLE_RAILS = Collections.nCopies(GROUP_SIZE - 1, 7);

    private record OpposedEnd(int lower, int crossed) {}
    private record Lane(List<Integer> owners, OpposedEnd opposed) {}

    private RepeatedTripleRailBass() {}

    static ScorePageInterpretation capture(ScorePageInterpretation score, byte[] gray,
            byte[] original, int width, int height, int page) {
        if (page < 0 || gray == null || original == null || width < 1 || height < 1
                || gray.length != (long) width * height || original.length != gray.length)
            return score;
        score = recoverCollapsedOpposedPair(score, gray, original, width, height);
        score = recoverTerminalDownstemFallback(score, gray, original, width, height);
        score = recoverBracketedRailCounts(score, gray, original, width, height);
        var lanes = completeLanes(score, true);
        if (lanes.isEmpty()) return score;

        var source = score.beamSource();
        var notes = new ArrayList<>(score.notes());
        var replacedClockOwners = new HashSet<Integer>();
        for (var entry : lanes.entrySet()) {
            var lane = entry.getValue();
            var owners = lane.owners();
            var region = score.measures().get(entry.getKey());
            float left = region.left() * width, span = (region.right() - region.left()) * width;
            float[] xs = new float[NOTE_COUNT], ys = new float[NOTE_COUNT];
            for (int i = 0; i < NOTE_COUNT; i++) {
                var note = notes.get(owners.get(i));
                xs[i] = left + note.positionInMeasure() * span;
                ys[i] = note.pageY() * height;
            }
            float gap = staffGap(score, owners, xs, ys);
            if (!(gap >= 12 && gap <= 24)) continue;
            int refit = -1;
            if (lane.opposed() != null) {
                if (!provesCrossedEnd(score, lane.opposed(), gray, original, width, height, region, gap))
                    continue;
                refit = NOTE_COUNT - 2;
                // The two heads were snapped to one attack. Use the lower oval's side of
                // that attack to locate its own stem without moving the retained attack.
                xs[refit] += .40f * gap;
            }
            int last = owners.get(NOTE_COUNT - 1);
            boolean terminalAlias = lane.opposed() == null && notes.get(last).crossStaffBeam();
            if (notes.get(last).crossStaffBeam()
                    && hasUpperOwnerInTail(notes, notes.get(owners.get(NOTE_COUNT - GROUP_SIZE)))
                    && (!terminalAlias || !closesBassTailBeforeUpperInk(notes, owners,
                            gray, original, width, height, xs, ys, gap))) continue;
            int rawBridge = shadedBridge(original, width, height, score, owners, xs, ys, gap, refit, terminalAlias);
            if (rawBridge == UNPROVED_LANE) continue;
            int preparedBridge = original == gray ? rawBridge
                    : shadedBridge(gray, width, height, score, owners, xs, ys, gap, refit, terminalAlias);
            if (preparedBridge == UNPROVED_LANE
                    || preparedBridge >= 0 && rawBridge >= 0 && preparedBridge != rawBridge) continue;
            var captured = captureGroups(source, page, owners);
            if (captured == source) continue;
            source = captured;
            if (lane.opposed() != null) {
                int index = lane.opposed().crossed();
                notes.set(index, notes.get(index).withBeamAndStem(2, 1).withCrossStaffBeam());
                replacedClockOwners.add(index);
            }
            if (terminalAlias) {
                notes.set(last, notes.get(last).withoutCrossStaffBeam());
            }
            for (int i = 0; i < owners.size(); i++) {
                int owner = owners.get(i);
                if (terminalAlias) replacedClockOwners.add(owner);
                var note = notes.get(owner);
                int step = repeatedLedgerPitch(score, owners, gray, original, width, height, xs, ys, gap, i);
                if (step != note.staffStep()) {
                    note = note.withStaffStep(step);
                    replacedClockOwners.add(owner);
                }
                if (lane.opposed() == null && ledgerTremoloCandidate(note)) {
                    note = note.withArticulations(NoteOrnament.withTremolo(note.articulations(), 0));
                    if (note.staffStep() == -5) note = note.withStaffStep(-4);
                    replacedClockOwners.add(owner);
                }
                if (note.beamCount() != 3) {
                    if (interruptedDownstemOwner(note)) {
                        note = note.withBeamDotsAndStem(3, 0, -1, 0);
                        replacedClockOwners.add(owner);
                    } else {
                        note = note.withBeamAndStem(3, note.stemDirection());
                        if (lane.opposed() != null) replacedClockOwners.add(owner);
                    }
                }
                notes.set(owner, note);
            }
        }
        if (source == score.beamSource()) return score;
        var identities = new ArrayList<Integer>(notes.size());
        for (int i = 0; i < notes.size(); i++) identities.add(i);
        var captured = score.withBeamSource(source).withNotes(notes, identities);
        return replacedClockOwners.isEmpty() ? captured
                : captured.withClockContextSource(score.clockContextSource().withoutNoteObservations(replacedClockOwners));
    }

    private static int repeatedLedgerPitch(ScorePageInterpretation score, List<Integer> owners,
            byte[] gray, byte[] original, int width, int height, float[] xs, float[] ys, float gap, int at) {
        var notes = score.notes();
        var note = notes.get(owners.get(at));
        int lower = note.staffStep() - 1;
        if (lower < 11 || note.stemDirection() != -1
                || note.writtenAccidental() != ScoreNoteEvent.ACCIDENTAL_FROM_KEY) return note.staffStep();
        for (int i = Math.max(0, at - GROUP_SIZE); i < Math.min(owners.size(), at + GROUP_SIZE + 1); i++) {
            var peer = notes.get(owners.get(i));
            if (peer.staffStep() != lower || peer.stemDirection() != note.stemDirection()
                    || peer.clefBottomDiatonic() != note.clefBottomDiatonic()
                    || peer.octaveShift() != note.octaveShift()
                    || Math.abs(ys[at] - ys[i]) > .18f * gap) continue;
            // A note on a ledger has two visible wings through its oval. A space note
            // instead owns a narrow ledger immediately below and no wings through the oval.
            if (matchesLedgerPitch(original, width, height, xs[at], ys[at], gap, lower)
                    && matchesLedgerPitch(original, width, height, xs[i], ys[i], gap, lower)
                    && matchesLedgerPitch(gray, width, height, xs[at], ys[at], gap, lower)
                    && matchesLedgerPitch(gray, width, height, xs[i], ys[i], gap, lower)) return lower;
        }
        return note.staffStep();
    }

    private static boolean matchesLedgerPitch(byte[] gray, int width, int height, float x, float y,
            float gap, int pitch) {
        boolean throughHead = ledgerWings(gray, width, height, x, y, gap);
        return (pitch & 1) == 0 ? throughHead
                : !throughHead && ledgerWings(gray, width, height, x, y + .60f * gap, gap, .65f, .45f);
    }

    private static boolean ledgerWings(byte[] gray, int width, int height, float x, float y, float gap) {
        return ledgerWings(gray, width, height, x, y, gap, .65f, .6f);
    }

    private static boolean ledgerWings(byte[] gray, int width, int height, float x, float y, float gap,
            float leftWing, float rightWing) {
        return ledgerWingRow(gray, width, height, x, y, gap, leftWing, rightWing, 1.45f) >= 0;
    }

    private static int ledgerWingRow(byte[] gray, int width, int height, float x, float y, float gap,
            float leftWing, float rightWing, float span) {
        int center = Math.round(x);
        int radius = Math.round(1.6f * gap), margin = Math.round(.23f * gap);
        int top = Math.round(y) - margin, bottom = Math.round(y) + margin;
        if (center - radius < 0 || center + radius >= width || top < 0 || bottom >= height) return -1;
        int consecutive = 0;
        for (int row = top; row <= bottom; row++) {
            int offset = row * width, left = center, right = center;
            while (left > center - radius && (gray[offset + left - 1] & 255) < 135) left--;
            while (right < center + radius && (gray[offset + right + 1] & 255) < 135) right++;
            boolean shortRule = (gray[offset + center] & 255) < 135
                    && left > center - radius && right < center + radius
                    && center - left >= leftWing * gap && right - center >= rightWing * gap
                    && right - left + 1 >= span * gap;
            consecutive = shortRule ? consecutive + 1 : 0;
            if (consecutive >= 2) return row;
        }
        return -1;
    }

    // A locally missing beam classification does not require the whole bass lane to have
    // survived layout recognition. Two authentic triple-rail neighbours can prove this shaft.
    private static ScorePageInterpretation recoverBracketedRailCounts(ScorePageInterpretation score,
            byte[] gray, byte[] raw, int width, int height) {
        var edits = new HashSet<Integer>();
        for (var entry : bassLanes(score).entrySet()) {
            var owners = entry.getValue();
            if (owners.size() < 12 || owners.size() >= NOTE_COUNT
                    || owners.stream().filter(i -> score.notes().get(i).beamCount() == 3).count() < 9) continue;
            var box = score.measures().get(entry.getKey());
            owners.sort(Comparator.comparingDouble(i -> score.notes().get(i).positionInMeasure()));
            float[] xs = new float[owners.size()], ys = new float[owners.size()];
            for (int i = 0; i < owners.size(); i++) {
                var note = score.notes().get(owners.get(i));
                xs[i] = (box.left() + (box.right() - box.left()) * note.positionInMeasure()) * width;
                ys[i] = note.pageY() * height;
            }
            float gap = staffGap(score, owners, xs, ys);
            if (!(gap >= 12 && gap <= 24)) continue;
            float bottom = bassStaffBottom(score, owners, ys, gap);
            for (int i = 1; i + 1 < owners.size(); i++) {
                var a = score.notes().get(owners.get(i - 1));
                var n = score.notes().get(owners.get(i));
                var b = score.notes().get(owners.get(i + 1));
                int direction = n.stemDirection();
                if (!unambiguousBassOwner(a) || !unambiguousBassOwner(n) || !unambiguousBassOwner(b)
                        || n.beamCount() >= 3 || a.beamCount() != 3 || b.beamCount() != 3
                        || a.stemDirection() != direction || b.stemDirection() != direction
                        || a.clefBottomDiatonic() != n.clefBottomDiatonic()
                        || b.clefBottomDiatonic() != n.clefBottomDiatonic()
                        || score.beamSource().noteOrigins().get(owners.get(i)).isPresent()) continue;
                float dx = xs[i] - xs[i - 1], next = xs[i + 1] - xs[i];
                if (Math.min(dx, next) < .65f * gap || Math.max(dx, next) > 2.8f * gap
                        || Math.abs(dx - next) > .65f * gap) continue;
                if (bracketsShaft(raw, width, height, xs, ys, i, direction, bottom, gap)
                        && bracketsShaft(gray, width, height, xs, ys, i, direction, bottom, gap))
                    edits.add(owners.get(i));
            }
        }
        if (edits.isEmpty()) return score;
        var notes = new ArrayList<>(score.notes());
        for (int i : edits) notes.set(i, notes.get(i).withBeamAndStem(3, notes.get(i).stemDirection()));
        var index = new ArrayList<Integer>(notes.size());
        for (int i = 0; i < notes.size(); i++) index.add(i);
        return score.withNotes(notes, index)
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(edits));
    }

    /** When opposite shaft heads collapse onto one column, restore each from its own verified rails. */
    private static ScorePageInterpretation recoverCollapsedOpposedPair(ScorePageInterpretation score,
            byte[] gray, byte[] raw, int width, int height) {
        if (gray == raw) return score;
        var notes = score.notes();
        var edits = new HashMap<Integer, ScoreNoteEvent>();
        for (var entry : bassLanes(score).entrySet()) {
            var owners = entry.getValue();
            if (owners.size() < NOTE_COUNT || owners.size() > NOTE_COUNT + 6) continue;
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            int size = owners.size(), first = owners.get(size - 4), last = owners.get(size - 1);
            int a = owners.get(size - 3), b = owners.get(size - 2);
            int low = notes.get(a).pageY() > notes.get(b).pageY() ? a : b, high = low == a ? b : a;
            var down = notes.get(low);
            var up = notes.get(high);
            var left = notes.get(first);
            var right = notes.get(last);
            if (!interruptedDownstemOwner(down) || up.stemDirection() != 1 || up.beamCount() != 0
                    || up.unbeamedDurationBeats() != ScoreNoteEvent.DURATION_QUARTER || up.crossStaffBeam()
                    || !unambiguousBassOwner(up.withBeamAndStem(2, 1))
                    || !unambiguousBassOwner(down.withBeamAndStem(3, -1))
                    || !unambiguousBassOwner(left) || !unambiguousBassOwner(right)
                    || left.beamCount() != 3 || right.beamCount() != 3
                    || left.stemDirection() != -1 || right.stemDirection() != -1
                    || up.staffStep() != down.staffStep() + 1
                    || up.clefBottomDiatonic() != down.clefBottomDiatonic()
                    || left.clefBottomDiatonic() != down.clefBottomDiatonic()
                    || right.clefBottomDiatonic() != down.clefBottomDiatonic()
                    || Math.abs(up.positionInMeasure() - down.positionInMeasure()) > .007f) continue;
            var box = score.measures().get(entry.getKey());
            var lower = owners.stream().filter(i -> notes.get(i).beamCount() == 3 && notes.get(i).stemDirection() == -1)
                    .toList();
            if (lower.size() != NOTE_COUNT - 1) continue;
            float[] xs = new float[lower.size()], ys = new float[lower.size()];
            float offset = box.left() * width, span = (box.right() - box.left()) * width;
            for (int i = 0; i < xs.length; i++) {
                var note = notes.get(lower.get(i));
                xs[i] = offset + note.positionInMeasure() * span;
                ys[i] = note.pageY() * height;
            }
            float gap = staffGap(score, lower, xs, ys);
            if (!(gap >= 12 && gap <= 24)) continue;
            float bottom = bassStaffBottom(score, lower, ys, gap);
            float center = offset + down.positionInMeasure() * span;
            float leftX = offset + left.positionInMeasure() * span;
            float rightX = offset + right.positionInMeasure() * span;
            float dx = center - leftX, next = rightX - center;
            if (Math.min(dx, next) < gap || Math.max(dx, next) > 2.65f * gap
                    || Math.abs(dx - next) > .48f * gap
                    || !provesCrossedEnd(score, new OpposedEnd(low, high), gray, raw, width, height, box, gap))
                continue;
            // The lower oval is printed to the right of the snapped attack's centre.
            float[] tailX = {leftX, center + .4f * gap, rightX};
            float[] tailY = {left.pageY() * height, down.pageY() * height, right.pageY() * height};
            if (!bracketsShaft(raw, width, height, tailX, tailY, 1, -1, bottom, gap)
                    || !bracketsShaft(gray, width, height, tailX, tailY, 1, -1, bottom, gap)) continue;
            edits.put(low, down.withBeamDotsAndStem(3, 0, -1, 0));
            edits.put(high, up.withBeamDotsAndStem(2, 0, 1, 0).withCrossStaffBeam());
        }
        if (edits.isEmpty()) return score;
        var restored = new ArrayList<>(notes);
        edits.forEach(restored::set);
        var owners = new ArrayList<Integer>(restored.size());
        for (int i = 0; i < restored.size(); i++) owners.add(i);
        return score.withNotes(restored, owners)
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(edits.keySet()));
    }

    /** Keep a terminal downstem when its traced cap belongs to three rails ending before the next group. */
    private static ScorePageInterpretation recoverTerminalDownstemFallback(ScorePageInterpretation score,
            byte[] gray, byte[] raw, int width, int height) {
        if (gray == raw) return score;
        var notes = score.notes();
        var edits = new HashSet<Integer>();
        for (var entry : bassLanes(score).entrySet()) {
            var owners = entry.getValue();
            owners.removeIf(i -> {
                var note = notes.get(i);
                return note.stemDirection() != -1 || !terminalRailOwner(note) && !interruptedDownstemOwner(note);
            });
            if (owners.size() < GROUP_SIZE + 1 || owners.size() > NOTE_COUNT + 2) continue;
            owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
            var box = score.measures().get(entry.getKey());
            float[] xs = new float[owners.size()], ys = new float[owners.size()];
            for (int i = 0; i < xs.length; i++) {
                var note = notes.get(owners.get(i));
                xs[i] = (box.left() + (box.right() - box.left()) * note.positionInMeasure()) * width;
                ys[i] = note.pageY() * height;
            }
            float gap = staffGap(score, owners, xs, ys);
            if (!(gap >= 12 && gap <= 24)) continue;
            float bottom = bassStaffBottom(score, owners, ys, gap);
            for (int i = 2; i < owners.size(); i++) {
                int index = owners.get(i);
                var note = notes.get(index);
                if (!interruptedDownstemOwner(note) || !unambiguousBassOwner(note.withBeamAndStem(3, -1))
                        || score.beamSource().noteOrigins().get(index).isPresent()
                        || !terminalRailOwner(notes.get(owners.get(i - 2)))
                        || !terminalRailOwner(notes.get(owners.get(i - 1)))) continue;
                float first = xs[i - 1] - xs[i - 2], second = xs[i] - xs[i - 1];
                if (i + 1 == owners.size()) {
                    float closing = box.right() * width - xs[i];
                    if (closing < gap * .25f || closing > gap * 1.6f) continue;
                    int prior = i - 1;
                    boolean bridgedLedger = i >= 3 && notes.get(owners.get(prior)).staffStep() >= 14
                            && ys[i] - ys[prior] >= gap * 1.45f
                            && terminalRailOwner(notes.get(owners.get(i - 3)))
                            && second >= gap * 1.1f && second <= gap * 2.3f;
                    if (followsClosingTriplePair(gray, raw, width, height, xs, ys, prior, i, bottom, gap)
                            || bridgedLedger && followsClosingTriplePair(
                                    gray, raw, width, height, xs, ys, prior - 1, i, bottom, gap))
                        edits.add(index);
                    continue;
                }
                if (!terminalRailOwner(notes.get(owners.get(i + 1)))) continue;
                float following = xs[i + 1] - xs[i];
                if (Math.min(first, Math.min(second, following)) < gap
                        || Math.max(first, Math.max(second, following)) > 2.6f * gap
                        || Math.abs(first - second) > .45f * gap) continue;
                if (terminalRails(raw, width, height, xs, ys, i, bottom, gap)
                        && terminalRails(gray, width, height, xs, ys, i, bottom, gap))
                    edits.add(index);
            }
        }
        if (edits.isEmpty()) return score;
        var restored = new ArrayList<>(notes);
        for (int index : edits) restored.set(index, notes.get(index).withBeamDotsAndStem(3, 0, -1, 0));
        var owners = new ArrayList<Integer>(restored.size());
        for (int i = 0; i < restored.size(); i++) owners.add(i);
        return score.withNotes(restored, owners)
                .withClockContextSource(score.clockContextSource().withoutNoteObservations(edits));
    }

    private static boolean terminalRailOwner(ScoreNoteEvent note) {
        return note.stemDirection() == -1 && note.beamCount() == 3 && unambiguousBassOwner(note);
    }

    private static boolean terminalRails(byte[] ink, int width, int height, float[] xs, float[] ys,
            int i, float bottom, float gap) {
        var first = bassStem(ink, width, height, xs[i - 2], ys[i - 2], gap, -1);
        var before = bassStem(ink, width, height, xs[i - 1], ys[i - 1], gap, -1);
        var tail = traceInterruptedShaft(ink, width, height, xs[i], ys[i], gap, -1);
        var next = bassStem(ink, width, height, xs[i + 1], ys[i + 1], gap, -1);
        if (first == null || before == null || tail == null || next == null
                || Math.abs(tail.endY() - before.endY()) > gap * .45f) return false;
        int[] rules = staffRules(ink, width, height, xs, bottom, gap);
        if (!provesDarkRailBridge(ink, width, height, first, before, rules, gap, -1)
                || !provesDarkRailBridge(ink, width, height, before, tail, rules, gap, -1)) return false;
        int[] bands = new int[6];
        int attachment = tail.x() - Math.max(2, Math.round(gap * .17f));
        if (!railColumn(ink, width, height, attachment, tail.endY(), rules, gap, -1, 145, bands)
                && !railColumn(ink, width, height, attachment, tail.endY(), rules, gap, -1, 100, bands))
            return false;
        int middle = (tail.x() + next.x()) / 2, half = Math.max(2, Math.round(gap * .20f));
        if (middle - half < 0 || middle + half >= width) return false;
        for (int band = 0; band < 6; band += 2) {
            int row = tail.endY() - (bands[band] + bands[band + 1] - 1) / 2;
            int paper = 0;
            for (int x = middle - half; x <= middle + half; x++)
                if ((ink[row * width + x] & 255) >= 155) paper++;
            if (paper < 2 * half) return false;
        }
        return true;
    }

    /** The closing stem can still own three rails across a head omitted from the lane. */
    private static boolean closingTripleRails(byte[] ink, int width, int height, float[] xs, float[] ys,
            int prior, int end, float bottom, float gap) {
        var first = bassStem(ink, width, height, xs[prior - 1], ys[prior - 1], gap, -1);
        var before = bassStem(ink, width, height, xs[prior], ys[prior], gap, -1);
        var tail = traceInterruptedShaft(ink, width, height, xs[end], ys[end], gap, -1);
        if (first == null || before == null || tail == null) return false;
        int[] rules = staffRules(ink, width, height, xs, bottom, gap);
        if (!provesDarkRailBridge(ink, width, height, first, before, rules, gap, -1)
                || !provesDarkRailBridge(ink, width, height, before, tail, rules, gap, -1)) return false;
        int[] bands = new int[6];
        int attachment = tail.x() - Math.max(3, Math.round(gap * .30f));
        if (!railColumn(ink, width, height, attachment, tail.endY(), rules, gap, -1, 145, bands)
                && !railColumn(ink, width, height, attachment, tail.endY(), rules, gap, -1, 100, bands))
            return false;
        int left = tail.x() + Math.round(gap * .30f), right = tail.x() + Math.round(gap * .70f);
        if (right >= width) return false;
        for (int band = 0; band < bands.length; band += 2) {
            int row = tail.endY() - (bands[band] + bands[band + 1] - 1) / 2;
            int paper = 0;
            for (int x = left; x <= right; x++)
                if ((ink[row * width + x] & 255) >= 155) paper++;
            if (paper < (right - left + 1) * .85f) return false;
        }
        return true;
    }


    /** The usual closure proof can use an earlier solid shaft beside a proved high ledger. */
    private static boolean followsClosingTriplePair(byte[] gray, byte[] raw, int width, int height,
            float[] xs, float[] ys, int prior, int end, float bottom, float gap) {
        float spacing = xs[prior] - xs[prior - 1], span = xs[end] - xs[prior];
        return spacing >= gap * 1.2f && spacing <= gap * 2.5f
                && span >= spacing * 1.65f && span <= spacing * 2.45f
                && closingTripleRails(raw, width, height, xs, ys, prior, end, bottom, gap)
                && closingTripleRails(gray, width, height, xs, ys, prior, end, bottom, gap);
    }

    /** Two independently owned neighbouring downstems establish the expected rail floor. */
    static boolean provesInterruptedLedgerBracket(byte[] gray, byte[] raw, int width, int height,
            float leftX, float leftY, float x, float y, int leftEdge, float rightX, float rightY,
            float bottom, float gap) {
        var a = bassStem(gray, width, height, leftX, leftY, gap, -1);
        var b = bassStem(gray, width, height, rightX, rightY, gap, -1);
        var c = bassStem(raw, width, height, leftX, leftY, gap, -1);
        var d = bassStem(raw, width, height, rightX, rightY, gap, -1);
        if (a == null || b == null || c == null || d == null
                || Math.abs(a.x() - c.x()) > gap * .2f || Math.abs(b.x() - d.x()) > gap * .2f
                || Math.abs(a.endY() - c.endY()) > gap * .22f || Math.abs(b.endY() - d.endY()) > gap * .22f)
            return false;
        float[] xs = {leftX, x, rightX};
        int[] preparedRules = staffRules(gray, width, height, xs, bottom, gap);
        int[] originalRules = staffRules(raw, width, height, xs, bottom, gap);
        int flank = Math.max(3, Math.round(gap * .30f));
        int reach = Math.max(2, Math.round(gap * .15f));
        for (int shaft = leftEdge - reach; shaft <= leftEdge + reach; shaft++) {
            if (shaft - flank < 0 || shaft + flank >= width
                    || shaft <= Math.max(a.x(), c.x()) || shaft >= Math.min(b.x(), d.x())) continue;
            int preparedTip = interpolatedTip(a, b, shaft), originalTip = interpolatedTip(c, d, shaft);
            if (Math.abs(preparedTip - originalTip) > gap * .2f
                    || preparedTip - y < gap * 6.25f || preparedTip - y > gap * 9.5f) continue;
            int start = Math.round(y + gap * .55f);
            int stop = Math.round(Math.min(preparedTip, originalTip) - gap * 2.55f);
            if (start < 0 || stop >= height || !sharedPaleLedgerShaft(gray, raw, width, shaft, start, stop, flank, gap))
                continue;
            var prepared = new PairedTremoloInk.Stem(shaft, Math.round(y), preparedTip);
            var printed = new PairedTremoloInk.Stem(shaft, Math.round(y), originalTip);
            if (provesDarkRailBridge(gray, width, height, a, prepared, preparedRules, gap, -1)
                    && provesDarkRailBridge(gray, width, height, prepared, b, preparedRules, gap, -1)
                    && provesDarkRailBridge(raw, width, height, c, printed, originalRules, gap, -1)
                    && provesDarkRailBridge(raw, width, height, printed, d, originalRules, gap, -1)) return true;
        }
        return false;
    }

    private static int interpolatedTip(PairedTremoloInk.Stem first, PairedTremoloInk.Stem last, int x) {
        return Math.round(first.endY() + (last.endY() - first.endY()) * (x - first.x())
                / (float) (last.x() - first.x()));
    }

    private static boolean sharedPaleLedgerShaft(byte[] gray, byte[] raw, int width, int x,
            int first, int last, int flank, float gap) {
        int length = last - first + 1;
        int third = length / 3, hits = 0, top = 0, bottom = 0, hole = 0;
        for (int y = first; y <= last; y++) {
            int pixel = y * width + x;
            if (paleLedgerStroke(gray, pixel, flank) && paleLedgerStroke(raw, pixel, flank)) {
                hits++;
                if (y < first + third) top++;
                if (y > last - third) bottom++;
                hole = 0;
            } else if (++hole > gap * 1.07f) return false;
        }
        return hits >= length * .70f && top >= third * .45f && bottom >= third * .75f;
    }

    private static boolean paleLedgerStroke(byte[] ink, int pixel, int flank) {
        int core = Math.min(ink[pixel] & 255, Math.min(ink[pixel - 1] & 255, ink[pixel + 1] & 255));
        int paper = Math.min(ink[pixel - flank] & 255, ink[pixel + flank] & 255);
        return core < 215 && paper - core >= 12;
    }


    private static boolean bracketsShaft(byte[] raster, int width, int height, float[] xs, float[] ys,
            int center, int direction, float staffBottom, float gap) {
        var a = bassStem(raster, width, height, xs[center - 1], ys[center - 1], gap, direction);
        var n = bassStem(raster, width, height, xs[center], ys[center], gap, direction);
        var b = bassStem(raster, width, height, xs[center + 1], ys[center + 1], gap, direction);
        if (a == null || n == null || b == null) return false;
        var rules = staffRules(raster, width, height, xs, staffBottom, gap);
        return provesDarkRailBridge(raster, width, height, a, n, rules, gap, direction)
                && provesDarkRailBridge(raster, width, height, n, b, rules, gap, direction);
    }

    // A shaded gap can be too dark at the ordinary threshold. Only count three substantial,
    // separate bands that stay aligned through the bridge when sampling their dark interiors.
    static boolean provesDownstemTripleBridge(byte[] ink, int width, int height, float bottom, float gap,
            PairedTremoloInk.Stem left, PairedTremoloInk.Stem middle, PairedTremoloInk.Stem right) {
        float[] xs = {left.x(), middle.x(), right.x()};
        int[] rules = staffRules(ink, width, height, xs, bottom, gap);
        return provesDarkRailBridge(ink, width, height, left, middle, rules, gap, -1)
                && provesDarkRailBridge(ink, width, height, middle, right, rules, gap, -1);
    }


    private static boolean provesDarkRailBridge(byte[] gray, int width, int height,
            PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, int[] rules, float gap, int direction) {
        return ownsThreeRails(gray, width, height, a, b, rules, gap, direction)
                || ownsThreeRails(gray, width, height, a, b, rules, gap, direction, 100);
    }

    static Map<ScoreNoteEvent, Double> onsets(ScorePageInterpretation score) {
        if (score.beamSource().groups().isEmpty()) return Map.of();
        var lanes = completeLanes(score, false);
        if (lanes.isEmpty()) return Map.of();
        var groups = new HashSet<List<Integer>>();
        for (var group : score.beamSource().resolve().groups()) {
            if (!group.source().bridges().equals(TRIPLE_RAILS)
                    || !group.source().hooks().isEmpty()) continue;
            var owners = new ArrayList<Integer>(GROUP_SIZE);
            for (var column : group.columns()) {
                if (!column.usable() || column.owners().size() != 1) break;
                owners.add(column.owners().get(0));
            }
            if (owners.size() == GROUP_SIZE) groups.add(owners);
        }
        var result = new IdentityHashMap<ScoreNoteEvent, Double>();
        for (var lane : lanes.values()) {
            var owners = lane.owners();
            if (!groups.contains(owners.subList(0, 6))
                    || !groups.contains(owners.subList(6, 12))
                    || !groups.contains(owners.subList(12, 18))
                    || owners.stream().anyMatch(i -> score.notes().get(i).beamCount() != 3))
                continue;
            for (int i = 0; i < NOTE_COUNT; i++)
                result.put(score.notes().get(owners.get(i)), i * .125);
            if (lane.opposed() != null) result.put(score.notes().get(lane.opposed().crossed()), (NOTE_COUNT - 2) * .125);
        }
        return result;
    }

    private static Map<Integer, Lane> completeLanes(ScorePageInterpretation score, boolean capture) {
        var result = new HashMap<Integer, Lane>();
        for (var entry : bassLanes(score).entrySet()) {
            var owners = entry.getValue();
            OpposedEnd crossed = null;
            if (owners.size() == NOTE_COUNT + 1) {
                crossed = opposedEnd(score.notes(), owners, capture);
                if (crossed == null) continue;
                owners.remove(Integer.valueOf(crossed.crossed()));
            }
            if (regularLane(score.notes(), owners, crossed != null, capture)) {
                var last = score.notes().get(owners.get(NOTE_COUNT - 1));
                var start = score.notes().get(owners.get(NOTE_COUNT - GROUP_SIZE));
                // A tail with no partner on the other staff cannot belong to an opposed beam.
                if (!capture && last.crossStaffBeam() && hasUpperOwnerInTail(score.notes(), start)) continue;
                result.put(entry.getKey(), new Lane(owners, crossed));
            }
        }
        return result;
    }

    private static boolean hasUpperOwnerInTail(List<ScoreNoteEvent> notes, ScoreNoteEvent start) {
        return hasUpperOwnerInTail(notes, start, Float.POSITIVE_INFINITY);
    }

    private static boolean hasUpperOwnerInTail(
            List<ScoreNoteEvent> notes, ScoreNoteEvent start, float limit) {
        return notes.stream().anyMatch(note -> note.measureIndex() == start.measureIndex()
                && note.staffIndex() != start.staffIndex()
                && note.positionInMeasure() >= start.positionInMeasure()
                && note.positionInMeasure() <= limit);
    }

    /** Only a remote upper event and a closed printed downbeam can release this alias. */
    private static boolean closesBassTailBeforeUpperInk(List<ScoreNoteEvent> notes, List<Integer> owners,
            byte[] gray, byte[] raw, int width, int height, float[] xs, float[] ys, float gap) {
        int last = NOTE_COUNT - 1;
        var terminal = notes.get(owners.get(last));
        var prior = notes.get(owners.get(last - 1));
        var start = notes.get(owners.get(NOTE_COUNT - GROUP_SIZE));
        float limit = terminal.positionInMeasure()
                + 1.14f * (terminal.positionInMeasure() - prior.positionInMeasure());
        if (gray == raw || terminal.stemDirection() != -1 || hasUpperOwnerInTail(notes, start, limit))
            return false;
        var a = bassStem(gray, width, height, xs[last], ys[last], gap, -1);
        var b = bassStem(raw, width, height, xs[last], ys[last], gap, -1);
        return a != null && b != null && Math.abs(a.x() - b.x()) <= .17f * gap
                && Math.abs(a.endY() - b.endY()) <= .22f * gap
                && clearBeyondDownstemCap(gray, width, height, a, gap)
                && clearBeyondDownstemCap(raw, width, height, b, gap);
    }

    private static boolean clearBeyondDownstemCap(byte[] ink, int width, int height,
            PairedTremoloInk.Stem terminal, float gap) {
        int left = terminal.x() + Math.round(.36f * gap);
        int right = terminal.x() + Math.round(1.14f * gap);
        int top = terminal.endY() - Math.round(2.55f * gap);
        int bottom = terminal.endY() + Math.round(.22f * gap);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        // Staff rules may cross the aperture. A rail-sized dark run may not.
        int railThickness = Math.max(4, Math.round(.29f * gap));
        int clear = 0;
        for (int x = left; x <= right; x++) {
            int run = 0, y = top;
            for (; y <= bottom; y++) {
                run = (ink[y * width + x] & 255) < 145 ? run + 1 : 0;
                if (run >= railThickness) break;
            }
            if (y > bottom) clear++;
        }
        return clear >= (right - left + 1) * .86f;
    }


    private static OpposedEnd opposedEnd(List<ScoreNoteEvent> notes, List<Integer> owners, boolean capture) {
        owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        int a = owners.get(NOTE_COUNT - 2), b = owners.get(NOTE_COUNT - 1);
        int crossed = notes.get(a).stemDirection() > 0 ? a : b;
        int lower = crossed == a ? b : a;
        var high = notes.get(crossed);
        var low = notes.get(lower);
        var last = notes.get(owners.get(NOTE_COUNT));
        if (high.stemDirection() != 1 || low.stemDirection() != -1 || last.stemDirection() != -1
                || Math.abs(high.positionInMeasure() - low.positionInMeasure()) > .007f
                || high.pageY() >= low.pageY() || high.clefBottomDiatonic() != low.clefBottomDiatonic()
                || high.kind() != ScoreNoteEvent.Kind.PITCHED || high.visualSize() != ScoreNoteEvent.VisualSize.FULL
                || high.tiedFromPrevious() || high.boundaryTies() != 0 || high.augmentationDots() != 0
                || high.tupletDivisor() != 1 || high.tupletNormalNotes() != 1 || high.leadingRestBeats() != 0
                || high.followingRestBeats() != 0 || (high.articulations() & NoteOrnament.GRACE) != 0
                || NoteOrnament.tremoloBeams(high.articulations()) != 0
                || (capture ? high.beamCount() != 1 && high.beamCount() != 2
                    : !high.crossStaffBeam() || high.beamCount() != 2)) return null;
        return new OpposedEnd(lower, crossed);
    }

    private static boolean provesCrossedEnd(ScorePageInterpretation score, OpposedEnd pair,
            byte[] gray, byte[] raw, int width, int height, MeasureRegion region, float gap) {
        var high = score.notes().get(pair.crossed());
        var low = score.notes().get(pair.lower());
        float separation = (low.pageY() - high.pageY()) * height;
        if (separation < .20f * gap || separation > .70f * gap) return false;
        var prior = score.notes().stream().filter(note -> note.measureIndex() == high.measureIndex()
                        && note.staffCount() == 2 && note.staffIndex() == 0
                        && note.positionInMeasure() < high.positionInMeasure()
                        && (note.articulations() & NoteOrnament.GRACE) == 0)
                .max(Comparator.comparingDouble(ScoreNoteEvent::positionInMeasure)).orElse(null);
        if (prior == null || prior.stemDirection() != 1 || prior.beamCount() != 2) return false;
        float startX = (region.left() + (region.right() - region.left()) * prior.positionInMeasure()) * width;
        float startY = prior.pageY() * height;
        float endX = (region.left() + (region.right() - region.left()) * high.positionInMeasure()) * width - .42f * gap;
        float endY = high.pageY() * height;
        return doubleRailCrossing(raw, width, height, startX, startY, endX, endY, gap)
                && doubleRailCrossing(gray, width, height, startX, startY, endX, endY, gap);
    }

    private static boolean doubleRailCrossing(byte[] gray, int width, int height,
            float ax, float ay, float bx, float by, float gap) {
        if (!(by - ay >= 4 * gap && by - ay <= 8 * gap && bx - ax >= 2 * gap && bx - ax <= 4.6f * gap)) return false;
        var start = bassStem(gray, width, height, ax, ay, gap, 1);
        var end = traceInterruptedShaft(gray, width, height, bx, by, gap, 1, 7, 12);
        return start != null && end != null
                && railBridge(gray, width, height, start, end, new int[0], gap, 1, 145, 2);
    }

    private static Map<Integer, List<Integer>> bassLanes(ScorePageInterpretation score) {
        var lanes = new HashMap<Integer, List<Integer>>();
        var rests = new HashSet<Integer>();
        for (var rest : score.rests())
            if (rest.staffCount() != 2 || rest.staffIndex() == 1) rests.add(rest.measureIndex());
        for (int i = 0; i < score.notes().size(); i++) {
            var note = score.notes().get(i);
            if (note.staffCount() == 2 && note.staffIndex() == 1)
                lanes.computeIfAbsent(note.measureIndex(), ignored -> new ArrayList<>()).add(i);
        }
        lanes.entrySet().removeIf(entry -> rests.contains(entry.getKey())
                || entry.getKey() < 0 || entry.getKey() >= score.measures().size()
                || entry.getKey() == 0 && score.openingPickup());
        return lanes;
    }

    private static boolean unambiguousBassOwner(ScoreNoteEvent n) {
        return unambiguousBassOwner(n, false, false, false);
    }

    private static boolean unambiguousBassOwner(ScoreNoteEvent n, boolean opposed, boolean terminalAlias,
            boolean ledgerAlias) {
        return n.kind() == ScoreNoteEvent.Kind.PITCHED && n.visualSize() == ScoreNoteEvent.VisualSize.FULL
                && n.stemDirection() != 0 && (!n.crossStaffBeam() || terminalAlias && n.beamCount() == 3)
                && !n.tiedFromPrevious()
                && n.boundaryTies() == 0 && n.augmentationDots() == 0 && n.beamCount() >= 1
                && n.beamCount() <= 3 && n.tupletDivisor() == 1 && n.tupletNormalNotes() == 1
                && n.leadingRestBeats() == 0 && n.followingRestBeats() == 0
                && (n.articulations() & NoteOrnament.GRACE) == 0
                && (opposed && n.beamCount() == 3 || ledgerAlias || NoteOrnament.tremoloBeams(n.articulations()) == 0);
    }

    private static boolean regularLane(List<ScoreNoteEvent> notes, List<Integer> owners, boolean opposed,
            boolean capture) {
        if (owners.size() != NOTE_COUNT) return false;
        owners.sort(Comparator.comparingDouble(i -> notes.get(i).positionInMeasure()));
        int triple = 0;
        for (int at = 0; at < owners.size(); at++) {
            int i = owners.get(at);
            var n = notes.get(i);
            boolean terminalAlias = capture && !opposed && at == NOTE_COUNT - 1;
            boolean ledgerAlias = capture && !opposed && ledgerTremoloCandidate(n);
            boolean interrupted = capture && !opposed
                    && interruptedDownstemOwner(n) && at % GROUP_SIZE == 1;
            if (!unambiguousBassOwner(interrupted ? n.withBeamAndStem(3, -1) : n,
                    opposed, terminalAlias, ledgerAlias)) return false;
            if (n.beamCount() == 3) triple++;
        }
        if (triple < 9) return false;
        float first = notes.get(owners.get(0)).positionInMeasure();
        float last = notes.get(owners.get(NOTE_COUNT - 1)).positionInMeasure();
        float spacing = (last - first) / (NOTE_COUNT - 1);
        if (!(first >= 0 && first <= 1.25f * spacing && last <= 1 && last >= 1 - 1.45f * spacing))
            return false;
        for (int i = 1; i < NOTE_COUNT; i++) {
            var previous = notes.get(owners.get(i - 1));
            var current = notes.get(owners.get(i));
            float dx = current.positionInMeasure() - previous.positionInMeasure();
            if (!(dx >= .65f * spacing && dx <= 1.55f * spacing)
                    || i % GROUP_SIZE != 0 && current.stemDirection() != previous.stemDirection())
                return false;
        }
        return true;
    }

    private static float staffGap(ScorePageInterpretation score, List<Integer> owners, float[] xs, float[] ys) {
        var estimates = new ArrayList<Float>();
        for (int i = 0; i < xs.length; i++) {
            int step = score.notes().get(owners.get(i)).staffStep();
            for (int j = i + 1; j < Math.min(xs.length, i + GROUP_SIZE); j++) {
                int interval = score.notes().get(owners.get(j)).staffStep() - step;
                if (Math.abs(interval) >= 2 && Math.abs(interval) <= 8 && xs[j] - xs[i] < 210)
                    estimates.add(2 * (ys[i] - ys[j]) / interval);
            }
        }
        if (estimates.size() < 8) return Float.NaN;
        estimates.sort(Float::compare);
        return estimates.get(estimates.size() / 2);
    }

    private static final int UNPROVED_LANE = -2;

    /** Index of the one bridge needing dark-core proof, or -1 if every bridge used ordinary ink. */
    private static int shadedBridge(byte[] gray, int width, int height,
            ScorePageInterpretation score, List<Integer> owners, float[] xs, float[] ys, float gap, int refit,
            boolean terminalAlias) {
        var rules = staffRules(gray, width, height, xs, bassStaffBottom(score, owners, ys, gap), gap);
        // The three upstem groups can hide the same upper staff rules across every beam.
        if (score.notes().get(owners.get(0)).stemDirection() > 0
                && score.notes().get(owners.get(GROUP_SIZE)).stemDirection() > 0
                && score.notes().get(owners.get(2 * GROUP_SIZE)).stemDirection() > 0)
            recoverUpperRulesBetweenGroups(gray, width, height, xs, rules, gap);
        int shaded = -1;
        for (int start = 0; start < NOTE_COUNT; start += GROUP_SIZE) {
            int direction = score.notes().get(owners.get(start)).stemDirection();
            PairedTremoloInk.Stem previous = null, beforePrevious = null;
            for (int i = start; i < start + GROUP_SIZE; i++) {
                var stem = i == refit
                        ? traceInterruptedShaft(gray, width, height, xs[i], ys[i], gap, direction)
                        : bassStem(gray, width, height, xs[i], ys[i], gap, direction);
                if (stem == null) return UNPROVED_LANE;
                int owner = owners.get(i);
                var note = score.notes().get(owner);
                if (interruptedDownstemOwner(note)) {
                    if (refit >= 0 || i != start + 1 || previous == null) return UNPROVED_LANE;
                    var next = score.notes().get(owners.get(i + 1));
                    var prior = score.notes().get(owners.get(i - 1));
                    if (prior.beamCount() != 3 || next.beamCount() != 3
                            || prior.stemDirection() != -1 || next.stemDirection() != -1)
                        return UNPROVED_LANE;
                    var following = bassStem(gray, width, height, xs[i + 1], ys[i + 1], gap, -1);
                    if (following == null) return UNPROVED_LANE;
                    stem = refitInterruptedDownstem(gray, width, height, previous, stem, following, gap, rules);
                    if (stem == null) return UNPROVED_LANE;
                }
                if (refit < 0 && ledgerTremoloCandidate(note)
                        && (hasTremoloPair(score.tremoloSource(), owner)
                                || !(direction < 0
                                    ? onlyHighLedgerCrossings(gray, width, height, xs[i], ys[i],
                                            gap, stem, rules, note.staffStep())
                                    : onlyLedgerCrossings(gray, width, height, xs[i], ys[i], gap, stem,
                                            rules, note.staffStep() == -5))))
                    return UNPROVED_LANE;
                if (previous != null && !ownsThreeRails(gray, width, height, previous, stem, rules, gap, direction)) {
                    if (direction == -1 && i < start + GROUP_SIZE - 1) {
                        var following = bassStem(gray, width, height, xs[i + 1], ys[i + 1], gap, direction);
                        var fitted = refitDriftingDownstem(gray, width, height, previous, stem, following, gap, rules);
                        if (fitted != null) {
                            beforePrevious = previous;
                            previous = fitted;
                            continue;
                        }
                    }
                    // A nearby ledger or rule can extend a shaft trace beyond the actual sloping rail.
                    boolean tail = terminalAlias && start == NOTE_COUNT - GROUP_SIZE;
                    var cap = tail || refit >= 0 && i == start + GROUP_SIZE - 1
                            ? sharedTerminalCap(beforePrevious, previous, stem, gap, direction) : null;
                    boolean lowerTail = direction == -1 && refit < 0 && start == NOTE_COUNT - GROUP_SIZE
                            && i >= start + GROUP_SIZE - 2;
                    if (cap == null && lowerTail && i == start + GROUP_SIZE - 1)
                        cap = sharedTerminalCap(beforePrevious, previous, stem, gap, direction);
                    if (cap != null && ownsThreeRails(gray, width, height, previous, cap, rules, gap, direction)) {
                        if (tail || lowerTail) stem = cap;
                    // A staff rule can close the pale gaps. Still require three dark rail cores.
                    } else if (lowerTail && railBridge(gray, width, height, previous,
                            cap == null ? stem : cap, rules, gap, direction, 88, 3)) {
                        if (cap != null) stem = cap;
                    } else {
                        if (shaded >= 0 || !ownsThreeRails(gray, width, height, previous, stem, rules, gap, direction, 100))
                            return UNPROVED_LANE;
                        shaded = i;
                    }
                }
                beforePrevious = previous;
                previous = stem;
            }
        }
        return shaded;
    }

    private static boolean interruptedDownstemOwner(ScoreNoteEvent note) {
        return note.stemDirection() == -1 && note.beamCount() == 0
                && note.unbeamedDurationBeats() == ScoreNoteEvent.DURATION_QUARTER
                && !note.crossStaffBeam() && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY;
    }

    /** Fit a clipped downstem only between two shafts with the same three attached rails. */
    private static PairedTremoloInk.Stem refitInterruptedDownstem(
            byte[] ink, int width, int height, PairedTremoloInk.Stem left,
            PairedTremoloInk.Stem clipped, PairedTremoloInk.Stem right, float gap, int[] rules) {
        int dx = clipped.x() - left.x(), next = right.x() - clipped.x();
        if (Math.min(dx, next) < .85f * gap || Math.max(dx, next) > 2.35f * gap
                || Math.abs(dx - next) > .37f * gap
                || Math.abs(right.endY() - left.endY()) > .3f * gap) return null;
        int cap = Math.round(left.endY() + (right.endY() - left.endY()) * dx / (float) (dx + next));
        float omitted = cap - clipped.endY();
        if (omitted < .55f * gap || omitted > 2.88f * gap
                || cap - clipped.headY() < 4.5f * gap || cap - clipped.headY() > 7.5f * gap)
            return null;
        int[] rails = new int[6];
        boolean attached = false;
        for (int x = clipped.x() - 1; x <= clipped.x() + 1; x++) {
            if (railColumn(ink, width, height, x, cap, rules, gap, -1, 100, rails)
                    && cap - rails[5] - clipped.endY() <= .72f * gap) {
                attached = true;
                break;
            }
        }
        if (!attached) return null;
        var fitted = new PairedTremoloInk.Stem(clipped.x(), clipped.headY(), cap);
        return provesDarkRailBridge(ink, width, height, left, fitted, rules, gap, -1)
                && provesDarkRailBridge(ink, width, height, fitted, right, rules, gap, -1) ? fitted : null;
    }

    /** A faint prepared shaft can move one column before meeting the same attached rails. */
    private static PairedTremoloInk.Stem refitDriftingDownstem(byte[] ink, int width, int height,
            PairedTremoloInk.Stem previous, PairedTremoloInk.Stem clipped, PairedTremoloInk.Stem following,
            float gap, int[] rules) {
        if (following == null || following.x() - previous.x() > 4.8f * gap) return null;
        int start = clipped.endY() - Math.round(.60f * gap);
        if (start <= clipped.headY() || start >= height) return null;
        for (int x : new int[] {clipped.x() - 1, clipped.x() + 1}) {
            if (x <= previous.x() || x >= following.x() || x < 0 || x >= width) continue;
            int at = start * width + x;
            if ((ink[at] & 255) >= 165) continue;
            int length = shaftExtent(ink, width, height, x, start, gap, -1, 0, 4f, 3);
            int end = start + length;
            if (end - clipped.endY() < .62f * gap || end - clipped.endY() > 3.25f * gap) continue;
            var candidate = new PairedTremoloInk.Stem(x, clipped.headY(), end);
            if (provesDarkRailBridge(ink, width, height, previous, candidate, rules, gap, -1)
                    && provesDarkRailBridge(ink, width, height, candidate, following, rules, gap, -1))
                return candidate;
        }
        return null;
    }


    private static boolean ledgerTremoloCandidate(ScoreNoteEvent note) {
        if (note.beamCount() != 3 || NoteOrnament.tremoloBeams(note.articulations()) != 4) return false;
        int step = note.staffStep();
        return note.stemDirection() == -1 && (step == 13 || step == 14)
                || note.stemDirection() == 1 && (step == -4 || step == -5
                        && note.writtenAccidental() == ScoreNoteEvent.ACCIDENTAL_FROM_KEY);
    }

    private static boolean hasTremoloPair(ScoreTremoloSource source, int owner) {
        var anchor = source.noteOrigins().get(owner);
        return anchor.isPresent() && source.pairs().stream()
                .anyMatch(pair -> pair.first().contains(anchor.get()) || pair.second().contains(anchor.get()));
    }

    private static boolean onlyLedgerCrossings(byte[] ink, int width, int height, float x, float y, float gap,
            PairedTremoloInk.Stem stem, int[] rules, boolean verifyOuterPitch) {
        float innerRule = rules[0] + gap;
        float outerRule = innerRule + gap;
        if (rules[0] < 0 || Math.abs(y - outerRule) > .45f * gap
                || !ledgerWings(ink, width, height, x, y, gap)
                || !ledgerWings(ink, width, height, x, innerRule, gap, .45f, .45f)
                || verifyOuterPitch && !ledgerWings(ink, width, height, x, .5f * (y + outerRule), gap)) return false;
        int side = Math.round(.43f * gap);
        int reach = Math.round(.36f * gap);
        int from = stem.endY() + Math.round(2.65f * gap);
        int until = Math.round(y - .55f * gap);
        if (stem.x() - side < 0 || stem.x() + side >= width || from < 0 || until >= height) return false;
        for (int row = from; row <= until; row++) {
            if ((ink[row * width + stem.x() - side] & 255) >= 155 || knownRule(row, innerRule, rules, gap)) continue;
            for (int other = Math.max(from, row - reach); other <= Math.min(until, row + reach); other++) {
                if ((ink[other * width + stem.x() + side] & 255) < 155 && !knownRule(other, innerRule, rules, gap))
                    return false;
            }
        }
        return from < until;
    }

    /** Independently printed ledger and staff rules are not four strokes on a high downstem. */
    private static boolean onlyHighLedgerCrossings(byte[] ink, int width, int height,
            float x, float y, float gap, PairedTremoloInk.Stem stem, int[] rules, int step) {
        int top = rules[4], next = rules[3];
        if (top < 0 || next < 0 || Math.abs(next - top - gap) > .22f * gap
                || Math.abs(top - y - (step - 8) * .5f * gap) > .34f * gap) return false;
        int inner = ledgerWingRow(ink, width, height, x, top - gap, gap, .68f, .16f, 1.02f);
        int outer = ledgerWingRow(ink, width, height, x, top - 2 * gap, gap, .54f, .36f, 1.25f);
        if (inner < 0 || outer < 0 || step == 14 && !ledgerWings(ink, width, height, x, y, gap, .48f, .48f))
            return false;
        int side = Math.round(.42f * gap), reach = Math.round(.35f * gap);
        int from = Math.round(y + .62f * gap);
        int cap = followShaftCap(ink, width, height, stem, gap, -1).endY();
        int until = cap - Math.round(2.35f * gap);
        if (stem.x() - side < 0 || stem.x() + side >= width || from < 0 || until >= height
                || until - from < 2.6f * gap) return false;
        for (int row = from; row <= until; row++) {
            if ((ink[row * width + stem.x() - side] & 255) >= 155 || knownHighLedgerOrStaff(row, top, inner, outer, gap))
                continue;
            for (int other = Math.max(from, row - reach); other <= Math.min(until, row + reach); other++)
                if ((ink[other * width + stem.x() + side] & 255) < 155
                        && !knownHighLedgerOrStaff(other, top, inner, outer, gap)) return false;
        }
        return true;
    }

    private static boolean knownHighLedgerOrStaff(int y, int staffTop, int inner, int outer, float gap) {
        if (Math.abs(y - inner) <= .22f * gap || Math.abs(y - outer) <= .22f * gap) return true;
        float phase = (y - staffTop) / gap;
        return phase >= -.23f && phase <= 4.23f && Math.abs(phase - Math.round(phase)) <= .23f;
    }






    private static boolean knownRule(int row, float innerRule, int[] rules, float gap) {
        if (Math.abs(row - innerRule) <= .23f * gap) return true;
        for (int rule : rules) if (rule >= 0 && Math.abs(row - rule) <= .23f * gap) return true;
        return false;
    }

    // A coincident shaft above a completed beam can extend a terminal trace. The previous
    // two attached caps predict where the true three rails meet the same continuous shaft.
    private static PairedTremoloInk.Stem sharedTerminalCap(PairedTremoloInk.Stem a,
            PairedTremoloInk.Stem b, PairedTremoloInk.Stem terminal, float gap, int direction) {
        if (a == null || b.x() <= a.x() || terminal.x() <= b.x()) return null;
        float slope = (b.endY() - a.endY()) / (float) (b.x() - a.x());
        int y = Math.round(b.endY() + slope * (terminal.x() - b.x()));
        float excess = direction * (y - terminal.endY());
        if (excess <= .12f * gap || excess > 2.2f * gap
                || direction * (terminal.headY() - y) < 2.5f * gap) return null;
        return new PairedTremoloInk.Stem(terminal.x(), terminal.headY(), y);
    }

    private static boolean ownsThreeRails(byte[] gray, int width, int height,
            PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, int[] staffRules, float gap, int direction) {
        return ownsThreeRails(gray, width, height, a, b, staffRules, gap, direction, 145)
                || railBridge(gray, width, height, a, b, staffRules, gap, direction, 100, 3, true);
    }

    private static boolean ownsThreeRails(byte[] gray, int width, int height,
            PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, int[] staffRules, float gap, int direction, int inkLimit) {
        if (railBridge(gray, width, height, a, b, staffRules, gap, direction, inkLimit, 3)) return true;
        var extendedA = followShaftCap(gray, width, height, a, gap, direction);
        var extendedB = followShaftCap(gray, width, height, b, gap, direction);
        return (extendedA != a || extendedB != b)
                && railBridge(gray, width, height, extendedA, extendedB, staffRules, gap, direction, inkLimit, 3);
    }

    private static float bassStaffBottom(ScorePageInterpretation score, List<Integer> owners, float[] ys, float gap) {
        var estimates = new float[ys.length];
        for (int i = 0; i < ys.length; i++) {
            estimates[i] = ys[i] + score.notes().get(owners.get(i)).staffStep() * gap * .5f;
        }
        Arrays.sort(estimates);
        return (estimates[(ys.length - 1) / 2] + estimates[ys.length / 2]) * .5f;
    }

    private static PairedTremoloInk.Stem bassStem(byte[] gray, int width, int height,
            float x, float y, float gap, int direction) {
        var stem = PairedTremoloInk.stem(gray, width, height, x, y, gap, direction, 165);
        return stem != null ? stem : traceInterruptedShaft(gray, width, height, x, y, gap, direction);
    }

    private static PairedTremoloInk.Stem traceInterruptedShaft(byte[] gray, int width, int height,
            float headX, float headY, float gap, int direction) {
        return traceInterruptedShaft(gray, width, height, headX, headY, gap, direction, 2.5f, 9);
    }

    static PairedTremoloInk.Stem traceInterruptedShaft(byte[] gray, int width, int height,
            float headX, float headY, float gap, int direction, float minGaps, float maxGaps) {
        int y = Math.round(headY);
        if (y < 0 || y >= height) return null;
        int first = Math.round(headX + direction * .3f * gap);
        int last = Math.round(headX + direction * .8f * gap);
        int radius = Math.max(1, Math.round(gap * .075f));
        int longest = 0, ownerX = 0;
        for (int x = first; direction * (last - x) >= 0; x += direction) {
            if (x - radius < 0 || x + radius >= width || (gray[y * width + x] & 255) >= 165) continue;
            int extent = shaftExtent(gray, width, height, x, y, gap, direction,
                    radius, maxGaps, Math.max(2, Math.round(.24f * gap)));
            if (extent > longest) {
                longest = extent;
                ownerX = x;
            }
        }
        if (longest < minGaps * gap) return null;
        return new PairedTremoloInk.Stem(ownerX, y, y - direction * longest);
    }

    // Retrace a narrow cap in the same plane when its ink shifts one pixel sideways.
    private static PairedTremoloInk.Stem followShaftCap(byte[] gray, int width, int height,
            PairedTremoloInk.Stem stem, float gap, int direction) {
        int length = shaftExtent(gray, width, height, stem.x(), stem.endY(), gap, direction,
                Math.max(1, Math.round(.11f * gap)), 2.2f, 1);
        if (length < .35f * gap) return stem;
        return new PairedTremoloInk.Stem(stem.x(), stem.headY(), stem.endY() - direction * length);
    }

    private static int shaftExtent(byte[] gray, int width, int height, int x, int end,
            float gap, int direction, int radius, float maxGaps, int maxHoles) {
        int lastInk = 0, holes = 0, ink = 0;
        if (x - radius < 0 || x + radius >= width) return 0;
        for (int step = 1; step <= Math.round(maxGaps * gap); step++) {
            int y = end - direction * step;
            if (y < 0 || y >= height) break;
            boolean attached = false;
            for (int col = x - radius; col <= x + radius && !attached; col++) {
                attached = (gray[y * width + col] & 255) < 165;
            }
            if (attached) {
                lastInk = step;
                holes = 0;
                ink++;
            } else if (++holes > maxHoles) break;
        }
        return ink >= .9f * lastInk ? lastInk : 0;
    }

    private static boolean railBridge(byte[] gray, int width, int height,
            PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, int[] staffRules, float gap, int direction, int inkLimit, int count) {
        return railBridge(gray, width, height, a, b, staffRules, gap, direction, inkLimit, count, false);
    }

    private static boolean railBridge(byte[] gray, int width, int height,
            PairedTremoloInk.Stem a, PairedTremoloInk.Stem b, int[] staffRules, float gap, int direction,
            int inkLimit, int count, boolean proveRuleContact) {
        int dx = b.x() - a.x(), dy = b.endY() - a.endY();
        if (!(dx >= .65f * gap && dx <= 3.8f * gap && Math.abs(dy) <= .58f * dx)) return false;
        int[] min = new int[2 * count], max = new int[2 * count], rails = new int[2 * count];
        int hits = 0, contacts = 0, tolerance = Math.round(.4f * gap);
        for (int sample = 0; sample < 5; sample++) {
            float fraction = .2f + .15f * sample;
            int x = Math.round(a.x() + dx * fraction);
            int y = Math.round(a.endY() + dy * fraction);
            if (!railColumn(gray, width, height, x, y, staffRules, gap, direction, inkLimit, rails)) continue;
            for (int i = 0; i < rails.length; i++) {
                min[i] = hits == 0 ? rails[i] : Math.min(min[i], rails[i]);
                max[i] = hits == 0 ? rails[i] : Math.max(max[i], rails[i]);
                if (max[i] - min[i] > tolerance) return false;
            }
            if (proveRuleContact && ruleTouchesRails(gray, width, x, y, direction, rails, staffRules, gap))
                contacts++;
            hits++;
        }
        return hits >= 3 && (!proveRuleContact || contacts >= 3);
    }

    private static boolean ruleTouchesRails(byte[] gray, int width, int x, int y, int direction,
            int[] rails, int[] staffRules, float gap) {
        // A level staff rule can fill the gap between two slanting rail profiles.
        for (int rule : staffRules) {
            if (rule < 0 || (gray[rule * width + x] & 255) >= 145) continue;
            int distance = (rule - y) * direction;
            if (distance >= rails[0] - .5f * gap && distance <= rails[rails.length - 1] + .55f * gap)
                return true;
        }
        return false;
    }

    private static boolean railColumn(byte[] gray, int width, int height, int x, int y,
            int[] staffRules, float gap, int direction, int inkLimit, int[] rails) {
        int start = -Math.round(.85f * gap), end = Math.round(3.1f * gap);
        if (x < 0 || x >= width || y + direction * start < 0 || y + direction * start >= height
                || y + direction * end < 0 || y + direction * end >= height)
            return false;
        int minimum = Math.max(3, Math.round((inkLimit == 145 ? .19f : .28f) * gap));
        int count = 0;
        for (int at = start; at < end;) {
            if ((gray[(y + direction * at) * width + x] & 255) >= inkLimit) {
                at++;
                continue;
            }
            int from = at++;
            while (at < end && (gray[(y + direction * at) * width + x] & 255) < inkLimit)
                at++;
            int thickness = at - from;
            if (thickness < minimum) continue;
            float center = y + direction * (from + at - 1) * .5f;
            if (thickness <= .38f * gap && onStaffRule(center, staffRules, gap)) continue;
            if (count == 0 && (from < -.65f * gap || from > .65f * gap)) continue;
            if (count > 0 && from - rails[2 * count - 1] > .4f * gap) break;
            if (count * 2 == rails.length || thickness > .85f * gap || at == end) return false;
            rails[2 * count] = from;
            rails[2 * count + 1] = at;
            count++;
        }
        if (count * 2 != rails.length) return false;
        int span = rails[rails.length - 1] - rails[0];
        return span > .65f * gap && span < 2.72f * gap;
    }

    private static int[] staffRules(byte[] gray, int width, int height, float[] xs, float bottom, float gap) {
        int[] rules = new int[5];
        Arrays.fill(rules, -1);
        int margin = Math.round(gap * .26f);
        int reach = Math.round(gap * .39f);
        int step = Math.max(2, Math.round(gap * .29f));
        int left = Math.max(0, Math.round(xs[0])), right = Math.min(width - 1, Math.round(xs[xs.length - 1]));
        int minimum = Math.max(4, (right - left) / (3 * step));
        for (int line = 0; line < rules.length; line++) {
            int y0 = Math.round(bottom - line * gap);
            int most = minimum - 1;
            for (int y = Math.max(margin, y0 - reach); y <= Math.min(height - 1 - margin, y0 + reach); y++) {
                int hits = 0;
                for (int x = left; x <= right; x += step) {
                    if ((gray[y * width + x] & 255) < 145
                            && (gray[(y - margin) * width + x] & 255) >= 145
                            && (gray[(y + margin) * width + x] & 255) >= 145) hits++;
                }
                if (hits > most || hits == most && rules[line] >= 0
                        && Math.abs(y - y0) < Math.abs(rules[line] - y0)) {
                    most = hits;
                    rules[line] = y;
                }
            }
        }
        // A horizontal beam near a staff edge can hide that rule across the middle of a lane.
        if (rules[0] < 0 && rules[1] >= 0 && rules[2] >= 0 && rules[3] >= 0 && rules[4] >= 0)
            rules[0] = splitBottomRule(gray, width, height, left, right, rules[1], gap, step, margin);
        return rules;
    }

    private static int splitBottomRule(byte[] gray, int width, int height,
            int left, int right, int nextRule, float gap, int step, int margin) {
        int edge = Math.round(nextRule + gap);
        int third = (right - left) / 3;
        int support = Math.max(4, (int) Math.ceil(.30 * third / step));
        int best = -1, most = 0;
        for (int y = Math.max(margin, edge - 2); y <= Math.min(height - 1 - margin, edge + 2); y++) {
            int before = 0, after = 0;
            for (int x = left; x <= right; x += step) {
                if ((gray[y * width + x] & 255) >= 145
                        || (gray[(y - margin) * width + x] & 255) < 145
                        || (gray[(y + margin) * width + x] & 255) < 145) continue;
                if (x < left + third) before++;
                if (x > right - third) after++;
            }
            if (before >= support && after >= support && before + after > most) {
                most = before + after;
                best = y;
            }
        }
        return best;
    }

    private static void recoverUpperRulesBetweenGroups(byte[] gray, int width, int height,
            float[] xs, int[] rules, float gap) {
        if (rules[0] < 0 || rules[1] < 0 || rules[2] < 0) return;
        int margin = Math.round(.26f * gap);
        int left1 = Math.round(xs[GROUP_SIZE - 1] + .72f * gap);
        int right1 = Math.round(xs[GROUP_SIZE] + .28f * gap);
        int left2 = Math.round(xs[2 * GROUP_SIZE - 1] + .72f * gap);
        int right2 = Math.round(xs[2 * GROUP_SIZE] + .28f * gap);
        if (left1 < 0 || right2 >= width || right1 - left1 < gap || right2 - left2 < gap) return;
        for (int i = 3; i < rules.length; i++) {
            if (rules[i] >= 0) continue;
            int nearest = Math.round(rules[2] - (i - 2) * gap);
            int most = 0;
            for (int y = Math.max(margin, nearest - 3); y <= Math.min(height - 1 - margin, nearest + 3); y++) {
                int first = thinStaffPixels(gray, width, left1, right1, y, margin);
                int second = thinStaffPixels(gray, width, left2, right2, y, margin);
                if (first < .75f * (right1 - left1) || second < .75f * (right2 - left2)) continue;
                if (first + second > most || first + second == most && Math.abs(y - nearest) < Math.abs(rules[i] - nearest)) {
                    most = first + second;
                    rules[i] = y;
                }
            }
        }
    }

    private static int thinStaffPixels(byte[] gray, int width, int left, int right, int y, int margin) {
        int hits = 0;
        for (int x = left; x < right; x++) {
            if ((gray[y * width + x] & 255) < 145
                    && (gray[(y - margin) * width + x] & 255) >= 145
                    && (gray[(y + margin) * width + x] & 255) >= 145) hits++;
        }
        return hits;
    }

    private static boolean onStaffRule(float y, int[] rules, float gap) {
        for (int rule : rules) {
            if (rule >= 0 && Math.abs(y - rule) <= .18f * gap) return true;
        }
        return false;
    }

    private static ScoreBeamSource captureGroups(ScoreBeamSource source, int page, List<Integer> owners) {
        var origins = new ArrayList<>(source.noteOrigins());
        var counts = new HashMap<ScoreBeamSource.Anchor, Integer>();
        for (var anchor : origins) anchor.ifPresent(a -> counts.merge(a, 1, Integer::sum));
        var used = new HashSet<ScoreBeamSource.Anchor>();
        var ids = new HashSet<String>();
        for (var group : source.groups()) {
            ids.add(group.id());
            for (var column : group.columns()) used.addAll(column.members());
        }
        for (var column : source.detachedColumns()) used.addAll(column.members());
        var groups = new ArrayList<>(source.groups());
        int next = 0;
        for (int start = 0; start < NOTE_COUNT; start += GROUP_SIZE) {
            var columns = new ArrayList<ScoreBeamSource.Column>();
            for (int owner : owners.subList(start, start + GROUP_SIZE)) {
                var held = origins.get(owner);
                var anchor = held.orElseGet(() -> new ScoreBeamSource.Anchor(page, owner));
                if (held.isEmpty()) {
                    // Remapped beam anchors and present note indices occupy separate namespaces.
                    while (used.contains(anchor) || counts.containsKey(anchor)) {
                        if (next >= ScoreBeamSource.MAX_NOTES) return source;
                        anchor = new ScoreBeamSource.Anchor(page, next++);
                    }
                }
                if (anchor.pageIndex() != page || counts.getOrDefault(anchor, 0) != (held.isPresent() ? 1 : 0)
                        || !used.add(anchor)) return source;
                origins.set(owner, Optional.of(anchor));
                counts.put(anchor, 1);
                columns.add(new ScoreBeamSource.Column(List.of(anchor)));
            }
            String id = "printed-beam:" + page + ":" + columns.get(0).members().get(0).noteIndex();
            if (!ids.add(id)) return source;
            groups.add(new ScoreBeamSource.Group(id, columns, TRIPLE_RAILS, List.of()));
        }
        return new ScoreBeamSource(groups, source.detachedColumns(), origins);
    }
}
