// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;

import io.github.luckolite.interpreter.FiniteConnectedSlidePorts.Budget;
import io.github.luckolite.interpreter.FiniteConnectedSlidePorts.CrossWorkspace;
import io.github.luckolite.interpreter.FiniteConnectedSlidePorts.Owners;
import io.github.luckolite.interpreter.FiniteConnectedSlidePorts.Piece;
import io.github.luckolite.interpreter.FiniteConnectedSlidePorts.View;

/** Isolates finite slide ink and checks its original staff and barline roles. */
final class FiniteSlideRasterInk {
    private FiniteSlideRasterInk() {}

    static List<Piece> piecesAroundOwner(
            CrossWorkspace ws, byte[] plane, int w, int h, float gap, Owners owner, Budget budget) {
        ws.ensure(plane.length, budget);
        int left = Math.max(0, (int) Math.ceil(owner.a().x() + gap * .45f));
        int right = Math.min(w - 1, (int) Math.floor(owner.b().x() - gap * .45f));
        int top = Math.max(0, (int) Math.floor(Math.min(owner.a().y(), owner.b().y()) - gap));
        int bottom = Math.min(h - 1, (int) Math.ceil(Math.max(owner.a().y(), owner.b().y()) + gap));
        var result = new ArrayList<Piece>();
        int end = 0;
        try {
            if (FiniteSlideRasterPolicy.USE_STRIDED_SCAN) {
                for (int y = top; y <= bottom; y++) {
                    int row = y * w;
                    for (int seed = row + left, last = row + right; seed <= last; seed++) {
                        budget.take(1);
                        if (ws.seen[seed] || (plane[seed] & 255) >= 150) continue;
                        int first = end, read = end, l = w, r = 0, t = h, b = 0;
                        ws.queue[end++] = seed;
                        ws.seen[seed] = true;
                        while (read < end) {
                            budget.take(10);
                            int at = ws.queue[read++], yy = at / w, xx = at - yy * w;
                            l = Math.min(l, xx);
                            r = Math.max(r, xx);
                            t = Math.min(t, yy);
                            b = Math.max(b, yy);
                            int leftEdge = Math.max(0, xx - 1), rightEdge = Math.min(w - 1, xx + 1);
                            for (int ny = Math.max(0, yy - 1), endY = Math.min(h - 1, yy + 1);
                                    ny <= endY; ny++) {
                                int rowStart = ny * w;
                                for (int next = rowStart + leftEdge, endX = rowStart + rightEdge;
                                        next <= endX; next++) {
                                    if (!ws.seen[next] && (plane[next] & 255) < 150) {
                                        ws.seen[next] = true;
                                        ws.queue[end++] = next;
                                    }
                                }
                            }
                        }
                        int n = end - first;
                        budget.take(n);
                        budget.reserve(128L + 4L * n);
                        result.add(new Piece(Arrays.copyOfRange(ws.queue, first, end), l, r, t, b));
                    }
                }
            } else {
                for (int y = top; y <= bottom; y++)
                    for (int x = left; x <= right; x++) {
                        budget.take(1);
                        int seed = y * w + x;
                        if (ws.seen[seed] || (plane[seed] & 255) >= 150) continue;
                        int first = end, read = end, l = w, r = 0, t = h, b = 0;
                        ws.queue[end++] = seed;
                        ws.seen[seed] = true;
                        while (read < end) {
                            budget.take(10);
                            int at = ws.queue[read++], xx = at % w, yy = at / w;
                            l = Math.min(l, xx);
                            r = Math.max(r, xx);
                            t = Math.min(t, yy);
                            b = Math.max(b, yy);
                            for (int dy = -1; dy <= 1; dy++)
                                for (int dx = -1; dx <= 1; dx++) {
                                    int nx = xx + dx, ny = yy + dy;
                                    if (nx < 0 || nx >= w || ny < 0 || ny >= h) continue;
                                    int next = ny * w + nx;
                                    if (!ws.seen[next] && (plane[next] & 255) < 150) {
                                        ws.seen[next] = true;
                                        ws.queue[end++] = next;
                                    }
                                }
                        }
                        int n = end - first;
                        budget.take(n);
                        budget.reserve(128L + 4L * n);
                        result.add(new Piece(Arrays.copyOfRange(ws.queue, first, end), l, r, t, b));
                    }
            }
            return result;
        } finally {
            budget.take(end);
            for (int i = 0; i < end; i++) ws.seen[ws.queue[i]] = false;
        }
    }

