// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProjectedGrandStaffRepeatSpacingTest {
    @Test public void keepsTwoRepeatShaftsInOneBoundaryAndStillRecoversTheNextRule() throws Exception {
        int width = 380, height = 310;
        byte[] labels = new byte[width * height], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {32, 210})
            for (int i = 0; i < 5; i++) {
                int row = (top + i * 18) * width;
                Arrays.fill(gray, row + 37, row + 336, (byte) 0);
            }
        for (int x : new int[] {155, 168, 240})
            for (int y = 32; y <= 282; y++) {
                gray[y * width + x] = 0;
                labels[y * width + x] = OmrMeasurePostProcessor.STEM_OR_REST;
            }
        var staff = Class.forName(OmrMeasurePostProcessor.class.getName() + "$StaffRun");
        var makeStaff = staff.getDeclaredConstructor(int.class, int.class, float.class,
                int.class, int.class, List.class, float.class);
        makeStaff.setAccessible(true);
        var existing = List.of(37, 155, 335);
        Object upper = makeStaff.newInstance(32, 104, 18f, 37, 335, existing, .011f);
        Object lower = makeStaff.newInstance(210, 282, 18f, 37, 335, existing, .011f);
        var system = Class.forName(OmrMeasurePostProcessor.class.getName() + "$SystemRun");
        var makeSystem = system.getDeclaredConstructor(staff);
        makeSystem.setAccessible(true);
        Object grand = makeSystem.newInstance(upper);
        field(system, "bottom").set(grand, 282);
        field(system, "lastStaff").set(grand, lower);
        @SuppressWarnings("unchecked")
        List<Object> members = (List<Object>) field(system, "members").get(grand);
        members.add(lower);
        var recover = OmrMeasurePostProcessor.class.getDeclaredMethod("recoverIndependentGrandStaffBars",
                List.class, byte[].class, byte[].class, int.class, int.class);
        recover.setAccessible(true);
        recover.invoke(null, new ArrayList<>(List.of(grand)), labels, gray, width, height);
        assertEquals(List.of(37, 155, 240, 335), field(system, "boundaries").get(grand));
    }

    private static java.lang.reflect.Field field(Class<?> type, String name) throws Exception {
        var field = type.getDeclaredField(name);
        field.setAccessible(true);
        return field;
    }
}
