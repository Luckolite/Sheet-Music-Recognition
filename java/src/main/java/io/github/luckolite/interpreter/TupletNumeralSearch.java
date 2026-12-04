// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import io.github.luckolite.interpreter.TripletRhythmDetector.Glyph;
import java.util.ArrayList;

/** Contrast retries and local context for printed tuplet numeral candidates. */
final class TupletNumeralSearch {
    private TupletNumeralSearch() {}

    /** Runs only after the entire original recognizer, including deferred consensus, failed. */
    private static Glyph literalFallback(
            PrintedTupletBeamOwner.LiteralProof literal,
            Glyph[] pending,
            int[] levels,
            int count,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary) {
        if (!literal.reserve(16L + count + 16L * count * count)) return null;
        boolean[] qualified = new boolean[count];
        Glyph independentConsensus = null;
        for (int i = 0; i < count; i++) {
            Glyph found = pending[i];
            if (!Float.isFinite(
                    literal.distance(found.left(), found.top(), found.right(), found.bottom())))
                continue;
            qualified[i] = true;
            for (int earlier = 0; earlier < i; earlier++)
                if (qualified[earlier]
                        && levels[earlier] != levels[i]
                        && Math.abs(pending[earlier].left() - found.left()) <= gap * .25f
                        && Math.abs(pending[earlier].right() - found.right()) <= gap * .25f
                        && Math.abs(pending[earlier].top() - found.top()) <= gap * .25f
                        && Math.abs(pending[earlier].bottom() - found.bottom()) <= gap * .25f)
                    return found;
            if (independentConsensus != null) continue;
            var window =
                    literal.numeralWindow(found.left(), found.top(), found.right(), found.bottom());
            if (window == null) continue;
            Glyph independent =
                    TripletRhythmDetector.findPrintedNumeral(
                            window.pixels(),
                            window.width(),
                            window.height(),
                            firstX - window.left(),
                            lastX - window.left(),
                            firstY - window.top(),
                            lastY - window.top(),
                            gap,
                            shortNotes,
                            headX - window.left(),
                            headY - window.top(),
                            number,
                            boundedSecondary,
                            glyph -> true);
            int area = 0;
            for (byte pixel : window.pixels()) if (pixel == 0) area++;
            boolean four =
                    independent != null
                            && TupletNumeralShapes.completeFourCrossbar(
                                    window.pixels(),
                                    window.width(),
                                    area,
                                    independent.left(),
                                    independent.top(),
                                    independent.right() - independent.left() + 1,
                                    independent.bottom() - independent.top() + 1);
            if (independent != null
                    && !four
                    && Math.abs(independent.left() + window.left() - found.left()) <= gap * .25f
                    && Math.abs(independent.right() + window.left() - found.right()) <= gap * .25f
                    && Math.abs(independent.top() + window.top() - found.top()) <= gap * .25f
                    && Math.abs(independent.bottom() + window.top() - found.bottom()) <= gap * .25f)
                independentConsensus = found;
        }
        return literal.work.exhausted ? null : independentConsensus;
    }

