// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public final class CaptionedRepeatSharedOcrTest {
    private static final int W = 640, H = 340, TOP = 112, GAP = 16;
    private static final List<PlayingTechniqueDetector.Staff> STAFFS =
            List.of(new PlayingTechniqueDetector.Staff(TOP, TOP + 4 * GAP, GAP, 0, 1));
    private static final List<MeasureRegion> MEASURES = List.of(
            new MeasureRegion(100f / W, 310f / W, .25f, .67f),
            new MeasureRegion(315f / W, 540f / W, .25f, .67f));
    private static final PortableOcr.Inference UNUSED_INFERENCE = new PortableOcr.Inference() {
        @Override public float[][] detect(float[] pixels, int width, int height) {
            throw new AssertionError("A complete caption and known meter need no detector");
        }
        @Override public float[][] recognize(float[] pixels, int width, int height) {
            throw new AssertionError("A complete caption and known meter need no recognizer");
        }
        @Override public List<String> dictionary() { return List.of(); }
    };

    private static byte[] page(boolean repeats) {
        byte[] gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int y = TOP; y <= TOP + 4 * GAP; y += GAP)
            Arrays.fill(gray, y * W + 80, y * W + 560, (byte) 0);
        if (!repeats) return gray;
        ink(gray, 100, TOP, 7, 4 * GAP + 1);
        ink(gray, 110, TOP, 3, 4 * GAP + 1);
        ink(gray, 536, TOP, 3, 4 * GAP + 1);
        ink(gray, 543, TOP, 7, 4 * GAP + 1);
        for (int y : new int[] {134, 150}) {
            ink(gray, 122, y, 5, 5);
            ink(gray, 522, y, 5, 5);
        }
        return gray;
    }

    private static void ink(byte[] gray, int x, int y, int width, int height) {
        for (int row = y; row < y + height; row++)
            Arrays.fill(gray, row * W + x, row * W + x + width, (byte) 0);
    }

    @Test public void completeCaptionUsesOnlyItsProvedRepeatAndKnownMeter() {
        var score = new ScorePageInterpretation(MEASURES, List.of(), 1);
        score = score.withMeterChanges(List.of(new ScoreMeterChange(0, 3, 4)));
        var word = new PlayingTechniqueDetector.Word("PLAY 4x", 416f / W, 77f / H, 506f / W, 98f / H);
        var normalized = page(false);
        var source = page(true);
        var reader = new PortableOcr(UNUSED_INFERENCE);
        var provider = CaptionedRepeatRecovery.forPortableReader(reader, UNUSED_INFERENCE, source, W, H);
        var result = PrintedRepeatNavigation.apply(score, List.of(word), STAFFS, normalized, source,
                null, W, H, 0, provider, null);
        assertEquals(2, result.playbackDirections().size());
        assertEquals(List.of(0, 2),
                result.playbackDirections().stream().map(ScorePlaybackDirection::measureBoundary).toList());
        assertTrue(result.playbackDirections().stream().allMatch(d -> d.details().totalPlays() == 4));
        assertEquals(score.meterChanges(), result.meterChanges());
        var noPair = CaptionedRepeatRecovery.forPortableReader(reader, UNUSED_INFERENCE, normalized, W, H);
        assertEquals(score, PrintedRepeatNavigation.apply(score, List.of(word), STAFFS,
                normalized, normalized, null, W, H, 0, noPair, null));
    }

    @Test public void wholeLineEvidenceKeepsRepeatCountAndBareOctaveTokens() {
        for (String printed : List.of("PLAY 4x", "PLAY", "(8)", " 12 (8) ")) {
            var box = new OcrText.Box(100, 20, 220, 40);
            var line = new OcrText.Line(printed, box, List.of());
            var block = new OcrText.Block(printed, box, List.of(line));
            var words = new ArrayList<PlayingTechniqueDetector.Word>();
            MusicalOcrEvidence.addDirectionWords(new OcrText(printed, List.of(block)), words, 1, 0, 500, 300);
            assertEquals(List.of(printed), words.stream().map(PlayingTechniqueDetector.Word::text).toList());
        }
        for (String text : List.of("words (8)", "12 (8).", "12345 (8)", "12 (8va)", "12(8)"))
            assertFalse(text, MusicalOcrEvidence.parenthesizedOctaveContinuation(text));
    }

    @Test public void numberedOctaveKeepsLegacyTerminalUnicodeLineSeparators() {
        assertTrue(MusicalOcrEvidence.parenthesizedOctaveContinuation("12 (8)\u2028"));
        assertTrue(MusicalOcrEvidence.parenthesizedOctaveContinuation("12 (8)\u2029"));
        assertFalse(MusicalOcrEvidence.parenthesizedOctaveContinuation("12 (8)\u0085"));
        assertFalse(MusicalOcrEvidence.parenthesizedOctaveContinuation("12 (8)\u2028\u2028"));
    }
}
