// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public class RepeatedTripleRailBassTest {
    private static final int WIDTH = 760, HEIGHT = 470, LEFT = 32, RIGHT = 728;

    @Test
    public void oneShadedBridgeStillNeedsThreeIndependentDarkRails() {
        var score = page();
        var raw = raster();
        var prepared = raw.clone();
        shadeBridge(raw, 1);
        shadeBridge(prepared, 1);
        assertEquals(18, RepeatedTripleRailBass.onsets(
                RepeatedTripleRailBass.capture(score, prepared, raw, WIDTH, HEIGHT, 0)).size());

        var missing = raw.clone();
        for (int y = 351; y <= 360; y++)
            Arrays.fill(missing, y * WIDTH + shaftX(1) + 2, y * WIDTH + shaftX(2), (byte) 255);
        assertSame(score, RepeatedTripleRailBass.capture(score, prepared, missing, WIDTH, HEIGHT, 0));

        var changedBridge = raster();
        shadeBridge(changedBridge, 3);
        assertSame(score, RepeatedTripleRailBass.capture(score, prepared, changedBridge, WIDTH, HEIGHT, 0));

        shadeBridge(raw, 3);
        assertSame(score, RepeatedTripleRailBass.capture(score, prepared, raw, WIDTH, HEIGHT, 0));
    }

    private static void shadeBridge(byte[] pixels, int i) {
        for (int y : new int[] {347, 348, 349, 350, 361, 362, 363, 364})
            Arrays.fill(pixels, y * WIDTH + shaftX(i) + 1, y * WIDTH + shaftX(i + 1), (byte) 120);
    }

    @Test
    public void completeGroupsRestoreASeparateBassClock() {
        var score = page();
        var gray = raster();
        var restored = RepeatedTripleRailBass.capture(score, gray, gray.clone(), WIDTH, HEIGHT, 0);
        assertEquals(3, restored.beamSource().groups().size());
        assertEquals(18, RepeatedTripleRailBass.onsets(restored).size());
        assertSame(score.notes().get(18), restored.notes().get(18));
        try (var session = ScoreNoteTiming.beginTimingSession(restored)) {
            for (int i = 0; i < 18; i++) {
                var note = restored.notes().get(i);
                assertEquals(i * .125, ScoreNoteTiming.beatInMeasure(note, restored.notes(), 4), 0);
                assertEquals(.125, ScoreNoteTiming.resolvedWrittenDurationBeats(note, restored.notes(), 4), 0);
            }
        }
        var noSource = restored.withBeamSource(ScoreBeamSource.empty(restored.notes().size()));
        double[] shortBarOnsets = new double[18];
        try (var session = ScoreNoteTiming.beginTimingSession(noSource)) {
            for (int i = 0; i < 18; i++)
                shortBarOnsets[i] = ScoreNoteTiming.beatInMeasure(noSource.notes().get(i), noSource.notes(), 2);
        }
        try (var session = ScoreNoteTiming.beginTimingSession(restored)) {
            for (int i = 0; i < 18; i++)
                assertEquals(shortBarOnsets[i],
                        ScoreNoteTiming.beatInMeasure(restored.notes().get(i), restored.notes(), 2), 0);
        }
    }

    @Test
    public void incompleteOrFourRailSourceCannotBorrowThePreparedClock() {
        var score = page();
        var prepared = raster();
        var gap = prepared.clone();
        var four = prepared.clone();
        for (int i = 0; i < 2; i++) {
            int first = shaftX(i) + 3, last = shaftX(i + 1) - 3;
            for (int y = 351; y <= 360; y++)
                Arrays.fill(gap, y * WIDTH + first, y * WIDTH + last, (byte) 255);
        }
        for (int y = 323; y <= 332; y++)
            Arrays.fill(four, y * WIDTH + shaftX(0), y * WIDTH + shaftX(5) + 1, (byte) 50);
        assertSame(score, RepeatedTripleRailBass.capture(score, prepared, gap, WIDTH, HEIGHT, 0));
        assertSame(score, RepeatedTripleRailBass.capture(score, prepared, four, WIDTH, HEIGHT, 0));
    }

    @Test
    public void threeThickRailsRemainDistinctWithAnExtraStaffRule() {
        var score = page(4);
        var gray = raster();
        for (int y = 331; y <= 334; y++) {
            Arrays.fill(gray, y * WIDTH + shaftX(0), y * WIDTH + shaftX(17) + 1, (byte) 50);
        }
        assertEquals(18, RepeatedTripleRailBass.onsets(
                RepeatedTripleRailBass.capture(score, gray, gray.clone(), WIDTH, HEIGHT, 0)).size());

        var missingRail = gray.clone();
        for (int y = 337; y <= 346; y++) {
            Arrays.fill(missingRail, y * WIDTH + shaftX(0) + 3, y * WIDTH + shaftX(5) - 2, (byte) 255);
        }
        assertSame(score, RepeatedTripleRailBass.capture(score, gray, missingRail, WIDTH, HEIGHT, 0));
    }

    @Test
    public void followsAttachedEndAcrossOnePixelOnly() {
        var score = page();
        var source = raster();
        var prepared = source.clone();
        int x = shaftX(5);
        for (int y = 343; y < 375; y++) {
            prepared[y * WIDTH + x] = (byte) 255;
            prepared[y * WIDTH + x - 1] = 50;
        }
        assertEquals(18, RepeatedTripleRailBass.onsets(
                RepeatedTripleRailBass.capture(score, prepared, source, WIDTH, HEIGHT, 0)).size());

        var separated = prepared.clone();
        for (int y = 339; y < 375; y++) {
            Arrays.fill(separated, y * WIDTH + x - 2, y * WIDTH + x + 1, (byte) 255);
        }
        assertSame(score, RepeatedTripleRailBass.capture(score, separated, source, WIDTH, HEIGHT, 0));
    }

    @Test
    public void retakesAHeadOwnedShaftAcrossAShortBreak() {
        var score = page();
        var source = raster();
        var shortBreak = source.clone();
        int x = shaftX(1);
        for (int y = 307; y < 311; y++) shortBreak[y * WIDTH + x] = (byte) 255;
        assertEquals(18, RepeatedTripleRailBass.onsets(
                RepeatedTripleRailBass.capture(score, shortBreak, source, WIDTH, HEIGHT, 0)).size());

        var longBreak = shortBreak.clone();
        for (int y = 303; y < 307; y++) longBreak[y * WIDTH + x] = (byte) 255;
        assertSame(score, RepeatedTripleRailBass.capture(score, longBreak, source, WIDTH, HEIGHT, 0));
    }

    @Test
    public void restoresOneFadedRailCountInsideAPartialBassLane() {
        var complete = page();
        var notes = new ArrayList<>(complete.notes());
        notes.remove(17);
        for (int i = 0; i < 17; i++) notes.set(i, notes.get(i).withBeamAndStem(i == 4 ? 1 : 3, -1));
        var score = new ScorePageInterpretation(complete.measures(), notes);
        var shaded = raster();
        for (int y : new int[] {347, 348, 349, 350, 361, 362, 363, 364}) {
            Arrays.fill(shaded, y * WIDTH + shaftX(3) + 1, y * WIDTH + shaftX(5), (byte) 120);
            shaded[y * WIDTH + shaftX(4)] = 50;
        }
        var fixed = RepeatedTripleRailBass.capture(score, shaded, shaded.clone(), WIDTH, HEIGHT, 0);
        assertEquals(3, fixed.notes().get(4).beamCount());
        for (int i = 0; i < notes.size(); i++) {
            if (i != 4) assertSame(score.notes().get(i), fixed.notes().get(i));
        }
        assertEquals(0, fixed.beamSource().groups().size());

        var broken = shaded.clone();
        for (int y = 337; y <= 346; y++) {
            Arrays.fill(broken, y * WIDTH + shaftX(4) + 2, y * WIDTH + shaftX(5) - 2, (byte) 255);
        }
        assertSame(score, RepeatedTripleRailBass.capture(score, shaded, broken, WIDTH, HEIGHT, 0));
    }

    @Test
    public void clocksTheLowerLaneWithoutStealingAnUpperCrossedSixteenth() {
        var plain = page();
        var crossedNotes = new ArrayList<>(plain.notes());
        int lower = 16, crossed = crossedNotes.size(), upper = crossed + 1, center = headX(lower);
        crossedNotes.set(lower, crossedNotes.get(lower).withBeamAndStem(1, -1));
        crossedNotes.add(note(center, headY(lower) - 7, 4, 1, 1).withStemDirection(1));
        crossedNotes.add(note(center - 60, 150, 0, 0, 2).withStemDirection(1));
        var score = new ScorePageInterpretation(plain.measures(), crossedNotes);
        var print = raster();
        for (int y = headY(lower); y < 337; y++) {
            print[y * WIDTH + shaftX(lower)] = (byte) 255;
            print[y * WIDTH + center - 3] = 50;
        }
        for (int y = 80; y <= headY(lower) - 7; y++) print[y * WIDTH + center + 2] = 50;
        for (int y = 80; y <= 150; y++) print[y * WIDTH + center - 50] = 50;
        for (int y = 80; y <= 102; y++) {
            if (y < 90 || y >= 93)
                Arrays.fill(print, y * WIDTH + center - 50, y * WIDTH + center + 3, (byte) 50);
        }

        var fixed = RepeatedTripleRailBass.capture(score, print, print.clone(), WIDTH, HEIGHT, 0);
        assertEquals(3, fixed.beamSource().groups().size());
        assertEquals(3, fixed.notes().get(lower).beamCount());
        assertEquals(2, fixed.notes().get(crossed).beamCount());
        assertEquals(true, fixed.notes().get(crossed).crossStaffBeam());
        assertEquals(score.notes().get(crossed).staffIndex(), fixed.notes().get(crossed).staffIndex());
        assertEquals(score.notes().get(crossed).staffStep(), fixed.notes().get(crossed).staffStep());
        assertSame(score.notes().get(upper), fixed.notes().get(upper));
        try (var timing = ScoreNoteTiming.beginTimingSession(fixed)) {
            assertEquals(2, ScoreNoteTiming.beatInMeasure(fixed.notes().get(crossed), fixed.notes(), 4), 0);
            assertEquals(.25, ScoreNoteTiming.resolvedWrittenDurationBeats(fixed.notes().get(crossed), fixed.notes(), 4), 0);
            assertEquals(2.125, ScoreNoteTiming.beatInMeasure(fixed.notes().get(17), fixed.notes(), 4), 0);
            assertEquals(.125, ScoreNoteTiming.resolvedWrittenDurationBeats(fixed.notes().get(17), fixed.notes(), 4), 0);
        }

        var disconnected = print.clone();
        for (int y = 80; y < 90; y++) {
            Arrays.fill(disconnected, y * WIDTH + center - 45, y * WIDTH + center - 3, (byte) 255);
        }
        assertSame(score, RepeatedTripleRailBass.capture(score, print, disconnected, WIDTH, HEIGHT, 0));
    }

    @Test
    public void restoresAClosedBassBeamWithAnUnownedCrossStaffFlag() {
        var plain = page();
        var notes = new ArrayList<>(plain.notes());
        notes.set(17, notes.get(17).withCrossStaffBeam());
        var flagged = new ScorePageInterpretation(plain.measures(), notes);
        var prepared = raster();
        var raw = prepared.clone();
        for (int y = 375; y <= 381; y++) raw[y * WIDTH + shaftX(15)] = 50;

        var fixed = RepeatedTripleRailBass.capture(flagged, prepared, raw, WIDTH, HEIGHT, 0);
        assertEquals(18, RepeatedTripleRailBass.onsets(fixed).size());
        assertEquals(false, fixed.notes().get(17).crossStaffBeam());
        assertSame(flagged.notes().get(18), fixed.notes().get(18));

        notes.add(note(headX(16), 125, 3, 0, 1).withStemDirection(1));
        var withUpperPartner = new ScorePageInterpretation(plain.measures(), notes);
        assertSame(withUpperPartner, RepeatedTripleRailBass.capture(withUpperPartner, prepared, raw, WIDTH, HEIGHT, 0));

        for (int y = 351; y <= 360; y++)
            Arrays.fill(raw, y * WIDTH + shaftX(15) + 2, y * WIDTH + shaftX(16), (byte) 255);
        assertSame(flagged, RepeatedTripleRailBass.capture(flagged, prepared, raw, WIDTH, HEIGHT, 0));
    }

    @Test
    public void corroboratesRepeatedLedgerPitchesInBothInkPlanes() {
        var printed = page(8);
        var notes = new ArrayList<>(printed.notes());
        notes.set(1, notes.get(1).withStaffStep(12));
        notes.set(5, notes.get(5).withStaffStep(15));
        var read = new ScorePageInterpretation(printed.measures(), notes);
        var raw = raster();
        for (int i : new int[] {1, 4}) addShortLedger(raw, headX(i), headY(i) + 11);
        for (int i : new int[] {2, 5}) addShortLedger(raw, headX(i), headY(i));

        var corrected = RepeatedTripleRailBass.capture(read, raw, raw.clone(), WIDTH, HEIGHT, 0);
        assertEquals(18, RepeatedTripleRailBass.onsets(corrected).size());
        assertEquals(11, corrected.notes().get(1).staffStep());
        assertEquals(14, corrected.notes().get(5).staffStep());
        assertEquals(read.notes().get(4).staffStep(), corrected.notes().get(4).staffStep());

        var uncorroborated = raw.clone();
        for (int y = headY(2); y <= headY(2) + 1; y++)
            Arrays.fill(uncorroborated, y * WIDTH + headX(2) + 1, y * WIDTH + headX(2) + 17, (byte) 255);
        var partial = RepeatedTripleRailBass.capture(read, raw, uncorroborated, WIDTH, HEIGHT, 0);
        assertEquals(11, partial.notes().get(1).staffStep());
        assertEquals(15, partial.notes().get(5).staffStep());
    }

    private static void addShortLedger(byte[] gray, int x, int y) {
        for (int row = y; row <= y + 1; row++)
            Arrays.fill(gray, row * WIDTH + x - 16, row * WIDTH + x + 17, (byte) 50);
    }

    @Test
    public void preservesARebasedAnchorWhileCapturingTheBassLane() {
        var score = page();
        var retained = new ScoreBeamSource.Anchor(0, 0);
        var detached = new ScoreBeamSource.Column(List.of(retained));
        var origins = new ArrayList<>(score.beamSource().noteOrigins());
        origins.set(18, java.util.Optional.of(retained));
        var beamSource = new ScoreBeamSource(List.of(), List.of(detached), origins);
        score = score.withBeamSource(beamSource);
        var raw = raster();
        var recovered = RepeatedTripleRailBass.capture(score, raw, raw.clone(), WIDTH, HEIGHT, 0);
        assertEquals(18, RepeatedTripleRailBass.onsets(recovered).size());
        assertEquals(List.of(detached), recovered.beamSource().detachedColumns());
        assertEquals(retained, recovered.beamSource().noteOrigins().get(18).orElseThrow());
        assertEquals(false, recovered.beamSource().noteOrigins().get(0).orElseThrow().equals(retained));
    }

    @Test
    public void aKnownStaffRuleCanTouchSeveralIndependentlyVisibleRails() {
        var score = page(3);
        var raw = raster();
        for (int y = 330; y <= 333; y++)
            Arrays.fill(raw, y * WIDTH + shaftX(0), y * WIDTH + shaftX(17) + 1, (byte) 110);
        for (int gap : new int[] {1, 3})
            for (int y = 334; y <= 336; y++)
                Arrays.fill(raw, y * WIDTH + shaftX(gap) + 1, y * WIDTH + shaftX(gap + 1), (byte) 120);
        var fixed = RepeatedTripleRailBass.capture(score, raw, raw.clone(), WIDTH, HEIGHT, 0);
        assertEquals(18, RepeatedTripleRailBass.onsets(fixed).size());

        var missing = raw.clone();
        for (int y = 351; y <= 360; y++)
            Arrays.fill(missing, y * WIDTH + shaftX(1) + 2, y * WIDTH + shaftX(2), (byte) 255);
        assertSame(score, RepeatedTripleRailBass.capture(score, raw, missing, WIDTH, HEIGHT, 0));
    }

    @Test
    public void distantUpperEventLeavesAClosedTriplyBeamedBassTail() {
        var score = pageWithUpperTail(WIDTH - 2);
        var raw = raster();
        var restored = RepeatedTripleRailBass.capture(score, raw.clone(), raw, WIDTH, HEIGHT, 0);
        assertEquals(18, RepeatedTripleRailBass.onsets(restored).size());
        assertEquals(3, restored.beamSource().groups().size());
        assertEquals(false, restored.notes().get(17).crossStaffBeam());
        assertSame(score.notes().get(19), restored.notes().get(19));
    }

    @Test
    public void nearbyUpperNoteOrRailInkBeyondEitherPlaneKeepsTheCrossStaffVeto() {
        var nearby = pageWithUpperTail(headX(17) + 8);
        var raw = raster();
        assertSame(nearby, RepeatedTripleRailBass.capture(nearby, raw.clone(), raw, WIDTH, HEIGHT, 0));

        var distant = pageWithUpperTail(WIDTH - 2);
        var continued = raw.clone();
        for (int y = 364; y <= 373; y++) {
            Arrays.fill(continued, y * WIDTH + shaftX(17) + 5, y * WIDTH + shaftX(17) + 26, (byte) 50);
        }
        assertSame(distant, RepeatedTripleRailBass.capture(distant, continued, raw, WIDTH, HEIGHT, 0));
        assertSame(distant, RepeatedTripleRailBass.capture(distant, raw, continued, WIDTH, HEIGHT, 0));
    }

    private static ScorePageInterpretation pageWithUpperTail(int x) {
        var notes = new ArrayList<>(page().notes());
        notes.set(17, notes.get(17).withCrossStaffBeam());
        notes.add(note(x, 118, 3, 0, 1));
        for (int i = 0; i < notes.size(); i++) {
            var n = notes.get(i);
            notes.set(i, n.withPositionInMeasure(n.positionInMeasure() * (RIGHT - LEFT) / (WIDTH - LEFT)));
        }
        return new ScorePageInterpretation(List.of(new MeasureRegion(
                LEFT / (float) WIDTH, 1, .18f, .85f)), notes);
    }


    @Test
    public void highDownstemStaffCrossingsDoNotBecomeTremoloStrokes() {
        var plain = page();
        var notes = new ArrayList<>(plain.notes());
        int index = 7, x = headX(index), y = 174;
        notes.set(index, note(x, y, 14, 1, 3).withArticulations(NoteOrnament.withTremolo(0, 4)));
        var score = new ScorePageInterpretation(plain.measures(), notes);
        var source = raster();
        for (int row = y; row < 375; row++) source[row * WIDTH + shaftX(index)] = 50;
        for (int rule : new int[] {228, 246, 264, 282, 300})
            Arrays.fill(source, rule * WIDTH + LEFT, rule * WIDTH + RIGHT, (byte) 50);
        for (int rule : new int[] {174, 192, 210})
            for (int row = rule; row <= rule + 2; row++)
                Arrays.fill(source, row * WIDTH + x - 15, row * WIDTH + x + 15, (byte) 50);

        var restored = RepeatedTripleRailBass.capture(score, source, source.clone(), WIDTH, HEIGHT, 0);
        assertEquals(18, RepeatedTripleRailBass.onsets(restored).size());
        assertEquals(0, NoteOrnament.tremoloBeams(restored.notes().get(index).articulations()));

        var stroke = source.clone();
        for (int row = 318; row <= 321; row++)
            Arrays.fill(stroke, row * WIDTH + shaftX(index) - 9, row * WIDTH + shaftX(index) + 10, (byte) 50);
        assertSame(score, RepeatedTripleRailBass.capture(score, source, stroke, WIDTH, HEIGHT, 0));
        assertSame(score, RepeatedTripleRailBass.capture(score, stroke, source, WIDTH, HEIGHT, 0));
    }

    @Test
    public void aOneColumnStemShiftNeedsBothAdjacentRailBridges() {
        var score = page();
        var source = raster();
        var shifted = source.clone();
        int x = shaftX(2);
        for (int y = 307; y < 375; y++) shifted[y * WIDTH + x + 1] = 50;
        for (int y = 321; y < 337; y++) shifted[y * WIDTH + x] = (byte) 255;
        var restored = RepeatedTripleRailBass.capture(score, shifted, source, WIDTH, HEIGHT, 0);
        assertEquals(18, RepeatedTripleRailBass.onsets(restored).size());

        var broken = shifted.clone();
        for (int y = 351; y <= 360; y++)
            Arrays.fill(broken, y * WIDTH + x + 4, y * WIDTH + shaftX(3) - 2, (byte) 255);
        assertSame(score, RepeatedTripleRailBass.capture(score, broken, source, WIDTH, HEIGHT, 0));
    }



    private static ScorePageInterpretation page() {
        return page(0);
    }

    private static ScorePageInterpretation page(int stepOffset) {
        var notes = new ArrayList<ScoreNoteEvent>();
        for (int i = 0; i < 18; i++) {
            int step = i % 3 * 3 + stepOffset;
            notes.add(note(headX(i), headY(i), step, 1, i % 3 == 0 ? 2 : 3));
        }
        notes.add(note(headX(2), 125, 3, 0, 0));
        return new ScorePageInterpretation(List.of(new MeasureRegion(
                LEFT / (float) WIDTH, RIGHT / (float) WIDTH, .18f, .85f)), notes);
    }

    private static ScoreNoteEvent note(int x, int y, int step, int staff, int count) {
        return new ScoreNoteEvent(0, (x - LEFT) / (float) (RIGHT - LEFT), step, staff, 2,
                y / (float) HEIGHT, false, 0, count, ScoreNoteEvent.ACCIDENTAL_FROM_KEY,
                0, 1, 0, 0, staff == 1 ? 18 : 30, false, 0, false, 0, 0, 1, -1,
                ScoreNoteEvent.Kind.PITCHED, ScoreNoteEvent.VisualSize.FULL);
    }

    private static byte[] raster() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        for (int i = 0; i < 18; i++)
            for (int y = headY(i); y < 375; y++)
                gray[y * WIDTH + shaftX(i)] = 50;
        for (int i = 0; i < 18; i += 6)
            for (int bottom : new int[] {375, 361, 347})
                for (int y = bottom - 10; y < bottom; y++)
                    Arrays.fill(gray, y * WIDTH + shaftX(i), y * WIDTH + shaftX(i + 5) + 1, (byte) 50);
        return gray;
    }

    private static int headX(int i) { return 50 + 39 * i; }
    private static int shaftX(int i) { return headX(i) - 8; }
    private static int headY(int i) { return 300 - 27 * (i % 3); }
}
