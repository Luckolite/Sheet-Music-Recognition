// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Checks whether a dot-window component belongs to a sign, fingering, or ledger line. */
final class WrappedTripletDotOwnership {
    private WrappedTripletDotOwnership() {}

    static boolean sharpOwnsDot(
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            float headX,
            float headY,
            WrappedTripletDotInk.Center core,
            float nextX,
            float nextY,
            float gap) {
        if (nextX - core.x() < gap * 1.35f
                || nextX - core.x() > gap * 2.15f
                || core.y() - nextY < gap * .80f
                || core.y() - nextY > gap * 1.55f
                || !OmrScoreInterpreter.printedSharpBeforeDyad(
                        gray, width, height, core.x(), nextX, nextY, gap)) return false;
        int label = labels[core.y() * width + core.x()] & 255;
        if (label == OmrMeasurePostProcessor.CLEF_OR_KEY) return true;
        if (label != OmrMeasurePostProcessor.SYMBOL || Math.abs(headY - core.y()) > gap * .24f)
            return false;
        int left = Math.round(headX + gap * .46f);
        for (int y = core.y() - 1; y <= core.y() + 1; y++) {
            boolean linked = true;
            for (int x = left; x <= core.x(); x++) linked &= (gray[y * width + x] & 255) < 155;
            if (linked) return true;
        }
        return false;
    }

    /** A printed sharp can sit slightly off-center in the apparent dot window. */
    static boolean closedBarSharpOwnsDot(
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            WrappedTripletDotInk.Center core,
            float nextX,
            float nextY,
            float gap) {
        int y = core.y();
        int offset = y * width;
        if (labels[offset + core.x()] != OmrMeasurePostProcessor.CLEF_OR_KEY
                || nextX - core.x() < gap * 1.35f
                || nextX - core.x() > gap * 2.15f
                || y - nextY < gap * .80f
                || y - nextY > gap * 1.55f) return false;
        int tolerance = Math.round(gap * .12f);
        int left = Math.max(0, core.x() - tolerance);
        int right = Math.min(width - 1, core.x() + tolerance);
        for (int x = left; x <= right; x++) {
            if (labels[offset + x] == OmrMeasurePostProcessor.CLEF_OR_KEY
                    && (gray[offset + x] & 255) < 150
                    && OmrScoreInterpreter.printedSharpBeforeDyad(
                            gray, width, height, x, nextX, nextY, gap)) return true;
        }
        return false;
    }

    /** A short, head-connected ledger tip belongs to the printed pitch. */
    static boolean highLedgerOwnsDot(
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            MeasureRegion bar,
            float headX,
            float headY,
            WrappedTripletDotInk.Center core,
            float gap) {
        float staffTop = bar.bottom() * height - gap * 6.1f;
        return headY < staffTop - gap * .8f
                && labels[core.y() * width + core.x()] == OmrMeasurePostProcessor.SYMBOL
                && Math.abs(headY - core.y()) <= gap * .25f
                && WrappedTripletDotOwnership.headConnectedLedger(gray, width, height, headX, headY, core, gap, .48f);
    }

