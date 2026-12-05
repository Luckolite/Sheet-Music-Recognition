// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class InnerStaffCapSlurTest {
    @Test
    public void bothArmsMustCarryInkOutsideTheRules() {
        int width = 170, height = 154;
        var staff = StaffPitchTrack.fromVerifiedSamples(List.of(
                new float[] {35, 130, 16}, new float[] {70, 130, 16}, new float[] {130, 130, 16}));
        var points = new ArrayList<PrintedSlurContours.Point>();
        for (int i = 0; i <= 66; i++) {
            float t = i / 66f;
            points.add(new PrintedSlurContours.Point(53 + i, 74 + 18 * t - 34 * t * (1 - t)));
        }
        var bow = new PrintedSlurContours.Bow(points, true, .7f, .02f);
        byte[] rules = new byte[width * height];
        Arrays.fill(rules, (byte) 255);
        for (int y = 66; y <= 130; y += 16)
            Arrays.fill(rules, y * width + 10, y * width + 158, (byte) 0);
        assertFalse(ShortStaffCapSlurs.preparedInnerArms(bow, rules, width, height, staff));
        for (int omitted : new int[] {-1, 0, 1, 2}) {
            byte[] ribbon = rules.clone();
            for (var p : points) {
                if (Math.min(2, (p.x() - 53) * 3 / 66) != omitted)
                    ribbon[Math.round(p.y()) * width + p.x()] = 0;
            }
            assertEquals("erased section " + omitted, omitted == -1,
                    ShortStaffCapSlurs.preparedInnerArms(bow, ribbon, width, height, staff));
        }
    }
}
