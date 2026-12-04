// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public final class CaptionedRepeatCountOcrTest {
    private static final CaptionedRepeatOwners.OpeningBox CROP =
            new CaptionedRepeatOwners.OpeningBox(50, 80, 150, 120);

    @Test public void aMisreadCueNeedsAnExplicitAlignedCount() throws Exception {
        var cue = line("FLAY", 20, 24, 140, 65);
        var count = line("4x", 115, 25, 232, 66);
        assertEquals("PLAY 4x", read(cue, count).text());
        assertNull(read(cue));
        assertNull(read(count));
        assertNull(read(cue, line("4x", 115, 81, 232, 113)));
        assertNull(read(cue, line("4x", 45, 25, 82, 66)));
    }

    @Test public void twoDistinctCountsRemainAmbiguous() throws Exception {
        var cue = line("PLAY", 20, 24, 140, 65);
        var four = line("4x", 115, 25, 202, 66);
        var eight = line("8x", 206, 25, 278, 65);
        assertNull(read(cue, four, eight));
    }

    private static PlayingTechniqueDetector.Word read(OcrText.Line... lines) throws Exception {
        return CaptionedRepeatCountOcr.readOpening(CROP, 400, 600, (left, top, right, bottom, scale) ->
                new OcrText("", List.of(new OcrText.Block("", null, List.of(lines)))));
    }

    private static OcrText.Line line(String text, int left, int top, int right, int bottom) {
        return new OcrText.Line(text, new OcrText.Box(left, top, right, bottom), List.of());
    }
}
