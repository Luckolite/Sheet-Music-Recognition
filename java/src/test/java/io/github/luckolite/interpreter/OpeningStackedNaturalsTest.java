// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class OpeningStackedNaturalsTest {
    private static final int WIDTH = 320, HEIGHT = 270;

    @Test
    public void bothRawNaturalsSurviveTheClippedSemanticSpine() {
        var p = new Page(false, false);
        var marks = new ArrayList<SourceLocalAccidental.ProvedMark>();
        var fixed = PrintedAccidentalSpineRecovery.reconcileLedgerNaturals(
                p.score, p.labels, p.gray, p.gray, WIDTH, HEIGHT, marks::add);
        assertEquals(2, marks.size());
        for (int i = 0; i < 2; i++)
            assertEquals(p.score.notes().get(i).withWrittenAccidental(ScoreNoteEvent.ACCIDENTAL_NATURAL),
                    fixed.notes().get(i));
        assertEquals(p.score.measures(), fixed.measures());
    }

    @Test
    public void missingConnectorOrAnUpperRightSpineVetoesBothNaturals() {
        for (var p : List.of(new Page(true, false), new Page(false, true))) {
            var marks = new ArrayList<SourceLocalAccidental.ProvedMark>();
            assertSame(p.score, PrintedAccidentalSpineRecovery.reconcileLedgerNaturals(
                    p.score, p.labels, p.gray, p.gray, WIDTH, HEIGHT, marks::add));
            assertEquals(0, marks.size());
        }
    }

    @Test
    public void carriesOnlyWithinTheSameStaffVoiceMeasureAndOctave() {
        var p = new Page(false, false);
        var oppositeVoice = repeated(1, .35f, 0, 1, 5, 168);
        var lowerStaff = repeated(1, .48f, 1, -1, 5, 207);
        var differentOctave = repeated(1, .59f, 0, -1, 12, 104);
        var target = repeated(1, .82f, 0, -1, 5, 168);
        var nextBar = repeated(2, .13f, 0, -1, 5, 168);
        var score = withRepeats(p, oppositeVoice, lowerStaff, differentOctave, target, nextBar);
        var marks = new ArrayList<SourceLocalAccidental.ProvedMark>();
        var fixed = PrintedAccidentalSpineRecovery.reconcileLedgerNaturals(
                score, p.labels, p.gray, p.gray, WIDTH, HEIGHT, marks::add);
        assertEquals(2, marks.size());
        assertEquals(oppositeVoice, fixed.notes().get(2));
        assertEquals(lowerStaff, fixed.notes().get(3));
        assertEquals(differentOctave, fixed.notes().get(4));
        assertEquals(target.withWrittenAccidental(ScoreNoteEvent.ACCIDENTAL_NATURAL), fixed.notes().get(5));
        assertEquals(nextBar, fixed.notes().get(6));
    }

    @Test
    public void aNewAccidentalStopsTheCarryWithoutCreatingMorePrintedMarks() {
        var p = new Page(false, false);
        var middle = repeated(1, .58f, 0, -1, 5, 168);
        var target = repeated(1, .81f, 0, -1, 5, 168);
        for (var rival : List.of(middle.withWrittenAccidental(ScoreNoteEvent.ACCIDENTAL_FLAT), middle)) {
            if (rival == middle) {
                for (int x = 182; x <= 186; x++) for (int y = 157; y <= 171; y++) p.ink(x, y, 3);
            }
            var score = withRepeats(p, rival, target);
            var marks = new ArrayList<SourceLocalAccidental.ProvedMark>();
            var fixed = PrintedAccidentalSpineRecovery.reconcileLedgerNaturals(
                    score, p.labels, p.gray, p.gray, WIDTH, HEIGHT, marks::add);
            assertEquals(2, marks.size());
            assertEquals(rival, fixed.notes().get(2));
            assertEquals(target, fixed.notes().get(3));
        }
    }

    @Test
    public void opposedSpinesAndTwoRisingConnectorsCorrectTheSharpOnEitherHead() {
        for (int owner : List.of(0, 1)) {
            var p = new SingleNatural(owner, false, false);
            var marks = new ArrayList<SourceLocalAccidental.ProvedMark>();
            var fixed = PrintedAccidentalSpineRecovery.reconcileLedgerNaturals(
                    p.score, p.labels, p.gray, p.gray, WIDTH, HEIGHT, marks::add);
            assertEquals(1, marks.size());
            assertEquals(p.score.notes().get(owner).withWrittenAccidental(ScoreNoteEvent.ACCIDENTAL_NATURAL),
                    fixed.notes().get(owner));
            assertEquals(p.score.notes().get(1 - owner), fixed.notes().get(1 - owner));
        }
    }

    @Test
    public void aMissingConnectorOrSharpSpineKeepsTheAssignedAccidental() {
        for (var p : List.of(new SingleNatural(0, true, false), new SingleNatural(1, false, true))) {
            var marks = new ArrayList<SourceLocalAccidental.ProvedMark>();
            assertSame(p.score, PrintedAccidentalSpineRecovery.reconcileLedgerNaturals(
                    p.score, p.labels, p.gray, p.gray, WIDTH, HEIGHT, marks::add));
            assertEquals(0, marks.size());
        }
    }

    private static final class SingleNatural {
        final byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[WIDTH * HEIGHT];
        final ScorePageInterpretation score;

        SingleNatural(int owner, boolean missing, boolean sharpLike) {
            score = new ScorePageInterpretation(List.of(new MeasureRegion(.25f, .94f, .25f, .85f)),
                    List.of(head(120, 10, owner == 0), head(168, 5, owner == 1)));
            Arrays.fill(gray, (byte) 255);
            int y = owner == 0 ? 120 : 168;
            for (int row = y - 24; row <= y + 15; row++)
                for (int x = 79; x <= 81; x++) ink(x, row);
            for (int row = sharpLike ? y - 25 : y - 10; row <= y + 25; row++)
                for (int x = 89; x <= 91; x++) ink(x, row);
            for (int row : new int[]{y - 4, y + 15}) {
                if (missing && row > y) continue;
                for (int x = 80; x <= 90; x++) {
                    int center = row - Math.round((x - 80) * .55f);
                    for (int dy = -1; dy <= 1; dy++) ink(x, center + dy);
                }
            }
        }

        private void ink(int x, int y) {
            labels[y * WIDTH + x] = 3;
            gray[y * WIDTH + x] = 0;
        }

        private static ScoreNoteEvent head(int y, int step, boolean sharp) {
            return new ScoreNoteEvent(0, .118f, step, 0, 2, y / (float) HEIGHT,
                    false, 0, 1, sharp ? ScoreNoteEvent.ACCIDENTAL_SHARP : ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                    0, 1, 0, 0, 30, false, 0, false, 0, 0, 1, -1,
                    ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
        }
    }

    private static ScorePageInterpretation withRepeats(Page fixture, ScoreNoteEvent... later) {
        var notes = new ArrayList<>(fixture.score.notes());
        notes.addAll(List.of(later));
        var measures = new ArrayList<>(fixture.score.measures());
        measures.add(new MeasureRegion(.25f, .94f, .25f, .85f));
        return new ScorePageInterpretation(measures, notes);
    }

    private static ScoreNoteEvent repeated(int measure, float position, int staff, int stem, int step, int y) {
        return new ScoreNoteEvent(measure, position, step, staff, 2, y / (float) HEIGHT,
                false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30, false, 0,
                false, 0, 0, 1, stem, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }

    private static final class Page {
        final byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[WIDTH * HEIGHT];
        final ScorePageInterpretation score = new ScorePageInterpretation(List.of(
                new MeasureRegion(.02f, .23f, .25f, .85f),
                new MeasureRegion(.25f, .94f, .25f, .85f)), List.of(head(120, 10), head(168, 5)));

        Page(boolean missing, boolean sharpLike) {
            Arrays.fill(gray, (byte) 255);
            for (int y = 96; y <= 185; y++) for (int x = 79; x <= 81; x++) ink(x, y, y < 110 ? 1 : 3);
            for (int y = sharpLike ? 95 : 109; y <= 194; y++)
                for (int x = 89; x <= 91; x++) ink(x, y, 3);
            for (int row : new int[]{116, 135, 164, 183}) {
                if (missing && row == 183) continue;
                for (int x = 80; x <= 90; x++) {
                    int center = row - Math.round((x - 80) * .55f);
                    for (int y = center - 1; y <= center + 1; y++) ink(x, y, 3);
                }
            }
        }

        private void ink(int x, int y, int label) {
            labels[y * WIDTH + x] = (byte) label;
            gray[y * WIDTH + x] = 0;
        }

        private static ScoreNoteEvent head(int y, int staffStep) {
            return new ScoreNoteEvent(1, .118f, staffStep, 0, 2, y / (float) HEIGHT,
                    false, 0, 1, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 0, 1, 0, 0, 30, false, 0,
                    false, 0, 0, 1, -1, ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
        }
    }
}
