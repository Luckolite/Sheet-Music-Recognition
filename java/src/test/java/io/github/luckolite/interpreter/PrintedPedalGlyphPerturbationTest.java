// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Font-derived scale/contrast controls; no score pixels or supplied candidate boxes. */
public class PrintedPedalGlyphPerturbationTest {
    private static final int W = 300, H = 160;

    private BufferedImage template(int wanted) throws Exception {
        try (var input =
                new DataInputStream(
                        getClass().getResourceAsStream("glyphs/pedal_templates/glyphs.bin"))) {
            assertEquals(0x50444731, input.readInt());
            assertEquals(2, input.readInt());
            for (int i = 0; i < 2; i++) {
                int kind = input.readInt(), width = input.readInt(), height = input.readInt();
                byte[] pixels = input.readNBytes(width * height);
                if (kind == wanted) {
                    var image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
                    image.getRaster().setDataElements(0, 0, width, height, pixels);
                    return image;
                }
            }
        }
        throw new AssertionError("Missing licensed template");
    }

    @Test
    public void scaledAndFadedPedalGlyphsRemainRecognizable() throws Exception {
        for (int kind : new int[] {1, 2}) {
            var source = template(kind);
            for (int height : new int[] {24, 36, 48}) {
                int width = Math.round(source.getWidth() * height / (float) source.getHeight());
                var scaled = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
                var graphics = scaled.createGraphics();
                graphics.setRenderingHint(
                        RenderingHints.KEY_INTERPOLATION,
                        RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                graphics.drawImage(source, 0, 0, width, height, null);
                graphics.dispose();
                for (int floor : new int[] {0, 60, 110}) {
                    byte[] page = new byte[W * H];
                    Arrays.fill(page, (byte) 255);
                    for (int y = 0; y < height; y++)
                        for (int x = 0; x < width; x++) {
                            int value = scaled.getRaster().getSample(x, y, 0);
                            page[(y + 50) * W + x + 70] =
                                    (byte) (floor + value * (255 - floor) / 255);
                        }
                    var found =
                            GlyphResources.pedals()
                                    .detect(page, W, H, 0, 0, W, H, height / 2.0869565f);
                    String context = "kind=" + kind + " height=" + height + " floor=" + floor;
                    assertEquals(context, 1, found.size());
                    assertEquals(context, kind, found.get(0).kind());
                }
            }
        }
    }

    @Test
    public void croppedScanCanRestartAfterAVisitorStopsEarly() {
        var components = new PrintedInkComponents();
        byte[] gray = new byte[12 * 6];
        Arrays.fill(gray, (byte) 176);
        gray[14] = gray[27] = (byte) 175; // Touch at a diagonal.
        gray[19] = gray[20] = 0;
        var boxes = new ArrayList<List<Integer>>();
        assertFalse(components.scan(gray, 12, 1, 1, 11, 5, 175, (l, t, r, b, ink) -> {
            boxes.add(List.of(l, t, r, b, ink));
            return false;
        }));
        assertEquals(List.of(List.of(2, 1, 4, 3, 2)), boxes);
        boxes.clear();
        assertTrue(components.scan(gray, 12, 3, 1, 10, 4, 175, (l, t, r, b, ink) -> {
            boxes.add(List.of(l, t, r, b, ink));
            return true;
        }));
        assertEquals(List.of(List.of(7, 1, 9, 2, 2),
                List.of(3, 2, 4, 3, 1)), boxes);
    }

    @Test
    public void staffContactPedalEvidenceKeepsTheMarkAndRejectsOnlyItsFalseWholeHead() throws Exception {
        int width = 340, height = 200, bottom = 123, gap = 18;
        byte[] paper = new byte[width * height];
        Arrays.fill(paper, (byte) 255);
        for (int rule = bottom - 4 * gap; rule <= bottom; rule += gap) {
            Arrays.fill(paper, rule * width + 12, rule * width + 328, (byte) 0);
            Arrays.fill(paper, (rule + 1) * width + 12, (rule + 1) * width + 328, (byte) 0);
        }
        var glyph = new BufferedImage(62, 35, BufferedImage.TYPE_BYTE_GRAY);
        var scale = glyph.createGraphics();
        scale.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        scale.drawImage(template(1), 0, 0, glyph.getWidth(), glyph.getHeight(), null);
        scale.dispose();
        byte[] contact = paper.clone();
        for (int y = 0; y < glyph.getHeight(); y++)
            for (int x = 0; x < glyph.getWidth(); x++)
                contact[(bottom + 2 + y) * width + 116 + x] = (byte) glyph.getRaster().getSample(x, y, 0);

        var markBowl = new ScoreNoteEvent(0, 135f / width, -1, 1, 2, (bottom + 11f) / height,
                false, 0, 0, 0, ScoreNoteEvent.DURATION_WHOLE, 1, 0, 0, -1, false, 0,
                false, 0, 0, 1, 0);
        var measure = new MeasureRegion(0, 1, .1f, .9f);
        var staff = new PlayingTechniqueDetector.Staff(bottom - 4 * gap, bottom, gap, 1, 2);
        var detector = GlyphResources.pedals();
        var owned = detector.reconcileStaffContact(
                List.of(markBowl), List.of(measure), List.of(staff), contact, contact, width, height);
        assertTrue(owned.notes().isEmpty());
        assertEquals(1, owned.marks().size());
        assertEquals(1, owned.marks().get(0).mark().kind());

        byte[] whole = paper.clone();
        for (int y = -5; y <= 5; y++) {
            for (int x = -9; x <= 9; x++) {
                float radius = x * x / 81f + y * y / 25f;
                if (radius >= .44f && radius <= 1)
                    whole[(bottom + 11 + y) * width + 135 + x] = 0;
            }
        }
        for (byte[] decoder : List.of(contact, whole)) {
            var retained = detector.reconcileStaffContact(
                    List.of(markBowl), List.of(measure), List.of(staff), decoder, whole, width, height);
            assertEquals(List.of(markBowl), retained.notes());
            assertTrue(retained.marks().isEmpty());
        }
    }

    @Test
    public void repeatedOrnatePedalStartRejectsOnlyTheAliasAndRetainsTheMark() throws Exception {
        int width = 420, height = 250, gap = 18, bottom = 115, prior = 54, target = 260, top = 185;
        var script = template(1);
        int scaledHeight = 39;
        int scaledWidth = 65;
        var scaled = new BufferedImage(scaledWidth, scaledHeight, BufferedImage.TYPE_BYTE_GRAY);
        var graphics = scaled.createGraphics();
        graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        graphics.drawImage(script, 0, 0, scaledWidth, scaledHeight, null);
        graphics.dispose();
        // Join the script and draw two enclosed counters in its leading curl.
        var pixels = scaled.getRaster();
        for (int y = 3; y <= 13; y++)
            for (int x = 7; x <= 23; x++) pixels.setSample(x, y, 0, 0);
        for (int y = 6; y <= 9; y++)
            for (int x : new int[]{8, 9, 10, 11, 17, 18, 19, 20}) pixels.setSample(x, y, 0, 255);
        for (int x = 54; x <= 61; x++) pixels.setSample(x, 35, 0, 0);


        int aliasX = target + 16, aliasY = top + 11, wholeX = 166, wholeY = top + 2;
        byte[] original = belowStaffPage(width, height, bottom, gap, wholeX, wholeY);
        byte[] decoder = original.clone();
        for (int left : new int[] {prior, target}) {
            for (int y = 0; y < scaledHeight; y++) {
                for (int x = 0; x < scaledWidth; x++) {
                    int ink = scaled.getRaster().getSample(x, y, 0);
                    original[(top + y) * width + left + x] = (byte) ink;
                    decoder[(top + y) * width + left + x] = (byte) (32 + ink * 223 / 255);
                }
            }
        }
        var alias = pedalCandidate(aliasX, aliasY, width, height);
        var real = pedalCandidate(wholeX, wholeY, width, height);
        var notes = List.of(alias, real);
        var staff = new PlayingTechniqueDetector.Staff(bottom - 4 * gap, bottom, gap, 1, 2);
        var measures = List.of(new MeasureRegion(.04f, .95f, .1f, .85f));
        var detector = GlyphResources.pedals();
        var result = detector.reconcileStaffContact(notes, measures, List.of(staff), decoder, original, width, height);
        assertEquals(List.of(real), result.notes());
        assertEquals(1, result.marks().size());
        assertEquals(1, result.marks().get(0).mark().kind());

        var single = detector.reconcileStaffContact(notes, measures, List.of(staff), original, original, width, height);
        assertEquals(notes, single.notes());
        assertTrue(single.marks().isEmpty());
        for (int left : new int[] {prior, target}) {
            byte[] missing = original.clone();
            for (int y = top; y < top + scaledHeight; y++)
                Arrays.fill(missing, y * width + left, y * width + left + scaledWidth, (byte) 255);
            for (int plane = 0; plane < 2; plane++) {
                var veto = detector.reconcileStaffContact(notes, measures, List.of(staff),
                        plane == 0 ? missing : decoder, plane == 1 ? missing : original, width, height);
                assertEquals(notes, veto.notes());
                assertTrue(veto.marks().isEmpty());
            }
        }
    }

    @Test
    public void detachedPedalReleaseOwnsAFalseWholeHeadOnlyOnBothRasters() throws Exception {
        int width = 340, height = 235, gap = 18, floor = 116;
        int left = 126, top = 143, aliasX = 142, aliasY = 169, wholeX = 203, wholeY = 170;
        var star = new BufferedImage(31, 33, BufferedImage.TYPE_BYTE_GRAY);
        var paint = star.createGraphics();
        paint.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        paint.drawImage(template(2), 0, 0, star.getWidth(), star.getHeight(), null);
        paint.dispose();

        byte[] paper = belowStaffPage(width, height, floor, gap, wholeX, wholeY);
        byte[] raw = paper.clone(), prepared = paper.clone();
        for (int y = 0; y < star.getHeight(); y++) {
            for (int x = 0; x < star.getWidth(); x++) {
                int ink = star.getRaster().getSample(x, y, 0);
                int at = (top + y) * width + left + x;
                raw[at] = (byte) ink;
                prepared[at] = (byte) (20 + ink * 235 / 255);
            }
        }
        var detector = GlyphResources.pedals();
        var alias = pedalCandidate(aliasX, aliasY, width, height);
        var whole = pedalCandidate(wholeX, wholeY, width, height);
        var stemmed = alias.withStemDirection(-1);
        var notes = List.of(alias, whole, stemmed);
        var measures = List.of(new MeasureRegion(.04f, .95f, .1f, .85f));
        var staffs = List.of(new PlayingTechniqueDetector.Staff(floor - 4 * gap, floor, gap, 1, 2));

        var owned = detector.reconcileStaffContact(notes, measures, staffs, prepared, raw, width, height);
        assertEquals(List.of(whole, stemmed), owned.notes());
        assertEquals(1, owned.marks().size());
        assertEquals(2, owned.marks().get(0).mark().kind());

        for (byte[][] pair : new byte[][][] {{prepared, paper}, {paper, raw}, {raw, raw}}) {
            var veto = detector.reconcileStaffContact(notes, measures, staffs, pair[0], pair[1], width, height);
            assertEquals(notes, veto.notes());
            assertTrue(veto.marks().isEmpty());
        }
    }

    private static byte[] belowStaffPage(int width, int height, int bottom, int gap, int wholeX, int wholeY) {
        byte[] gray = new byte[width * height];
        Arrays.fill(gray, (byte) 255);
        for (int y = bottom - 4 * gap; y <= bottom; y += gap)
            Arrays.fill(gray, y * width + 12, y * width + width - 12, (byte) 0);
        for (int y = -5; y <= 5; y++) {
            for (int x = -9; x <= 9; x++) {
                float radius = x * x / 81f + y * y / 25f;
                if (radius >= .44f && radius <= 1) gray[(wholeY + y) * width + wholeX + x] = 0;
            }
        }
        return gray;
    }

    private static ScoreNoteEvent pedalCandidate(int x, int y, int width, int height) {
        return new ScoreNoteEvent(0, (x / (float) width - .04f) / .91f, -7, 1, 2, y / (float) height,
                false, 0, 0, ScoreNoteEvent.ACCIDENTAL_FROM_KEY, ScoreNoteEvent.DURATION_WHOLE, 1, 0, 0,
                ScoreNoteEvent.CLEF_BASS, false, 0, false, 0, 0, 1, 0);
    }


    @Test
    public void blankStaffRulesAndDenseBlocksAreNotPedalSymbols() {
        for (int pattern = 0; pattern < 3; pattern++) {
            byte[] page = new byte[W * H];
            Arrays.fill(page, (byte) 255);
            if (pattern == 1)
                for (int row = 0; row < 5; row++)
                    for (int x = 20; x < 280; x++) page[(40 + row * 12) * W + x] = 0;
            if (pattern == 2)
                for (int y = 40; y < 76; y++) for (int x = 50; x < 115; x++) page[y * W + x] = 0;
            assertTrue(
                    "pattern=" + pattern,
                    GlyphResources.pedals().detect(page, W, H, 0, 0, W, H, 17.25f).isEmpty());
        }
    }
}
