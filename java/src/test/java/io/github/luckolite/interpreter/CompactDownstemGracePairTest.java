// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import java.util.List;
import org.junit.Test;

public class CompactDownstemGracePairTest {
    @Test
    public void aSymbolHeadRecoversBothSmallAttacksOnlyWithItsOwnConnectedBeam() {
        var beamed = page(true);
        assertEquals(List.of(6, 8), beamed.stream().filter(CompactDownstemGracePairTest::grace)
                .map(ScoreNoteEvent::staffStep).toList());
        assertEquals(3, beamed.size());
        assertEquals(0, page(false).stream().filter(CompactDownstemGracePairTest::grace).count());
    }

    private static boolean grace(ScoreNoteEvent note) {
        return (note.articulations() & NoteOrnament.GRACE) != 0;
    }

    private static List<ScoreNoteEvent> page(boolean beam) {
        var p = new GracePrefixGeometryTest.Page();
        int w = GracePrefixGeometryTest.W, h = GracePrefixGeometryTest.H;
        p.head(100, 128, 7, 5, false);
        p.head(124, 112, 8, 5, false);
        for (int y = 107; y <= 117; y++)
            for (int x = 116; x <= 132; x++)
                if (p.l[y * w + x] == 2) p.l[y * w + x] = 5;
        for (int x : new int[] {93, 116})
            for (int y = x == 93 ? 128 : 112; y <= 155; y++) p.pixel(x, y, 1);
        if (beam)
            for (int y = 151; y <= 154; y++)
                for (int x = 93; x <= 116; x++) p.pixel(x, y, 5);
        p.head(157, 128, 12, 8, false);
        for (int y = 128; y <= 177; y++) p.pixel(146, y, 1);
        return OmrScoreInterpreter.analyzePage(
                p.l, p.g, w, h, GracePrefixGeometryTest.M, p.g.clone(), List.of()).score().notes();
    }
}
