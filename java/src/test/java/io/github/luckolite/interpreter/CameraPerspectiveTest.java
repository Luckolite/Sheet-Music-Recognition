// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import org.junit.Test;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

public final class CameraPerspectiveTest {
    private static final int WIDTH = 640, HEIGHT = 864;

    @Test
    public void acceptsConvergingSidesAndMapsPositionsInBothDirections() {
        byte[] gray = sheet(.22, .80, .04, .98);
        var camera = CameraPaperBoundary.perspective(gray, WIDTH, HEIGHT);
        assertNotNull(camera);
        var narrow = camera.source(1, 0).x() - camera.source(0, 0).x();
        var broad = camera.source(1, 1).x() - camera.source(0, 1).x();
        assertTrue(narrow / broad < .71);
        for (double x : new double[]{.1, .5, .92}) {
            for (double y : new double[]{.08, .48, .92}) {
                var point = camera.source(x, y);
                var mapped = camera.analysis(point.x(), point.y());
                assertEquals(x, mapped.x(), 1e-9);
                assertEquals(y, mapped.y(), 1e-9);
            }
        }
    }

    @Test
    public void requiresPerspectiveOnBothSides() {
        assertNull(CameraPaperBoundary.perspective(sheet(.10, .90, .10, .90), WIDTH, HEIGHT));
        assertNull(CameraPaperBoundary.perspective(sheet(.21, .95, .04, .95), WIDTH, HEIGHT));
        assertNull(CameraPaperBoundary.perspective(sheet(.20, .94, .03, .77), WIDTH, HEIGHT));
    }

    @Test
    public void keepsSegmentationClassesAndDoesNotMutateSource() {
        byte[] gray = sheet(.22, .80, .04, .98), before = gray.clone();
        byte[] labels = new byte[gray.length];
        for (int y = 0; y < HEIGHT; y++) {
            for (int x = 0; x < WIDTH; x++) {
                if (x > WIDTH / 4 && x < WIDTH * 3 / 4 && y > HEIGHT / 4 && y < HEIGHT * 3 / 4)
                    labels[y * WIDTH + x] = 5;
            }
        }
        var transform = CameraPaperBoundary.perspective(gray, WIDTH, HEIGHT);
        var result = transform.rectify(labels, gray, gray, WIDTH, HEIGHT);
        assertSame(result.gray(), result.corrected());
        assertArrayEquals(before, gray);
        assertEquals(WIDTH, result.width());
        assertEquals((int) Math.round(WIDTH * 11.0 / 8.5), result.height());
        for (byte label : result.labels()) assertTrue(label == 0 || label == 5);
        assertEquals(5, result.labels()[result.height() / 2 * WIDTH + WIDTH / 2]);
    }

    @Test
    public void remapsInteriorOcrAndRefusesWordsOutsideThePaper() {
        var perspective = CameraPaperBoundary.perspective(sheet(.22, .80, .04, .98), WIDTH, HEIGHT);
        var word = new SheetInterpreter.Word("Allegro", .4f, .3f, .6f, .35f,
                SheetInterpreter.WordAdmission.CONTEXT_QUALIFIED);
        var exterior = new SheetInterpreter.Word("table", .02f, .02f, .09f, .04f);
        var first = new SheetInterpreter.NumberToken(4, .22f, .3f, .24f, .32f, .215f);
        var score = perspective.rectify(new SheetInterpreter.Annotations(
                List.of(first), List.of(), List.of(), List.of(word, exterior), List.of()));
        assertEquals(1, score.words().size());
        assertEquals("Allegro", score.words().get(0).text());
        assertEquals(SheetInterpreter.WordAdmission.CONTEXT_QUALIFIED, score.words().get(0).admission());
        assertTrue(score.words().get(0).top() < word.top());
        assertEquals(4, score.measureNumbers().get(0).value());
        assertTrue(score.measureNumbers().get(0).annotationLeft() < score.measureNumbers().get(0).right());
    }

