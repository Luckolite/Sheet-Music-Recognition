// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.List;
import org.junit.Test;

public final class PairedOpeningMeterAliasTest {
    private static final int WIDTH = 480, HEIGHT = 270, LEFT = 48, RIGHT = 440, GAP = 16;
    private static final int UPPER = 31, LOWER = 149, CENTER = 75;

    @Test
    public void agreeingStaffCopiesOwnTheirAliasedHeadsAndPreserveTheOpeningRests() throws Exception {
        byte[] sevenEight = page('7', '8');
        var notes = notes();
        var result = capture(sevenEight, sevenEight, notes);

        assertEquals(List.of(new ScoreMeterChange(0, 7, 8)), result.inlineMeters());
        assertEquals(List.of(notes.get(2).withLeadingRest(.5f), notes.get(3).withLeadingRest(1.5f)),
                result.notes());
    }

    @Test
    public void conflictingOriginalCopiesPreserveTheCurrentHeads() throws Exception {
        byte[] sevenEight = page('7', '8');
        var notes = notes();
        var result = capture(sevenEight, page('3', '4'), notes);

        assertEquals(List.of(), result.inlineMeters());
        assertEquals(notes, result.notes());
    }

    private static MeterNumeralWholeNoteAlias.Capture capture(
            byte[] gray, byte[] source, List<ScoreNoteEvent> notes) {
        byte[] labels = new byte[gray.length];
        for (int staff : new int[]{UPPER, LOWER}) {
            for (int y = staff; y <= staff + 4 * GAP; y++) {
                for (int x = CENTER - 13; x <= CENTER + 20; x++) {
                    int index = y * WIDTH + x;
                    if ((gray[index] & 255) < 160) labels[index] = OmrMeasurePostProcessor.NOTEHEAD;
                }
            }
        }
        var measure = new MeasureRegion((float) LEFT / WIDTH, (float) RIGHT / WIDTH, .05f, .9f);
        return MeterNumeralWholeNoteAlias.capture(notes, List.of(measure), labels, gray, source, WIDTH, HEIGHT);
    }

    private static List<ScoreNoteEvent> notes() {
        return List.of(alias(0, UPPER, .5f), alias(1, LOWER, 1.5f),
                new ScoreNoteEvent(0, .23f, 2, 0, 2, .19f, false, 0, 1),
                new ScoreNoteEvent(0, .37f, 3, 1, 2, .68f, false, 0, 1));
    }

    private static ScoreNoteEvent alias(int staff, int firstLine, float followingRest) {
        var note = new ScoreNoteEvent(0, (CENTER - LEFT) / (float) (RIGHT - LEFT),
                1, staff, 2, (firstLine + 3.5f * GAP) / HEIGHT, false, 0, 0,
                ScoreNoteEvent.ACCIDENTAL_FROM_KEY, ScoreNoteEvent.DURATION_WHOLE);
        return note.withFollowingRest(followingRest);
    }

    private static byte[] page(char lowerNumerator, char lowerDenominator) throws Exception {
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_BYTE_GRAY);
        var graphics = image.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, WIDTH, HEIGHT);
            graphics.setColor(Color.BLACK);
            graphics.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,
                    RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            graphics.setFont(Font.createFont(Font.TRUETYPE_FONT, Path.of("java/assets/Bravura.otf").toFile())
                    .deriveFont(60f));
            for (int first : new int[]{UPPER, LOWER}) {
                for (int line = 0; line < 5; line++) {
                    int y = first + line * GAP;
                    graphics.drawLine(15, y, WIDTH - 15, y);
                }
                digit(graphics, first == UPPER ? '7' : lowerNumerator, first + GAP);
                digit(graphics, first == UPPER ? '8' : lowerDenominator, first + 3 * GAP);
            }
        } finally {
            graphics.dispose();
        }
        return ((java.awt.image.DataBufferByte) image.getRaster().getDataBuffer()).getData();
    }

    private static void digit(Graphics2D graphics, char digit, int y) {
        var glyph = graphics.getFont().createGlyphVector(graphics.getFontRenderContext(),
                String.valueOf((char) ('\ue080' + digit - '0')));
        var bounds = glyph.getVisualBounds();
        graphics.drawGlyphVector(glyph, CENTER + 4 - (float) bounds.getCenterX(),
                y - (float) bounds.getCenterY());
    }
}
