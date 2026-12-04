// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import org.junit.Test;
import static org.junit.Assert.*;

public class RecessedTupletThreeTest {
    @Test
    public void onlyTheOpenTwoBowlDigitCanUseThisFallback() throws Exception {
        var font = Font.createFont(Font.TRUETYPE_FONT, CurledTupletThreeTest.fontFile().toFile())
                .deriveFont(48f);
        for (int digit = 0; digit <= 9; digit++) {
            byte[] gray = raster(font, digit);
            var components = RawNumeralComponents.captureLongWindow(
                    gray, 100, 100, 0, 0, 99, 99, 165).components();
            assertEquals("Bravura digit " + digit, digit == 3,
                    components.stream().anyMatch(component -> CurledTupletThree.matches(component, 100)));
        }
    }

    @Test
    public void aNumeralWithoutBeamOwnershipIsRejected() throws Exception {
        var font = Font.createFont(Font.TRUETYPE_FONT, CurledTupletThreeTest.fontFile().toFile())
                .deriveFont(48f);
        byte[] gray = raster(font, 3);
        assertNotNull(CurledTupletThree.find(gray, 100, 100, 24, 55, 6, 9, 16, -1,
                component -> true));
        assertNull(CurledTupletThree.find(gray, 100, 100, 24, 55, 6, 9, 16, -1,
                component -> false));
    }

    private static byte[] raster(Font font, int digit) {
        var image = new BufferedImage(100, 100, BufferedImage.TYPE_BYTE_GRAY);
        var g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 100, 100);
            g.setColor(Color.BLACK);
            g.setFont(font);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawString(String.valueOf((char) (0xe880 + digit)), 30, 70);
        } finally {
            g.dispose();
        }
        byte[] gray = new byte[10000];
        for (int y = 0; y < 100; y++)
            for (int x = 0; x < 100; x++)
                gray[y * 100 + x] = (byte) image.getRaster().getSample(x, y, 0);
        return gray;
    }
}
