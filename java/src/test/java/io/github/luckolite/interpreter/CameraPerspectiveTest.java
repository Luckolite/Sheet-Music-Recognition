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

    @Test
    public void refitsFourVisibleEdgesWhenGridRoundsTheShortEdgeInward() {
        int width = 768, height = 1024;
        double[][] corners = {{394.04, 270.32}, {691.20, 351.73}, {359.16, 753.68}, {76.80, 562.66}};
        double[][] paper = new double[4][2];
        for (int i = 0; i < paper.length; i++) {
            paper[i][0] = (corners[i][0] - .5) / width;
            paper[i][1] = (corners[i][1] - .5) / height;
        }
        var gray = polygon(paper, width, height);
        var map = CameraPaperBoundary.perspective(gray, width, height);
        assertNotNull(map);
        for (int i = 0; i < corners.length; i++) {
            var source = map.source(i == 1 || i == 2 ? 1 : 0, i >= 2 ? 1 : 0);
            assertEquals(corners[i][0], source.x() * width, 1.25);
            assertEquals(corners[i][1], source.y() * height, 1.25);
        }

        // The upper edge has a missing section at one of its contrast witnesses.
        for (int y = 282; y <= 340; y++)
            Arrays.fill(gray, y * width + 513, y * width + 572, (byte) 81);
        assertNull(CameraPaperBoundary.perspective(gray, width, height));

        for (var point : paper) {
            point[0] = .5 + (point[0] - .5) * .97;
            point[1] = .5 + (point[1] - .5) * .97;
        }
        assertNull(CameraPaperBoundary.perspective(polygon(paper, width, height), width, height));

        double[][] nearParallel = {{.490, .195}, {.835, .445}, {.515, .770}, {.164, .528}};
        assertNull(CameraPaperBoundary.perspective(polygon(nearParallel, width, height), width, height));
    }

    private static byte[] polygon(double[][] quad) {
        return polygon(quad, WIDTH, HEIGHT);
    }

    @Test
    public void recoversLevelShortEdgeWithStronglyLeaningFlanks() {
        int width = 768, height = 1024;
        double[][][] shapes = {
                {{368.24, 299.46}, {691.20, 410.02}, {389.95, 724.54}, {76.80, 720.98}},
                {{378.05, 299.46}, {691.20, 303.02}, {399.76, 724.54}, {76.80, 613.98}},
        };
        for (var corners : shapes) {
            double[][] paper = new double[4][2];
            for (int i = 0; i < paper.length; i++) {
                paper[i][0] = (corners[i][0] - .5) / width;
                paper[i][1] = (corners[i][1] - .5) / height;
            }
            var map = CameraPaperBoundary.perspective(polygon(paper, width, height), width, height);
            assertNotNull(map);
            for (int i = 0; i < corners.length; i++) {
                var point = map.source(i == 1 || i == 2 ? 1 : 0, i >= 2 ? 1 : 0);
                assertEquals(corners[i][0], point.x() * width, 1.25);
                assertEquals(corners[i][1], point.y() * height, 1.25);
                paper[i][0] = .5 + (paper[i][0] - .5) * .96;
                paper[i][1] = .5 + (paper[i][1] - .5) * .96;
            }
            assertNull(CameraPaperBoundary.perspective(polygon(paper, width, height), width, height));
        }

        double[][] nearlyParallel = {{.48, .29}, {.90, .30}, {.52, .71}, {.10, .70}};
        assertNull(CameraPaperBoundary.perspective(polygon(nearlyParallel, width, height), width, height));
    }

    @Test
    public void ordersFourVisibleEdgesByTheOpeningBrace() {
        double[][] physical = {{94.58, 520.80}, {260.19, 87.04}, {673.42, 511.46}, {653.72, 936.96}};
        assertOpeningBraceOrientsPaper(physical, false, 0);
    }

    @Test
    public void recoversForeshortenedCompoundRollOnlyWithTheOpeningBraceAndEveryBorder() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{428.50, 277.18}, {691.20, 483.00}, {361.43, 746.82}, {76.80, 647.03}}, true, 0);
        assertOpeningBraceOrientsPaper(
                new double[][] {{406.57, 277.18}, {691.20, 376.97}, {339.50, 746.82}, {76.80, 541.00}}, true, 0);
    }

    @Test
    public void recoversCompoundRollWithInterruptedRailsAndAnUntouchedBrace() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{404.19, 312.15}, {691.20, 457.74}, {368.69, 711.85}, {76.80, 667.44}}, true, 2);
        assertOpeningBraceOrientsPaper(
                new double[][] {{399.31, 312.15}, {691.20, 356.56}, {363.81, 711.85}, {76.80, 566.26}}, true, 2);
    }

    @Test
    public void recoversCompoundRollWhenTheProvedOppositeFlankIsNearlyDiagonal() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{386.74, 305.99}, {691.20, 434.58}, {379.00, 718.01}, {76.80, 693.42}}, true, 3);
        assertOpeningBraceOrientsPaper(
                new double[][] {{388.99, 305.99}, {691.20, 330.58}, {381.26, 718.01}, {76.80, 589.42}}, true, 3);
    }

    @Test
    public void ordersACompactCompoundViewRecoveredFromTheAlternateFrame() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{418.71, 283.77}, {691.20, 401.22}, {320.48, 740.23}, {76.80, 520.17}},
                true, 2);
    }

    @Test
    public void ordersFourSignedEdgesOfACompactNegativeRoll() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{76.80, 511.30}, {318.50, 301.37}, {691.20, 612.83}, {422.81, 722.63}},
                true, 2);
    }

    @Test
    public void ordersACompactCompoundViewWithAnAlmostLevelShortEdge() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{409.23, 318.00}, {691.20, 381.27}, {347.10, 706.00}, {76.80, 544.21}},
                true, 2);
    }

    @Test
    public void ordersACompoundViewWithAnAlmostVerticalFlank() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{79.95, 547.18}, {219.79, 87.04}, {677.64, 495.91}, {688.05, 936.96}},
                true, 0);
    }

    @Test
    public void ordersACompoundViewWithOnePrintedTrebleStaff() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{409.23, 318.00}, {691.20, 381.27}, {347.10, 706.00}, {76.80, 544.21}});
    }

    @Test
    public void ordersACompoundViewWithConvergingShortEdgesInTheAlternateFrame() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{395.59, 336.22}, {691.20, 345.57}, {379.63, 687.78}, {76.80, 586.75}});
    }

    @Test
    public void ordersACompoundViewWhoseCornerCannotBeWitnessedInTheAlternateFrame() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{113.49, 539.30}, {213.35, 87.04}, {623.16, 509.01}, {654.51, 936.96}});
    }

    @Test
    public void ordersACompoundViewWithASteepForeshortenedFlank() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{76.80, 502.14}, {374.94, 350.04}, {691.20, 606.70}, {410.28, 673.96}});
    }

    @Test
    public void ordersACompoundViewWithTwoConvergingFlanks() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{691.20, 90.79}, {586.90, 559.88}, {86.80, 933.21}, {76.80, 376.51}});
    }

    @Test
    public void ordersACompoundViewWithANearlyHorizontalBorderRefit() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{401.42, 350.23}, {691.20, 347.51}, {364.09, 676.49}, {76.80, 591.13}});
    }

    @Test
    public void ordersACompoundViewWithAFlankFoundInTheOppositeSignedScan() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{96.45, 536.72}, {148.07, 87.04}, {591.50, 506.68}, {671.55, 936.96}});
    }

    @Test
    public void ordersACompactViewWhoseBordersAgreeInTheWiderFrame() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{405.98, 365.49}, {691.20, 390.98}, {372.63, 658.51}, {76.80, 555.29}});
    }

    @Test
    public void ordersACompoundViewWhoseAxesAreFoundInSeparateSignedScans() {
        assertPrintedTrebleOrientsPaper(
                new double[][] {{102.28, 609.58}, {76.80, 103.92}, {557.54, 479.96}, {691.20, 920.08}});
    }

    private static void assertPrintedTrebleOrientsPaper(double[][] physical) {
        int width = 768, height = 1024;
        var corners = new CameraPerspective.Point[4];
        for (int i = 0; i < corners.length; i++) {
            physical[i][0] /= width;
            physical[i][1] /= height;
            corners[i] = new CameraPerspective.Point(physical[i][0], physical[i][1]);
        }
        var drawing = CameraPerspective.checkedCorners(corners[0], corners[1], corners[2], corners[3]);
        byte[] score = polygon(physical, width, height);
        byte[] noClef = score.clone();
        byte[] ambiguous = score.clone();
        byte[] reversed = score.clone();
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int at = y * width + x;
                if (score[at] == 81) continue;
                var point = drawing.analysis((x + .5) / width, (y + .5) / height);
                double u = point.x() * width, v = point.y() * 994;
                double rail = 475 + Math.round((v - 475) / 11) * 11;
                boolean runs = u > 193 && u < 575 && v > 473 && v < 521 && Math.abs(v - rail) < 1.5;
                boolean opening = openingTrebleInk(u, v);
                if (runs) score[at] = noClef[at] = ambiguous[at] = reversed[at] = 0;
                if (opening) score[at] = ambiguous[at] = 0;
                if (openingTrebleInk(width - u, 994 - v)) ambiguous[at] = reversed[at] = 0;
            }
        }
        assertNull(CameraPaperBoundary.perspective(noClef, width, height));
        assertNull(CameraPaperBoundary.perspective(ambiguous, width, height));
        var opposite = CameraPaperBoundary.perspective(reversed, width, height);
        assertNotNull(opposite);
        assertEquals(corners[2].x(), opposite.source(0, 0).x(), 2.0 / width);
        assertEquals(corners[2].y(), opposite.source(0, 0).y(), 2.0 / height);
        var perspective = CameraPaperBoundary.perspective(score, width, height);
        assertNotNull(perspective);
        for (int i = 0; i < corners.length; i++) {
            var point = perspective.source(i == 1 || i == 2 ? 1 : 0, i >= 2 ? 1 : 0);
            assertEquals(corners[i].x(), point.x(), 2.0 / width);
            assertEquals(corners[i].y(), point.y(), 2.0 / height);
        }
    }

    private static boolean openingTrebleInk(double x, double y) {
        boolean crown = Math.pow((x - 218) / 5.8, 2) + Math.pow((y - 465) / 8, 2) < 1;
        boolean curl = Math.pow((x - 212) / 8, 2) + Math.pow((y - 529) / 8, 2) < 1;
        boolean neck = y > 465 && y < 529 && Math.abs(x - (218 - (y - 465) * .06)) < 2.1;
        double eye = Math.pow((x - 208) / 11, 2) + Math.pow((y - 506) / 10, 2);
        return crown || curl || neck || eye > .5 && eye < 1;
    }

    @Test
    public void ordersForeshortenedGrandStaffFromOriginalRailWindows() {
        assertOpeningBraceOrientsPaper(
                new double[][] {{395.59, 336.22}, {691.20, 345.57}, {379.63, 687.78}, {76.80, 586.75}},
                true, 4);
    }

    private static void assertOpeningBraceOrientsPaper(
            double[][] physical, boolean requireUnbrokenEdges, int railGap) {
        int width = 768, height = 1024;
        double[][] paper = new double[4][2];
        var corners = new CameraPerspective.Point[4];
        for (int i = 0; i < corners.length; i++) {
            paper[i][0] = physical[i][0] / width;
            paper[i][1] = physical[i][1] / height;
            corners[i] = new CameraPerspective.Point(paper[i][0], paper[i][1]);
        }
        var drawing = CameraPerspective.checkedCorners(corners[0], corners[1], corners[2], corners[3]);
        byte[] upright = polygon(paper, width, height);
        byte[] unbraced = upright.clone();
        for (int y = 0; y < height; y++)
            for (int x = 0; x < width; x++) {
                int index = y * width + x;
                if (upright[index] == 81) continue;
                var point = drawing.analysis((x + .5) / width, (y + .5) / height);
                double u = point.x() * 768, v = point.y() * 994;
                if (v < 413 || v > 579) continue;
                boolean rule = Math.abs(u - 215) < 1.7 || Math.abs(u - 650) < 1.7;
                if (!rule && u > 215 && u < 650) {
                    double nearest = v < 495 ? 415 + Math.round((v - 415) / 11.5) * 11.5
                            : 532 + Math.round((v - 532) / 11.5) * 11.5;
                    rule = (v < 462 || v > 530) && Math.abs(v - nearest) < 1.4
                            && (int) u % (5 + railGap) < 5;
                }
                if (rule) upright[index] = unbraced[index] = 0;
                double t = (v - 415) / 163;
                double brace = 208 - 5 * Math.sin(2 * Math.PI * t) * Math.sin(2 * Math.PI * t)
                        - 12 * Math.exp(-Math.pow((t - .5) / .055, 2));
                if (t >= 0 && t <= 1 && Math.abs(u - brace) < 2.1) upright[index] = 0;
            }
        assertNull(CameraPaperBoundary.perspective(unbraced, width, height));
        var result = CameraPaperBoundary.perspective(upright, width, height);
        assertNotNull(result);
        for (int i = 0; i < corners.length; i++) {
            var point = result.source(i == 1 || i == 2 ? 1 : 0, i >= 2 ? 1 : 0);
            assertEquals(physical[i][0], point.x() * width, 2);
            assertEquals(physical[i][1], point.y() * height, 2);
        }
        var opening = drawing.source(.27, .50);
        var mapped = result.analysis(opening.x(), opening.y());
        assertEquals(.27, mapped.x(), .004);
        assertEquals(.50, mapped.y(), .004);

        if (requireUnbrokenEdges) {
            int x = (int) Math.round((physical[0][0] + physical[1][0]) / 2);
            int y = (int) Math.round((physical[0][1] + physical[1][1]) / 2);
            for (int row = y - 25; row <= y + 25; row++)
                Arrays.fill(upright, row * width + x - 22, row * width + x + 23, (byte) 81);
            assertNull(CameraPaperBoundary.perspective(upright, width, height));
        }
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
