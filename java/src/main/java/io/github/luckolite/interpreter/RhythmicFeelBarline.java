// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Binds a printed rhythmic-feel caption to its own system and measure. */
final class RhythmicFeelBarline {
    private RhythmicFeelBarline() {}

    record Binding(int measure, PlayingTechniqueDetector.Staff staff, float distance) {}

    static Binding bind(
            List<MeasureRegion> measures, List<PlayingTechniqueDetector.Staff> staffs,
            PlayingTechniqueDetector.Word word, int width, int height) {
        float left = word.left() * width, bottom = word.bottom() * height;
        Binding best = null;
        for (var staff : staffs) {
            // A feel caption is placed above the top staff of its own system.
            if (staff.index() != 0 || word.top() * height >= staff.top()
                    || bottom > staff.top() + staff.gap() * .35f
                    || staff.top() - bottom > staff.gap() * 6) continue;
            float center = (staff.top() + staff.bottom()) * .5f / height;
            for (int measure = 0; measure < measures.size(); measure++) {
                var bar = measures.get(measure);
                if (center < bar.top() || center > bar.bottom()) continue;
                float offset = left - bar.left() * width;
                float leftLeeway = staff.gap() * 6;
                float rightLeeway = Math.min(staff.gap() * 2,
                        (bar.right() - bar.left()) * width * .25f);
                if (offset < -leftLeeway || offset > rightLeeway) continue;
                float distance = Math.abs(offset) + Math.abs(staff.top() - bottom);
                if (best == null || distance < best.distance())
                    best = new Binding(measure, staff, distance);
            }
        }
        return best;
    }
}
