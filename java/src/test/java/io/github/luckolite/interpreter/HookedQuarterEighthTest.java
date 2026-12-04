// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.awt.Color;
import java.awt.Font;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Arrays;
import org.junit.Test;
import static org.junit.Assert.*;

public class HookedQuarterEighthTest {
    @Test
    public void bothHooksAreRequiredForANumeralNearTheAttacks() throws Exception {
        int width = 180, height = 155;
        var image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        var g = image.createGraphics();
        try {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.setColor(Color.BLACK);
            g.setFont(Font.createFont(Font.TRUETYPE_FONT, CurledTupletThreeTest.fontFile().toFile())
                    .deriveFont(48f));
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.drawString("\ue883", 75, 111);
            g.fillRect(48, 90, 3, 15);
            g.fillRect(48, 102, 24, 3);
            g.fillRect(94, 102, 27, 3);
            g.fillRect(118, 90, 3, 15);
        } finally {
            g.dispose();
        }
        byte[] gray = new byte[width * height];
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++)
                gray[y * width + x] = (byte) image.getRaster().getSample(x, y, 0);
        assertNotNull(HookedQuarterEighth.find(gray, width, height, 61, 108, 60, 64, 16, -1));
        byte[] shared = gray.clone();
        for (int y = 103; y <= 115; y++)
            Arrays.fill(shared, y * width + 48, y * width + 51, (byte) 0);
        for (int y = 114; y <= 116; y++)
            Arrays.fill(shared, y * width + 33, y * width + 51, (byte) 0);
        assertNull(HookedQuarterEighth.find(shared, width, height, 61, 108, 60, 64, 16, -1));
        assertNotNull(HookedQuarterEighth.findRestBracket(shared, width, height, 61, 108, 60, 64, 16, -1));
        for (int y = 89; y < 102; y++)
            Arrays.fill(shared, y * width + 118, y * width + 121, (byte) 255);
        assertNull(HookedQuarterEighth.findRestBracket(shared, width, height, 61, 108, 60, 64, 16, -1));

        for (int x : new int[] {48, 118}) {
            byte[] changed = gray.clone();
            for (int y = 89; y < 102; y++)
                Arrays.fill(changed, y * width + x, y * width + x + 3, (byte) 255);
            assertNull(HookedQuarterEighth.find(changed, width, height, 61, 108, 60, 64, 16, -1));
        }
    }
}
