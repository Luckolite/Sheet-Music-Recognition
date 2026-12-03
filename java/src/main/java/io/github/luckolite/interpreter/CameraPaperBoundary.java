// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Blanks a dark surround only when all four edges of a nearly front-on bright sheet are visible. */
final class CameraPaperBoundary {
    private static final int GRID = 128;
    private static final int LAST = GRID - 1;
    private static final int FIRST_SAMPLE = 35;
    private static final int SAMPLE_COUNT = 29;
    private static final int PEAKS = 3;
    private static final int MAX_DEPTH = 35;
    private static final double MAX_SLOPE = .115;
    private static final double MARGIN = 2.25;
    private static final double WHOLE_MEASURE_MARGIN = .75;
    private static final double POSITION_TOLERANCE = .003;
    private static final double STAFF_BAND_HEIGHT = .025;
    private static final double ALTERNATE_FRAME_ANGLE = Math.toRadians(16);
    private static final double COMPLETE_EDGE_FRAME_ANGLE = Math.toRadians(24);
    private static final double STRONG_SOURCE_ROLL = .52;
    private static final double MAX_ROLL_DISAGREEMENT = .42;

    private final Edge[] edges;
    private final int tightSide;

    private CameraPaperBoundary(Edge[] edges) {
        this(edges, -1);
    }

    private CameraPaperBoundary(Edge[] edges, int tightSide) {
        this.edges = edges;
        this.tightSide = tightSide;
    }

    static CameraPaperBoundary detect(byte[] gray, int width, int height) {
        if (width < 512 || height < 512 || gray.length != (long) width * height) return null;
        int[][] grid = sample(gray, width, height);
        Edge[] edges = new Edge[4];
        for (int side = 0; side < 4; side++) {
            edges[side] = findEdge(grid, side);
            if (edges[side] == null || Math.abs(edges[side].slope()) > MAX_SLOPE
                    || edges[side].at(0) < -1 || edges[side].at(LAST) < -1
                    || edges[side].at(0) > MAX_DEPTH || edges[side].at(LAST) > MAX_DEPTH)
                return null;
        }
        if (edges[0].at(64) + edges[1].at(64) > 48 || edges[2].at(64) + edges[3].at(64) > 48)
            return null;
        return new CameraPaperBoundary(edges);
    }

    static CameraPerspective perspective(byte[] gray, int width, int height) {
        if (width < 512 || height < 512 || height < 1.15 * width
                || gray.length != (long) width * height) return null;
        int[][] grid = sample(gray, width, height);
        Edge top = findEdge(grid, 0);
        Edge bottom = findEdge(grid, 1);
        Edge left = findEdge(grid, 2);
        Edge right = findEdge(grid, 3);
        CameraPerspective standard = perspective(top, bottom, left, right, width, height);
        if (standard != null) return standard;
        int known = 0;
        boolean steep = false;
        for (Edge edge : new Edge[]{top, bottom, left, right}) {
            if (edge == null) continue;
            known++;
            steep |= Math.abs(edge.slope()) >= .42;
        }
        if (known < 2 || known == 4 && !steep) return rolledPaper(grid, width, height);
        // A strongly rolled view can push a real border past the ordinary
        // depth or slope window. Retry only after finding other paper edges.
        top = findEdge(grid, 0, 47, .70);
        bottom = findEdge(grid, 1, 47, .70);
        left = findEdge(grid, 2, 47, .70);
        right = findEdge(grid, 3, 47, .70);
        // In a compound view, a short diagonal border may occupy mostly one
        // side of the photo. Only widen sampling when its other three edges
        // already anchor the sheet.
        if (left != null && right != null) {
            if (top == null && bottom != null) top = findEdge(grid, 0, 52, .84, 19, 45);
            else if (bottom == null && top != null) bottom = findEdge(grid, 1, 52, .84, 19, 45);
        }
        CameraPerspective expanded = perspective(top, bottom, left, right, width, height);
        return expanded != null ? expanded : rolledPaper(grid, width, height);
    }

    /** Prove a bright paper interior and four edges before widening the search for strong roll. */
    private static CameraPerspective rolledPaper(int[][] grid, int width, int height) {
        // Printed ink can occupy the center cell even on clearly bright paper.
        int[] interiorTones = new int[9];
        int sample = 0;
        for (int y = 63; y <= 65; y++)
            for (int x = 63; x <= 65; x++) interiorTones[sample++] = grid[y][x];
        Arrays.sort(interiorTones);
        int interior = interiorTones[4];
        if (interior < 145
                || interior - grid[8][8] < 28 || interior - grid[8][119] < 28
                || interior - grid[119][8] < 28 || interior - grid[119][119] < 28) return null;
        CameraPerspective direct = rolledEdges(grid, width, height);
        if (direct != null) return direct;

        // The original frame can show a complete edge on too few scan rows or
        // columns when the page rolls far enough. Refit in both bounded orientations.
        CameraPerspective positive = rotatedPaper(grid, width, height, ALTERNATE_FRAME_ANGLE, 4);
        CameraPerspective negative = rotatedPaper(grid, width, height, -ALTERNATE_FRAME_ANGLE, 4);
        if (positive == null && negative == null) {
            // A steep pitch can leave the short paper edges difficult to sample after
            // the first reorientation. A wider turn requires every source witness.
            positive = rotatedPaper(grid, width, height, COMPLETE_EDGE_FRAME_ANGLE, 5);
            negative = rotatedPaper(grid, width, height, -COMPLETE_EDGE_FRAME_ANGLE, 5);
        }
        return positive == null ? negative : negative == null ? positive : null;
    }

