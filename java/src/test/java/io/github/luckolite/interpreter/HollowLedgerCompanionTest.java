// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class HollowLedgerCompanionTest {
    private static final int WIDTH = 440, HEIGHT = 495, HEAD_X = 190, STAFF_BOTTOM = 180, GAP = 32;

    @Test
    public void firstLedgerHalfCanShareBottomLineShaft() {
        assertEquals(List.of(0, -2), readHalves(true));
    }

    @Test
    public void hollowSymbolWithoutLedgerWingIsNotACompanion() {
        assertEquals(List.of(0), readHalves(false));
    }

    private static List<Integer> readHalves(boolean completeLedger) {
        byte[] labels = new byte[WIDTH * HEIGHT], gray = new byte[labels.length];
        Arrays.fill(gray, (byte) 248);
        for (int base : new int[]{STAFF_BOTTOM, 408}) {
            for (int row = base - 4 * GAP; row <= base; row += GAP) {
                for (int x = 30; x < WIDTH - 32; x++) {
                    int at = row * WIDTH + x;
                    labels[at] = OmrMeasurePostProcessor.STAFF;
                    gray[at] = 35;
                }
            }
        }
        for (int y = STAFF_BOTTOM - 4 * GAP; y <= 408; y++) {
            int at = y * WIDTH + WIDTH - 31;
            labels[at] = OmrMeasurePostProcessor.STEM_OR_REST;
            gray[at] = 35;
        }
        oval(labels, gray, STAFF_BOTTOM, OmrMeasurePostProcessor.NOTEHEAD);
        oval(labels, gray, STAFF_BOTTOM + GAP, OmrMeasurePostProcessor.SYMBOL);
        for (int y = STAFF_BOTTOM + GAP - 1; y <= STAFF_BOTTOM + GAP + 1; y++) {
            for (int x = HEAD_X - (completeLedger ? 31 : 15); x <= HEAD_X + 31; x++) {
                int at = y * WIDTH + x;
                gray[at] = 35;
                labels[at] = OmrMeasurePostProcessor.SYMBOL;
            }
        }
        for (int y = STAFF_BOTTOM - 93; y <= STAFF_BOTTOM + GAP; y++) {
            for (int x = HEAD_X + 16; x <= HEAD_X + 19; x++) {
                int at = y * WIDTH + x;
                gray[at] = 25;
                if (labels[at] != OmrMeasurePostProcessor.NOTEHEAD)
                    labels[at] = OmrMeasurePostProcessor.SYMBOL;
            }
        }
        var notes = OmrScoreInterpreter.analyze(
                labels, gray, WIDTH, HEIGHT, List.of(new MeasureRegion(.065f, .94f, .10f, .84f)), gray).notes();
        return notes.stream().filter(n -> n.staffIndex() == 0 && n.unbeamedDurationBeats() == 2)
                .map(ScoreNoteEvent::staffStep).sorted(java.util.Comparator.reverseOrder()).toList();
    }

    private static void oval(byte[] labels, byte[] gray, int cy, byte kind) {
        for (int y = cy - 18; y <= cy + 18; y++) {
            for (int x = HEAD_X - 23; x <= HEAD_X + 23; x++) {
                double u = .9 * (x - HEAD_X) - .44 * (y - cy);
                double v = .44 * (x - HEAD_X) + .9 * (y - cy);
                double ellipse = u * u / 484 + v * v / 196;
                if (ellipse <= 1) {
                    int at = y * WIDTH + x;
                    labels[at] = kind;
                    gray[at] = (byte) (ellipse < .57 ? 248 : 25);
                }
            }
        }
    }
}
