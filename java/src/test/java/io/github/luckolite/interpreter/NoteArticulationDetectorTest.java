// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class NoteArticulationDetectorTest {
    private static final int W = 1000, H = 1000;

    private byte[] paper() {
        byte[] p = new byte[W * H];
        Arrays.fill(p, (byte) 255);
        return p;
    }

    private void line(byte[] p, int x0, int y0, int x1, int y1) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        for (int i = 0; i <= steps; i++) {
            int x = x0 + Math.round((x1 - x0) * i / (float) Math.max(1, steps));
            int y = y0 + Math.round((y1 - y0) * i / (float) Math.max(1, steps));
            p[y * W + x] = 0;
        }
    }

    private int detect(byte[] p) {
        return NoteArticulationDetector.detect(
                new byte[W * H],
                p,
                W,
                H,
                List.of(new NoteArticulationDetector.Anchor(300, 300, 12, 0)))[0];
    }

    @Test
    public void readsFiveMarksAndDotDashCombination() {
        byte[] p = paper();
        line(p, 292, 270, 308, 276);
        line(p, 308, 276, 292, 282);
        assertEquals(NoteArticulation.ACCENT, detect(p));
        p = paper();
        line(p, 294, 282, 300, 268);
        line(p, 300, 268, 306, 282);
        assertEquals(NoteArticulation.MARCATO, detect(p));
        p = paper();
        for (int y = 276; y <= 279; y++) for (int x = 298; x <= 301; x++) p[y * W + x] = 0;
        assertEquals(NoteArticulation.STACCATO, detect(p));
        line(p, 295, 270, 305, 270);
        assertEquals(NoteArticulation.STACCATO | NoteArticulation.TENUTO, detect(p));
        p = paper();
        line(p, 294, 276, 306, 276);
        assertEquals(NoteArticulation.TENUTO, detect(p));
        p = paper();
        for (int y = 270; y <= 283; y++) {
            int radius = Math.round(3 * (283 - y) / 13f);
            for (int x = 300 - radius; x <= 300 + radius; x++) p[y * W + x] = 0;
        }
        assertEquals(NoteArticulation.STACCATISSIMO, detect(p));
    }

    @Test
    public void aTempoEquationDoesNotCreateATenuto() {
        byte[] p = paper(), labels = new byte[p.length];
        var note = new NoteArticulationDetector.Anchor(300, 300, 12, 0, null, 272, 320, 0, 1);
        for (int y = 258; y <= 259; y++) line(p, 294, y, 306, y);
        assertEquals(NoteArticulation.TENUTO,
                NoteArticulationDetector.detect(labels, p, W, H, List.of(note))[0]);
        for (int y = 253; y <= 254; y++) line(p, 294, y, 307, y);
        assertEquals(0, NoteArticulationDetector.detect(labels, p, W, H, List.of(note))[0]);
    }

    @Test
    public void rejectsBowingSlursLedgerLinesAndDurationDots() {
        byte[] p = paper();
        line(p, 294, 270, 300, 283);
        line(p, 300, 283, 306, 270);
        assertEquals(0, detect(p));
        p = paper();
        line(p, 294, 283, 294, 270);
        line(p, 294, 270, 306, 270);
        line(p, 306, 270, 306, 283);
        assertEquals(0, detect(p));
        p = paper();
        for (int x = 282; x <= 318; x++) {
            int y = 270 + Math.round(8 * (float) Math.pow((x - 300) / 18f, 2));
            p[y * W + x] = 0;
        }
        assertEquals(0, detect(p));
        p = paper();
        for (int y = 298; y <= 301; y++) for (int x = 310; x <= 313; x++) p[y * W + x] = 0;
        assertEquals(0, detect(p));
        p = paper();
        line(p, 294, 276, 306, 276);
        byte[] labels = new byte[W * H];
        for (int x = 294; x <= 306; x++) labels[276 * W + x] = OmrMeasurePostProcessor.NOTEHEAD;
        assertEquals(
                0,
                NoteArticulationDetector.detect(
                        labels,
                        p,
                        W,
                        H,
                        List.of(new NoteArticulationDetector.Anchor(300, 300, 12, 0)))[0]);
    }

    @Test
    public void chordOwnershipCannotJumpToAnotherRowOrStaff() {
        byte[] p = paper();
        line(p, 292, 270, 308, 276);
        line(p, 308, 276, 292, 282);
        int[] marks =
                NoteArticulationDetector.detect(
                        new byte[W * H],
                        p,
                        W,
                        H,
                        List.of(
                                new NoteArticulationDetector.Anchor(300, 300, 12, 0),
                                new NoteArticulationDetector.Anchor(301, 310, 12, 0),
                                new NoteArticulationDetector.Anchor(324, 300, 12, 0),
                                new NoteArticulationDetector.Anchor(300, 440, 12, 1)));
        assertArrayEquals(new int[] {1, 1, 0, 0}, marks);
    }

    @Test
    public void belowNoteMarksAndSemanticOnlyMasksWork() {
        byte[] p = paper();
        line(p, 294, 318, 300, 332);
        line(p, 300, 332, 306, 318);
        assertEquals(NoteArticulation.MARCATO, detect(p));
        byte[] labels = new byte[W * H];
        for (int i = 0; i < p.length; i++)
            if (p[i] == 0) labels[i] = OmrMeasurePostProcessor.SYMBOL;
        assertEquals(
                NoteArticulation.MARCATO,
                NoteArticulationDetector.detect(
                        labels,
                        null,
                        W,
                        H,
                        List.of(new NoteArticulationDetector.Anchor(300, 300, 12, 0)))[0]);
    }

    @Test
    public void fermataArchRejectsItsDotButStraightStaffDoesNotHideStaccato() {
        byte[] p = paper();
        for (int y = 276; y <= 279; y++) for (int x = 298; x <= 301; x++) p[y * W + x] = 0;
        line(p, 292, 272, 296, 268);
        line(p, 296, 268, 303, 268);
        line(p, 303, 268, 307, 272);
        assertEquals(0, detect(p));
        p = paper();
        for (int y = 276; y <= 279; y++) for (int x = 298; x <= 301; x++) p[y * W + x] = 0;
        line(p, 260, 270, 340, 270);
        byte[] labels = new byte[W * H];
        for (int x = 260; x <= 340; x++) labels[270 * W + x] = OmrMeasurePostProcessor.STAFF;
        assertEquals(
                NoteArticulation.STACCATO,
                NoteArticulationDetector.detect(
                        labels,
                        p,
                        W,
                        H,
                        List.of(new NoteArticulationDetector.Anchor(300, 300, 12, 0)))[0]);
    }
    @Test
    public void fractionalGapPreservesAnIndependentlyPrintedStaccatoDot() {
        int w = 320, h = 320;
        byte[] labels = new byte[w * h], prepared = new byte[w * h];
        java.util.Arrays.fill(prepared, (byte) 255);
        for (int y = 27; y <= 30; y++) {
            int margin = y == 27 || y == 30 ? 1 : 0;
            for (int x = 53 + margin; x <= 57 - margin; x++) {
                prepared[y * w + x] = 25;
                labels[y * w + x] = OmrMeasurePostProcessor.SYMBOL;
            }
        }
        var anchors = java.util.List.of(new NoteArticulationDetector.Anchor(55, 51, 15.75f, 0));
        var source = prepared.clone();
        assertEquals(NoteArticulation.STACCATO,
                NoteArticulationDetector.detect(labels, prepared, w, h, anchors, source)[0]);
        java.util.Arrays.fill(source, (byte) 255);
        assertEquals(0, NoteArticulationDetector.detect(labels, prepared, w, h, anchors, source)[0]);
    }



    @Test
    public void narrowPreparedStaccatoNeedsTheClosedOriginalBody() {
        byte[] labels = new byte[W * H], prepared = new byte[W * H], original = new byte[W * H];
        Arrays.fill(prepared, (byte) 240);
        Arrays.fill(original, (byte) 153);
        for (int y = 279; y <= 284; y++) {
            for (int x = 298; x <= 301; x++) {
                prepared[y * W + x] = 30;
                original[y * W + x] = 30;
                labels[y * W + x] = OmrMeasurePostProcessor.SYMBOL;
            }
        }
        for (int y = 280; y <= 283; y++) {
            original[y * W + 297] = 90;
            original[y * W + 302] = 90;
        }
        var notes = List.of(new NoteArticulationDetector.Anchor(300, 300, 17, 0));
        assertEquals(NoteArticulation.STACCATO,
                NoteArticulationDetector.detect(labels, prepared, W, H, notes, original)[0]);
        assertEquals(0, NoteArticulationDetector.detect(new byte[labels.length], prepared, W, H, notes, original)[0]);
        for (int y = 279; y <= 284; y++)
            Arrays.fill(original, y * W + 297, y * W + 303, (byte) 153);
        assertEquals(0, NoteArticulationDetector.detect(labels, prepared, W, H, notes, original)[0]);
    }
}