    @Test
    public void restoresPhysicalOverlayAndKeepsWrittenClock() throws Exception {
        var perspective = CameraPaperBoundary.perspective(sheet(.22, .80, .04, .98), WIDTH, HEIGHT);
        int analysisHeight = 828;
        var box = new MeasureRegion(.2f, .6f, .22f, .42f);
        var note = new ScoreNoteEvent(0, .25f, 1, 0, 1, .31f, false, 0);
        var score = new ScorePageInterpretation(List.of(box), List.of(note));
        var event = new LinkedHashMap<String, Object>(Map.of(
                "x", .3 * WIDTH, "y", .31 * analysisHeight, "durationBeats", .5, "startBeat", 1.25));
        var result = new LinkedHashMap<String, Object>(Map.of("score", score, "events", List.of(event)));

        CameraSourceProjection.restore(result, score, perspective, WIDTH, HEIGHT, analysisHeight);

        assertEquals(HEIGHT, result.get("height"));
        var point = perspective.source(.3, .31);
        assertEquals(point.x() * WIDTH, (double) event.get("x"), 1e-6);
        assertEquals(point.y() * HEIGHT, (double) event.get("y"), 1e-6);
        assertEquals(.5, (double) event.get("durationBeats"), 0);
        assertEquals(1.25, (double) event.get("startBeat"), 0);
        var data = (Map<?, ?>) result.get("score");
        var sourceBox = (MeasureRegion) ((List<?>) data.get("measures")).get(0);
        assertTrue(sourceBox.left() < point.x() && sourceBox.right() > point.x());
        assertTrue(sourceBox.top() < point.y() && sourceBox.bottom() > point.y());
        var sourceNote = (Map<?, ?>) ((List<?>) data.get("notes")).get(0);
        assertEquals(note.positionInMeasure(), (float) sourceNote.get("positionInMeasure"), 0);
        assertEquals(point.x(), (double) sourceNote.get("sourceX"), 1e-6);
        assertEquals(point.y(), (double) sourceNote.get("pageY"), 1e-6);
    }

    @Test
    public void sideTiltRectifiesConvergingStaffLinesInBothDirections() {
        for (boolean reverse : new boolean[] {false, true}) {
            byte[] gray = lateralSheet(.12, .88, .23, .72, reverse);
            byte[] untouched = gray.clone();
            var camera = CameraPaperBoundary.perspective(gray, WIDTH, HEIGHT);
            assertNotNull(camera);
            var corrected = camera.rectify(new byte[gray.length], gray, gray, WIDTH, HEIGHT);
            assertNotNull(corrected);
            assertArrayEquals(untouched, gray);
            var staffs = RawStaffLineDetector.detect(corrected.gray(), corrected.width(), corrected.height());
            assertEquals(1, staffs.size());
            assertEquals(corrected.height() * .39, staffs.get(0).top(), 3);
            assertEquals(corrected.height() * .07 / 4, staffs.get(0).gap(), 2);
        }
    }

    @Test
    public void parallelStaffRollDoesNotAuthorizePerspectiveCorrection() {
        byte[] roll = lateralSheet(.09, .81, .18, .90, false);
        assertNull(CameraPaperBoundary.perspective(roll, WIDTH, HEIGHT));
    }

    @Test
    public void recognizesSideTiltWithRollAndObliqueCameraAngles() {
        double[][][] pages = {
            {{.11, .085}, {.765, .098}, {.89, .767}, {.265, .915}},
            {{.169, .085}, {.87, .228}, {.669, .915}, {.13, .695}},
            {{.181, .187}, {.90, .322}, {.643, .813}, {.10, .711}},
            {{.397, .085}, {.893, .325}, {.741, .915}, {.107, .764}},
            {{.456, .085}, {.831, .382}, {.715, .915}, {.169, .659}},
            {{.100, .231}, {.671, .175}, {.900, .712}, {.238, .825}},
        };
        for (var quad : pages) {
            byte[] gray = polygon(quad);
            var map = CameraPaperBoundary.perspective(gray, WIDTH, HEIGHT);
            assertNotNull(map);
            var actual = new CameraPerspective.Point[]{
                map.source(0, 0), map.source(1, 0), map.source(1, 1), map.source(0, 1)};
            for (int i = 0; i < 4; i++) {
                assertEquals(quad[i][0], actual[i].x(), .013);
                assertEquals(quad[i][1], actual[i].y(), .013);
            }
        }
    }

