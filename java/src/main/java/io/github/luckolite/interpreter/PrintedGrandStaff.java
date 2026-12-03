// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Page-wide proof for joining the two exported lanes into one instrument. */
final class PrintedGrandStaff {
    record Pair(int upperStaffIndex, int lowerStaffIndex, int staffCount) {}

    private PrintedGrandStaff() {}

    static Pair find(
            List<PlayingTechniqueDetector.Staff> staffs,
            ScorePageInterpretation score, byte[] gray, int width, int height) {
        if (score.measures().isEmpty() || staffs.size() < 2 || staffs.size() % 2 != 0
                || score.notes().stream().anyMatch(n -> n.staffCount() != 2)
                || score.rests().stream().anyMatch(r -> r.staffCount() != 2)) return null;
        for (int lane = 0; lane < 2; lane++) {
            final int index = lane;
            if (score.notes().stream().noneMatch(n -> n.staffIndex() == index)
                    && score.rests().stream().noneMatch(r -> r.staffIndex() == index)) return null;
        }
        var pairs = GrandStaffDynamics.bracedPairs(staffs, score.measures(), gray, width, height);
        if (pairs.size() != staffs.size() / 2) return null;
        int first = 0;
        for (var pair : pairs) {
            var upper = pair.upper();
            var lower = pair.lower();
            if (upper.count() != 2 || upper.index() != 0 || lower.index() != 1
                    || first == score.measures().size()) return null;
            int after = first;
            float left = 1;
            while (after < score.measures().size()) {
                var bar = score.measures().get(after);
                if (bar.top() * height > upper.bottom() || bar.bottom() * height < lower.top()) break;
                left = Math.min(left, bar.left());
                after++;
            }
            if (after == first || !joined(gray, width, height, Math.round(left * width), upper, lower))
                return null;
            first = after;
        }
        return first == score.measures().size() ? new Pair(0, 1, 2) : null;
    }

    private static boolean joined(byte[] gray, int width, int height, int before,
            PlayingTechniqueDetector.Staff upper, PlayingTechniqueDetector.Staff lower) {
        float gap = (upper.gap() + lower.gap()) * .5f;
        int x0 = Math.max(0, Math.round(before - 9 * gap));
        int x1 = Math.min(width, before);
        int top = Math.max(0, Math.round(upper.top()));
        int bottom = Math.min(height - 1, Math.round(lower.bottom()));
        int betweenTop = Math.round(upper.bottom());
        int betweenBottom = Math.round(lower.top());
        if (betweenBottom - betweenTop < gap || bottom <= top) return false;
        for (int x = x0; x < x1; x++) {
            int missed = 0, betweenMissed = 0;
            for (int y = top; y <= bottom; y++) {
                if ((gray[y * width + x] & 255) >= 145) {
                    missed++;
                    if (y >= betweenTop && y <= betweenBottom) betweenMissed++;
                }
            }
            if (missed <= Math.max(2, Math.round(gap * .45f))
                    && betweenMissed <= Math.max(1, Math.round(gap * .2f))) return true;
        }
        return GrandStaffDynamics.braceBesideOpeningRule(gray, width, height, before,
                upper.top(), lower.bottom(), gap);
    }
}
