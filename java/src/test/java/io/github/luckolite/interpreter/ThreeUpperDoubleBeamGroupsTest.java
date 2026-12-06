// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.junit.Test;

public final class ThreeUpperDoubleBeamGroupsTest {
    private static final int WIDTH = 650;
    private static final int HEIGHT = 390;
    private static final List<PlayingTechniqueDetector.Staff> STAFFS = List.of(
            new PlayingTechniqueDetector.Staff(50, 130, 20, 0, 2),
            new PlayingTechniqueDetector.Staff(250, 330, 20, 1, 2));
    private static final int[] STEPS = {4, 3, 5, 4, 6, 5, 7, 6, 8, 7, 9, 8};

    @Test
    public void provesThreeSeparateQuartetsAndRestoresTheUncertainShaft() {
        var score = score();
        byte[] ink = drawing();
        var fixed = PrintedBeamCompletion.apply(score, ink, ink.clone(), WIDTH, HEIGHT, STAFFS);
        assertEquals(3, fixed.beamSource().groups().size());
        for (var group : fixed.beamSource().groups()) {
            assertEquals(4, group.columns().size());
            assertEquals(List.of(3, 3, 3), group.bridges());
        }
        assertEquals(score.notes().stream().map(n -> n.withBeamAndStem(2, -1)).toList(), fixed.notes());
    }

    @Test
    public void anUnprovedThirdGroupDoesNotChangeTheWrittenLane() {
        var score = score();
        byte[] ink = drawing(), cut = ink.clone();
        for (int y = 136; y <= 146; y++)
            Arrays.fill(cut, y * WIDTH + 436, y * WIDTH + 472, (byte) 255);
        assertSame(score, PrintedBeamCompletion.apply(score, ink, cut, WIDTH, HEIGHT, STAFFS));
        assertSame(score, PrintedBeamCompletion.apply(score, cut, ink, WIDTH, HEIGHT, STAFFS));
    }

    private static ScorePageInterpretation score() {
        var notes = new ArrayList<ScoreNoteEvent>();
        var origins = new ArrayList<Optional<ScoreBeamSource.Anchor>>();
        for (int i = 0; i < 12; i++) {
            notes.add(new ScoreNoteEvent(0, (x(i) - 15f) / 617, STEPS[i], 0, 2,
                    y(i) / (float) HEIGHT, false, 0, i == 3 || i == 8 ? 1 : 2,
                    ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0).withStemDirection(i == 5 ? 0 : -1));
            origins.add(Optional.of(new ScoreBeamSource.Anchor(0, i)));
        }
        var bar = new MeasureRegion(15f / WIDTH, 632f / WIDTH, 44f / HEIGHT, 338f / HEIGHT);
        return new ScorePageInterpretation(List.of(bar), notes)
                .withBeamSource(new ScoreBeamSource(List.of(), List.of(), origins));
    }

    private static int x(int note) {
        return 72 + 175 * (note / 4) + 40 * (note % 4);
    }

    private static int y(int note) {
        return 130 - 10 * STEPS[note];
    }

    private static byte[] drawing() {
        byte[] image = new byte[WIDTH * HEIGHT];
        Arrays.fill(image, (byte) 255);
        for (int group = 0; group < 12; group += 4) {
            int innerRail = 165 - 5 * group;
            for (int center : new int[] {innerRail, innerRail + 16})
                for (int row = center - 5; row <= center + 5; row++)
                    Arrays.fill(image, row * WIDTH + x(group) - 11,
                            row * WIDTH + x(group + 3) - 10, (byte) 30);
        }
        for (int i = 0; i < 12; i++)
            for (int row = y(i); row <= 165 - 20 * (i / 4); row++)
                Arrays.fill(image, row * WIDTH + x(i) - 12, row * WIDTH + x(i) - 9, (byte) 38);
        return image;
    }
}