    private static CameraPerspective rolledEdges(int[][] grid, int width, int height) {
        Edge top = findEdge(grid, 0, 61, 1.05, 17, 47);
        Edge bottom = findEdge(grid, 1, 61, 1.05, 17, 47);
        Edge left = findEdge(grid, 2, 61, 1.05, 17, 47);
        Edge right = findEdge(grid, 3, 61, 1.05, 17, 47);
        if (top != null && bottom != null && left != null && right != null) {
            double rollX = (top.slope() - bottom.slope()) * height / (2.0 * width);
            double rollY = (left.slope() - right.slope()) * width / (2.0 * height);
            if (rollX * rollY < 0 && Math.min(Math.abs(rollX), Math.abs(rollY)) >= .23
                    && Math.abs(rollX + rollY) <= .15) {
                CameraPerspective ordinaryRoll = perspective(top, bottom, left, right, width, height);
                if (ordinaryRoll != null) return ordinaryRoll;
            }
        }
        return steepPaper(grid, width, height);
    }

    private static CameraPerspective steepPaper(int[][] grid, int width, int height) {
        // At strong roll the geometric sides occupy disjoint sections of the scan.
        // The neighboring side can otherwise win an independent scan with longer support.
        Edge[][] edges = new Edge[2][4];
        EdgeTransitions[] transitionsBySide = new EdgeTransitions[4];
        for (int side = 0; side < 4; side++) {
            var transitions = edgeTransitions(grid, side, 70, 9, 55);
            transitionsBySide[side] = transitions;
            int sign = side == 0 || side == 3 ? 1 : -1;
            edges[0][side] = fitEdge(transitions, 1.30, 9, sign, 15, 30);
            edges[1][side] = fitEdge(transitions, 1.30, 9, -sign, 15, 30);
        }
        CameraPerspective positive = provedSteepPaper(grid, edges[0], width, height, false, false);
        CameraPerspective negative = provedSteepPaper(grid, edges[1], width, height, false, false);
        if (positive == null && negative == null) {
            positive = steepPaperWithLevelEdge(grid, transitionsBySide, edges[0], width, height);
            negative = steepPaperWithLevelEdge(grid, transitionsBySide, edges[1], width, height);
        }
        if (positive == null && negative == null) {
            positive = steepPaperWithTransposedEdge(grid, transitionsBySide, edges[0], true, width, height);
            negative = steepPaperWithTransposedEdge(grid, transitionsBySide, edges[1], false, width, height);
        }
        return positive == null ? negative : negative == null ? positive : null;
    }

    private static CameraPerspective steepPaperWithLevelEdge(int[][] grid, EdgeTransitions[] transitions,
            Edge[] edges, int width, int height) {
        // Compound tilt can cancel the roll on one short edge. Refit that edge only after
        // the opposite edge and both flanks provide independent signed transitions.
        if (edges[2] == null || edges[3] == null) return null;
        int levelSide = edges[0] == null || Math.abs(edges[0].slope()) <= .10 ? 0 : 1;
        Edge level = edges[levelSide], opposite = edges[1 - levelSide];
        if (level != null && Math.abs(level.slope()) > .10
                || opposite == null || Math.abs(opposite.slope()) < .20) return null;
        edges = edges.clone();
        edges[levelSide] = fitEdge(transitions[levelSide], .10, 9, 0, 15, 30);
        return provedSteepPaper(grid, edges, width, height, true, false);
    }

    private static CameraPerspective steepPaperWithTransposedEdge(int[][] grid, EdgeTransitions[] transitions,
            Edge[] edges, boolean positiveRoll, int width, int height) {
        if (edges[2] == null || edges[3] == null || (edges[0] == null) == (edges[1] == null)) return null;
        int missing = edges[0] == null ? 0 : 1;
        if (Math.abs(edges[1 - missing].slope()) < .45) return null;

        // The short horizontal projection may still give a long, signed edge in row scans.
        // The two edges on that flank have opposite signed slopes.
        boolean scanFromRight = positiveRoll == (missing == 0);
        Edge transposed = fitEdge(transitions[scanFromRight ? 3 : 2], .77, 9,
                missing == 0 ? -1 : 1, 19, 40);
        if (transposed == null || Math.abs(transposed.slope()) < .45
                || Math.abs(transposed.slope()) > .77) return null;
        double inward = scanFromRight ? -1 : 1;
        double slope = inward / transposed.slope();
        double intercept = ((scanFromRight ? LAST : 0) - transposed.intercept())
                / transposed.slope();
        edges = edges.clone();
        edges[missing] = missing == 0 ? new Edge(slope, intercept) : new Edge(-slope, LAST - intercept);
        return provedSteepPaper(grid, edges, width, height, false, true);
    }