    static View barlineView(
            byte[] gray,
            int w,
            int h,
            NoteSlideDetector.Head[] heads,
            Owners owner,
            List<View> views,
            StaffPitchTrack[] tracks,
            CrossWorkspace workspace,
            Budget budget) {
        var a = owner.a();
        var b = owner.b();
        float gap = b.gap();
        var track = tracks[b.staff()];
        if (track == null) return null;
        FiniteBarlineSlideInk.Body body = null;
        for (int x = Math.max(0, (int) Math.ceil(a.x() + gap));
                x <= Math.min(w - 1, (int) Math.floor(b.x() - gap));
                x++) {
            budget.take(1);
            if (!track.verifiedAt(x)) return null;
            float[] f = track.at(x);
            int top = Math.round(f[0] - 4 * f[1]), bottom = Math.round(f[0]);
            if (top < 0 || bottom >= h) return null;
            int hit = 0;
            budget.take(bottom - top + 1L);
            for (int y = top; y <= bottom; y++) if ((gray[y * w + x] & 255) < 150) hit++;
            if (hit < (bottom - top + 1) * .95f) continue;
            if (body != null) {
                if (x < body.left || x > body.right) return null;
                continue;
            }
            long bound = (long) Math.ceil(gap * gap * 128) + heads.length * 8L + 1024;
            budget.take(bound);
            budget.reserve((long) Math.ceil(gap * gap * 32) + 512);
            body = FiniteBarlineSlideInk.find(gray, w, h, track, x, Arrays.asList(heads), bound);
            if (body == null) return null;
        }
        if (body == null) return null;
        budget.reserve(256);
        var rolePixels = new HashSet<Integer>();
        java.util.function.IntConsumer own =
                pixel -> {
                    budget.take(32);
                    // Prepay possible boxing/node/table allocation before mutating the set.
                    // Duplicate entries may conservatively consume the same reservation.
                    budget.reserve(80);
                    rolePixels.add(pixel);
                };
        for (var head : new NoteSlideDetector.Head[] {a, b}) {
            budget.take(4L * w + (long) Math.ceil(gap * gap * 256) + 128);
            budget.reserve(16L * w + (long) Math.ceil(gap * gap * 64) + 1024);
            var evidence =
                    PrintedSlurOwners.headEvidence(
                            List.of(
                                    new PrintedSlurOwners.GeometryHead(
                                            0, head.x(), head.y(), head.staff(), tracks.length)),
                            gray,
                            w,
                            h,
                            track);
            if (evidence.returningOwnerCost() != 1) return null;
            // Contract only the existing one-gap endpoint collar's literal component
            // attached to this independently visible head. Detached ink stays UNKNOWN.
            int l = Math.max(0, (int) Math.ceil(head.x() - gap)),
                    r = Math.min(w - 1, (int) Math.floor(head.x() + gap));
            int t = Math.max(0, (int) Math.ceil(head.y() - gap)),
                    end = Math.min(h - 1, (int) Math.floor(head.y() + gap));
            for (var other : heads) {
                budget.take(1);
                if (other != a
                        && other != b
                        && other.x() >= l
                        && other.x() <= r
                        && other.y() >= t
                        && other.y() <= end) return null;
            }
            int sw = r - l + 1, sh = end - t + 1, area = sw * sh;
            budget.reserve(area * 5L + 64);
            budget.take(area * 16L);
            boolean[] seen = new boolean[area];
            int[] queue = new int[area];
            int read = 0, n = 0;
            for (int y = t; y <= end; y++)
                for (int x = l; x <= r; x++)
                    if ((gray[y * w + x] & 255) < 150 && evidence.contains(x, y)) {
                        int q = (y - t) * sw + x - l;
                        if (!seen[q]) {
                            seen[q] = true;
                            queue[n++] = q;
                        }
                    }
            if (n == 0) return null;
            while (read < n) {
                int q = queue[read++], x = l + q % sw, y = t + q / sw;
                own.accept(y * w + x);
                for (int dy = -1; dy <= 1; dy++)
                    for (int dx = -1; dx <= 1; dx++) {
                        int nx = x + dx, ny = y + dy;
                        if (nx < l || nx > r || ny < t || ny > end) continue;
                        int next = (ny - t) * sw + nx - l;
                        if (!seen[next] && (gray[ny * w + nx] & 255) < 150) {
                            seen[next] = true;
                            queue[n++] = next;
                        }
                    }
            }
        }
        budget.reserve(body.size() * 4L + 16);
        budget.take(body.size());
        int[] mask = body.pixels();
        for (int p : mask) own.accept(p);
        // Co-owned rule ink may be omitted only under the same literal rule proof used
        // by the complete-line verifier. Raw remains unchanged for every crossing check.
        for (int x = Math.max(0, (int) Math.ceil(a.x() + gap * .45f));
                x <= Math.min(w - 1, (int) Math.floor(b.x() - gap * .45f));
                x++) {
            budget.take(1);
            if (!track.verifiedAt(x)) return null;
            float[] f = track.at(x);
            for (int k = 0; k < 5; k++) {
                float center = f[0] - k * f[1];
                for (int y = Math.max(0, (int) Math.ceil(center - f[1] * .2f));
                        y <= Math.min(h - 1, (int) Math.floor(center + f[1] * .2f));
                        y++) {
                    budget.take(1);
                    if ((gray[y * w + x] & 255) < 150
                            && onRule(gray, w, h, x, y, gap, track, budget)) own.accept(y * w + x);
                }
            }
        }
        // Necessary work preflight over the full possible owner corridor. Unknown
        // compound components participate, even when no thin fragment was isolated before.
        int independentColumns = 0;
        for (int x = Math.max(0, (int) Math.ceil(a.x() + gap * .45f));
                x <= Math.min(w - 1, (int) Math.floor(b.x() - gap * .45f));
                x++) {
            boolean possible = false;
            for (int y = Math.max(0, (int) Math.floor(Math.min(a.y(), b.y()) - gap));
                    y <= Math.min(h - 1, (int) Math.ceil(Math.max(a.y(), b.y()) + gap));
                    y++) {
                budget.take(1);
                int at = y * w + x;
                if ((gray[at] & 255) < 150) {
                    budget.take(32);
                    budget.reserve(16); // Boxed lookup key is prepaid even without escape analysis.
                    if (!rolePixels.contains(at)) possible = true;
                }
            }
            if (possible) independentColumns++;
        }
        if (independentColumns < Math.ceil(gap * .65f)) return null;
        workspace.prepare(views.get(views.size() - 1).clean(), budget);
        for (int pixel : rolePixels) {
            budget.take(1);
            workspace.clean[pixel] = (byte) 255;
        }
        return new View(
                workspace.clean,
                piecesAroundOwner(workspace, workspace.clean, w, h, gap, owner, budget),
                body);
    }

