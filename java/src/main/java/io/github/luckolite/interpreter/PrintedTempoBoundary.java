// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Proves a printed tempo direction belongs to a written measure boundary. */
record PrintedTempoBoundary(int measure, PlayingTechniqueDetector.Staff staff, float rank) {
    static PrintedTempoBoundary tempoBarline(
            ScorePageInterpretation score, List<PlayingTechniqueDetector.Staff> staffs,
            PlayingTechniqueDetector.Word word, byte[] gray, int width, int height, boolean sectional) {
        if (gray == null || width <= 0 || height <= 0 || gray.length != (long) width * height
                || !(word.left() >= 0 && word.right() <= 1 && word.right() > word.left()
                        && word.top() >= 0 && word.bottom() <= 1 && word.bottom() > word.top()))
            return null;
        float x = word.left() * width, top = word.top() * height, bottom = word.bottom() * height;
        float headerAllowance = sectional && ExpressiveDirectionText.tempoPartCaption(word.text()) ? 3.15f : 3;
        float middle = (top + bottom) * .5f;
        PrintedTempoBoundary best = null;
        boolean tied = false;
        var measures = score.measures();
        List<RawStaffLineDetector.StaffLines> rawRows = null;
        for (var staff : staffs) {
            float gap = staff.gap();
            if (!(gap >= 6) || staff.count() <= staff.index()) continue;
            float distance;
            if (middle < staff.top() && bottom <= staff.top() + gap * .3f)
                distance = Math.max(0, staff.top() - bottom);
            else if (middle > staff.bottom() && top >= staff.bottom() - gap * .3f)
                distance = Math.max(0, top - staff.bottom());
            else continue;
            if (distance > gap * 5.6f) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            for (int i = 0; i < measures.size(); i++) {
                var bar = measures.get(i);
                if (i > 0 && bar.equals(measures.get(i - 1))) continue;
                if (center < bar.top() || center > bar.bottom()) continue;
                // A below-staff word without a written onset must use the printed-rest proof.
                if (PrintedExpressionPolicy.REQUIRE_WRITTEN_TEMPO_ENTRY
                        && middle > staff.bottom() && !sectional
                        && !hasWrittenEntry(score, i)) continue;
                float left = bar.left() * width, right = bar.right() * width;
                float offset = x - left;
                if (word.right() * width <= left || offset < -gap * 1.6f
                        || offset > (right - left) * .24f) continue;
                if (offset > gap * headerAllowance
                        && (!sectional || offset > gap * 6 || !PrintedTempoExpressionEvidence.nearFirstWrittenColumn(score, i, x, width, gap)))
                    continue;
                float probe = Math.max(left + gap, Math.min(x, right - gap));
                var rails = PrintedDirectionStaff.printedRules(
                        gray, width, height, probe, staff.bottom(), gap);
                if (rails == null || Math.abs(rails[0] - staff.bottom()) > gap * .6f
                        || Math.abs(rails[1] - gap) > gap * .15f) {
                    if (rawRows == null) rawRows = RawStaffLineDetector.detect(gray, width, height);
                    if (!PrintedTempoExpressionEvidence.restorationRails(rawRows, staff, gray, width, height, probe)) continue;
                }
                float rank = (distance + Math.abs(offset) * .6f) / gap;
                if (best == null || rank < best.rank() - .15f) {
                    best = new PrintedTempoBoundary(i, staff, rank);
                    tied = false;
                } else if (Math.abs(rank - best.rank()) <= .15f && i != best.measure()) {
                    tied = true;
                }
            }
        }
        return tied ? null : best;
    }

    private static boolean hasWrittenEntry(ScorePageInterpretation score, int measure) {
        for (var note : score.notes()) if (note.measureIndex() == measure) return true;
        for (var rest : score.rests()) if (rest.measureIndex() == measure) return true;
        return false;
    }
}