    private static CameraPerspective provedSteepPaper(int[][] grid, Edge[] edges, int width, int height,
            boolean levelEdge, boolean transposedEdge) {
        for (var edge : edges) if (edge == null) return null;
        double rollX = Math.abs(edges[0].slope() - edges[1].slope()) * height / (2.0 * width);
        double rollY = Math.abs(edges[2].slope() - edges[3].slope()) * width / (2.0 * height);
        if (rollX < (levelEdge ? .12 : .23) || rollY < (levelEdge ? .40 : .23)
                || Math.abs(Math.atan(rollX) - Math.atan(rollY)) > MAX_ROLL_DISAGREEMENT) return null;
        if (!projectiveConvergence(edges[0], edges[1], edges[2], edges[3], width, height)) return null;
        var corners = paperCorners(edges[0], edges[1], edges[2], edges[3]);
        int sideProof = minimumSideWitnesses(grid, corners);
        if (sideProof < 4) return null;
        boolean completeSideProof = sideProof == 5;
        if (levelEdge && rollX < .14 && !completeSideProof) return null;
        // A strong signed roll can shorten the horizontal projection even when all four
        // borders are directly visible. Require every side sample before using the edge-length gate.
        double frameAspect = height / (double) width;
        var projection = CameraPerspective.fromObliqueCorners(
                corners[0], corners[1], corners[2], corners[3], frameAspect, .42, transposedEdge);
        if (projection != null || transposedEdge || !completeSideProof || Math.min(rollX, rollY) < .40)
            return projection;
        return CameraPerspective.fromObliqueCorners(
                corners[0], corners[1], corners[2], corners[3], frameAspect, .42, true);
    }

    private static CameraPerspective rotatedPaper(int[][] grid, int width, int height, double angle,
            int requiredSourceWitnesses) {
        double aspect = height / (double) width;
        var frame = new RotatedFrame(Math.cos(angle), Math.sin(angle) * aspect, Math.sin(angle) / aspect);
        CameraPerspective fitted = rolledEdges(frame.samples(grid), width, height);
        if (fitted == null) return null;

        var tl = frame.source(fitted.source(0, 0));
        var tr = frame.source(fitted.source(1, 0));
        var br = frame.source(fitted.source(1, 1));
        var bl = frame.source(fitted.source(0, 1));
        // Both axes must confirm the direction of strong roll in the source.
        double across = Math.atan2((tr.y() - tl.y() + br.y() - bl.y()) * height,
                (tr.x() - tl.x() + br.x() - bl.x()) * width);
        double down = Math.atan2((tl.x() - bl.x() + tr.x() - br.x()) * width,
                (bl.y() - tl.y() + br.y() - tr.y()) * height);
        double sign = Math.signum(angle);
        across *= sign;
        down *= sign;
        double weakerAxis = Math.min(across, down);
        boolean strongAcrossBothAxes = weakerAxis >= STRONG_SOURCE_ROLL;
        if (!strongAcrossBothAxes && (weakerAxis <= 0 || (across + down) * .5 < STRONG_SOURCE_ROLL
                || Math.abs(across - down) > MAX_ROLL_DISAGREEMENT)) return null;

        // Interpolation and out-of-frame padding can propose a line, but cannot
        // establish a new paper edge. Check the original samples before rectifying.
        int witnesses = minimumSideWitnesses(grid, new CameraPerspective.Point[] {tl, tr, br, bl});
        if (strongAcrossBothAxes) {
            return witnesses < requiredSourceWitnesses ? null : CameraPerspective.checkedCorners(tl, tr, br, bl);
        }

        // Compound convergence can counteract rotation more on one axis. The combined
        // estimate needs every source witness and must still meet the oblique size checks.
        return witnesses == 5 ? CameraPerspective.fromObliqueCorners(tl, tr, br, bl, aspect, .42) : null;
    }

    private record RotatedFrame(double cos, double sinByAspect, double sinOverAspect) {
        private CameraPerspective.Point source(CameraPerspective.Point point) {
            double x = point.x() - .5, y = point.y() - .5;
            return new CameraPerspective.Point(.5 + cos * x - sinByAspect * y,
                    .5 + sinOverAspect * x + cos * y);
        }

        private int[][] samples(int[][] grid) {
            int[][] rotated = new int[GRID][GRID];
            for (int y = 0; y < GRID; y++) {
                for (int x = 0; x < GRID; x++) {
                    var point = source(new CameraPerspective.Point((x + .5) / GRID, (y + .5) / GRID));
                    double px = point.x() * GRID - .5, py = point.y() * GRID - .5;
                    int left = (int) Math.floor(px), top = (int) Math.floor(py);
                    if (left < 0 || left >= LAST || top < 0 || top >= LAST) continue;
                    double fx = px - left, fy = py - top;
                    rotated[y][x] = (int) Math.round((grid[top][left] * (1 - fx) + grid[top][left + 1] * fx)
                            * (1 - fy) + (grid[top + 1][left] * (1 - fx) + grid[top + 1][left + 1] * fx) * fy);
                }
            }
            return rotated;
        }
    }