    /** The dot-window stroke belongs to the next attack's literal natural sign. */
    static boolean naturalOwnsDot(
            byte[] gray,
            byte[] labels,
            int width,
            int height,
            WrappedTripletDotInk.Center core,
            float nextX,
            float nextY,
            float gap) {
        if (labels == null || labels.length != gray.length || gap < 6 || gap > 32
                || nextX - core.x() < gap * .94f || nextX - core.x() > gap * 2.30f
                || Math.abs(nextY - core.y()) > gap * 1.48f
                || labels[core.y() * width + core.x()] != OmrMeasurePostProcessor.CLEF_OR_KEY)
            return false;
        int left = Math.max(0, Math.round(nextX - gap * 3.10f));
        int top = Math.max(0, Math.round(nextY - gap * 2.22f));
        int right = Math.min(width - 1, Math.round(nextX - gap * .64f));
        int bottom = Math.min(height - 1, Math.round(nextY + gap * 1.92f));
        if (core.x() < left || core.x() > right || core.y() < top || core.y() > bottom)
            return false;
        int w = right - left + 1, h = bottom - top + 1;
        byte[] semantic = new byte[w * h];
        java.util.Arrays.fill(semantic, (byte) 255);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int source = (top + y) * width + left + x;
                if (labels[source] == OmrMeasurePostProcessor.CLEF_OR_KEY
                        && (gray[source] & 255) < 170) semantic[y * w + x] = 0;
            }
        }
        var components = RawNumeralComponents.capture(
                semantic, w, h, 0, 0, w - 1, h - 1, () -> {}, () -> {});
        int corePixel = (core.y() - top) * w + core.x() - left;
        for (var glyph : components.components()) {
            boolean containsCore = false;
            for (int i = 0; i < glyph.size(); i++) containsCore |= glyph.pixel(i) == corePixel;
            if (!containsCore) continue;
            java.util.Arrays.fill(semantic, (byte) 255);
            for (int i = 0; i < glyph.size(); i++) semantic[glyph.pixel(i)] = 0;
            return OmrScoreInterpreter.provesNaturalMeterInk(
                    semantic, w, h, glyph.left, glyph.right, nextY - top, gap, h + 1);
        }
        return false;
    }

    static boolean fingeringThreeOwnsDot(
            byte[] gray,
            int width,
            int height,
            float left,
            float right,
            float headX,
            float headY,
            ScoreNoteEvent next,
            float gap) {
        if (next.stemDirection() != -1 || next.visualSize() != ScoreNoteEvent.VisualSize.FULL)
            return false;
        float nextX = left + (right - left) * next.positionInMeasure();
        float nextY = next.pageY() * height;
        if (nextX - headX < gap * 1.65f
                || nextX - headX > gap * 2.45f
                || nextY - headY < gap * 1.05f
                || nextY - headY > gap * 1.75f
                || WrappedTripletDotInk.uniqueCore(gray, width, height, headX, headY, nextX, gap)
                        != null) return false;
        int l = Math.round(nextX - gap * .84f), r = Math.round(nextX + gap * .84f);
        int t = Math.round(nextY - gap * 2.65f), b = Math.round(nextY - gap * .66f);
        if (l < 0 || r >= width || t < 0 || b >= height) return false;
        var shape =
                RawNumeralComponents.capture(
                        gray, width, height, l, t, r, b, 139, () -> {}, () -> {});
        int owners = 0;
        for (var ink : shape.components()) {
            float x = (ink.left + ink.right) * .5f;
            float y = (ink.top + ink.bottom) * .5f;
            if (ink.left <= l
                    || ink.right >= r
                    || ink.top <= t
                    || ink.bottom >= b
                    || Math.abs(x - nextX) > gap * .35f
                    || Math.abs(y - headY) > gap * .39f
                    || ink.bottom - ink.top + 1 < gap * .7f
                    || ink.bottom - ink.top + 1 > gap * 1.5f
                    || !TripletRhythmDetector.isIsolatedThree(ink, width)) continue;
            owners++;
        }
        return owners == 1;
    }

    static boolean headConnectedLedger(
            byte[] gray,
            int width,
            int height,
            float headX,
            float headY,
            WrappedTripletDotInk.Center core,
            float gap,
            float maxTip) {
        int left = Math.round(headX - gap), right = Math.round(core.x() + gap * .4f);
        int top = Math.round(Math.min(core.y(), headY) - gap * .65f);
        int bottom = Math.round(Math.max(core.y(), headY) + gap * .65f);
        if (left < 0 || right >= width || top < 0 || bottom >= height) return false;
        var graph =
                RawNumeralComponents.capture(
                        gray, width, height, left, top, right, bottom, 100, () -> {}, () -> {});
        int radius = Math.max(1, Math.round(gap * .13f));
        int cx = Math.round(headX), cy = Math.round(headY);
        int leftLedger = Math.round(headX - gap * .60f);
        int dark = 0;
        for (int x = leftLedger; x < cx; x++) {
            for (int y = core.y() - 2; y <= core.y() + 2; y++) {
                if ((gray[y * width + x] & 255) > 120) continue;
                dark++;
                break;
            }
        }
        if (dark < (cx - leftLedger) * .83f) return false;
        if (!WrappedTripletRailInk.taperingLedgerTip(gray, width, headX, core, gap, maxTip)) return false;
        for (var glyph : graph.components()) {
            if (core.x() < glyph.left
                    || core.x() > glyph.right
                    || core.y() < glyph.top
                    || core.y() > glyph.bottom
                    || glyph.left > leftLedger + 1
                    || glyph.size() < gap * gap * .55f) continue;
            int center = 0;
            boolean containsCore = false;
            for (int i = 0; i < glyph.size(); i++) {
                int pixel = glyph.pixel(i), x = pixel % width, y = pixel / width;
                containsCore |= x == core.x() && y == core.y();
                if (Math.abs(x - cx) <= radius && Math.abs(y - cy) <= radius) center++;
            }
            if (containsCore && center >= radius * radius * 4) return true;
        }
        return false;
    }
}
