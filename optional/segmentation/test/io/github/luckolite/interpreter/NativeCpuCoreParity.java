// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;

/** Compare the cropped CPU model with stock inference on a generated page. */
public final class NativeCpuCoreParity {
    private static final int SIZE = 320 + 8 * 192;

    private NativeCpuCoreParity() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("Supply the pinned stock ONNX model");
        Path model = Path.of(args[0]);
        byte[] gray = fixture();
        var starts = SegmentationTiles.tileStarts(SIZE);
        var plan = CroppedTilePlan.create(gray, SIZE, SIZE, starts, starts);
        if (plan == null || plan.window != CroppedTilePlan.CORE || plan.croppedCount < 32)
            throw new AssertionError("Generated page must exercise the core route");

        byte[] stock;
        try (var segmenter = new NativeSegmentation(model)) {
            stock = segmenter.predict(gray, SIZE, SIZE);
        }
        PrintStream original = System.err;
        var diagnostics = new ByteArrayOutputStream();
        byte[] cropped;
        try (var capture = new PrintStream(diagnostics, true, StandardCharsets.UTF_8)) {
            System.setErr(capture);
            cropped = NativeCroppedSegmentation.predict(model, gray, SIZE, SIZE);
        } finally {
            System.setErr(original);
        }
        if (!diagnostics.toString(StandardCharsets.UTF_8).contains("SEGMENTATION_CORE tiles="))
            throw new AssertionError("Expected the core route. " + diagnostics.toString(StandardCharsets.UTF_8));
        int changed = Arrays.mismatch(stock, cropped);
        if (changed != -1) throw new AssertionError("First changed label at " + changed);
        long ink = 0;
        for (byte label : stock) if (label != 0) ink++;
        if (ink == 0) throw new AssertionError("Generated page needs a nonempty mask");
        System.out.println("PASS generated CPU core mask, " + SIZE * SIZE + " pixels, "
                + plan.croppedCount + " cropped tiles, " + ink + " nonbackground labels");
    }

    private static byte[] fixture() {
        var gray = new byte[SIZE * SIZE];
        Arrays.fill(gray, (byte) 255);
        for (int tileY = 192; tileY <= SIZE - 320 - 192; tileY += 192) {
            for (int tileX = 192; tileX <= SIZE - 320 - 192; tileX += 192) {
                int y = tileY + 152;
                int x = tileX + 146;
                for (int line = 0; line < 5; line++) {
                    int from = (y + 4 * line) * SIZE + x;
                    Arrays.fill(gray, from, from + 28, (byte) 0);
                }
                for (int dy = 0; dy < 4; dy++) {
                    int head = (y + 7 + dy) * SIZE + x + 12;
                    Arrays.fill(gray, head, head + 6, (byte) 0);
                }
                for (int dy = -4; dy < 8; dy++) {
                    gray[(y + dy) * SIZE + x + 17] = 0;
                }
            }
        }
        return gray;
    }
}
