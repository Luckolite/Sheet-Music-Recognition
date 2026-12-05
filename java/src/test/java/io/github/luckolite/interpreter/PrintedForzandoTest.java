// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class PrintedForzandoTest {
    private static final int WIDTH = 630, HEIGHT = 300, LEFT = 350, TOP = 174, RIGHT = 378, BOTTOM = 216;

    @Test
    public void recoversAnIsolatedTwoLetterAttackWithBothPreparedReadings() {
        byte[] prepared = page(240), original = page(205);
        var words = recover(prepared, original, (crop, scale) -> reader(crop, scale, "fz"));
        assertEquals(1, words.size());
        assertEquals("fz", words.get(0).text());
        assertTrue(recover(prepared, original, (crop, scale) -> reader(crop, scale, scale == 2 ? "fz" : "f")).isEmpty());
    }

    @Test
    public void doesNotReadAnIsolatedForteOnEitherPlaneAsForzando() {
        byte[] prepared = page(240), original = page(205);
        var rawNoZ = original.clone();
        var readyNoZ = prepared.clone();
        fill(rawNoZ, 364, 185, RIGHT + 2, 205, 205);
        fill(readyNoZ, 364, 185, RIGHT + 2, 205, 240);
        PrintedForzando.Reader unexpected = (crop, scale) -> { throw new AssertionError("missing second letter"); };
        assertTrue(recover(prepared, rawNoZ, unexpected).isEmpty());
        assertTrue(recover(readyNoZ, original, unexpected).isEmpty());
    }

    @Test
    public void admitsTheRoundedPixelWidthOfABravuraSf() throws Exception {
        var region = new MeasureRegion(.16f, .84f, .22f, .61f, 0);
        var staff = new PlayingTechniqueDetector.Staff(72, 134, 15.5f, 0, 1);
        float attack = (363.5f / WIDTH - region.left()) / (region.right() - region.left());
        var note = new ScoreNoteEvent(0, attack, 0, 0, 1, 134f / HEIGHT,
                false, 0, 0, 2, 1, 1, 0);
        var score = new ScorePageInterpretation(List.of(region), List.of(note), 1, List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of());
        var prepared = sfPage(staff, 34.7, 255);
        var original = sfPage(staff, 34.7, 211);
        var found = PrintedForzando.recover(List.of(), score, List.of(staff),
                prepared, original, WIDTH, HEIGHT, null);
        assertEquals(1, found.size());
        assertEquals("sf", found.get(0).text());
        assertEquals(35, Math.round((found.get(0).right() - found.get(0).left()) * WIDTH));
        var wide = sfPage(staff, 38, 255);
        assertTrue(PrintedForzando.recover(List.of(), score, List.of(staff),
                wide, wide.clone(), WIDTH, HEIGHT, null).isEmpty());
    }

    private static byte[] sfPage(PlayingTechniqueDetector.Staff staff, double glyphWidth, int paper)
            throws Exception {
        var face = List.of("java/assets/Bravura.otf", "app/src/main/assets/engraving/Bravura.otf",
                "src/main/assets/engraving/Bravura.otf").stream().map(Path::of).filter(Files::exists)
                .findFirst().orElseThrow();
        var font = Font.createFont(Font.TRUETYPE_FONT, face.toFile()).deriveFont(100f);
        var image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_BYTE_GRAY);
        var g = image.createGraphics();
        g.setColor(new Color(paper, paper, paper));
        g.fillRect(0, 0, WIDTH, HEIGHT);
        g.setColor(Color.BLACK);
        for (int line = 0; line < 5; line++)
            g.fillRect(60, Math.round(staff.top() + line * staff.gap()), 520, 1);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        var vector = font.createGlyphVector(g.getFontRenderContext(), "\uE536");
        var bounds = vector.getVisualBounds();
        g.translate(346, 185);
        g.scale(glyphWidth / bounds.getWidth(), 39 / bounds.getHeight());
        g.translate(-bounds.getMinX(), -bounds.getMinY());
        g.drawGlyphVector(vector, 0, 0);
        g.dispose();
        return ((java.awt.image.DataBufferByte) image.getRaster().getDataBuffer()).getData();
    }

    private static List<PlayingTechniqueDetector.Word> recover(byte[] prepared, byte[] original,
            PrintedForzando.Reader reader) {
        var region = new MeasureRegion(.16f, .84f, .22f, .61f, 0);
        float position = ((LEFT + RIGHT) * .5f / WIDTH - region.left()) / (region.right() - region.left());
        var note = new ScoreNoteEvent(0, position, 1, 0, 1, 146f / HEIGHT, false, 0, 0, 2, 1, 1, 0);
        var score = new ScorePageInterpretation(List.of(region), List.of(note), 1, List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of());
        return PrintedForzando.recover(List.of(), score,
                List.of(new PlayingTechniqueDetector.Staff(90, 154, 16, 0, 1)),
                prepared, original, WIDTH, HEIGHT, reader);
    }

    private static OcrText reader(PaperDynamicWord.Crop crop, int scale, String token) {
        var box = new OcrText.Box((LEFT - crop.left()) * scale, (TOP - crop.top()) * scale,
                (RIGHT - crop.left()) * scale, (BOTTOM - crop.top()) * scale);
        var word = new OcrText.Element(token, box, List.of());
        return new OcrText(token, List.of(new OcrText.Block(token, box,
                List.of(new OcrText.Line(token, box, List.of(word))))), OcrText.Grouping.DETECTED_LINES);
    }

    private static byte[] page(int tone) {
        byte[] raster = new byte[WIDTH * HEIGHT];
        Arrays.fill(raster, (byte) tone);
        for (int y = 90; y <= 154; y += 16) fill(raster, 60, y, 580, y + 1, 20);
        fill(raster, 366, TOP, 371, 179, 23);
        fill(raster, 361, 178, 368, 185, 23);
        fill(raster, 351, 182, 366, 184, 23);
        fill(raster, 360, 184, 364, 197, 23);
        fill(raster, 357, 195, 362, 213, 23);
        fill(raster, LEFT, 211, 360, BOTTOM, 23);
        fill(raster, 371, 185, RIGHT, 188, 23);
        for (int y = 188; y < 201; y++) {
            int x = 374 - (y - 188) * 2 / 3;
            fill(raster, x, y, x + 4, y + 1, 23);
        }
        fill(raster, 365, 201, 375, 204, 23);
        return raster;
    }

    private static void fill(byte[] raster, int left, int top, int right, int bottom, int color) {
        for (int y = top; y < bottom; y++) Arrays.fill(raster, y * WIDTH + left, y * WIDTH + right, (byte) color);
    }
}
