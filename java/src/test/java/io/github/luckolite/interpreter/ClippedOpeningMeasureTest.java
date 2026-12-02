// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.Test;
import static org.junit.Assert.*;

public class ClippedOpeningMeasureTest {
    @Test public void firstHeadAtThePhysicalEdgeKeepsTheOpeningMeasureOnThePage() throws Exception {
        int width = 600, height = 240;
        byte[] labels = new byte[width * height];
        for (int line = 0; line < 5; line++)
            for (int x = 0; x <= 540; x++)
                labels[(100 + line * 8) * width + x] = OmrMeasurePostProcessor.STAFF;
        for (int x : new int[]{300, 540})
            for (int y = 97; y <= 135; y++)
                labels[y * width + x] = OmrMeasurePostProcessor.STEM_OR_REST;
        for (int x = 0; x <= 14; x++)
            for (int y = 118; y <= 123; y++)
                labels[y * width + x] = OmrMeasurePostProcessor.NOTEHEAD;
        Class<?> detector = OmrMeasurePostProcessor.class;
        Class<?> staff = Class.forName(detector.getName() + "$StaffRun");
        Class<?> system = Class.forName(detector.getName() + "$SystemRun");
        var makeStaff = staff.getDeclaredConstructor(
                int.class, int.class, float.class, int.class, int.class, List.class, float.class);
        var makeSystem = system.getDeclaredConstructor(staff);
        var append = detector.getDeclaredMethod("addMeasures", byte[].class, byte[].class,
                int.class, int.class, system, List.class, float.class, float.class,
                boolean.class, SelectedMeasureOrigins.class, Consumer.class);
        makeStaff.setAccessible(true);
        makeSystem.setAccessible(true);
        append.setAccessible(true);
        var line = makeStaff.newInstance(100, 132, 8f, 0, 540, List.of(0, 300, 540), 0f);
        var measures = new ArrayList<MeasureRegion>();
        append.invoke(null, labels, null, width, height, makeSystem.newInstance(line),
                measures, 90f, 150f, false, null, null);
        assertEquals(2, measures.size());
        assertEquals(0f, measures.get(0).left(), 0f);
    }
}