    static StaffPitchTrack flatTrack(
            byte[] gray, int w, int h, NoteSlideDetector.Staff staff, Budget budget) {
        int radius = Math.max(2, (int) Math.ceil(staff.gap() * .2f));
        if (FiniteSlideRasterPolicy.USE_STRIDED_SCAN) {
            double maximumThickness = Math.ceil(staff.gap() * .3f);
            budget.reserve(128L + 5L * 4);
            float[] centers = new float[5];
            for (int line = 0; line < 5; line++) {
                budget.take(1);
                int center = Math.round(staff.top() + line * staff.gap());
                int top = Math.max(0, center - radius),
                        bottom = Math.min(h - 1, center + radius),
                        length = bottom - top + 1;
                if (length < 1) return null;
                budget.reserve(24L + 4L * length);
                int[] support = new int[length];
                int peak = 0;
                budget.takeVisits(length * w);
                for (int i = 0, row = top * w; i < length; i++, row += w) {
                    int dark = 0;
                    for (int at = row, end = row + w; at < end; at++)
                        if ((gray[at] & 255) < 150) dark++;
                    support[i] = dark;
                    peak = Math.max(peak, dark);
                }
                budget.takeVisits(length);
                if (peak < w * .6f) return null;
                int first = -1, last = -1;
                double mass = 0, weighted = 0;
                budget.takeVisits(length);
                float required = peak * .85f;
                for (int i = 0; i < length; i++) {
                    if (support[i] >= required) {
                        if (first < 0) first = i;
                        last = i;
                        mass += support[i];
                        weighted += (top + i) * (double) support[i];
                    }
                }
                if (first < 0 || last - first + 1 > maximumThickness) return null;
                centers[line] = (float) (weighted / mass);
                if (Math.abs(centers[line] - center) > staff.gap() * .2f) return null;
            }
            float gap = (centers[4] - centers[0]) / 4;
            if (gap < 3 || Math.abs(gap - staff.gap()) > staff.gap() * .12f) return null;
            for (int i = 0; i < 5; i++) {
                budget.take(1);
                if (Math.abs(centers[i] - (centers[0] + gap * i)) > .75f) return null;
            }
            budget.take(64);
            budget.reserve(512);
            return StaffPitchTrack.fromVerifiedSamples(
                    List.of(new float[] {0, centers[4], gap}, new float[] {w - 1, centers[4], gap}));
        } else {
            budget.reserve(128L + 5L * 4);
            float[] centers = new float[5];
            for (int line = 0; line < 5; line++) {
                budget.take(1);
                int center = Math.round(staff.top() + line * staff.gap());
                int top = Math.max(0, center - radius),
                        bottom = Math.min(h - 1, center + radius),
                        length = bottom - top + 1;
                if (length < 1) return null;
                budget.reserve(24L + 4L * length);
                int[] support = new int[length];
                int peak = 0;
                for (int y = top; y <= bottom; y++)
                    for (int x = 0; x < w; x++) {
                        budget.take(1);
                        if ((gray[y * w + x] & 255) < 150) support[y - top]++;
                    }
                for (int i = 0; i < length; i++) {
                    budget.take(1);
                    peak = Math.max(peak, support[i]);
                }
                if (peak < w * .6f) return null;
                int first = -1, last = -1;
                double mass = 0, weighted = 0;
                for (int i = 0; i < length; i++) {
                    budget.take(1);
                    if (support[i] >= peak * .85f) {
                        if (first < 0) first = i;
                        last = i;
                        mass += support[i];
                        weighted += (top + i) * (double) support[i];
                    }
                }
                if (first < 0 || last - first + 1 > Math.ceil(staff.gap() * .3f)) return null;
                centers[line] = (float) (weighted / mass);
                if (Math.abs(centers[line] - center) > staff.gap() * .2f) return null;
            }
            float gap = (centers[4] - centers[0]) / 4;
            if (gap < 3 || Math.abs(gap - staff.gap()) > staff.gap() * .12f) return null;
            for (int i = 0; i < 5; i++) {
                budget.take(1);
                if (Math.abs(centers[i] - (centers[0] + gap * i)) > .75f) return null;
            }
            budget.take(64);
            budget.reserve(512);
            return StaffPitchTrack.fromVerifiedSamples(
                    List.of(new float[] {0, centers[4], gap}, new float[] {w - 1, centers[4], gap}));
        }
    }

