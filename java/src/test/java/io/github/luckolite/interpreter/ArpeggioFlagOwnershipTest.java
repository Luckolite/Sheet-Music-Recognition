// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ArpeggioFlagOwnershipTest {
    private static final int WIDTH = 200;
    private static final int HEIGHT = 180;

    @Test
    public void sharedCoreRollMayCrossTheStaffBesideAnOwnedEighthFlag() {
        int center = 84;
        var heads = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 4; i++)
            heads.add(new ScoreNoteEvent(0, 12f / 100, 7 - 2 * i, 0, 2, (53f + 10 * i) / HEIGHT,
                    false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30,
                    false, 0, false, 0, 0, 1, -1, ScoreNoteEvent.Kind.PITCHED,
                    ScoreNoteEvent.VisualSize.FULL, 0, null));
        var score = new ScorePageInterpretation(
                List.of(new MeasureRegion(72f / WIDTH, 172f / WIDTH, 0, 1)), heads, 1);
        var staff = new PlayingTechniqueDetector.Staff(48, 88, 10, 0, 2);
        var ink = new byte[WIDTH * HEIGHT];
        Arrays.fill(ink, (byte) 255);
        for (int y = 48; y <= 88; y += 10) run(ink, y, 22, 190);
        for (int y = 53; y <= 118; y++) run(ink, y, center - 6, center - 5);
        for (int mid = 53; mid <= 83; mid += 10) {
            for (int dy = -5; dy <= 5; dy++) {
                int radius = (int) Math.round(6 * Math.sqrt(1 - dy * dy / 36.0));
                run(ink, mid + dy, center - radius, center + radius);
            }
        }
        // A real eighth flag can appear disconnected in a slice immediately past a rail.
        for (int y = 89; y <= 114; y++) {
            int x = y <= 96 ? 90 + (y - 89) / 4 : 91 - (y - 96) * 13 / 18;
            run(ink, y, x, x + 1);
        }
        var separateFlag = ink.clone();
        for (int x = 80; x <= 98; x++) separateFlag[105 * WIDTH + x] = (byte) 255;

        int[][] excursions = {
            {0, 1}, {0, 2}, {0, 3}, {0, 4}, {-1, 4}, {-2, 3}, {-3, 2}, {-3, 1}, {-3, 0}
        };
        for (var image : List.of(ink, separateFlag))
            for (int y = 49; y <= 90; y++) {
                int phase = (y - 49) % 10;
                if (phase == 9) continue;
                int[] span = y < 89 ? excursions[phase] : new int[] {1, 2};
                run(image, y, 68 + span[0], 68 + span[1]);
            }

        var recognized = ScoreArpeggioDetector.apply(score, ink, WIDTH, HEIGHT, List.of(staff), 0);
        assertEquals(heads, recognized.notes());
        assertEquals(1, recognized.expressiveEvents().size());
        assertTrue(ScoreArpeggioDetector.apply(score, separateFlag, WIDTH, HEIGHT, List.of(staff), 0)
                .expressiveEvents().isEmpty());
    }

    private static void run(byte[] ink, int y, int left, int right) {
        Arrays.fill(ink, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }
}
