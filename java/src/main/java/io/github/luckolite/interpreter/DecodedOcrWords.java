// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

/** Turns aligned CTC tokens into bounded words and symbols. */
final class DecodedOcrWords {
    private DecodedOcrWords() {}

    static List<OcrText.Element> words(
            OcrCtcDecoder.Result decoded,
            OcrText.Box line,
            int steps,
            int paddedWidth,
            int contentWidth,
            int rasterWidth,
            IntPredicate isInk) {
        var result = new ArrayList<OcrText.Element>();
        var symbols = new ArrayList<OcrText.Symbol>();
        var text = new StringBuilder();
        var tokens = decoded.tokens();
        double unit;
        int wordLeft, wordRight;
        if (PortableOcr.TIGHTENS_WORDS_DURING_ASSEMBLY) {
            unit = (double) paddedWidth / contentWidth * line.width() / steps;
            wordLeft = 0;
            wordRight = 0;
        }
        for (int i = 0; i <= tokens.size(); i++) {
            if (i == tokens.size() || tokens.get(i).text().isBlank()) {
                if (!symbols.isEmpty()) {
                    if (PortableOcr.TIGHTENS_WORDS_DURING_ASSEMBLY) {
                        var wordBox = new OcrText.Box(wordLeft, line.top, wordRight, line.bottom);
                        result.add(
                                new OcrText.Element(
                                        text.toString(),
                                        inkBounds(rasterWidth, wordBox, isInk),
                                        symbols));
                        // Element snapshots its symbols, so the next word can reuse the buffer.
                        symbols.clear();
                    } else {
                        var first = symbols.get(0).box();
                        var last = symbols.get(symbols.size() - 1).box();
                        result.add(new OcrText.Element(
                                text.toString(),
                                new OcrText.Box(first.left, line.top, last.right, line.bottom),
                                symbols));
                        symbols = new ArrayList<>();
                    }
                    text.setLength(0);
                }
                continue;
            }
            var token = tokens.get(i);
            double center = (token.startStep() + token.endStep()) * .5;
            double begin =
                    i == 0
                            ? 0
                            : (tokens.get(i - 1).startStep()
                                            + tokens.get(i - 1).endStep()
                                            + 2 * center)
                                    / 4;
            double end =
                    i + 1 == tokens.size()
                            ? steps
                            : (tokens.get(i + 1).startStep()
                                            + tokens.get(i + 1).endStep()
                                            + 2 * center)
                                    / 4;
            if (!PortableOcr.TIGHTENS_WORDS_DURING_ASSEMBLY) unit = (double) paddedWidth / contentWidth * line.width() / steps;
            int l =
                    Math.max(
                            line.left,
                            Math.min(line.right - 1, line.left + (int) Math.floor(begin * unit)));
            int r = Math.max(l + 1, Math.min(line.right, line.left + (int) Math.ceil(end * unit)));
            if (PortableOcr.TIGHTENS_WORDS_DURING_ASSEMBLY) {
                if (symbols.isEmpty()) wordLeft = l;
                wordRight = r;
                var symbolBox = new OcrText.Box(l, line.top, r, line.bottom);
                symbols.add(new OcrText.Symbol(token.text(), inkBounds(rasterWidth, symbolBox, isInk)));
            } else {
                symbols.add(new OcrText.Symbol(token.text(), new OcrText.Box(l, line.top, r, line.bottom)));
            }
            text.append(token.text());
        }
        return result;
    }

    static OcrText.Box inkBounds(int width, OcrText.Box region, IntPredicate isInk) {
        int l = region.right, r = -1, t = region.bottom, b = -1;
        // A row's outermost ink is sufficient to update the crop bounds.
        for (int y = region.top; y < region.bottom; y++) {
            int row = y * width;
            int first = region.left;
            while (first < region.right && !isInk.test(row + first)) first++;
            if (first == region.right) continue;
            l = Math.min(l, first);
            t = Math.min(t, y);
            b = y;
            int last = region.right - 1;
            while (last > r && last > first && !isInk.test(row + last)) last--;
            r = Math.max(r, last);
        }
        return r < l ? region : new OcrText.Box(l, t, r + 1, b + 1);
    }
}