    @Test
    public void usesFullEdgeLengthsWhenRollMasksTheNearFarDifference() {
        var transform = CameraPerspective.fromObliqueCorners(
                new CameraPerspective.Point(.101, .2305), new CameraPerspective.Point(.6752, .1752),
                new CameraPerspective.Point(.896, .7136), new CameraPerspective.Point(.237, .8231),
                HEIGHT / (double) WIDTH);
        assertNotNull(transform);
    }
    @Test
    public void completePaperCanRecoverTiltWithTwentySixDegreesOfRoll() {
        double[][] oblique = {{.1000, .2240}, {.5799, .1384}, {.9000, .6306}, {.5146, .8616}};
        double[][] forward = {{.1000, .3537}, {.5530, .1880}, {.9000, .5992}, {.3183, .8120}};
        for (var quad : List.of(oblique, forward)) {
            var map = CameraPaperBoundary.perspective(polygon(quad), WIDTH, HEIGHT);
            assertNotNull(map);
            var actual = new CameraPerspective.Point[]{
                    map.source(0, 0), map.source(1, 0), map.source(1, 1), map.source(0, 1)};
            for (int i = 0; i < quad.length; i++) {
                assertEquals(quad[i][0], actual[i].x(), .013);
                assertEquals(quad[i][1], actual[i].y(), .013);
            }
        }
        double[][] flat = {{.1000, .3517}, {.5905, .1723}, {.9000, .6483}, {.4095, .8277}};
        assertNull(CameraPaperBoundary.perspective(polygon(flat), WIDTH, HEIGHT));
    }

