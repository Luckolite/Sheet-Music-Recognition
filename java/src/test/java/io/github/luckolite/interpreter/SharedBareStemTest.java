// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.reflect.*;
import java.util.*;

/** Original procedural shafts, hooks, beams, and staff crossings. */
public class SharedBareStemTest {
    @org.junit.Test
    public void originalRecognitionControls() throws Exception {
        main(new String[0]);
    }

    @org.junit.Test
    public void checksThatAnApparentBeamShaftAttachesAwayFromTheStaffRule() throws Exception {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        int x = 131;
        for (int y = 70; y <= 120; y++) gray[y * W + x] = 0;
        Arrays.fill(gray, 120 * W + 45, 120 * W + 195, (byte) 0);
        for (int y = 112; y <= 125; y++) Arrays.fill(gray, y * W + 108, y * W + 126, (byte) 0);
        String type = OmrScoreInterpreter.class.getName();
        var component = Class.forName(type + "$Component");
        var staff = Class.forName(type + "$Staff");
        var head = component.getDeclaredConstructors()[0];
        var frame = staff.getDeclaredConstructor(float.class, float.class, float.class);
        head.setAccessible(true);
        frame.setAccessible(true);
        var shape = head.newInstance(250, 108, 130, 112, 125, 120f, 120f);
        var staffFrame = frame.newInstance(88f, 152f, 16f);
        var touches = OmrScoreInterpreter.class.getDeclaredMethod("sharedBeamTouchesHead", byte[].class,
                int.class, int.class, component, staff, float.class, int[].class);
        touches.setAccessible(true);
        int[] shaft = {x, 70, -1};
        org.junit.Assert.assertFalse((boolean) touches.invoke(null, gray, W, H, shape, staffFrame, 16f, shaft));
        for (int y = 114; y <= 116; y++) Arrays.fill(gray, y * W + 124, y * W + 132, (byte) 0);
        org.junit.Assert.assertTrue((boolean) touches.invoke(null, gray, W, H, shape, staffFrame, 16f, shaft));
    }

    static final int W = 240, H = 240;

    static boolean check(int gap, int direction, boolean rules, int branch) throws Exception {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        int cx = 120, cy = 120, x = cx - direction * gap / 2, end = cy + direction * gap * 3;
        for (int y = Math.min(cy, end); y <= Math.max(cy, end); y++) gray[y * W + x] = 0;
        if (rules)
            for (int dy = -2; dy <= 2; dy++)
                for (int xx = 0; xx < W; xx++) gray[(cy + dy * gap) * W + xx] = 0;
        if (branch > 0)
            for (int dy = 0; dy < gap; dy++)
                for (int dx = 0; dx <= gap; dx++) {
                    if (branch == 2 || dx <= Math.max(2, gap - dy))
                        gray[(end - direction * dy) * W + x + dx] = 0;
                }
        Class<?> cls =
                Class.forName("io.github.luckolite.interpreter.OmrScoreInterpreter$Component");
        Constructor<?> constructor = cls.getDeclaredConstructors()[0];
        constructor.setAccessible(true);
        Object head =
                constructor.newInstance(
                        80, cx - gap / 2, cx + gap / 2, cy - gap / 3, cy + gap / 3, (float) cx,
                        (float) cy);
        Method m =
                OmrScoreInterpreter.class.getDeclaredMethod(
                        "sharedBareStemClear",
                        byte[].class,
                        int.class,
                        int.class,
                        cls,
                        float.class,
                        int[].class);
        m.setAccessible(true);
        return (boolean)
                m.invoke(null, gray, W, H, head, (float) gap, new int[] {x, end, direction});
    }

    public static void main(String[] args) throws Exception {
        int count = 0;
        for (int gap : new int[] {8, 12, 18, 24})
            for (int direction : new int[] {-1, 1})
                for (boolean rules : new boolean[] {false, true})
                    for (int branch = 0; branch < 3; branch++) {
                        boolean actual = check(gap, direction, rules, branch);
                        if (actual != (branch == 0))
                            throw new AssertionError(
                                    "gap="
                                            + gap
                                            + " direction="
                                            + direction
                                            + " rules="
                                            + rules
                                            + " branch="
                                            + branch
                                            + " actual="
                                            + actual);
                        count++;
                    }
        System.out.println(count + " original bare-stem/flag/beam checks passed");
    }
}
