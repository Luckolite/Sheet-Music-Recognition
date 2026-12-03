// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import org.junit.Test;

public final class RepeatedUpperRestPatternTest {
    private static final int WIDTH = 300, HEIGHT = 130, TOP = 37, GAP = 14;

    @Test
    public void aRecognizedRestMatchesItsTranslatedCopyButNotAnAdjacentNote() throws Exception {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 255);
        for (int i = 0; i < 5; i++)
            Arrays.fill(image, (TOP + i * GAP) * WIDTH + 15, (TOP + i * GAP) * WIDTH + WIDTH - 15, (byte) 0);
        rest(image, 60, TOP);
        rest(image, 133, TOP + 2);
        oval(image, 192, TOP + 39, 8, 5);
        for (int y = TOP + 8; y <= TOP + 39; y++)
            Arrays.fill(image, y * WIDTH + 198, y * WIDTH + 201, (byte) 0);

        var host = WrittenAlternatingRestSpans.class;
        var frame = new SixteenthRestDetector.Staff(TOP, TOP + 4 * GAP, GAP, 0, 2);
        var crop = host.getDeclaredMethod("restShape", byte[].class, int.class, int.class,
                SixteenthRestDetector.Staff.class, int.class);
        crop.setAccessible(true);
        var original = crop.invoke(null, image, WIDTH, HEIGHT, frame, 60);
        assertNotNull(original);
        var match = host.getDeclaredMethod("matchingRest", byte[].class, int.class, int.class, int.class,
                SixteenthRestDetector.Staff.class, original.getClass());
        match.setAccessible(true);
        assertNotNull(match.invoke(null, image, WIDTH, HEIGHT, 130, frame, original));
        assertNull(match.invoke(null, image, WIDTH, HEIGHT, 192, frame, original));
        assertNull(match.invoke(null, image, WIDTH, HEIGHT, 240, frame, original));
        assertNull(crop.invoke(null, image, WIDTH, HEIGHT, frame, 240));
    }

    private static void rest(byte[] image, int x, int top) {
        int shoulder = top + 23;
        oval(image, x - 5, shoulder - 4, 6, 5);
        for (int y = shoulder - 2; y <= shoulder + 20; y++) {
            int at = x + 6 - (y - shoulder) * 11 / 20;
            Arrays.fill(image, y * WIDTH + at - 2, y * WIDTH + at + 3, (byte) 0);
        }
        for (int y = shoulder - 3; y <= shoulder + 1; y++)
            Arrays.fill(image, y * WIDTH + x - 6, y * WIDTH + x + 8, (byte) 0);
    }

    private static void oval(byte[] image, int x, int y, int horizontal, int vertical) {
        for (int dy = -vertical; dy <= vertical; dy++)
            for (int dx = -horizontal; dx <= horizontal; dx++)
                if (dx * dx * vertical * vertical + dy * dy * horizontal * horizontal
                        <= horizontal * horizontal * vertical * vertical)
                    image[(y + dy) * WIDTH + x + dx] = 0;
    }
}