    static Glyph findContrastedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number) {
        return findContrastedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                number,
                false);
    }

    static Glyph findContrastedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary) {
        return findContrastedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                number,
                boundedSecondary,
                glyph -> true);
    }

    static Glyph findContrastedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary,
            java.util.function.Predicate<Glyph> ownership) {
        return findContrastedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                number,
                boundedSecondary,
                ownership,
                glyph -> false);
    }

    static Glyph findContrastedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary,
            java.util.function.Predicate<Glyph> ownership,
            java.util.function.Predicate<Glyph> physicalGroupContext) {
        return findContrastedNumeral(
                gray,
                width,
                height,
                firstX,
                lastX,
                firstY,
                lastY,
                gap,
                shortNotes,
                headX,
                headY,
                number,
                boundedSecondary,
                ownership,
                physicalGroupContext,
                null);
    }

    static Glyph findContrastedNumeral(
            byte[] gray,
            int width,
            int height,
            float firstX,
            float lastX,
            float firstY,
            float lastY,
            float gap,
            boolean shortNotes,
            float headX,
            float headY,
            int number,
            boolean boundedSecondary,
            java.util.function.Predicate<Glyph> ownership,
            java.util.function.Predicate<Glyph> physicalGroupContext,
            PrintedTupletBeamOwner.LiteralProof literal) {
        boolean[] fourCandidate = number == 3 ? new boolean[1] : null;
        Glyph normal =
                TripletRhythmDetector.findPrintedNumeral(
                        gray,
                        width,
                        height,
                        firstX,
                        lastX,
                        firstY,
                        lastY,
                        gap,
                        shortNotes,
                        headX,
                        headY,
                        number,
                        boundedSecondary,
                        ownership, 8, glyph -> false, fourCandidate);
        if (normal != null
                && TupletNumeralInk.hasGlyphContrast(
                        gray,
                        width,
                        height,
                        normal.left(),
                        normal.top(),
                        normal.right(),
                        normal.bottom(),
                        gap)
                && (boundedSecondary
                        || validNumeralContext(
                                gray, width, height, normal, firstX, lastX, gap, number)))
            return normal;
        // Photometric retries may remove a four's pale crossbar. Keep the complete
        // original component and its unchanged physical ownership authoritative.
        Glyph originalFour =
                number == 3 && (normal != null || fourCandidate[0])
                        ? TripletRhythmDetector.findPrintedNumeral(
                                gray,
                                width,
                                height,
                                firstX,
                                lastX,
                                firstY,
                                lastY,
                                gap,
                                shortNotes,
                                headX,
                                headY,
                                4,
                                boundedSecondary,
                                ownership)
                        : null;
        Glyph candidate = null;
        int candidateLevel = -1;
        // Keep legacy successful returns first. A noisy first accepted outline must
        // not hide agreement between two later, independently thresholded outlines.
        int[] levels = {165, 140, 120, 190, 210, 150};
        Glyph[] admitted = new Glyph[2 * levels.length];
        int[] admittedLevels = new int[admitted.length];
        int admittedCount = 0;
        Glyph deferredConsensus = null;
        boolean pendingEnabled = literal != null && literal.reserve(64);
        Glyph[] pending = pendingEnabled ? new Glyph[admitted.length] : null;
        int[] pendingLevels = pendingEnabled ? new int[admitted.length] : null;
        int pendingCount = 0;
        var crop = TupletNumeralInk.crop(gray, width, height, firstX, lastX, firstY, lastY, gap);
        var retryMemo = crop == null ? null : TupletNumeralInk.activeRetryMemo(crop.gray());
        var search = retryMemo == null ? null : new TupletNumeralInk.RetryGeometry(width,
                crop.left(), crop.top(), crop.width(), crop.height(), firstX, lastX, firstY,
                lastY, gap, headX, headY, shortNotes, number, boundedSecondary);
        // Equal effective thresholds have the same binary ink. Keep the requested
        // levels and ownership call order for consensus and budget accounting.
        int[] thresholds = new int[levels.length];
        if (crop != null)
            for (int i = 0; i < levels.length; i++) thresholds[i] = crop.effectiveThreshold(levels[i]);
        // Keep cross-pass masks only for small crops to bound retained pixel storage.
        var unchanged = crop != null && (long) crop.width() * crop.height() <= 16_384
                ? new TupletNumeralInk.Window[levels.length] : null;
        boolean[] consultedOwner = {false};
        int crossPassMisses = 0;
        int paperIndex = -1;
        if (crop != null)
            for (int i = 0; i < levels.length; i++)
                if (levels[i] >= crop.paperLimit()) {
                    paperIndex = i;
                    break;
                }
        for (int pass = 0; crop != null && crop.paperLimit() >= 100 && pass < 2; pass++) {
            TupletNumeralInk.Window paperLimited = null;
            int misses = 0;
            for (int retryIndex = 0; retryIndex < levels.length; retryIndex++) {
                int level = levels[retryIndex], threshold = thresholds[retryIndex];
                if (threshold < 0) continue;
                int key = 0;
                while (thresholds[key] != threshold) key++;
                int retryBit = 1 << key;
                if ((misses & retryBit) != 0 || (pass != 0 && (crossPassMisses & retryBit) != 0))
                    continue;
                var retryKey = search == null ? null : new TupletNumeralInk.RetryKey(
                        search, threshold, pass != 0);
                if (retryMemo != null) {
                    var known = retryMemo.find(retryKey);
                    if (known != null) {
                        misses |= retryBit;
                        if (pass == 0 && known == TupletNumeralInk.RetryMiss.UNCHANGED_EDGES)
                            crossPassMisses |= retryBit;
                        continue;
                    }
                }
                var saved = unchanged == null ? null : unchanged[key];
                TupletNumeralInk.Window local;
                if (paperIndex >= 0 && threshold == thresholds[paperIndex]) {
                    if (paperLimited == null)
                        paperLimited = saved != null ? saved : crop.window(level, pass != 0);
                    local = paperLimited;
                } else {
                    local = saved != null ? saved : crop.window(level, pass != 0);
                }
                if (local == null) continue;
                if (pass == 0 && unchanged != null && !local.hasRuleEdges()) unchanged[key] = local;
                consultedOwner[0] = false;
                Glyph retry =
                        TripletRhythmDetector.findPrintedNumeral(
                                local.pixels(),
                                local.width(),
                                local.height(),
                                firstX - local.left(),
                                lastX - local.left(),
                                firstY - local.top(),
                                lastY - local.top(),
                                gap,
                                shortNotes,
                                headX - local.left(),
                                headY - local.top(),
                                number,
                                boundedSecondary,
                                glyph -> {
                                    consultedOwner[0] = true;
                                    return ownership.test(
                                                new Glyph(
                                                        glyph.left() + local.left(),
                                                                glyph.top() + local.top(),
                                                        glyph.right() + local.left(),
                                                                glyph.bottom() + local.top()));
                                });
                if (retry == null && !consultedOwner[0]) {
                    if (retryMemo != null) retryMemo.record(retryKey, local.hasRuleEdges());
                    misses |= retryBit;
                    if (pass == 0 && !local.hasRuleEdges()) crossPassMisses |= retryBit;
                    continue;
                }
                if (retry != null
                        && TupletNumeralInk.hasGlyphContrast(
                                gray,
                                width,
                                height,
                                retry.left() + local.left(),
                                retry.top() + local.top(),
                                retry.right() + local.left(),
                                retry.bottom() + local.top(),
                                gap)) {
                    Glyph found =
                            new Glyph(
                                    retry.left() + local.left(),
                                    retry.top() + local.top(),
                                    retry.right() + local.left(),
                                    retry.bottom() + local.top());
                    if (originalFour != null
                            && originalFourOwnsRetry(gray, width, originalFour, found)) continue;
                    if (pendingEnabled) {
                        pending[pendingCount] = found;
                        pendingLevels[pendingCount++] = level;
                    }
                    boolean legacyContext =
                            boundedSecondary
                                    || validNumeralContext(
                                            gray, width, height, found, firstX, lastX, gap, number);
                    if (!legacyContext && !physicalGroupContext.test(found)) continue;
                    // A single threshold can turn antialiased rest ink into two apparent
                    // bowls. A recovered numeral needs the same outline at another level;
                    // two masking passes at one threshold are not independent evidence.
                    if (legacyContext
                            && candidate != null
                            && candidateLevel != level
                            && Math.abs(candidate.left() - found.left()) <= gap * .25f
                            && Math.abs(candidate.right() - found.right()) <= gap * .25f
                            && Math.abs(candidate.top() - found.top()) <= gap * .25f
                            && Math.abs(candidate.bottom() - found.bottom()) <= gap * .25f)
                        return found;
                    if (deferredConsensus == null)
                        for (int earlier = 0; earlier < admittedCount; earlier++) {
                            Glyph previous = admitted[earlier];
                            if (admittedLevels[earlier] != level
                                    && Math.abs(previous.left() - found.left()) <= gap * .25f
                                    && Math.abs(previous.right() - found.right()) <= gap * .25f
                                    && Math.abs(previous.top() - found.top()) <= gap * .25f
                                    && Math.abs(previous.bottom() - found.bottom()) <= gap * .25f) {
                                deferredConsensus = found;
                                break;
                            }
                        }
                    admitted[admittedCount] = found;
                    admittedLevels[admittedCount++] = level;
                    if (legacyContext && candidate == null) {
                        candidate = found;
                        candidateLevel = level;
                    }
                }
            }
        }
        if (deferredConsensus != null) return deferredConsensus;
        return pendingEnabled
                ? literalFallback(
                        literal,
                        pending,
                        pendingLevels,
                        pendingCount,
                        firstX,
                        lastX,
                        firstY,
                        lastY,
                        gap,
                        shortNotes,
                        headX,
                        headY,
                        number,
                        boundedSecondary)
                : null;
    }

    /** The retry must be ink from this same complete raw four, not a neighboring glyph. */
    private static boolean originalFourOwnsRetry(byte[] gray, int width, Glyph four, Glyph retry) {
        if (retry.left() < four.left()
                || retry.right() > four.right()
                || retry.top() < four.top()
                || retry.bottom() > four.bottom()) return false;
        int w = four.right() - four.left() + 1, h = four.bottom() - four.top() + 1;
        int seed = -1;
        for (int y = retry.top(); y <= retry.bottom() && seed < 0; y++)
            for (int x = retry.left(); x <= retry.right(); x++)
                if (TripletRhythmDetector.dark(gray, width, x, y)) {
                    seed = (y - four.top()) * w + x - four.left();
                    break;
                }
        if (seed < 0) return false;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[seen.length];
        byte[] component = new byte[seen.length];
        java.util.Arrays.fill(component, (byte) 255);
        int begin = 0, end = 1, minX = w, maxX = -1, minY = h, maxY = -1;
        queue[0] = seed;
        seen[seed] = true;
        while (begin < end) {
            int p = queue[begin++], x = p % w, y = p / w;
            component[p] = 0;
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x);
            minY = Math.min(minY, y);
            maxY = Math.max(maxY, y);
            for (int dy = -1; dy <= 1; dy++)
                for (int dx = -1; dx <= 1; dx++) {
                    int nx = x + dx, ny = y + dy;
                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                    int next = ny * w + nx;
                    if (!seen[next] && TripletRhythmDetector.dark(gray, width, four.left() + nx, four.top() + ny)) {
                        seen[next] = true;
                        queue[end++] = next;
                    }
                }
        }
        if (minX != 0 || maxX != w - 1 || minY != 0 || maxY != h - 1) return false;
        for (int y = retry.top(); y <= retry.bottom(); y++)
            for (int x = retry.left(); x <= retry.right(); x++)
                if (TripletRhythmDetector.dark(gray, width, x, y) && !seen[(y - four.top()) * w + x - four.left()])
                    return false;
        return TupletNumeralShapes.completeFourCrossbar(component, w, end, 0, 0, w, h);
    }

    /** Validate against the untouched raster, not a retry with its staff rules erased. */
    static boolean validNumeralContext(
            byte[] gray,
            int width,
            int height,
            Glyph glyph,
            float firstX,
            float lastX,
            float gap,
            int number) {
        if (number != 3
                || !insideFiveLineStaff(
                        gray,
                        width,
                        height,
                        glyph.left(),
                        glyph.top(),
                        glyph.right(),
                        glyph.bottom(),
                        gap)) return true;
        return TupletBracketEvidence.bracketHook(gray, width, height, firstX, glyph.top(), glyph.bottom(), gap)
                && TupletBracketEvidence.bracketHook(gray, width, height, lastX, glyph.top(), glyph.bottom(), gap);
    }

    static boolean insideFiveLineStaff(
            byte[] gray,
            int width,
            int height,
            int left,
            int top,
            int right,
            int bottom,
            float gap) {
        float center = (top + bottom) * .5f;
        int x0 = Math.max(0, Math.round(left - gap * 5)),
                x1 = Math.min(width - 1, Math.round(right + gap * 5));
        if (x1 - x0 < gap * 6) return false;
        var rules = new ArrayList<Integer>();
        boolean previous = false;
        for (int y = Math.max(0, Math.round(center - gap * 6));
                y <= Math.min(height - 1, Math.round(center + gap * 6));
                y++) {
            int count = 0, total = 0;
            for (int x = x0; x <= x1; x++)
                if (x < left - 1 || x > right + 1) {
                    total++;
                    if (TripletRhythmDetector.dark(gray, width, x, y)) count++;
                }
            boolean rule = total > 0 && count >= total * .8f;
            if (rule && !previous) rules.add(y);
            previous = rule;
        }
        for (int i = 0; i + 4 < rules.size(); i++) {
            float spacing = (rules.get(i + 4) - rules.get(i)) / 4f;
            if (spacing < 3
                    || spacing < gap * .4f
                    || spacing > gap * 2
                    || center < rules.get(i)
                    || center > rules.get(i + 4)) continue;
            boolean regular = true;
            for (int j = 1; j <= 4; j++)
                if (Math.abs(rules.get(i + j) - rules.get(i) - j * spacing) > spacing * .2f)
                    regular = false;
            if (regular) return true;
        }
        return false;
    }

    /**
     * Look for a separate, similarly sized upright glyph stacked over or under this 3. The caller
     * requires chord tones at all three candidate attacks.
     */
    static boolean hasStackedFingering(
            byte[] gray, int width, int height, Glyph three, float gap) {
        float cx = (three.left() + three.right()) * .5f;
        int gh = three.bottom() - three.top() + 1;
        int left = Math.max(0, Math.round(cx - gap)),
                right = Math.min(width - 1, Math.round(cx + gap));
        int top = Math.max(0, Math.round(three.top() - gap * 2.4f));
        int bottom = Math.min(height - 1, Math.round(three.bottom() + gap * 2.4f));
        int w = right - left + 1, h = bottom - top + 1;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int seed = 0; seed < w * h; seed++) {
            if (seen[seed] || !TripletRhythmDetector.dark(gray, width, left + seed % w, top + seed / w)) continue;
            int take = 0, size = 1, minX = width, maxX = -1, minY = height, maxY = -1;
            queue[0] = seed;
            seen[seed] = true;
            while (take < size) {
                int at = queue[take++], x = at % w, y = at / w;
                minX = Math.min(minX, left + x);
                maxX = Math.max(maxX, left + x);
                minY = Math.min(minY, top + y);
                maxY = Math.max(maxY, top + y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next] && TripletRhythmDetector.dark(gray, width, left + nx, top + ny)) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            if (minX <= left || maxX >= right || minY <= top || maxY >= bottom) continue;
            int cw = maxX - minX + 1, ch = maxY - minY + 1;
            if (ch < gap * .7f
                    || ch > gap * 2.3f
                    || ch < gh * .65f
                    || ch > gh * 1.4f
                    || cw < ch * .2f
                    || cw > ch * .95f
                    || size < cw * ch * .15f
                    || size > cw * ch * .7f
                    || Math.abs((minX + maxX) * .5f - cx) > gap * .35f) continue;
            int separation =
                    maxY < three.top()
                            ? three.top() - maxY
                            : minY > three.bottom() ? minY - three.bottom() : -1;
            if (separation >= Math.max(2, gap * .2f) && separation <= gap) return true;
        }
        return false;
    }

    static boolean hasNearbyFour(
            byte[] gray, int width, int height, Glyph three, float gap) {
        float cx = (three.left() + three.right()) * .5f;
        int gh = three.bottom() - three.top() + 1;
        int left = Math.max(0, Math.round(cx - gap * 11)),
                right = Math.min(width - 1, Math.round(cx + gap * 11));
        int top = Math.max(0, Math.round(three.top() - gap * .4f));
        int bottom = Math.min(height - 1, Math.round(three.bottom() + gap * .4f));
        int w = right - left + 1, h = bottom - top + 1;
        boolean[] seen = new boolean[w * h];
        int[] queue = new int[w * h];
        for (int seed = 0; seed < w * h; seed++) {
            if (seen[seed] || !TripletRhythmDetector.dark(gray, width, left + seed % w, top + seed / w)) continue;
            int take = 0, size = 1, minX = width, maxX = -1, minY = height, maxY = -1;
            queue[0] = seed;
            seen[seed] = true;
            while (take < size) {
                int at = queue[take++], x = at % w, y = at / w;
                minX = Math.min(minX, left + x);
                maxX = Math.max(maxX, left + x);
                minY = Math.min(minY, top + y);
                maxY = Math.max(maxY, top + y);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                        int next = ny * w + nx;
                        if (!seen[next] && TripletRhythmDetector.dark(gray, width, left + nx, top + ny)) {
                            seen[next] = true;
                            queue[size++] = next;
                        }
                    }
            }
            if (minX <= left || maxX >= right || minY <= top || maxY >= bottom) continue;
            int cw = maxX - minX + 1, ch = maxY - minY + 1;
            if (ch < gap * .7f
                    || ch > gap * 2.3f
                    || ch < gh * .65f
                    || ch > gh * 1.4f
                    || cw < ch * .2f
                    || cw > ch * .95f
                    || size < cw * ch * .15f
                    || size > cw * ch * .7f
                    || Math.abs((minY + maxY - three.top() - three.bottom()) * .5f) > gap * .3f)
                continue;
            if (Math.abs((minX + maxX) * .5f - cx) > gap * 1.5f
                    && TupletNumeralShapes.looksLikeFingerFour(gray, width, size, minX, maxX, minY, maxY)) return true;
        }
        return false;
    }
}
