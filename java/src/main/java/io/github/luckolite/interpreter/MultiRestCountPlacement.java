// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.List;

/** Staff position and ink ownership of printed multi-measure rest counts. */
final class MultiRestCountPlacement {
    private MultiRestCountPlacement() {}

    static boolean sameCountGlyph(
            MeasureNumberReconciler.NumberToken ocr, MeasureNumberReconciler.NumberToken shape) {
        float w = shape.right() - shape.left(), h = shape.bottom() - shape.top();
        float overlapW = Math.min(ocr.right(), shape.right()) - Math.max(ocr.left(), shape.left());
        float overlapH = Math.min(ocr.bottom(), shape.bottom()) - Math.max(ocr.top(), shape.top());
        return w > 0
                && h > 0
                && overlapW >= w * .9f
                && overlapH >= h * .9f
                && ocr.right() - ocr.left() <= w * 1.8f
                && ocr.bottom() - ocr.top() <= h * 1.8f;
    }

    static boolean centeredCount(MeasureNumberReconciler.NumberToken count, MeasureRegion parent) {
        float centerX = (count.left() + count.right()) * .5f;
        float centerY = (count.top() + count.bottom()) * .5f;
        return Math.abs(centerX - (parent.left() + parent.right()) * .5f)
                        <= (parent.right() - parent.left()) * .2f
                && centerY >= parent.top() - (parent.bottom() - parent.top()) * .20f
                && centerY <= parent.bottom();
    }

    static List<MeasureNumberReconciler.NumberToken> nearbyRestCounts(
            MeasureRegion parent, List<MeasureNumberReconciler.NumberToken> tokens) {
        float span = parent.right() - parent.left();
        float middle = (parent.left() + parent.right()) * .5f;
        float rangeTop = parent.top() - (parent.bottom() - parent.top()) * .35f;
        return tokens.stream().filter(token -> token.value() >= 2 && token.value() <= 32
                && Math.abs((token.left() + token.right()) * .5f - middle) <= span * .23f
                && (token.top() + token.bottom()) * .5f >= rangeTop
                && (token.top() + token.bottom()) * .5f <= parent.bottom()).toList();
    }

    static int countGlyphHeads(
            MeasureNumberReconciler.NumberToken token,
            byte[] labels,
            int width,
            int height,
            MeasureRegion region) {
        if (token == null) return 0;
        float left = Math.max(region.left(), token.left()),
                right = Math.min(region.right(), token.right());
        float top = Math.max(region.top(), token.top()),
                bottom = Math.min(region.bottom(), token.bottom());
        return left >= right || top >= bottom
                ? 0
                : countLabel(
                        labels,
                        width,
                        height,
                        new MeasureRegion(left, right, top, bottom),
                        OmrMeasurePostProcessor.NOTEHEAD);
    }

    static boolean aboveStaff(
            MeasureNumberReconciler.NumberToken token,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            MeasureRegion region) {
        int left = Math.round(region.left() * width),
                right = Math.min(width - 1, Math.round(region.right() * width));
        for (int y = Math.round(region.top() * height);
                y < Math.min(height, Math.round(region.bottom() * height));
                y++) {
            int ink = 0;
            for (int x = left; x <= right; x++)
                if (labels[y * width + x] == OmrMeasurePostProcessor.STAFF) ink++;
            if (ink > (right - left) * .55f)
                return countAboveRule(token, labels, gray, width, height, y);
        }
        // The model can omit every staff rule in a silent measure. Require a
        // complete printed five-line group rather than accepting an isolated bar.
        int top = MultiRestBarGeometry.clamp(Math.round(region.top() * height), 0, height - 1);
        int bottom = MultiRestBarGeometry.clamp(Math.round(region.bottom() * height), top, height - 1);
        left = MultiRestBarGeometry.clamp(left, 0, width - 1);
        right = MultiRestBarGeometry.clamp(right, left, width - 1);
        int w = right - left + 1, h = bottom - top + 1;
        byte[] crop = new byte[w * h];
        for (int y = 0; y < h; y++)
            System.arraycopy(gray, (top + y) * width + left, crop, y * w, w);
        int first =
                RawStaffLineDetector.detect(crop, w, h).stream()
                        .mapToInt(RawStaffLineDetector.StaffLines::top)
                        .min()
                        .orElse(-1);
        if (first >= 0) return countAboveRule(token, labels, gray, width, height, top + first);
        // A sloping five-line group may disappear in the horizontal staff projection.
        float gap = (bottom - top + 1) / 9.5f;
        if (gap < 7 || gap > 36) return false;
        float center = (token.left() + token.right()) * width * .5f;
        var staff = PrintedDirectionStaff.printedRules(gray, width, height, center,
                bottom - gap * 2.1f, gap);
        return staff != null && countAboveRule(token, labels, gray, width, height,
                Math.round(staff[0] - 4 * staff[1]));
    }

    static boolean countAboveRule(
            MeasureNumberReconciler.NumberToken token,
            byte[] labels,
            byte[] gray,
            int width,
            int height,
            int ruleY) {
        if (token.bottom() * height < ruleY) return true;
        float tokenHeight = (token.bottom() - token.top()) * height;
        // OCR padding may include the top rule, but the glyph must remain detached above it.
        if (tokenHeight <= 0 || token.bottom() * height - ruleY > Math.max(1, tokenHeight * .12f))
            return false;
        int left = MultiRestBarGeometry.clamp(Math.round(token.left() * width), 0, width - 1);
        int right = MultiRestBarGeometry.clamp(Math.round(token.right() * width), left, width - 1);
        int searchTop =
                MultiRestBarGeometry.clamp((int) Math.ceil(token.top() * height + tokenHeight * .65f), 0, height - 1);
        int gap = 0;
        for (int y = searchTop; y < Math.min(height, ruleY); y++) {
            boolean empty = true;
            for (int x = left; x <= right; x++)
                if ((gray[y * width + x] & 255) <= 165) {
                    empty = false;
                    break;
                }
            gap = empty ? gap + 1 : 0;
            if (gap < 2) continue;
            // Never subtract a real notehead lying on the rule as OCR-count contamination.
            for (int yy = y + 1;
                    yy <= Math.min(height - 1, Math.round(token.bottom() * height));
                    yy++)
                for (int x = left; x <= right; x++)
                    if (labels[yy * width + x] == OmrMeasurePostProcessor.NOTEHEAD) return false;
            return true;
        }
        return false;
    }

    static int countLabel(
            byte[] labels, int width, int height, MeasureRegion region, byte wanted) {
        int left = MultiRestBarGeometry.clamp(Math.round(region.left() * width), 0, width - 1);
        int right = MultiRestBarGeometry.clamp(Math.round(region.right() * width), left, width - 1);
        int top = MultiRestBarGeometry.clamp(Math.round(region.top() * height), 0, height - 1);
        int bottom = MultiRestBarGeometry.clamp(Math.round(region.bottom() * height), top, height - 1);
        int count = 0;
        for (int y = top; y <= bottom; y++)
            for (int x = left; x <= right; x++) if (labels[y * width + x] == wanted) count++;
        return count;
    }
}