    private static int minimumSideWitnesses(int[][] grid, CameraPerspective.Point[] corners) {
        for (var corner : corners) {
            double x = corner.x() * GRID - .5, y = corner.y() * GRID - .5;
            if (!(x >= 4 && x <= LAST - 4 && y >= 4 && y <= LAST - 4)) return 0;
        }
        int minimumWitnesses = 5;
        for (int i = 0; i < corners.length; i++) {
            var first = corners[i];
            var last = corners[(i + 1) % corners.length];
            double x = first.x() * GRID - .5, y = first.y() * GRID - .5;
            double dx = (last.x() - first.x()) * GRID, dy = (last.y() - first.y()) * GRID;
            double length = Math.hypot(dx, dy);
            if (length < 30) return 0;
            double normal = 3 / length;
            int witnesses = 0;
            for (int step = 1; step <= 5; step++) {
                double alongX = x + dx * step / 6, alongY = y + dy * step / 6;
                int inside = grid[(int) Math.round(alongY + dx * normal)]
                        [(int) Math.round(alongX - dy * normal)];
                int outside = grid[(int) Math.round(alongY - dx * normal)]
                        [(int) Math.round(alongX + dy * normal)];
                if (inside >= 145 && inside - outside >= 28) witnesses++;
            }
            if (witnesses < 4) return 0;
            minimumWitnesses = Math.min(minimumWitnesses, witnesses);
        }
        return minimumWitnesses;
    }

    private static CameraPerspective perspective(Edge top, Edge bottom, Edge left, Edge right,
            int width, int height) {
        if (top == null || bottom == null || left == null || right == null) return null;
        boolean sideTilt = converges(top, bottom) && nearlyLevel(left, right);
        boolean forwardTilt = converges(left, right) && nearlyLevel(top, bottom);
        if (!sideTilt && !forwardTilt
                && !projectiveConvergence(top, bottom, left, right, width, height)) return null;

        var corners = paperCorners(top, bottom, left, right);
        return sideTilt || forwardTilt
                ? CameraPerspective.fromCorners(corners[0], corners[1], corners[2], corners[3], sideTilt)
                : CameraPerspective.fromObliqueCorners(
                        corners[0], corners[1], corners[2], corners[3], height / (double) width);
    }

    private static CameraPerspective.Point[] paperCorners(Edge top, Edge bottom, Edge left, Edge right) {
        Edge bottomLine = new Edge(-bottom.slope(), LAST - bottom.intercept());
        Edge rightLine = new Edge(-right.slope(), LAST - right.intercept());
        return new CameraPerspective.Point[]{intersection(top, left), intersection(top, rightLine),
                intersection(bottomLine, rightLine), intersection(bottomLine, left)};
    }

    private static boolean nearlyLevel(Edge a, Edge b) {
        return Math.abs(a.slope()) <= .085 && Math.abs(b.slope()) <= .085;
    }

    private static boolean projectiveConvergence(Edge top, Edge bottom, Edge left, Edge right,
            int width, int height) {
        // Each slope describes inward motion, so their sum cancels the common
        // rotation of two parallel edges. Two positive spreads are a compound tilt.
        double horizontal = Math.abs(top.slope() + bottom.slope());
        double vertical = Math.abs(left.slope() + right.slope());
        if (Math.max(horizontal, vertical) < .16) return false;
        if (Math.min(horizontal, vertical) >= .045) return true;

        boolean sideways = horizontal > vertical;
        Edge first = sideways ? top : left;
        Edge second = sideways ? bottom : right;
        if (first.slope() * second.slope() > 0
                && Math.min(Math.abs(first.slope()), Math.abs(second.slope())) >= .044) return true;
        // A rotated sheet can put one converging edge near level. Require the
        // perpendicular pair to independently show the matching paper rotation.
        double rollX = (top.slope() - bottom.slope()) * height / (2.0 * width);
        double rollY = (left.slope() - right.slope()) * width / (2.0 * height);
        return rollX * rollY < 0 && Math.min(Math.abs(rollX), Math.abs(rollY)) >= .055
                && Math.abs(rollX + rollY) <= .075;
    }

    // The slopes measure inward depths. Both ends converge towards the same edge
    // in a perspective photograph. Flat rotation makes their inward slopes oppose.
    private static boolean converges(Edge first, Edge second) {
        return Math.abs(first.slope()) >= .044 && first.slope() * second.slope() >= .020
                && Math.abs(first.slope() + second.slope()) >= .32;
    }

    private static CameraPerspective.Point intersection(Edge horizontal, Edge vertical) {
        double x = (vertical.intercept() + vertical.slope() * horizontal.intercept())
                / (1 - vertical.slope() * horizontal.slope());
        return new CameraPerspective.Point((x + .5) / GRID, (horizontal.at(x) + .5) / GRID);
    }

