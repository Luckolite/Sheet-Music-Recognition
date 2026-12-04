// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.CrossStaffBeamDetector.Head;

/** Proves a continuous rail across already-resolved written note owners. */
final class ContinuousCrossStaffBeamRail {
    private ContinuousCrossStaffBeamRail() {}

    /** Collects finished written note owners after late stem and beam repairs. */
    static ScorePageInterpretation markContinuousRuns(
            ScorePageInterpretation score, byte[] gray, int width, int height,
            java.util.List<PlayingTechniqueDetector.Staff> staffs) {
        if (gray == null || gray.length != (long) width * height || staffs.isEmpty()) return score;
        var notes = score.notes();
        var byMeasure = new java.util.LinkedHashMap<Integer, java.util.List<Integer>>();
        for (int i = 0; i < notes.size(); i++)
            if (CrossStaffBeamDetector.opposedSingleBeamValue(notes.get(i)))
                byMeasure.computeIfAbsent(notes.get(i).measureIndex(), ignored -> new java.util.ArrayList<>())
                        .add(i);
        java.util.ArrayList<ScoreNoteEvent> result = null;
        var budget = new PrintedBeamShafts.Budget(500_000);
        for (var entry : byMeasure.entrySet()) {
            var owners = entry.getValue();
            int bar = entry.getKey();
            if (owners.size() < 12 || owners.size() > 32 || bar >= score.measures().size()) continue;
            var measure = score.measures().get(bar);
            float[] gaps = {0, 0};
            for (var staff : staffs) {
                int lane = staff.index();
                if (staff.count() == 2 && lane >= 0 && lane < gaps.length
                        && staff.top() >= measure.top() * height - staff.gap() * .5f
                        && staff.bottom() <= measure.bottom() * height + staff.gap() * .5f)
                    gaps[lane] = gaps[lane] == 0 ? staff.gap() : -1;
            }
            if (gaps[0] <= 0 || gaps[1] <= 0) continue;
            var heads = new java.util.ArrayList<Head>(java.util.Collections.nCopies(notes.size(), null));
            for (int owner : owners) {
                var note = notes.get(owner);
                if (note.staffIndex() < 0 || note.staffIndex() >= gaps.length) continue;
                float x = (measure.left() + note.positionInMeasure() * (measure.right() - measure.left())) * width;
                heads.set(owner, new Head(x, note.pageY() * height, gaps[note.staffIndex()]));
            }
            if (owners.stream().anyMatch(index -> heads.get(index) == null)) continue;
            if (result == null) result = new java.util.ArrayList<>(notes);
            markContinuousRun(result, owners, heads, gray, width, height, budget);
        }
        if (result == null || result.equals(notes)) return score;
        var owners = java.util.stream.IntStream.range(0, notes.size()).boxed().toList();
        return score.withNotes(result, owners).withClockContextSource(score.clockContextSource());
    }

    /** A long single rail can cross staves even when the nominal pair's stem offsets miss it. */
    private static void markContinuousRun(
            java.util.List<ScoreNoteEvent> result, java.util.List<Integer> owners,
            java.util.List<Head> heads, byte[] gray, int width, int height,
            PrintedBeamShafts.Budget budget) {
        if (gray == null || gray.length != (long) width * height
                || owners.size() < 12 || owners.size() > 32 || budget.refused()) return;
        var sorted = new java.util.ArrayList<>(owners);
        sorted.sort(java.util.Comparator.comparingDouble(index -> heads.get(index).x()));
        var first = result.get(sorted.get(0));
        var last = result.get(sorted.get(sorted.size() - 1));
        if (first.staffIndex() == last.staffIndex()
                || first.positionInMeasure() > .15f || last.positionInMeasure() < .75f) return;
        int firstLane = 0;
        boolean crossed = false;
        float smallest = Float.POSITIVE_INFINITY, largest = 0;
        Head previous = null;
        for (int index : sorted) {
            var note = result.get(index);
            var head = heads.get(index);
            int staff = note.staffIndex();
            if ((staff != 0 && staff != 1) || note.stemDirection() != (staff == 0 ? -1 : 1)
                    || note.tupletDivisor() != 1 || note.augmentationDots() != 0
                    || note.tiedFromPrevious() || note.leadingRestBeats() != 0
                    || note.followingRestBeats() != 0 || !Float.isFinite(head.gap())
                    || head.gap() < 6) return;
            if (staff == first.staffIndex()) {
                if (crossed) return;
                firstLane++;
            } else {
                crossed = true;
            }
            if (previous != null) {
                float step = (head.x() - previous.x()) / head.gap();
                smallest = Math.min(smallest, step);
                largest = Math.max(largest, step);
            }
            previous = head;
        }
        if (firstLane < 3 || sorted.size() - firstLane < 3 || smallest < .9f
                || largest > smallest * 1.85f) return;
        if (!ownsContinuousRail(sorted, result, heads, gray, width, height, budget)) return;
        for (int index : sorted) result.set(index, result.get(index).withCrossStaffBeam());
    }

    private static boolean ownsContinuousRail(
            java.util.List<Integer> owners, java.util.List<ScoreNoteEvent> notes,
            java.util.List<Head> heads, byte[] gray, int width, int height,
            PrintedBeamShafts.Budget budget) {
        var shafts = new java.util.ArrayList<PrintedBeamShafts.Shaft>();
        for (int index : owners) {
            var head = heads.get(index);
            var candidates = PrintedBeamShafts.at(gray, width, height, head.x(), head.y(), head.gap(), budget);
            // Score stem direction points from the head upwards; raster rows increase downwards.
            if (candidates.size() != 1 || candidates.get(0).direction() != -notes.get(index).stemDirection())
                return false;
            shafts.add(candidates.get(0));
        }
        if (budget.refused()) return false;
        var first = shafts.get(0);
        var last = shafts.get(shafts.size() - 1);
        float gap = heads.get(owners.get(0)).gap();
        int inset = Math.max(1, Math.round(gap * .12f));
        int head = first.endY() - first.direction() * inset;
        int tail = last.endY() - last.direction() * inset;
        float span = last.left() - first.left();
        if (span <= 0 || Math.abs(tail - head) > span * .15f) return false;
        for (int i = 1; i < shafts.size(); i++) {
            var a = shafts.get(i - 1);
            var b = shafts.get(i);
            int ay = a.endY() - a.direction() * inset;
            int by = b.endY() - b.direction() * inset;
            float expected = head + (tail - head) * (b.left() - first.left()) / span;
            if (Math.abs(by - expected) > gap * .23f
                    || !BeamInkConnectivity.connected(gray, width, height,
                            a.left(), ay, b.left(), by, gap)) return false;
        }
        // Reject a crop of a longer beam. Each terminal stem must have clear paper beyond it.
        int outside = Math.max(2, Math.round(gap * .66f));
        int before = first.left() - outside, after = last.right() + outside;
        if (before < 0 || after >= width) return false;
        int drift = Math.round((tail - head) * outside / span);
        return !CrossStaffBeamDetector.dark(gray, width, height, before, head - drift, 1)
                && !CrossStaffBeamDetector.dark(gray, width, height, after, tail + drift, 1);
    }
}
