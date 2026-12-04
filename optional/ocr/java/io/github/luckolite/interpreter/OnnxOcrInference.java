// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import ai.onnxruntime.*;
import java.nio.FloatBuffer;
import java.util.*;

/** Optional runtime binding shared by the desktop and Android validation builds. */
public final class OnnxOcrInference implements PortableOcr.DirectDetectorInference, AutoCloseable {
    static final boolean SUPPORTS_REQUEST_OPTIONS = false;
    private final OrtEnvironment environment = OrtEnvironment.getEnvironment();
    private final OrtSession detector, recognizer;
    private final List<String> dictionary;
    private final OrtSession.SessionOptions recognizerOptions, detectorOptions;
    private static String pinnedLibrary;
    private static final String PACKED_LIBRARY_SHA =
            "33e277d9de0a25cbe2568f220d0765dd53772c40efa8100ff900acd73be5d054";
    private static final String FUSED_LIBRARY_SHA =
            "eb51cd1c2164b2db1fa342cb2d4ca41760f3a0f5c49ce11133886e674ef43c7f";
    private static final String WINDOWS_DETECTOR_LIBRARY_SHA =
            "8c1ee63c6529d4f7eced11719fa23a0badd63915924e1282f68b54d6deab9d10";
    private static final String DETECTOR_V4_SHA =
            "d2a7720d45a54257208b1e13e36a8479894cb74155a5efe29462512d42f49da9";
    private static final String DETECTOR_V5_SHA =
            "4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae";
    private static final String FUSED_DETECTOR_SHA =
            "60a49903b55f3333ffe3bfc9b52fc93d791a4b9bf33d7373387924abfd18f1d4";

    public OnnxOcrInference(String detectorPath, String recognizerPath) throws Exception {
        this(detectorPath, recognizerPath, false, null, null);
    }

    /** Own only the recognizer when text crops have already been located. */
    public static OnnxOcrInference recognizerOnly(String recognizerPath) throws Exception {
        return new OnnxOcrInference(null, recognizerPath, true, null, null);
    }

    /** Open the optional Android ARM64 CPU recognizer with a generated graph and custom operations. */
    public static OnnxOcrInference openPackedArm64(
            String detectorPath, String recognizerPath, String libraryPath) throws Exception {
        if (!"Dalvik".equals(System.getProperty("java.vm.name"))
                || !"aarch64".equals(System.getProperty("os.arch")))
            throw new UnsupportedOperationException("Packed OCR requires Android ARM64");
        var library = java.nio.file.Path.of(libraryPath).toRealPath().toString();
        String digest = OnnxOcrSessionCalls.verify(library, Set.of(PACKED_LIBRARY_SHA, FUSED_LIBRARY_SHA));
        String detectorLibrary = digest.equals(FUSED_LIBRARY_SHA) ? library : null;
        return new OnnxOcrInference(detectorPath, recognizerPath, false, library, detectorLibrary);
    }

    /** Open the generated exact-affine detector with the standard recognizer on Windows x64. */
    public static OnnxOcrInference openFusedDetectorWindows(
            String detectorPath, String recognizerPath, String libraryPath) throws Exception {
        String arch = System.getProperty("os.arch");
        if (!System.getProperty("os.name", "").startsWith("Windows")
                || !("amd64".equals(arch) || "x86_64".equals(arch)))
            throw new UnsupportedOperationException("Fused detector requires Windows x64");
        var library = java.nio.file.Path.of(libraryPath).toRealPath().toString();
        OnnxOcrSessionCalls.verify(library, Set.of(WINDOWS_DETECTOR_LIBRARY_SHA));
        return new OnnxOcrInference(detectorPath, recognizerPath, false, null, library);
    }

