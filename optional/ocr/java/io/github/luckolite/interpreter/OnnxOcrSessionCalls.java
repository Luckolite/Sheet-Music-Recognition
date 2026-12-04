// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import ai.onnxruntime.*;
import java.nio.FloatBuffer;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static io.github.luckolite.interpreter.OnnxOcrInference.SUPPORTS_REQUEST_OPTIONS;

/** Tensor ownership, invocation, and artifact checking for ONNX OCR. */
final class OnnxOcrSessionCalls {
    static final String STOCK_DETECTOR_V4_SHA =
            "d2a7720d45a54257208b1e13e36a8479894cb74155a5efe29462512d42f49da9";
    static final String STOCK_DETECTOR_V5_SHA =
            "4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae";
    static final String STOCK_RECOGNIZER_SHA =
            "b20bd37c168a570f583afbc8cd7925603890efbcdc000a59e22c269d160b5f5a";
    static final String STOCK_DICTIONARY_SHA =
            "1169fb297871f7a14d6a0f20c14af56de789c48b170e59dfb66950448e31c062";

    static void configureCpuThreads(OrtSession.SessionOptions options, int intraOpThreads)
            throws OrtException {
        options.setIntraOpNumThreads(intraOpThreads);
        options.setInterOpNumThreads(1);
        // Keep spinning during a run, then release idle workers between runs.
        options.addConfigEntry("session.force_spinning_stop", "1");
    }

    static float[][] detectDirect(
            OrtEnvironment environment, OrtSession detector, FloatBuffer input,
            int width, int height, OrtSession.RunOptions options) throws Exception {
        if (detector == null)
            throw new IllegalStateException("OCR detector is unavailable in recognizer-only mode");
        try (var tensor =
                        OnnxTensor.createTensor(
                                environment, input, new long[] {1, 3, height, width});
                var result = SUPPORTS_REQUEST_OPTIONS
                        ? run(detector, tensor, options)
                        : detector.run(Map.of(detector.getInputNames().iterator().next(), tensor))) {
            return ((float[][][][]) result.get(0).getValue())[0][0];
        }
    }

    static float[][] recognize(
            OrtEnvironment environment, OrtSession recognizer, List<String> dictionary,
            float[] input, int width, int height, OrtSession.RunOptions options)
            throws Exception {
        try (var tensor =
                        OnnxTensor.createTensor(
                                environment,
                                FloatBuffer.wrap(input),
                                new long[] {1, 3, height, width});
                var result = SUPPORTS_REQUEST_OPTIONS
                        ? run(recognizer, tensor, options)
                        : recognizer.run(Map.of(recognizer.getInputNames().iterator().next(), tensor))) {
            var output = ((float[][][]) result.get(0).getValue())[0];
            if (output.length > 0 && output[0].length != dictionary.size())
                throw new IllegalArgumentException(
                        "Model vocabulary="
                                + output[0].length
                                + " dictionary="
                                + dictionary.size());
            return output;
        }
    }

    private static OrtSession.Result run(OrtSession session, OnnxTensor tensor,
            OrtSession.RunOptions options) throws OrtException {
        var inputs = Map.of(session.getInputNames().iterator().next(), tensor);
        return options == null ? session.run(inputs) : session.run(inputs, options);
    }

    /** Close opened OCR sessions before their options, preserving the first failure. */
    static void closeSessions(OrtSession detector, OrtSession recognizer,
            OrtSession.SessionOptions recognizerOptions, OrtSession.SessionOptions detectorOptions)
            throws OrtException {
        try {
            if (detector != null) detector.close();
        } catch (OrtException | RuntimeException | Error failure) {
            closeAfterFailure(recognizer, failure);
            closeAfterFailure(recognizerOptions, failure);
            closeAfterFailure(detectorOptions, failure);
            throw failure;
        }
        try {
            recognizer.close();
        } catch (OrtException | RuntimeException | Error failure) {
            closeAfterFailure(recognizerOptions, failure);
            closeAfterFailure(detectorOptions, failure);
            throw failure;
        }
    }

    static List<String> readDictionary(String path) throws java.io.IOException {
        return List.copyOf(java.nio.file.Files.readAllLines(
                new java.io.File(path).toPath(), java.nio.charset.StandardCharsets.UTF_8));
    }

    static void closeAfterFailure(AutoCloseable resource, Throwable failure) {
        if (resource != null)
            try {
                resource.close();
            } catch (Exception | Error cleanup) {
                if (cleanup != failure) failure.addSuppressed(cleanup);
            }
    }

    static String verify(String path, Set<String> allowed) throws Exception {
        var digest = java.security.MessageDigest.getInstance("SHA-256");
        try (var input = new java.io.FileInputStream(path)) {
            byte[] buffer = new byte[32768];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        var hex = new StringBuilder();
        for (byte b : digest.digest())
            hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 255));
        String checksum = hex.toString();
        if (!allowed.contains(checksum))
            throw new java.io.IOException("Unrecognized OCR artifact checksum");
        return checksum;
    }
}
