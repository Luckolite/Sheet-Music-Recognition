// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.*;

/** Attack-local bow directions on the existing staff-owned technique wire. */
final class BowDirectionDetector {
    private record StaffLane(int index, int count) {}

    private BowDirectionDetector() {}

    static List<ScoreTechniqueChange> detect(
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            List<PlayingTechniqueDetector.Staff> staffs,
            List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes) {
        return detect(labels,gray,width,height,staffs,measures,notes,List.of());
    }

    static List<ScoreTechniqueChange> detect(
            byte[] labels, byte[] gray, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, List<PlayingTechniqueDetector.Word> words) {
        return detect(labels, gray, width, height, staffs, measures, notes, words, gray);
    }

    static List<ScoreTechniqueChange> detect(
            byte[] labels, byte[] gray, int width, int height,
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, List<PlayingTechniqueDetector.Word> words, byte[] original) {
        if (staffs == null || staffs.isEmpty() || measures == null
                || notes == null || notes.isEmpty() || notes.size() > 4096)
            return List.of();
        List<NoteArticulationDetector.Anchor> anchors;
        if (staffs.size() >= 8 && notes.size() >= 48) {
            anchors = indexedAnchors(staffs, measures, notes, width, height);
            if (anchors == null) return List.of();
        } else {
            anchors = new ArrayList<>();
            for (var note : notes) {
                if (note.measureIndex() < 0 || note.measureIndex() >= measures.size()) return List.of();
                var m = measures.get(note.measureIndex());
                float x = (m.left() + (m.right() - m.left()) * note.positionInMeasure()) * width;
                float y = note.pageY() * height, best = Float.POSITIVE_INFINITY;
                int owner = -1;
                boolean ambiguous = false;
                for (int i = 0; i < staffs.size(); i++) {
                    var staff = staffs.get(i);
                    if (staff.index() != note.staffIndex() || staff.count() != note.staffCount())
                        continue;
                    float distance = Math.abs(y - (staff.top() + staff.bottom()) * .5f);
                    if (distance < best) {
                        best = distance;
                        owner = i;
                        ambiguous = false;
                    } else if (distance == best) ambiguous = true;
                }
                float gap = owner < 0 ? 0 : staffs.get(owner).gap();
                anchors.add(new NoteArticulationDetector.Anchor(x, y, gap, ambiguous ? -1 : owner));
            }
        }
        List<ScoreTechniqueChange> result = new ArrayList<>();
        for (var mark :
                NoteArticulationDetector.bowMarks(
                        labels, gray, width, height, anchors, notes, staffs, words, original)) {
            var n = notes.get(mark.owner());
            result.add(
                    new ScoreTechniqueChange(
                            n.measureIndex(),
                            n.positionInMeasure(),
                            n.staffIndex(),
                            n.staffCount(),
                            mark.technique(), mark.placement()));
        }
        return List.copyOf(result);
    }

    private static List<NoteArticulationDetector.Anchor> indexedAnchors(
            List<PlayingTechniqueDetector.Staff> staffs, List<MeasureRegion> measures,
            List<ScoreNoteEvent> notes, int width, int height) {
        var first = new HashMap<StaffLane, Integer>();
        int[] next = new int[staffs.size()];
        float[] centers = new float[staffs.size()];
        // Descending insertion keeps the original staff order within each lane, including ties.
        for (int i = staffs.size() - 1; i >= 0; i--) {
            var staff = staffs.get(i);
            Integer after = first.put(new StaffLane(staff.index(), staff.count()), i);
            next[i] = after == null ? -1 : after;
            centers[i] = (staff.top() + staff.bottom()) * .5f;
        }
        List<NoteArticulationDetector.Anchor> anchors = new ArrayList<>(notes.size());
        for (var note : notes) {
            if (note.measureIndex() < 0 || note.measureIndex() >= measures.size()) return null;
            var m = measures.get(note.measureIndex());
            float x = (m.left() + (m.right() - m.left()) * note.positionInMeasure()) * width;
            float y = note.pageY() * height, best = Float.POSITIVE_INFINITY;
            int owner = -1;
            boolean ambiguous = false;
            int head = first.getOrDefault(new StaffLane(note.staffIndex(), note.staffCount()), -1);
            for (int i = head; i >= 0; i = next[i]) {
                float distance = Math.abs(y - centers[i]);
                if (distance < best) {
                    best = distance;
                    owner = i;
                    ambiguous = false;
                } else if (distance == best) ambiguous = true;
            }
            float gap = owner < 0 ? 0 : staffs.get(owner).gap();
            anchors.add(new NoteArticulationDetector.Anchor(x, y, gap, ambiguous ? -1 : owner));
        }
        return anchors;
    }
}
