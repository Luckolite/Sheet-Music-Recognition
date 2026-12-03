// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** CPU worker route for the v3 core decoder, with stock fallback on ineligible pages. */
final class NativeCroppedSegmentation {
    private NativeCroppedSegmentation() {}

    static byte[] predict(Path stock, byte[] gray, int width, int height) throws IOException, OrtException {
        long pixels = (long) width * height;
        if (width >= CroppedTilePlan.TILE && height >= CroppedTilePlan.TILE
                && pixels <= 20_000_000 && pixels == gray.length) {
            var plan = CroppedTilePlan.create(gray, width, height, starts(height), starts(width));
            if (plan != null && plan.window == CroppedTilePlan.CORE) {
                try (var recipe = NativeCroppedSegmentation.class.getResourceAsStream("core-192.recipe")) {
                    if (recipe != null) {
                        var graph = OnnxCpuCoreRecipe.materialize(
                                Files.readAllBytes(stock), recipe.readNBytes(32 * 1024 + 1));
                        byte[] labels = cropped(stock, graph, gray, width, plan);
                        if (labels != null) {
                            System.err.println("SEGMENTATION_CORE tiles=" + plan.croppedCount);
                            return labels;
                        }
                    }
                } catch (IOException | OrtException | IllegalStateException unavailable) {
                    System.err.println("Cropped CPU segmentation unavailable; using the stock graph ("
                            + unavailable.getClass().getSimpleName() + ")");
                }
            }
        }
        try (var segmenter = new NativeSegmentation(stock)) {
            return segmenter.predict(gray, width, height);
        }
    }

    private static List<Integer> starts(int size) {
        var result = new ArrayList<Integer>();
        int finalStart = Math.max(0, size - CroppedTilePlan.TILE);
        for (int start = 0; start < finalStart; start += 192) result.add(start);
        result.add(finalStart);
        return result;
    }

    private static byte[] cropped(Path stock, byte[] graph, byte[] gray, int width,
            CroppedTilePlan plan) throws OrtException {
        var labels = new byte[gray.length];
        try (var model = new Model(stock, null)) {
            Arrays.fill(model.input, 255f);
            model.infer(0, 0);
            for (long value : model.output) if (value != 0) return null;
            for (var job : plan.jobs) {
                if (job.cropTop() >= 0) continue;
                model.predict(gray, width, plan.rowStart(job), plan.columnStart(job), 0, 0);
                plan.copyAt(job, model.output, labels, CroppedTilePlan.TILE, 0, 0);
            }
        }
        try (var model = new Model(stock, graph)) {
            for (var job : plan.jobs) {
                int top = job.cropTop();
                if (top < 0) continue;
                model.predict(gray, width, plan.rowStart(job), plan.columnStart(job), top, plan.left);
                plan.copy(job, model.output, labels);
            }
        }
        return labels;
    }

    private static final class Model implements AutoCloseable {
        final OrtEnvironment environment = OrtEnvironment.getEnvironment();
        final OrtSession session;
        final String name;
        final long[] shape;
        final float[] input;
        final long[] output;
        final int tile, cells, inputCells;
        final boolean core;

        Model(Path path, byte[] graph) throws OrtException {
            try (var options = new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(Math.max(2, Math.min(4, Runtime.getRuntime().availableProcessors())));
                session = graph == null
                        ? environment.createSession(path.toString(), options)
                        : environment.createSession(graph, options);
            }
            tile = CroppedTilePlan.TILE;
            core = graph != null;
            name = "serving_default_raw_rgb:0";
            shape = new long[]{1, 3, tile, tile};
            inputCells = tile * tile;
            cells = core ? CroppedTilePlan.CORE * CroppedTilePlan.CORE : inputCells;
            input = new float[3 * inputCells];
            output = new long[cells];
        }

        void predict(byte[] gray, int stride, int top, int left, int cropRow, int cropColumn) throws OrtException {
            for (int row = 0; row < tile; row++) {
                int from = (top + row) * stride + left;
                for (int col = 0; col < tile; col++) input[row * tile + col] = gray[from + col] & 255;
            }
            System.arraycopy(input, 0, input, inputCells, inputCells);
            System.arraycopy(input, 0, input, 2 * inputCells, inputCells);
            infer(cropRow, cropColumn);
        }

        void infer(int row, int column) throws OrtException {
            try (var tensor = OnnxTensor.createTensor(environment, FloatBuffer.wrap(input), shape);
                 var rowBlock = core ? coordinate(row) : null;
                 var colBlock = core ? coordinate(column) : null;
                 var result = session.run(core
                         ? Map.of(name, tensor, "crop_row_block", rowBlock, "crop_col_block", colBlock)
                         : Map.of(name, tensor))) {
                var labels = ((OnnxTensor) result.get(0)).getLongBuffer();
                if (labels.remaining() != cells) throw new IllegalStateException("Unexpected label shape");
                labels.get(output);
                for (long value : output)
                    if (value < 0 || value > 5) throw new IllegalStateException("Unexpected label");
            }
        }

        private OnnxTensor coordinate(int value) throws OrtException {
            if (value < 0 || value > 96 || value % 8 != 0)
                throw new IllegalArgumentException("Unexpected crop offset");
            return OnnxTensor.createTensor(environment,
                    LongBuffer.wrap(new long[]{value / 8}), new long[]{1});
        }

        @Override public void close() throws OrtException { session.close(); }
    }

}
