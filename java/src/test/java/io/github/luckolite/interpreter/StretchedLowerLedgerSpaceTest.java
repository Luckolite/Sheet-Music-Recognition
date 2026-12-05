// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Arrays;
import org.junit.Test;

public class StretchedLowerLedgerSpaceTest {
    private static final int WIDTH = 124;
    private static final int HEIGHT = 138;
    private static final int X = 56;
    private static final int Y = 91;
    private static final float BOTTOM = 40.7f;
    private static final float GAP = 17f;

    @Test
    public void twoInnerLedgersProveSpace() throws ReflectiveOperationException {
        byte[] prepared = twoInnerLedgers();
        assertEquals(-5, pitch(prepared, prepared.clone()));
    }

    @Test
    public void faintWingInOriginalRetainsLine() throws ReflectiveOperationException {
        byte[] prepared = twoInnerLedgers();
        byte[] original = prepared.clone();
        drawRow(original, Y, X - 14, X - 11, 188);
        assertEquals(-6, pitch(prepared, original));
    }

    @Test
    public void missingInnerLedgerInOriginalRetainsLine() throws ReflectiveOperationException {
        byte[] prepared = twoInnerLedgers();
        byte[] original = prepared.clone();
        drawRow(original, 57, X - 16, X + 16, 255);
        assertEquals(-6, pitch(prepared, original));
    }

    @Test
    public void detachedInkAtNoteHeightDoesNotImplyLedger() throws ReflectiveOperationException {
        byte[] prepared = twoInnerLedgers();
        byte[] original = prepared.clone();
        drawRow(original, Y + 3, X + 16, X + 19, 85);
        assertEquals(-5, pitch(prepared, original));
    }

    @Test
    public void asymmetricInnerRulesNeedNotProjectPastTheCompleteHeadBox() throws Exception {
        byte[] prepared = asymmetricLedgers();
        assertEquals(-5, pitch(prepared, prepared.clone()));
    }

    @Test
    public void asymmetricPairCannotOverrideAThirdPrintedLedger() throws Exception {
        byte[] prepared = asymmetricLedgers();
        byte[] original = prepared.clone();
        drawRow(original, Y, X + 11, X + 15, 188);
        assertEquals(-6, pitch(prepared, original));
    }

    @Test
    public void asymmetricPairMustBePresentInOriginal() throws Exception {
        byte[] prepared = asymmetricLedgers();
        byte[] original = prepared.clone();
        drawRow(original, 58, X - 16, X + 18, 255);
        assertEquals(-6, pitch(prepared, original));
    }

    @Test
    public void nearbyInkWithPaperBetweenItAndTheOvalIsNotAWing() throws Exception {
        byte[] prepared = asymmetricLedgers();
        byte[] original = prepared.clone();
        drawRow(prepared, Y, X + 12, X + 15, 128);
        drawRow(original, Y, X + 12, X + 15, 172);
        assertEquals(-5, pitch(prepared, original));
    }

    @Test
    public void anOriginalBridgeRetainsAOneSidedLedgerWing() throws Exception {
        byte[] prepared = asymmetricLedgers();
        byte[] original = prepared.clone();
        drawRow(prepared, Y, X + 12, X + 15, 128);
        drawRow(original, Y, X + 11, X + 15, 188);
        assertEquals(-6, pitch(prepared, original));
    }

    @Test
    public void firstLedgerAndItsStaffProveTheStretchedSpace() throws Exception {
        byte[] prepared = oneInnerLedger();
        assertTrue(firstLedgerSpace(prepared, prepared.clone()));
        byte[] withoutLedger = prepared.clone();
        drawRow(withoutLedger, 77, X - 16, X + 16, 255);
        assertFalse(firstLedgerSpace(prepared, withoutLedger));
        assertFalse(firstLedgerSpace(withoutLedger, prepared));
    }

    @Test
    public void originalWingPreservesTheSecondLedgerLine() throws Exception {
        byte[] prepared = oneInnerLedger();
        byte[] original = prepared.clone();
        drawRow(original, Y, X + 11, X + 15, 188);
        assertFalse(firstLedgerSpace(prepared, original));
    }

    private static byte[] oneInnerLedger() {
        byte[] gray = twoInnerLedgers();
        drawRow(gray, 57, X - 16, X + 16, 255);
        drawRow(gray, 76, X - 16, X + 16, 255);
        drawRow(gray, 59, 1, WIDTH - 2, 0);
        drawRow(gray, 77, X - 16, X + 16, 0);
        return gray;
    }

    private static boolean firstLedgerSpace(byte[] gray, byte[] original) throws ReflectiveOperationException {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        Constructor<?> constructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        Object head = constructor.newInstance(300, X - 10, X + 10, Y - 9, Y + 9, (float) X, (float) Y);
        Method method = OmrScoreInterpreter.class.getDeclaredMethod("firstLowerLedgerSpace",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class);
        method.setAccessible(true);
        return (boolean) method.invoke(null, gray, original, WIDTH, HEIGHT, head, 59f, GAP);
    }

    private static byte[] asymmetricLedgers() {
        byte[] gray = twoInnerLedgers();
        drawRow(gray, 57, X - 16, X + 16, 255);
        drawRow(gray, 76, X - 16, X + 16, 255);
        drawRow(gray, 58, X - 8, X + 16, 0);
        drawRow(gray, 78, X - 9, X + 15, 0);
        return gray;
    }

    private static byte[] twoInnerLedgers() {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 255);
        drawRow(gray, 57, X - 16, X + 16, 0);
        drawRow(gray, 76, X - 16, X + 16, 0);
        for (int y = Y - 9; y <= Y + 9; y++) {
            int dy = y - Y;
            int half = Math.round(10 * (float) Math.sqrt(1 - dy * dy / 81f));
            drawRow(gray, y, X - half, X + half, 0);
        }
        return gray;
    }

    private static void drawRow(byte[] gray, int y, int left, int right, int value) {
        Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right + 1, (byte) value);
    }

    private static int pitch(byte[] gray, byte[] original) throws ReflectiveOperationException {
        var component = Class.forName(OmrScoreInterpreter.class.getName() + "$Component");
        Constructor<?> constructor = component.getDeclaredConstructor(
                int.class, int.class, int.class, int.class, int.class, float.class, float.class);
        constructor.setAccessible(true);
        Object head = constructor.newInstance(300, X - 10, X + 10, Y - 9, Y + 9, (float) X, (float) Y);
        Method method = OmrScoreInterpreter.class.getDeclaredMethod("printedPitchStep",
                byte[].class, byte[].class, int.class, int.class, component, float.class, float.class);
        method.setAccessible(true);
        return (int) method.invoke(null, gray, original, WIDTH, HEIGHT, head, BOTTOM, GAP);
    }
}