    boolean hasExteriorNotes(ScorePageInterpretation page) {
        int exterior = outsideCount(page);
        return exterior >= 8 && exterior * 10 >= page.notes().size();
    }

    CameraPaperBoundary recoveryBoundary(ScorePageInterpretation page) {
        if (hasExteriorNotes(page)) return this;
        for (int side = 0; side < edges.length; side++)
            if (hasWholeExteriorMeasure(page, side))
                return hasRepeatedMarginRegions(page, side) ? this : new CameraPaperBoundary(edges, side);
        return null;
    }

    private boolean hasRepeatedMarginRegions(ScorePageInterpretation page, int side) {
        if (side < 2) return false;
        var regions = page.measures();
        boolean[] containsInterior = new boolean[regions.size()];
        for (var note : page.notes()) {
            var center = center(page, note);
            if (!outsideSide(side, center.x() * GRID - .5, center.y() * GRID - .5, MARGIN))
                containsInterior[note.measureIndex()] = true;
        }
        float first = Float.POSITIVE_INFINITY, last = Float.NEGATIVE_INFINITY;
        for (int index = 0; index < regions.size(); index++) {
            var region = regions.get(index);
            float middle = (region.top() + region.bottom()) * .5f;
            double y = middle * GRID - .5;
            double edge = edges[side].at(y);
            double near = (side == 2 ? region.left() : 1 - region.right()) * GRID - .5;
            double far = (side == 2 ? region.right() : 1 - region.left()) * GRID - .5;
            // A phantom from a table margin can straddle the paper with its empty inner tail.
            // Require two distinct staff rows, with no assigned head in their retained paper.
            if (containsInterior[index] || !sampledSide(side, 0, y) || near > 1 || far <= edge
                    || edge - near < (far - near) * .4) continue;
            first = Math.min(first, middle);
            last = Math.max(last, middle);
        }
        return last - first >= STAFF_BAND_HEIGHT * 2;
    }

    private boolean hasWholeExteriorMeasure(ScorePageInterpretation page, int side) {
        int measures = page.measures().size();
        int[] exterior = new int[measures];
        int[] wellOutside = new int[measures];
        boolean[] containsOtherNotes = new boolean[measures];
        for (var note : page.notes()) {
            int owner = note.measureIndex();
            var center = center(page, note);
            double x = center.x() * GRID - .5, y = center.y() * GRID - .5;
            if (sampledSide(side, x, y) && outsideSide(side, x, y, WHOLE_MEASURE_MARGIN)) {
                exterior[owner]++;
                if (outsideSide(side, x, y, MARGIN)) wellOutside[owner]++;
            } else containsOtherNotes[owner] = true;
        }
        // One complete measure can be spurious even when its notes account for little of the page.
        for (int owner = 0; owner < measures; owner++)
            if (exterior[owner] >= 4 && wellOutside[owner] >= 2 && !containsOtherNotes[owner]) return true;
        return false;
    }

    boolean preservesInterior(ScorePageInterpretation baseline, ScorePageInterpretation candidate) {
        return preservesInterior(baseline, candidate, null, null, 0, 0);
    }

    boolean preservesInterior(ScorePageInterpretation baseline, ScorePageInterpretation candidate,
            byte[] sourceLabels, byte[] sourceGray, int width, int height) {
        // Reject no-op retries and retries that merely traded exterior notes for interior losses.
        int exteriorBefore = outsideCount(baseline);
        int exteriorAfter = outsideCount(candidate);
        if (exteriorAfter * 4 > exteriorBefore) return false;
        List<Center> before = interiorCenters(baseline);
        List<Center> after = interiorCenters(candidate);
        boolean canRecoverSystems = exteriorAfter == 0 && exteriorBefore * 4 >= baseline.notes().size()
                && exteriorBefore >= 20 && sourceLabels != null && sourceGray != null
                && sourceLabels.length == (long) width * height && sourceGray.length == sourceLabels.length
                && candidate.measures().size() < baseline.measures().size();
        var discovered = canRecoverSystems ? new ArrayList<Center>() : null;
        before.sort(Comparator.comparingDouble(Center::y));
        boolean[] used = new boolean[before.size()];
        int retained = 0;
        for (Center next : after) {
            int closest = -1;
            double bestDistance = POSITION_TOLERANCE * POSITION_TOLERANCE;
            for (int i = 0; i < before.size(); i++) {
                if (used[i]) continue;
                Center source = before.get(i);
                double x = source.x() - next.x(), y = source.y() - next.y();
                double distance = x * x + y * y;
                if (distance < bestDistance) {
                    closest = i;
                    bestDistance = distance;
                }
            }
            if (closest >= 0) {
                used[closest] = true;
                retained++;
            } else if (discovered != null) discovered.add(next);
        }
        if (before.isEmpty() || retained * 10 < before.size() * 7) return false;
        if (!retainsPopulatedBands(before, used)
                && (tightSide >= 0 || exteriorAfter != 0 || !hasExteriorNotes(baseline)
                        || retained != after.size() || retained * 5 < before.size() * 4
                        || !losesOnlyProvedExteriorApron(before, used, sourceGray, width, height)))
            return false;
        if (tightSide >= 0 && retained != before.size()) return false;
        if (retained * 20 >= after.size() * 19) return true;

        // Exterior marks can merge genuine rows and keep their existing head pixels out of the
        // first score. Allow that specific recovery only with strong bidirectional coverage.
        return discovered != null && retained * 5 >= Math.max(before.size(), after.size()) * 4
                && provesRecoveredSystems(baseline.measures(), candidate.measures(), discovered,
                        sourceLabels, sourceGray, width, height);
    }