    static List<Piece> pieces(byte[] clean, int w, int h, float gap, Budget budget) {
        return pieces(clean, w, h, gap, gap * 1.2f, budget);
    }

    static List<Piece> pieces(
            byte[] clean, int w, int h, float gap, float maxHeight, Budget budget) {
        budget.reserve(64L + 5L * clean.length);
        // The original two raster passes remain charged, including the unvisited paper prefix.
        budget.takeVisits(clean.length);
        int firstInk = 0;
        while (firstInk < clean.length && (clean[firstInk] & 255) >= 150) firstInk++;
        if (firstInk == clean.length) {
            budget.takeVisits(clean.length);
            return List.of();
        }
        boolean[] ink = new boolean[clean.length];
        ink[firstInk] = true;
        int inkCount = 1;
        for (int i = firstInk + 1; i < ink.length; i++) {
            if ((clean[i] & 255) >= 150) continue;
            ink[i] = true;
            inkCount++;
        }

        // Every marked pixel can enter the queue only once. Retain the original reservation.
        int[] queue = new int[inkCount];
        var result = new ArrayList<Piece>();
        float maxWidth = gap * 12;
        budget.takeVisits(firstInk);
        for (int seed = firstInk; seed < ink.length; seed++) {
            budget.take(1);
            if (!ink[seed]) continue;
            int read = 0, end = 1, l = w, r = 0, t = seed / w, b = t;
            queue[0] = seed;
            ink[seed] = false;
            while (read < end) {
                // The original charge is one pixel and nine neighbor visits, even at edges.
                budget.takeVisits(10);
                int at = queue[read++], y = at / w, x = at - y * w;
                l = Math.min(l, x);
                r = Math.max(r, x);
                b = Math.max(b, y);
                int firstX = Math.max(0, x - 1), lastX = Math.min(w - 1, x + 1);
                int lastY = Math.min(h - 1, y + 1);
                for (int ny = Math.max(0, y - 1); ny <= lastY; ny++) {
                    int row = ny * w;
                    for (int next = row + firstX, last = row + lastX; next <= last; next++) {
                        if (!ink[next]) continue;
                        ink[next] = false;
                        queue[end++] = next;
                    }
                }
            }
            if (end >= 6 && r - l >= 3 && r - l <= maxWidth && b - t <= maxHeight) {
                budget.take(end);
                budget.reserve(128L + 4L * end);
                result.add(new Piece(Arrays.copyOf(queue, end), l, r, t, b));
            }
        }
        return result;
    }

