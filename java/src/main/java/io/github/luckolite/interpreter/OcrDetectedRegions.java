// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Maps region bounds and groups completed OCR lines in reading order. */
final class OcrDetectedRegions {
    private OcrDetectedRegions() {}

    static OcrText.Box detectorBox(
            int l, int t, int r, int b, int width, int height, int mw, int mh) {
        double margin = (r - l + 1.0) * (b - t + 1) * 1.5 / (2 * (r - l + b - t + 2));
        int left = Math.max(0, (int) Math.floor((l - margin) * width / mw));
        int right = Math.min(width, (int) Math.ceil((r + 1 + margin) * width / mw));
        int top = Math.max(0, (int) Math.floor((t - margin) * height / mh));
        int bottom = Math.min(height, (int) Math.ceil((b + 1 + margin) * height / mh));
        return right > left && bottom > top ? new OcrText.Box(left, top, right, bottom) : null;
    }

    static List<OcrText.Box> splitStackedBox(OcrText.Box box, int middle) {
        return List.of(
                new OcrText.Box(box.left, box.top, box.right, middle),
                new OcrText.Box(box.left, middle, box.right, box.bottom));
    }

    static OcrText groupLines(ArrayList<OcrText.Line> lines) {
        lines.sort(
                Comparator.comparingInt((OcrText.Line l) -> l.box().top)
                        .thenComparingInt(l -> l.box().left));
        var blocks = PortableOcr.PRESIZES_DETECTED_BLOCKS
                ? new ArrayList<OcrText.Block>(lines.size()) : new ArrayList<OcrText.Block>();
        var text = new StringBuilder();
        for (var line : lines) {
            if (text.length() > 0) text.append('\n');
            text.append(line.text());
            blocks.add(new OcrText.Block(line.text(), line.box(), List.of(line)));
        }
        return new OcrText(text.toString(), blocks, OcrText.Grouping.DETECTED_LINES);
    }
}