    private static boolean provesRecoveredSystems(List<MeasureRegion> before, List<MeasureRegion> after,
            List<Center> discovered, byte[] labels, byte[] gray, int width, int height) {
        if (discovered.size() < 8) return false;
        var perMeasure = new java.util.HashMap<Integer, Integer>();
        for (var center : discovered) {
            if (!originalHead(center, labels, gray, width, height)) return false;
            perMeasure.merge(center.measure(), 1, Integer::sum);
        }
        var populated = perMeasure.entrySet().stream().filter(entry -> entry.getValue() >= 4)
                .map(entry -> after.get(entry.getKey())).toList();
        for (var upper : populated)
            for (var lower : populated) {
                float commonLeft = Math.max(upper.left(), lower.left());
                float commonRight = Math.min(upper.right(), lower.right());
                if (lower.top() - upper.bottom() < STAFF_BAND_HEIGHT * .5 || commonRight <= commonLeft)
                    continue;
                float upperBand = (upper.top() + upper.bottom()) * .5f;
                float lowerBand = (lower.top() + lower.bottom()) * .5f;
                float x = (commonLeft + commonRight) * .5f;
                for (var merged : before)
                    if (merged.left() < x && merged.right() > x
                            && merged.top() < upperBand && merged.bottom() > lowerBand)
                        return true;
            }
        return false;
    }

    private static boolean originalHead(Center center, byte[] labels, byte[] gray, int width, int height) {
        int x = (int) Math.round(center.x() * width), y = (int) Math.round(center.y() * height);
        int radius = Math.max(2, width / 320);
        if (x < radius || y < radius || x >= width - radius || y >= height - radius) return false;
        int at = y * width + x;
        if (labels[at] != OmrMeasurePostProcessor.NOTEHEAD || (gray[at] & 255) >= 155) return false;
        int side = 2 * radius + 1;
        int minimum = (side * side + 3) / 4;
        for (int row = y - radius; row <= y + radius; row++)
            for (int col = x - radius; col <= x + radius; col++) {
                at = row * width + col;
                if (labels[at] == OmrMeasurePostProcessor.NOTEHEAD && (gray[at] & 255) < 155
                        && --minimum == 0) return true;
            }
        return false;
    }

    /**
     * A run of table marks in the safety apron can look like an entire staff band.
     * Every removed center must still lie beyond the same fitted paper side and
     * on the dark side of a local transition measured on the original photo.
     */
    private boolean losesOnlyProvedExteriorApron(
            List<Center> before, boolean[] used, byte[] gray, int width, int height) {
        if (gray == null || width < 512 || height < 512 || gray.length != (long) width * height)
            return false;
        int provedSide = -1;
        for (int i = 0; i < before.size(); i++) {
            if (used[i]) continue;
            Center center = before.get(i);
            double x = center.x() * GRID - .5, y = center.y() * GRID - .5;
            int side = outsideSide(2, x, y, .45) ? 2 : outsideSide(3, x, y, .45) ? 3 : -1;
            if (side < 0 || provedSide >= 0 && side != provedSide
                    || !locallyOutsidePaper(gray, width, height, center, side)) return false;
            provedSide = side;
        }
        return provedSide >= 0;
    }

    private boolean locallyOutsidePaper(byte[] gray, int width, int height, Center center, int side) {
        double cell = width / (double) GRID;
        int inward = side == 2 ? 1 : -1;
        int witnesses = 0;
        for (int row = -1; row <= 1; row++) {
            int py = (int) Math.round(center.y() * height + row * height / (2.0 * GRID));
            double depth = edges[side].at(gridCoordinate(py, height));
            double edge = (side == 2 ? depth + .5 : LAST - depth + .5) * cell;
            int paper = patchBrightness(gray, width, height, edge + inward * .65 * cell, py);
            int near = patchBrightness(gray, width, height, center.x() * width + inward * .15 * cell, py);
            int far = patchBrightness(gray, width, height, center.x() * width - inward * .45 * cell, py);
            if (paper >= 150 && near >= 0 && far >= 0 && paper - Math.max(near, far) >= 26)
                witnesses++;
        }
        return witnesses >= 2;
    }

