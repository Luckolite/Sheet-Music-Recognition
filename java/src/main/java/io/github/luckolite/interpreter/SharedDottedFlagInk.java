// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Optical proof for the separate dotted flag below a head already owned by an upper beam. */
final class SharedDottedFlagInk {
    private record Profile(float[] phases, float dotLeft, float dotRight, float dotTop, float dotBottom) {}

    private static final Profile FULL = new Profile(
            new float[] {.80f, 1.20f, 1.65f, 2.10f, 2.45f, 2.85f}, 1.35f, 2.02f, -.34f, .34f);
    private static final Profile SHORT = new Profile(
            new float[] {1.0f, 1.22f, 1.53f, 1.84f, 2.16f, 2.46f}, .95f, 1.32f, -.65f, -.24f);

    private SharedDottedFlagInk() {}

    static boolean proves(byte[] prepared, byte[] original, int width, int height,
            float x, float y, float gap) {
        return proves(prepared, original, width, height, x, y, gap, FULL)
                || proves(prepared, original, width, height, x, y, gap, SHORT);
    }

    private static boolean proves(byte[] prepared, byte[] original, int width, int height,
            float x, float y, float gap, Profile profile) {
        var raw = flag(original, width, height, x, y, gap, profile.phases());
        if (raw == null) return false;
        var clean = original == prepared ? raw : flag(prepared, width, height, x, y, gap, profile.phases());
        if (clean == null || Math.abs(raw.x() - clean.x()) > .20f * gap
                || Math.abs(raw.endY() - clean.endY()) > .26f * gap) return false;
        int originalDot = isolatedDot(original, width, height, x, y, gap, profile);
        int preparedDot = original == prepared ? originalDot : isolatedDot(prepared, width, height, x, y, gap, profile);
        return originalDot >= 0 && preparedDot >= 0
                && Math.abs(originalDot % width - preparedDot % width) <= .18f * gap
                && Math.abs(originalDot / width - preparedDot / width) <= .18f * gap;
    }

    private static PairedTremoloInk.Stem flag(byte[] ink, int width, int height, float x, float y, float gap,
            float[] phases) {
        var down = RepeatedTripleRailBass.traceInterruptedShaft(ink, width, height, x, y, gap, -1, 2.2f, 5.5f);
        var up = RepeatedTripleRailBass.traceInterruptedShaft(ink, width, height, x, y, gap, 1, 2.2f, 8);
        if (down == null || up == null || up.x() - down.x() < .83f * gap
                || up.x() - down.x() > 1.43f * gap
                || down.endY() - y < 3.18f * gap || down.endY() - y > 4.22f * gap) return null;
        int axis = down.x(), left = axis + Math.round(.20f * gap), right = axis + Math.round(1.55f * gap);
        if (left < 1 || right >= width - 1 || y + 3.12f * gap >= height) return null;
        int previous = -1, peak = -1;
        for (int i = 0; i < phases.length; i++) {
            int row = Math.round(y + phases[i] * gap);
            int edge = returnEdge(ink, width, left, right, row);
            if (edge < 0 || i <= 2 && (edge - axis < .72f * gap || edge - axis > 1.35f * gap)
                    || i > 0 && Math.abs(edge - previous) > .38f * gap
                    || i > 2 && edge > previous + .07f * gap) return null;
            peak = Math.max(peak, edge);
            previous = edge;
        }
        if (previous - axis < .17f * gap || previous - axis > .62f * gap
                || peak - previous < .44f * gap) return null;
        int rootY = Math.round(y + phases[phases.length - 1] * gap);
        for (int row = rootY - 1; row <= rootY + 1; row++) {
            int dark = 0;
            for (int xx = axis; xx <= previous; xx++)
                if ((ink[row * width + xx] & 255) < 155) dark++;
            if (dark >= .84f * (previous - axis + 1)) return down;
        }
        return null;
    }

    private static int returnEdge(byte[] ink, int width, int left, int right, int row) {
        int last = -1, hits = 0;
        for (int y = row - 1; y <= row + 1; y++) {
            int first = -1, end = -1;
            for (int x = left; x <= right; x++) {
                if ((ink[y * width + x] & 255) >= 150) continue;
                if (end >= 0 && x - end > 2) return -1;
                if (first < 0) first = x;
                end = x;
            }
            if (end < 0) continue;
            if (end >= right - 1 || end - first > (right - left) * .65f) return -1;
            last = Math.max(last, end);
            hits++;
        }
        return hits >= 2 ? last : -1;
    }

    private static int isolatedDot(byte[] ink, int width, int height, float x, float y, float gap,
            Profile profile) {
        int reach = Math.round(.40f * gap);
        int left = Math.round(x + profile.dotLeft() * gap), right = Math.round(x + profile.dotRight() * gap);
        int top = Math.round(y + profile.dotTop() * gap), bottom = Math.round(y + profile.dotBottom() * gap);
        if (left - reach - 1 < 0 || right + reach + 1 >= width
                || top - reach - 1 < 0 || bottom + reach + 1 >= height) return -1;
        int best = -1, darkest = 9 * 112 + 1;
        for (int row = top; row <= bottom; row++) {
            for (int col = left; col <= right; col++) {
                int at = row * width + col;
                int level = dotDensity(ink, width, at);
                if (level >= darkest) continue;
                if (dotDensity(ink, width, at - reach) < level + 9 * 40
                        || dotDensity(ink, width, at + reach) < level + 9 * 40
                        || dotDensity(ink, width, at - reach * width) < level + 9 * 40
                        || dotDensity(ink, width, at + reach * width) < level + 9 * 40) continue;
                darkest = level;
                best = at;
            }
        }
        return best;
    }

    private static int dotDensity(byte[] ink, int width, int at) {
        int result = 0;
        for (int dy = -1; dy <= 1; dy++)
            for (int dx = -1; dx <= 1; dx++) result += ink[at + dx + dy * width] & 255;
        return result;
    }
}
