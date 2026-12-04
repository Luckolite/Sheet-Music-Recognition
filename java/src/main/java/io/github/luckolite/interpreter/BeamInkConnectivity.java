// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Separate printed beam bands cannot establish an inter-staff ink connection. */
final class BeamInkConnectivity {
    private BeamInkConnectivity() {}

    static boolean connected(
            byte[] gray, int width, int height, int ax, int ay, int bx, int by, float gap) {
        return connected(gray, width, height, ax, ay, bx, by, gap, null);
    }

    static boolean connected(
            byte[] gray, int width, int height, int ax, int ay, int bx, int by, float gap,
            FaintQuarterRestInk.Budget quarterBudget) {
        var memo = quarterBudget == null ? ACTIVE.get() : null;
        if (memo != null && gray != null && memo.raster == gray && Float.isFinite(gap) && gap >= 2) {
            var key = new Query(width, height, ax, ay, bx, by, radius(gap));
            var previous = memo.results.get(key);
            if (previous != null) return previous;
            boolean connected = connectedUncached(gray, width, height, ax, ay, bx, by, gap, null, memo);
            if (memo.results.size() < ConnectionMemo.MAX_CONNECTIONS) memo.results.put(key, connected);
            return connected;
        }
        return connectedUncached(gray, width, height, ax, ay, bx, by, gap, quarterBudget, null);
    }

    private static int radius(float gap) {
        return Math.max(2, Math.round(gap * .22f));
    }

    private static final ThreadLocal<ConnectionMemo> ACTIVE = new ThreadLocal<>();

    static ConnectionMemo memoizeConnections() {
        var memo = new ConnectionMemo(ACTIVE.get());
        ACTIVE.set(memo);
        return memo;
    }

    static void bindPreparedRaster(byte[] gray) {
        var memo = ACTIVE.get();
        if (memo != null) memo.select(gray);
    }

    static SeparateBeamGroups.TipMemo tipMemo(byte[] gray, int width, int height) {
        var memo = ACTIVE.get();
        if (memo == null || gray == null || gray != memo.raster) return null;
        if (memo.tip == null || !memo.tip.matches(width, height))
            memo.tip = new SeparateBeamGroups.TipMemo(width, height);
        return memo.tip;
    }

    private record Query(int width, int height, int ax, int ay, int bx, int by, int radius) {}

    /** The selected page raster remains read-only for this scope. */
    static final class ConnectionMemo implements AutoCloseable {
        private static final int MAX_CONNECTIONS = 4096;
        private final ConnectionMemo previous;
        private final java.util.Map<Query, Boolean> results = new java.util.HashMap<>();
        private static final int MAX_SCRATCH_PIXELS = 65_536;
        private boolean[] seen = new boolean[0];
        private int[] queue = new int[0];
        private int[] centerline = new int[0];
        private byte[] raster;
        private SeparateBeamGroups.TipMemo tip;

        private ConnectionMemo(ConnectionMemo previous) {
            this.previous = previous;
        }

        private void prepareSearch(int pixels, int columns) {
            if (seen.length < pixels) {
                seen = new boolean[pixels];
                queue = new int[pixels];
            } else {
                java.util.Arrays.fill(seen, 0, pixels, false);
            }
            if (centerline.length < columns) centerline = new int[columns];
        }

        private void select(byte[] gray) {
            if (raster != gray) {
                raster = gray;
                results.clear();
                tip = null;
            }
        }

        @Override
        public void close() {
            if (previous == null) ACTIVE.remove();
            else ACTIVE.set(previous);
        }
    }

    private static boolean connectedUncached(
            byte[] gray,
            int width,
            int height,
            int ax,
            int ay,
            int bx,
            int by,
            float gap,
            FaintQuarterRestInk.Budget quarterBudget, ConnectionMemo memo) {
        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);