    @Test
    public void acceptsStrongRollWhenPrintedInkOccupiesTheCenterSample() {
        double[][] corners = {{.513, .139}, {.900, .368}, {.581, .860}, {.100, .777}};
        byte[] gray = polygon(corners);
        assertNotNull(CameraPaperBoundary.perspective(gray, WIDTH, HEIGHT));
        int left = WIDTH / 2, right = WIDTH * 65 / 128;
        int top = HEIGHT / 2, bottom = HEIGHT * 65 / 128;
        for (int y = top; y < bottom; y++) Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right, (byte) 52);
        assertNotNull(CameraPaperBoundary.perspective(gray, WIDTH, HEIGHT));
    }

    @Test
    public void steepRolledPaperRequiresAllFourVisibleEdges() {
        double[][] side = {{.100, .306}, {.511, .173}, {.900, .575}, {.604, .827}};
        double[][] compound = {{.478, .250}, {.900, .290}, {.523, .750}, {.100, .595}};
        double[][] levelEdge = {{.437, .235}, {.900, .231}, {.587, .769}, {.100, .650}};
        for (var paper : List.of(side, compound, levelEdge)) {
            var map = CameraPaperBoundary.perspective(polygon(paper), WIDTH, HEIGHT);
            assertNotNull(map);
            var corners = new CameraPerspective.Point[]{
                    map.source(0, 0), map.source(1, 0), map.source(1, 1), map.source(0, 1)};
            for (int i = 0; i < corners.length; i++) {
                assertEquals(paper[i][0], corners[i].x(), .013);
                assertEquals(paper[i][1], corners[i].y(), .013);
            }
        }
        double[][] rolledFlat = {{.488, .188}, {.900, .412}, {.512, .813}, {.100, .588}};
        assertNull(CameraPaperBoundary.perspective(polygon(rolledFlat), WIDTH, HEIGHT));
        for (var corner : side) corner[0] -= .137;
        assertNull(CameraPaperBoundary.perspective(polygon(side), WIDTH, HEIGHT));
        for (var corner : levelEdge) corner[0] -= .137;
        assertNull(CameraPaperBoundary.perspective(polygon(levelEdge), WIDTH, HEIGHT));
    }

    @Test
    public void recoversShortRolledPaperEdgeFromItsLongerProjection() {
        double[][] paper = {{.100, .446}, {.324, .090}, {.900, .597}, {.496, .910}};
        double[][] mirror = {{.676, .090}, {.900, .446}, {.504, .910}, {.100, .597}};
        for (var shape : List.of(paper, mirror)) {
            var map = CameraPaperBoundary.perspective(polygon(shape), WIDTH, HEIGHT);
            assertNotNull(map);
            var corners = new CameraPerspective.Point[]{
                    map.source(0, 0), map.source(1, 0), map.source(1, 1), map.source(0, 1)};
            for (int i = 0; i < corners.length; i++) {
                assertEquals(shape[i][0], corners[i].x(), .013);
                assertEquals(shape[i][1], corners[i].y(), .013);
            }
        }
        double[][] flat = {{.488, .188}, {.900, .412}, {.512, .813}, {.100, .588}};
        assertNull(CameraPaperBoundary.perspective(polygon(flat), WIDTH, HEIGHT));
        for (var corner : paper) corner[0] -= .134;
        assertNull(CameraPaperBoundary.perspective(polygon(paper), WIDTH, HEIGHT));
    }

    @Test
    public void acceptsShortOrNearlyLevelProjectionWithEveryPaperEdgeVisible() {
        double[][] level = {{.413, .231}, {.900, .350}, {.563, .765}, {.100, .769}};
        double[][] shortProjection = {{.106, .430}, {.364, .085}, {.894, .623}, {.460, .915}};
        for (var paper : List.of(level, shortProjection)) {
            var map = CameraPaperBoundary.perspective(polygon(paper), WIDTH, HEIGHT);
            assertNotNull(map);
            var corners = new CameraPerspective.Point[]{
                    map.source(0, 0), map.source(1, 0), map.source(1, 1), map.source(0, 1)};
            for (int i = 0; i < corners.length; i++) {
                assertEquals(paper[i][0], corners[i].x(), .013);
                assertEquals(paper[i][1], corners[i].y(), .013);
            }
            for (var corner : paper) corner[0] -= .134;
            assertNull(CameraPaperBoundary.perspective(polygon(paper), WIDTH, HEIGHT));
        }
    }

    @Test
    public void recoversSevereSignedRollOnlyWithFourSourceEdges() {
        double[][] paper = {{.104, .391}, {.440, .210}, {.898, .520}, {.693, .790}};
        double[][] mirror = {{.560, .210}, {.896, .391}, {.307, .790}, {.102, .520}};
        for (var shape : List.of(paper, mirror)) {
            var map = CameraPaperBoundary.perspective(polygon(shape), WIDTH, HEIGHT);
            assertNotNull(map);
            var corners = new CameraPerspective.Point[]{
                    map.source(0, 0), map.source(1, 0), map.source(1, 1), map.source(0, 1)};
            for (int i = 0; i < corners.length; i++) {
                assertEquals(shape[i][0], corners[i].x(), .013);
                assertEquals(shape[i][1], corners[i].y(), .013);
            }
        }

        for (var corner : paper) corner[0] -= .14;
        assertNull(CameraPaperBoundary.perspective(polygon(paper), WIDTH, HEIGHT));

        double theta = Math.toRadians(48), aspect = HEIGHT / (double) WIDTH;
        double[][] flat = {{-.215, -.275}, {.215, -.275}, {.215, .275}, {-.215, .275}};
        for (var corner : flat) {
            double x = corner[0], y = corner[1];
            corner[0] = .5 + x * Math.cos(theta) - y * aspect * Math.sin(theta);
            corner[1] = .5 + x * Math.sin(theta) / aspect + y * Math.cos(theta);
        }
        assertNull(CameraPaperBoundary.perspective(polygon(flat), WIDTH, HEIGHT));
    }

    @Test
    public void recoversSteepPitchWhenTheFirstAlternateFrameMissesAnEdge() {
        int width = 768, height = 1024;
        double[][] paper = {{77, 564}, {448, 205}, {691, 563}, {426, 819}};
        for (var corner : paper) {
            corner[0] = (corner[0] - .5) / width;
            corner[1] = (corner[1] - .5) / height;
        }
        var camera = CameraPaperBoundary.perspective(polygon(paper, width, height), width, height);
        assertNotNull(camera);
        var corners = new CameraPerspective.Point[]{
                camera.source(0, 0), camera.source(1, 0), camera.source(1, 1), camera.source(0, 1)};
        for (int i = 0; i < corners.length; i++) {
            assertEquals(paper[i][0], corners[i].x(), .013);
            assertEquals(paper[i][1], corners[i].y(), .013);
        }
        for (var corner : paper) corner[1] += .228;
        assertNull(CameraPaperBoundary.perspective(polygon(paper, width, height), width, height));
    }

    @Test
    public void recoversAsymmetricRollWhenAllFourPaperEdgesAreLong() {
        int width = 768, height = 1024;
        double[][][] pages = {
            {{409, 270}, {691, 461}, {374, 754}, {77, 672}},
            {{394, 270}, {691, 352}, {359, 754}, {77, 563}},
        };
        for (var paper : pages) {
            for (var corner : paper) {
                corner[0] = .5 + (corner[0] / width - .5) * 1.025;
                corner[1] = .5 + (corner[1] / height - .5) * 1.025;
            }
            var camera = CameraPaperBoundary.perspective(polygon(paper, width, height), width, height);
            assertNotNull(camera);
            var corners = new CameraPerspective.Point[]{
                    camera.source(0, 0), camera.source(1, 0), camera.source(1, 1), camera.source(0, 1)};
            for (int i = 0; i < corners.length; i++) {
                assertEquals(paper[i][0], corners[i].x(), .013);
                assertEquals(paper[i][1], corners[i].y(), .013);
                paper[i][0] = .5 + (paper[i][0] - .5) * .9;
                paper[i][1] = .5 + (paper[i][1] - .5) * .9;
            }
            assertNull(CameraPaperBoundary.perspective(polygon(paper, width, height), width, height));
        }
    }

    private static byte[] polygon(double[][] quad) {
        return polygon(quad, WIDTH, HEIGHT);
    }

    private static byte[] polygon(double[][] quad, int width, int height) {
        byte[] gray = new byte[width * height];
        Arrays.fill(gray, (byte) 81);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                boolean inside = true;
                for (int i = 0; i < quad.length && inside; i++) {
                    var a = quad[i];
                    var b = quad[(i + 1) % quad.length];
                    inside = (b[0] - a[0]) * (y / (double) height - a[1])
                            >= (b[1] - a[1]) * (x / (double) width - a[0]);
                }
                if (inside) gray[y * width + x] = (byte) 235;
            }
        }
        return gray;
    }

    private static byte[] lateralSheet(double leftTop, double leftBottom, double rightTop,
            double rightBottom, boolean reverse) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 81);
        int first = (int) Math.round(WIDTH * .13), last = (int) Math.round(WIDTH * .88);
        for (int x = first; x < last; x++) {
            double fraction = (x - first) / (double) (last - first);
            if (reverse) fraction = 1 - fraction;
            double top = (leftTop + fraction * (rightTop - leftTop)) * HEIGHT;
            double bottom = (leftBottom + fraction * (rightBottom - leftBottom)) * HEIGHT;
            for (int y = (int) Math.round(top); y < Math.round(bottom); y++)
                gray[y * WIDTH + x] = (byte) 235;
            if (x < first + 55 || x >= last - 55) continue;
            for (int line = 0; line < 5; line++) {
                int y = (int) Math.round(top + (bottom - top) * (.39 + line * .0175));
                for (int row = y - 1; row <= y + 1; row++) gray[row * WIDTH + x] = 12;
            }
        }
        return gray;
    }

    private static byte[] sheet(double topLeft, double topRight, double bottomLeft, double bottomRight) {
        byte[] gray = new byte[WIDTH * HEIGHT];
        Arrays.fill(gray, (byte) 81);
        for (int y = HEIGHT * 16 / 100; y < HEIGHT * 84 / 100; y++) {
            double t = (y - HEIGHT * .16) / (HEIGHT * .68);
            int left = (int) ((topLeft + t * (bottomLeft - topLeft)) * WIDTH);
            int right = (int) ((topRight + t * (bottomRight - topRight)) * WIDTH);
            Arrays.fill(gray, y * WIDTH + left, y * WIDTH + right, (byte) 235);
        }
        return gray;
    }
}
