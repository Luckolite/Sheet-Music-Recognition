// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.nio.FloatBuffer;
import java.util.List;

public final class PortableOcr {
    static final boolean CACHES_PACKING_GEOMETRY = true;
    static final boolean SKIPS_OPAQUE_ALPHA_BLEND = true;

    /** Opt-in for a fixed, deterministic pair of number OCR sessions while it remains open. */
    interface RepeatableNumberInference extends Inference {
        boolean canReuseSystemNumberText();
    }

    public interface Inference {
        float[][] detect(float[] input, int width, int height) throws Exception;

        float[][] recognize(float[] input, int width, int height) throws Exception;

        List<String> dictionary();
    }

    interface DirectDetectorInference extends Inference {
        float[][] detectDirect(FloatBuffer input, int width, int height) throws Exception;
    }

    interface ReusableDetectorInference extends DirectDetectorInference {
        OcrRasterPacking.DetectorInputArena.Lease borrowDetectorInput(int width, int height);
    }
}