        if (gray == null || gray.length != (long) width * height || bx <= ax || gap < 2)
            return false;
        int left = ax + 2, right = bx - 2, radius = radius(gap);
        int top = Math.max(0, Math.min(ay, by) - radius),
                bottom = Math.min(height - 1, Math.max(ay, by) + radius);
        if (left < 0 || right >= width || right <= left) return false;
        int first = lineAt(left, ax, ay, bx, by);
        int last = lineAt(right, ax, ay, bx, by);
        if (quarterBudget == null) {
            if (!hasEndpoint(gray, width, left, first, top, bottom)
                    || !hasEndpoint(gray, width, right, last, top, bottom)) return false;
            if (followsCenterline(gray, width, left, right, top, bottom, ax, ay, bx, by, first))
                return true;
        }

        int w = right - left + 1, h = bottom - top + 1;
        int pixels = w * h;
        boolean[] seen;
        int[] queue;
        int[] centerline = null;
        if (memo != null && pixels > 0 && pixels <= ConnectionMemo.MAX_SCRATCH_PIXELS) {
            memo.prepareSearch(pixels, w);
            seen = memo.seen;
            queue = memo.queue;
            centerline = memo.centerline;
        } else {
            long boundedPixels = Math.max(0L, pixels);
            seen = quarterBudget == null || quarterBudget.allocate(boundedPixels + 1, 32 + 8L * boundedPixels)
                    ? new boolean[pixels] : null;
            queue = quarterBudget == null || quarterBudget.allocate(boundedPixels + 1, 32 + 8L * boundedPixels)
                    ? new int[pixels] : null;
            if (quarterBudget == null) centerline = new int[w];
        }
        if (centerline != null)
            for (int i = 0; i < w; i++) centerline[i] = lineAt(left + i, ax, ay, bx, by);
        int size = 0, take = 0;
        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            for (int y = Math.max(top, first - 1); y <= Math.min(bottom, first + 1); y++) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                if ((gray[y * width + left] & 255) < 165) {
                    int at = (y - top) * w;
                    seen[at] = true;
                    queue[size++] = at;
                }
            }
        }

        {
            if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
            while (take < size) {
                if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                int at = queue[take++], x = left + at % w, y = top + at / w;
                if (x == right && Math.abs(y - last) <= 1) return true;
                {
                    if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                    for (int dy = -1; dy <= 1; dy++) {
                        if (quarterBudget != null) FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                        {
                            if (quarterBudget != null)
                                FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                            for (int dx = -1; dx <= 1; dx++) {
                                if (quarterBudget != null)
                                    FaintQuarterRestInk.charge(quarterBudget, 1, 0);
                                if (quarterBudget == null && dx == 0 && dy == 0) continue;
                                int nx = x + dx, ny = y + dy;
                                if (nx < left || nx > right || ny < top || ny > bottom) continue;
                                int next = at + dy * w + dx;
                                if (seen[next]) continue;
                                // Rejected pixels cannot become eligible from a different parent.
                                if (quarterBudget == null) seen[next] = true;
                                int line = centerline == null
                                        ? lineAt(nx, ax, ay, bx, by) : centerline[nx - left];
                                if (Math.abs(ny - line) > radius
                                        || (gray[ny * width + nx] & 255) >= 165) continue;
                                seen[next] = true;
                                queue[size++] = next;
                            }
                        }
                    }
                }
            }
        }

        return false;
    }

    private static int lineAt(int x, int ax, int ay, int bx, int by) {
        return Math.round(ay + (by - ay) * (x - ax) / (float) (bx - ax));
    }

    private static boolean hasEndpoint(
            byte[] gray, int width, int x, int center, int top, int bottom) {
        for (int y = Math.max(top, center - 1); y <= Math.min(bottom, center + 1); y++) {
            if ((gray[y * width + x] & 255) < 165) return true;
        }
        return false;
    }

    private static boolean followsCenterline(
            byte[] gray, int width, int left, int right, int top, int bottom,
            int ax, int ay, int bx, int by, int first) {
        int previous = first;
        for (int x = left; x <= right; x++) {
            int y = lineAt(x, ax, ay, bx, by);
            if (y < top || y > bottom || Math.abs(y - previous) > 1
                    || (gray[y * width + x] & 255) >= 165) return false;
            previous = y;
        }
        return true;
    }
}
