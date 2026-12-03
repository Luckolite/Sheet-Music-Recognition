// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class PairedOpeningDupleTest {
    private static final int WIDTH = 420, HEIGHT = 370, GAP = 16, X = 151;
    private static final int UPPER = 56, LOWER = 226;
    private static final MeasureRegion OPENING =
            new MeasureRegion(125f / WIDTH, 398f / WIDTH, 35f / HEIGHT, 318f / HEIGHT);

    private static void print(Graphics2D graphics, int staff, char numerator) {
        for (int line = 0; line < 5; line++)
            graphics.drawLine(35, staff + line * GAP, 390, staff + line * GAP);
        for (int digit = 0; digit < 2; digit++) {
            String text = String.valueOf(digit == 0 ? numerator : '\ue084');
            var glyph = graphics.getFont().createGlyphVector(graphics.getFontRenderContext(), text);
            var box = glyph.getPixelBounds(null, 0, 0);
            graphics.drawGlyphVector(glyph, X - box.width / 2f - box.x,
                    staff + (digit * 2 + 1) * GAP - box.height / 2f - box.y);
        }
    }

    private static ScoreNoteEvent note(int x, int y, int lane, int step) {
        return new ScoreNoteEvent(0, (x - 125f) / (398 - 125), step, lane, 2,
                y / (float) HEIGHT, false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, 1);
    }

    private static boolean recover(char numerator, char lowerNumerator, boolean upperAlias) throws Exception {
        return recover(numerator, lowerNumerator, upperAlias, false, 24, 5);
    }

    private static boolean recover(char numerator, char lowerNumerator, boolean upperAlias,
            boolean requireLocalInk, int headY, int noteStep) throws Exception {
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_RGB);
        var graphics = image.createGraphics();
        graphics.setColor(Color.WHITE);
        graphics.fillRect(0, 0, WIDTH, HEIGHT);
        graphics.setColor(Color.BLACK);
        graphics.setFont(Font.createFont(Font.TRUETYPE_FONT, new File("java/assets/Bravura.otf"))
                .deriveFont(56f));
        graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        print(graphics, UPPER, numerator);
        print(graphics, LOWER, lowerNumerator);
        graphics.dispose();
        byte[] gray = new byte[WIDTH * HEIGHT], labels = new byte[gray.length];
        for (int i = 0; i < gray.length; i++) gray[i] = (byte) image.getRGB(i % WIDTH, i / WIDTH);
        var lower = new MeterChangeDetector.Crop(X - GAP, LOWER - 4, X + GAP, LOWER + 4 * GAP + 4,
                LOWER, GAP);
        var notes = List.of(note(upperAlias ? X : 230, UPPER + headY, 0, noteStep), note(230, LOWER + 40, 1, 3));
        var read = MeterChangeDetector.class.getDeclaredMethod("openingDupleAlias",
                List.class, byte[].class, byte[].class, int.class, int.class, List.class, List.class, boolean.class);
        read.setAccessible(true);
        return read.invoke(null, List.of(lower), labels, gray, WIDTH, HEIGHT,
                    List.of(OPENING), notes, requireLocalInk) != null;
    }

    @Test public void recoversASecondPrintedCopyWhenItsNumeratorWasReadAsANote() throws Exception {
        assertTrue(recover('\ue082', '\ue082', true));
    }

    @Test public void ownsTheNoteInsideTheRepeatedNumeratorInk() throws Exception {
        assertTrue(recover('\ue082', '\ue082', true, true, 24, 5));
    }

    @Test public void leavesAnEarlyNoteOnTheRailOutsideNumeratorInk() throws Exception {
        assertTrue(recover('\ue082', '\ue082', true, false, 1, 8));
        assertFalse(recover('\ue082', '\ue082', true, true, 1, 8));
    }

    @Test public void rejectsAConflictingUpperDigit() throws Exception {
        assertFalse(recover('\ue083', '\ue082', true));
    }

    @Test public void rejectsMatchingNonDupleGlyphs() throws Exception {
        assertFalse(recover('\ue083', '\ue083', true));
    }

    @Test public void rejectsTheSpecialRecoveryWithoutAnAliasedNote() throws Exception {
        assertFalse(recover('\ue082', '\ue082', false));
    }
}