    private OnnxOcrInference(
            String detectorPath, String recognizerPath, boolean recognizerOnly,
            String packedLibrary, String detectorLibrary)
            throws Exception {
        if ((packedLibrary != null || detectorLibrary != null)
                && !"1.25.1".equals(environment.getVersion()))
            throw new UnsupportedOperationException("Custom OCR requires ONNX Runtime 1.25.1");
        boolean fusedDetector = !recognizerOnly && OnnxOcrSessionCalls.verify(
                detectorPath,
                detectorLibrary == null
                        ? Set.of(DETECTOR_V4_SHA, DETECTOR_V5_SHA)
                        : packedLibrary == null
                                ? Set.of(FUSED_DETECTOR_SHA)
                                : Set.of(DETECTOR_V4_SHA, DETECTOR_V5_SHA, FUSED_DETECTOR_SHA))
                .equals(FUSED_DETECTOR_SHA);
        OnnxOcrSessionCalls.verify(
                recognizerPath,
                Set.of(packedLibrary == null
                        ? "b20bd37c168a570f583afbc8cd7925603890efbcdc000a59e22c269d160b5f5a"
                        : "751b79329b420192022f8e9901bbdb243c60efa627f8abbc9d08b6fb4b47f740"));
        OnnxOcrSessionCalls.verify(
                recognizerPath + ".dictionary",
                Set.of("1169fb297871f7a14d6a0f20c14af56de789c48b170e59dfb66950448e31c062"));
        OrtSession openedDetector = null, openedRecognizer = null;
        OrtSession.SessionOptions packedOptions = null, registeredDetectorOptions = null;
        try {
            try (var options = new OrtSession.SessionOptions()) {
                options.setIntraOpNumThreads(2);
                options.setInterOpNumThreads(1);
                // Keep spinning during a run, then release idle workers between runs.
                options.addConfigEntry("session.force_spinning_stop", "1");
                if (!recognizerOnly) {
                    if (fusedDetector) {
                        registeredDetectorOptions = new OrtSession.SessionOptions();
                        registeredDetectorOptions.setIntraOpNumThreads(2);
                        registeredDetectorOptions.setInterOpNumThreads(1);
                        registeredDetectorOptions.addConfigEntry("session.force_spinning_stop", "1");
                        pinLibrary(detectorLibrary);
                        registeredDetectorOptions.registerCustomOpLibrary(detectorLibrary);
                    }
                    openedDetector = environment.createSession(
                            detectorPath, registeredDetectorOptions == null ? options : registeredDetectorOptions);
                }
                if (packedLibrary == null) {
                    options.setIntraOpNumThreads(4);
                    openedRecognizer = environment.createSession(recognizerPath, options);
                } else {
                    packedOptions = new OrtSession.SessionOptions();
                    packedOptions.setIntraOpNumThreads(4);
                    packedOptions.setInterOpNumThreads(1);
                    packedOptions.addConfigEntry("session.force_spinning_stop", "1");
                    packedOptions.setMemoryPatternOptimization(false);
                    pinLibrary(packedLibrary);
                    packedOptions.registerCustomOpLibrary(packedLibrary);
                    openedRecognizer = environment.createSession(recognizerPath, packedOptions);
                }
            }
            dictionary =
                    List.copyOf(
                            java.nio.file.Files.readAllLines(
                                    new java.io.File(recognizerPath + ".dictionary").toPath(),
                                    java.nio.charset.StandardCharsets.UTF_8));
        } catch (Exception | Error failure) {
            OnnxOcrSessionCalls.closeAfterFailure(openedDetector, failure);
            OnnxOcrSessionCalls.closeAfterFailure(openedRecognizer, failure);
            OnnxOcrSessionCalls.closeAfterFailure(packedOptions, failure);
            OnnxOcrSessionCalls.closeAfterFailure(registeredDetectorOptions, failure);
            throw failure;
        }
        detector = openedDetector;
        recognizer = openedRecognizer;
        recognizerOptions = packedOptions;
        detectorOptions = registeredDetectorOptions;
    }

    private static synchronized void pinLibrary(String library) {
        if (pinnedLibrary == null) {
            // The registered custom operation domain borrows code from the library.
            System.load(library);
            pinnedLibrary = library;
        } else if (!pinnedLibrary.equals(library)) {
            throw new IllegalStateException("Packed OCR already uses a different library path");
        }
    }

    public List<String> dictionary() {
        return dictionary;
    }

    public float[][] detect(float[] input, int width, int height) throws Exception {
        return detectDirect(FloatBuffer.wrap(input), width, height);
    }

    public float[][] detectDirect(FloatBuffer input, int width, int height) throws Exception {
        return OnnxOcrSessionCalls.detectDirect(environment, detector, input, width, height, null);
    }

    public float[][] recognize(float[] input, int width, int height) throws Exception {
        return OnnxOcrSessionCalls.recognize(environment, recognizer, dictionary, input, width, height, null);
    }

    public void close() throws OrtException {
        try {
            if (detector != null) detector.close();
        } catch (OrtException | RuntimeException | Error failure) {
            OnnxOcrSessionCalls.closeAfterFailure(recognizer, failure);
            OnnxOcrSessionCalls.closeAfterFailure(recognizerOptions, failure);
            OnnxOcrSessionCalls.closeAfterFailure(detectorOptions, failure);
            throw failure;
        }
        try {
            recognizer.close();
        } catch (OrtException | RuntimeException | Error failure) {
            OnnxOcrSessionCalls.closeAfterFailure(recognizerOptions, failure);
            OnnxOcrSessionCalls.closeAfterFailure(detectorOptions, failure);
            throw failure;
        }
        try {
            if (recognizerOptions != null) recognizerOptions.close();
        } catch (RuntimeException | Error failure) {
            OnnxOcrSessionCalls.closeAfterFailure(detectorOptions, failure);
            throw failure;
        }
        if (detectorOptions != null) detectorOptions.close();
    }
}