    private static int patchBrightness(byte[] gray, int width, int height, double x, int y) {
        int radius = Math.max(1, width / (GRID * 8));
        int center = (int) Math.round(x);
        if (center - radius < 0 || center + radius >= width || y - radius < 0 || y + radius >= height)
            return -1;
        int sum = 0;
        for (int row = y - radius; row <= y + radius; row++)
            for (int col = center - radius; col <= center + radius; col++)
                sum += gray[row * width + col] & 255;
        int diameter = 2 * radius + 1;
        return sum / (diameter * diameter);
    }

    private static boolean retainsPopulatedBands(List<Center> before, boolean[] used) {
        int end = 0, matched = 0;
        for (int start = 0; start < before.size(); start++) {
            double limit = before.get(start).y() + STAFF_BAND_HEIGHT;
            while (end < before.size() && before.get(end).y() <= limit) {
                if (used[end]) matched++;
                end++;
            }
            int notes = end - start;
            // Coarse vertical coverage catches a missing staff even when global counts look safe.
            if (notes >= 8 && matched * 3 < notes) return false;
            if (used[start]) matched--;
        }
        return true;
    }

    private int outsideCount(ScorePageInterpretation page) {
        int count = 0;
        for (ScoreNoteEvent note : page.notes()) {
            if (isOutside(center(page, note))) count++;
        }
        return count;
    }

    private List<Center> interiorCenters(ScorePageInterpretation page) {
        var inside = new ArrayList<Center>();
        for (ScoreNoteEvent note : page.notes()) {
            Center center = center(page, note);
            if (!isOutside(center)) inside.add(center);
        }
        return inside;
    }

    private record Center(double x, double y, int measure) {}

    private static Center center(ScorePageInterpretation page, ScoreNoteEvent note) {
        var measure = page.measures().get(note.measureIndex());
        return new Center(measure.left() + (measure.right() - measure.left()) * note.positionInMeasure(),
                note.pageY(), note.measureIndex());
    }

    private boolean isOutside(Center center) {
        return outside(center.x() * GRID - .5, center.y() * GRID - .5);
    }

    void maskOutside(byte[] labels, byte[] gray, byte[] corrected, int width, int height) {
        for (int y = 0; y < height; y++) {
            double gridY = gridCoordinate(y, height);
            int left = 0;
            int right = width - 1;
            while (left <= right && outside(gridCoordinate(left, width), gridY)) left++;
            while (right >= left && outside(gridCoordinate(right, width), gridY)) right--;
            int offset = y * width;
            whiten(labels, gray, corrected, offset, offset + left);
            whiten(labels, gray, corrected, offset + right + 1, offset + width);
        }
    }

    private boolean outside(double x, double y) {
        return y + MARGIN < edges[0].at(x)
                || LAST - y + MARGIN < edges[1].at(x)
                || x + MARGIN < edges[2].at(y)
                || LAST - x + MARGIN < edges[3].at(y)
                || tightSide >= 0 && sampledSide(tightSide, x, y)
                        && outsideSide(tightSide, x, y, WHOLE_MEASURE_MARGIN);
    }

    private static boolean sampledSide(int side, double x, double y) {
        double along = side < 2 ? x : y;
        return along >= FIRST_SAMPLE - 2 && along <= FIRST_SAMPLE + 2 * SAMPLE_COUNT;
    }

    private boolean outsideSide(int side, double x, double y, double margin) {
        double depth = switch (side) {
            case 0 -> y;
            case 1 -> LAST - y;
            case 2 -> x;
            default -> LAST - x;
        };
        return depth + margin < edges[side].at(side < 2 ? x : y);
    }

    private static void whiten(byte[] labels, byte[] gray, byte[] corrected, int start, int end) {
        Arrays.fill(labels, start, end, (byte) 0);
        Arrays.fill(gray, start, end, (byte) 255);
        if (corrected != null) Arrays.fill(corrected, start, end, (byte) 255);
    }

    private static double gridCoordinate(int position, int length) {
        return (position + .5) * GRID / length - .5;
    }

    private static int[][] sample(byte[] gray, int width, int height) {
        int[][] grid = new int[GRID][GRID];
        int[] columns = new int[GRID * 4];
        int[] rows = new int[GRID * 4];
        for (int sample = 0; sample < columns.length; sample++) {
            columns[sample] = (int) ((2L * sample + 1) * width / (2 * columns.length));
            rows[sample] = (int) ((2L * sample + 1) * height / (2 * rows.length));
        }
        for (int y = 0; y < GRID; y++) {
            for (int x = 0; x < GRID; x++) {
                int sum = 0;
                for (int dy = 0; dy < 4; dy++) {
                    int row = rows[4 * y + dy] * width;
                    for (int dx = 0; dx < 4; dx++) sum += gray[row + columns[4 * x + dx]] & 255;
                }
                grid[y][x] = (sum + 8) / 16;
            }
        }
        return grid;
    }

    private record Edge(double slope, double intercept) {
        double at(double coordinate) {
            return slope * coordinate + intercept;
        }
    }

