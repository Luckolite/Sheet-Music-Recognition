// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Binds a printed rhythmic-feel caption to its own system and measure. */
final class RhythmicFeelBarline {
    private RhythmicFeelBarline() {}

    record Binding(int measure, PlayingTechniqueDetector.Staff staff, float distance) {}

    static Binding bindOpeningCaption(
            List<MeasureRegion> measures, List<PlayingTechniqueDetector.Staff> staffs,
            List<PlayingTechniqueDetector.Word> words, PlayingTechniqueDetector.Word word,
            int width, int height) {
        if (measures.isEmpty()) return null;
        var opening = measures.get(0);
        float left = word.left() * width;
        float right = word.right() * width;
        float barLeft = opening.left() * width;
        if (right > barLeft) return null;
        for (var staff : staffs) {
            float center = (staff.top() + staff.bottom()) * .5f / height;
            if (staff.index() != 0 || center < opening.top() || center > opening.bottom()) continue;
            float rise = staff.top() - word.bottom() * height;
            if (rise < staff.gap() * .5f || rise > staff.gap() * 6
                    || barLeft - left > staff.gap() * 9.5f
                    || !isolatedCaption(words, word, staff.gap() / width)) continue;
            return new Binding(0, staff, barLeft - left + rise);
        }
        return null;
    }

    private static boolean isolatedCaption(
            List<PlayingTechniqueDetector.Word> words, PlayingTechniqueDetector.Word word, float gap) {
        float center = (word.top() + word.bottom()) * .5f;
        for (var other : words) {
            if (other == null || other.text() == null || other.text().isBlank()
                    || "Swing".equalsIgnoreCase(other.text().strip())) continue;
            float height = Math.min(word.bottom() - word.top(), other.bottom() - other.top());
            float otherCenter = (other.top() + other.bottom()) * .5f;
            if (height <= 0 || Math.abs(center - otherCenter) > height * .35f) continue;
            if (other.right() >= word.left() - gap * 1.75f
                    && other.left() <= word.right() + gap * 1.75f) return false;
        }
        return true;
    }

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