    static boolean onBarline(
            byte[] gray,
            int w,
            int h,
            int x,
            double expected,
            double tolerance,
            FiniteBarlineSlideInk.Body body,
            Budget budget) {
        if (body == null || x < body.left || x > body.right) return false;
        for (int y = Math.max(0, (int) Math.ceil(expected - tolerance));
                y <= Math.min(h - 1, (int) Math.floor(expected + tolerance));
                y++) {
            budget.take(16);
            if ((gray[y * w + x] & 255) < 150 && body.contains(y * w + x)) return true;
        }
        return false;
    }

    static boolean typedBodyMember(
            FiniteBarlineSlideInk.Body body, int pixel, Budget budget) {
        if (body == null) return false;
        budget.take(16);
        return body.contains(pixel);
    }

    static boolean rawNear(
            byte[] gray, int w, int h, int x, double center, double tolerance, Budget budget) {
        if (FiniteSlideRasterPolicy.USE_STRIDED_SCAN) {
            int first = Math.max(0, (int) Math.ceil(center - tolerance));
            int last = Math.min(h - 1, (int) Math.floor(center + tolerance));
            for (int y = first, at = first * w + x; y <= last; y++, at += w) {
                budget.take(1);
                if ((gray[at] & 255) < 150) return true;
            }
        } else {
            for (int y = Math.max(0, (int) Math.ceil(center - tolerance));
                    y <= Math.min(h - 1, (int) Math.floor(center + tolerance));
                    y++) {
                budget.take(1);
                if ((gray[y * w + x] & 255) < 150) return true;
            }
        }
        return false;
    }

    static boolean onRule(
            byte[] gray,
            int w,
            int h,
            int x,
            int y,
            float gap,
            StaffPitchTrack track,
            Budget budget) {
        budget.take(1);
        if (track == null || !track.verifiedAt(x)) return false;
        budget.take(32);
        budget.reserve(32);
        float[] f = track.at(x);
        float top = f[0] - 4 * f[1];
        int k = Math.round((y - top) / f[1]);
        if (k < 0 || k > 4 || Math.abs(y - top - k * f[1]) > f[1] * .2f) return false;
        budget.take(((long) Math.ceil(gap * 4) + 8) * ((long) Math.ceil(gap * .2) + 3));
        budget.reserve(32);
        return FlagRootStaffRule.matches(gray, w, h, y, x, gap, 150);
    }

    static boolean body(
            byte[] gray, int w, int h, NoteSlideDetector.Head q, Budget budget) {
        budget.take(1);
        float gap = q.gap();
        if (q.x() < gap || q.x() + gap >= w || q.y() < gap || q.y() + gap >= h) return false;
        budget.take((long) Math.ceil(gap * 12) * (long) Math.ceil(gap * 12));
        if (PrintedStemDirection.detect(gray, w, h, q.x(), q.y(), gap) == 0) return false;
        if (FiniteSlideRasterPolicy.USE_STRIDED_SCAN) {
            float minimumInk = gap * .55f;
            int left = Math.round(q.x() - minimumInk), right = Math.round(q.x() + minimumInk);
            int top = Math.round(q.y() - gap * .35f), bottom = Math.round(q.y() + gap * .35f);
            int minimumRows = (int) Math.ceil(gap * .35f);
            budget.takeVisits((long) (bottom - top + 1) * (right - left + 2));
            int rows = 0;
            for (int y = top, row = top * w; y <= bottom; y++, row += w) {
                int ink = 0;
                for (int at = row + left; at <= row + right; at++) {
                    if ((gray[at] & 255) < 150 && ++ink >= minimumInk) break;
                }
                if (ink >= minimumInk && ++rows >= minimumRows) return true;
                if (rows + (bottom - y) < minimumRows) return false;
            }
            return rows >= minimumRows;
        } else {
            int rows = 0;
            for (int y = Math.round(q.y() - gap * .35f); y <= Math.round(q.y() + gap * .35f); y++) {
                budget.take(1);
                int ink = 0;
                for (int x = Math.round(q.x() - gap * .55f); x <= Math.round(q.x() + gap * .55f); x++) {
                    budget.take(1);
                    if ((gray[y * w + x] & 255) < 150) ink++;
                }
                if (ink >= gap * .55f) rows++;
            }
            return rows >= Math.ceil(gap * .35f);
        }
    }
}
