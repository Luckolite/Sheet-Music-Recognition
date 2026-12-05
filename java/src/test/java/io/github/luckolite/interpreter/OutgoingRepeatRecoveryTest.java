// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class OutgoingRepeatRecoveryTest {
    private static final int W = 420, H = 320, END = 360;
    private static final int UPPER = 92, LOWER = 220;
    private static final List<PlayingTechniqueDetector.Staff> STAFFS = List.of(
            new PlayingTechniqueDetector.Staff(UPPER, UPPER + 64, 16, 0, 2),
            new PlayingTechniqueDetector.Staff(LOWER, LOWER + 64, 16, 1, 2));

    @Test
    public void takesTheOutgoingRepeatAtTheLastPhysicalBoundary() {
        var score = page();
        var gray = repeat();
        var known = PrintedRepeatGlyphs.detect(gray, W, H, STAFFS, score.measures());
        assertFalse(known.stream().anyMatch(PrintedRepeatGlyphs.Mark::outgoing));
        var recovered = RepeatBarlineNoteAliases.recoverOutgoing(score.measures(), STAFFS, known, gray, gray, W, H);
        assertEquals(2, recovered.size());
        assertTrue(recovered.stream().allMatch(r -> r.mark().boundary() == 2 && r.mark().outgoing() && !r.endingRoof()));
        var result = PrintedRepeatNavigation.apply(score, List.of(), STAFFS, gray, gray, W, H, 0);
        assertEquals(2, result.playbackDirections().size());
        var start = result.playbackDirections().get(0);
        var end = result.playbackDirections().get(1);
        assertEquals(ScorePlaybackDirection.Kind.REPEAT_START, start.kind());
        assertEquals(0, start.measureBoundary());
        assertEquals(ScorePlaybackDirection.Kind.REPEAT_END, end.kind());
        assertEquals(2, end.measureBoundary());
        assertEquals(2, end.details().totalPlays());
        assertEquals(start.details().repeatGroupId(), end.details().repeatGroupId());
    }

    @Test
    public void keepsARepeatUnderAnUnreadEndingOutOfPlaybackAndDocumentAssembly() {
        var score = page();
        var prepared = repeat();
        var source = prepared.clone();
        Arrays.fill(source, 36 * W + 230, 36 * W + END + 4, (byte) 55);
        for (int y = 36; y < 68; y++) source[y * W + END + 3] = 55;
        var result = PrintedRepeatNavigation.apply(score, List.of(), STAFFS, prepared, source, W, H, 0);
        assertTrue(result.playbackDirections().isEmpty());
        var witness = result.expressiveEvents().stream()
                .filter(e -> e.evidence().stream().anyMatch(p ->
                        p.sourceId().startsWith(PrintedRepeatNavigation.UNCLOSED_VOLTA_REPEAT_SOURCE)))
                .findFirst().orElseThrow();
        assertEquals(2, witness.start().orElseThrow().measureIndex());
        assertEquals(2, witness.evidence().size());
        assertTrue(PrintedRepeatDocument.assemble(List.of(result)).directions().isEmpty());
    }

    @Test
    public void aClosingDoubleBarWithoutRepeatDotsCannotStartPlayback() {
        var score = page();
        var gray = repeat();
        var noDots = gray.clone();
        for (int top : new int[] {UPPER, LOWER}) {
            for (int y = top + 19; y < top + 43; y++) {
                if (y != top + 32) Arrays.fill(noDots, y * W + 334, y * W + 342, (byte) 255);
            }
        }
        var result = PrintedRepeatNavigation.apply(score, List.of(), STAFFS, noDots, noDots, W, H, 0);
        assertTrue(result.playbackDirections().isEmpty());
        assertTrue(result.expressiveEvents().isEmpty());
        assertTrue(RepeatBarlineNoteAliases.recoverOutgoing(
                score.measures(), STAFFS, List.of(), gray, noDots, W, H).isEmpty());
    }

    @Test
    public void unresolvedEndingKeepsTheEarlierImplicitOpeningRepeat() {
        var score = page();
        var prepared = repeat();
        paintRepeat(prepared, 216);
        var source = prepared.clone();
        Arrays.fill(source, 36 * W + 230, 36 * W + END + 4, (byte) 55);
        for (int y = 36; y < 68; y++) source[y * W + END + 3] = 55;
        var result = PrintedRepeatNavigation.apply(score, List.of(), STAFFS, prepared, source, W, H, 0);
        assertEquals(List.of(
                ScorePlaybackDirection.Kind.REPEAT_START, ScorePlaybackDirection.Kind.REPEAT_END),
                result.playbackDirections().stream().map(ScorePlaybackDirection::kind).toList());
        assertEquals(List.of(0, 1),
                result.playbackDirections().stream().map(ScorePlaybackDirection::measureBoundary).toList());
        assertTrue(result.expressiveEvents().stream().anyMatch(event ->
                event.start().orElseThrow().measureIndex() == 2
                && event.evidence().stream().anyMatch(proof ->
                        proof.sourceId().startsWith(PrintedRepeatNavigation.UNCLOSED_VOLTA_REPEAT_SOURCE))));
    }

    private static ScorePageInterpretation page() {
        return new ScorePageInterpretation(List.of(
                new MeasureRegion(32f / W, 216f / W, 78f / H, 296f / H),
                new MeasureRegion(218f / W, END / (float) W, 78f / H, 296f / H)), List.of());
    }

    private static byte[] repeat() {
        var gray = new byte[W * H];
        Arrays.fill(gray, (byte) 255);
        for (int top : new int[] {UPPER, LOWER}) {
            for (int line = 0; line < 5; line++) {
                int y = top + line * 16;
                Arrays.fill(gray, y * W + 32, y * W + END + 8, (byte) 65);
            }
        }
        paintRepeat(gray, END);
        return gray;
    }

    private static void paintRepeat(byte[] gray, int edge) {
        for (int top : new int[] {UPPER, LOWER}) {
            for (int y = top; y <= top + 64; y++) {
                Arrays.fill(gray, y * W + edge - 13, y * W + edge - 10, (byte) 50);
                Arrays.fill(gray, y * W + edge - 4, y * W + edge + 8, (byte) 50);
            }
            for (int y = top + 22; y <= top + 26; y++)
                Arrays.fill(gray, y * W + edge - 24, y * W + edge - 19, (byte) 55);
            for (int y = top + 38; y <= top + 42; y++)
                Arrays.fill(gray, y * W + edge - 24, y * W + edge - 19, (byte) 55);
            for (int y = top + 16; y <= top + 21; y++) gray[y * W + edge - 22] = 55;
        }
    }
}