    // Trace the three strongest separated dark-to-light transitions at each cross-section.
    private static Edge findEdge(int[][] grid, int side) {
        return findEdge(grid, side, MAX_DEPTH, .45);
    }

    private static Edge findEdge(int[][] grid, int side, int maxDepth, double maxSlope) {
        return findEdge(grid, side, maxDepth, maxSlope, FIRST_SAMPLE, SAMPLE_COUNT);
    }

    private static Edge findEdge(int[][] grid, int side, int maxDepth, double maxSlope,
            int firstSample, int sampleCount) {
        return fitEdge(edgeTransitions(grid, side, maxDepth, firstSample, sampleCount),
                maxSlope, firstSample, 0, 19, 44);
    }

    private record EdgeTransitions(int[][] depths, int[][] strengths) {}

    private static EdgeTransitions edgeTransitions(int[][] grid, int side, int maxDepth,
            int firstSample, int sampleCount) {
        int[][] depths = new int[sampleCount][PEAKS];
        int[][] strengths = new int[sampleCount][PEAKS];
        int[] contrast = new int[maxDepth + 1];
        int[] window = new int[5];
        for (int i = 0; i < sampleCount; i++) {
            int along = firstSample + 2 * i;
            for (int depth = 2; depth <= maxDepth; depth++) {
                int dark = median(grid, side, along, Math.max(0, depth - 5), depth - 1, window);
                int light = median(grid, side, along, depth + 1, depth + 6, window);
                int edgeStep = gridPixel(grid, side, along, depth + 1)
                        - gridPixel(grid, side, along, depth - 1);
                // The wider windows prove a bright interior and dark surround. Local slope
                // locates the transition within that plateau instead of choosing the deepest cell.
                contrast[depth] = light >= 135 && light - dark >= 19 && edgeStep > 6
                        ? Math.min(64, light - dark) + edgeStep : 0;
            }
            for (int peak = 0; peak < PEAKS; peak++) {
                int best = 0;
                for (int depth = 2; depth <= maxDepth; depth++)
                    if (contrast[depth] >= contrast[best]) best = depth;
                if (contrast[best] == 0) break;
                depths[i][peak] = best;
                strengths[i][peak] = contrast[best];
                Arrays.fill(contrast, Math.max(2, best - 3), Math.min(maxDepth + 1, best + 4), 0);
            }
        }
        return new EdgeTransitions(depths, strengths);
    }

    private static int median(int[][] grid, int side, int along, int first, int last, int[] window) {
        for (int depth = first; depth < last; depth++) {
            window[depth - first] = gridPixel(grid, side, along, depth);
        }
        int count = last - first;
        Arrays.sort(window, 0, count);
        return (window[(count - 1) / 2] + window[count / 2]) / 2;
    }

    private static int gridPixel(int[][] grid, int side, int along, int depth) {
        return switch (side) {
            case 0 -> grid[depth][along];
            case 1 -> grid[LAST - depth][along];
            case 2 -> grid[along][depth];
            default -> grid[along][LAST - depth];
        };
    }

    private static Edge fitEdge(EdgeTransitions transitions, double maxSlope, int firstSample,
            int sign, int minSupport, int minSpan) {
        int[][] depths = transitions.depths(), strengths = transitions.strengths();
        int bestSupport = 0;
        int bestStrength = 0;
        Edge result = null;
        for (int first = 0; first < depths.length; first++) {
            for (int last = first + 11; last < depths.length; last++) {
                for (int a : depths[first]) {
                    if (a == 0) continue;
                    for (int b : depths[last]) {
                        if (b == 0) continue;
                        // Fit without preferring frontal lines. A strongly angled winner is rejected.
                        double slope = (b - a) / (2.0 * (last - first));
                        if (Math.abs(slope) > maxSlope || sign != 0 && sign * slope < .04) continue;
                        double intercept = a - slope * (firstSample + 2 * first);
                        int support = 0, strength = 0, start = -1, end = -1;
                        double x = 0, y = 0, xx = 0, xy = 0;
                        for (int i = 0; i < depths.length; i++) {
                            int along = firstSample + 2 * i;
                            double predicted = slope * along + intercept;
                            int p = 0;
                            while (p < PEAKS && depths[i][p] > 0 && Math.abs(depths[i][p] - predicted) > 2)
                                p++;
                            if (p == PEAKS || depths[i][p] == 0) continue;
                            if (start < 0) start = along;
                            end = along;
                            int depth = depths[i][p];
                            support++;
                            strength += Math.min(strengths[i][p], 96);
                            x += along;
                            y += depth;
                            xx += along * along;
                            xy += along * depth;
                        }
                        if (support < minSupport || end - start < minSpan || support < bestSupport
                                || (support == bestSupport && strength <= bestStrength))
                            continue;
                        double fittedSlope = (support * xy - x * y) / (support * xx - x * x);
                        if (sign != 0 && sign * fittedSlope < .04) continue;
                        bestSupport = support;
                        bestStrength = strength;
                        result = new Edge(fittedSlope, (y - fittedSlope * x) / support);
                    }
                }
            }
        }
        return result;
    }
}
