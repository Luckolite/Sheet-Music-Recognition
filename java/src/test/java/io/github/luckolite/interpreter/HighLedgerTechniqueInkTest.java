// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;

public class HighLedgerTechniqueInkTest {
    private static final int WIDTH = 420, HEIGHT = 340;
    private static final int GAP = 16;

    @Test
    public void downBowCanBelongToAHighLedgerNote() {
        byte[] gray = page();
        byte[] labels = new byte[gray.length];
        ink(gray, 200, 112, 221, 120);
        ink(gray, 200, 120, 202, 133);
        ink(gray, 219, 120, 221, 133);
        var staffs = List.of(new PlayingTechniqueDetector.Staff(222, 286, GAP, 0, 1));
        var measures = List.of(new MeasureRegion(0, 1, 0, 1));
        var note = new ScoreNoteEvent(0, 210.5f / WIDTH, 14, 0, 1, 174f / HEIGHT, false,
                0, 0, 2, 1, 1, 0, 0, 30, false, 0, false, 0, 0, 1, -1,
                ScoreNoteEvent.Kind.PITCHED);
        assertEquals(List.of(ScoreTechniqueChange.DOWN_BOW),
                BowDirectionDetector.detect(labels, gray, WIDTH, HEIGHT, staffs, measures, List.of(note))
                        .stream().map(ScoreTechniqueChange::technique).toList());
        ink(gray, 203, 130, 218, 133);
        assertEquals(List.of(),
                BowDirectionDetector.detect(labels, gray, WIDTH, HEIGHT, staffs, measures, List.of(note)));
    }

    @Test
    public void harmonicProofKeepsPaperBesideAnOrdinaryWideHead() {
        byte[] gray = page();
        byte[] labels = new byte[gray.length];
        for (int y = 166; y <= 182; y++)
            for (int x = 199; x <= 222; x++)
                if (Math.pow((x - 210.5) / 12, 2) + Math.pow((y - 174) / 8.5, 2) <= 1) {
                    gray[y * WIDTH + x] = 0;
                    labels[y * WIDTH + x] = OmrMeasurePostProcessor.NOTEHEAD;
                }
        ink(gray, 222, 144, 222, 174);
        var note = new NaturalHarmonicRingProof.NoteIdentity(
                "wide", 0, 0, 1, 14, 210.5f, 174, GAP, Float.NaN, 0, 0);
        assertEquals(NaturalHarmonicRingProof.HeadDecision.OWNED,
                NaturalHarmonicRingProof.assessRawHeadAndStem(gray, labels, WIDTH, HEIGHT,
                        OmrMeasurePostProcessor.NOTEHEAD, note, proofBudget()).decision());
    }

    private static NaturalHarmonicRingProof.Budget proofBudget() {
        return new NaturalHarmonicRingProof.Budget(10_000_000, 8_000_000);
    }

    private static byte[] page() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        return gray;
    }

    private static void ink(byte[] gray, int left, int top, int right, int bottom) {
        for (int y = top; y <= bottom; y++)
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) 0);
    }
}
