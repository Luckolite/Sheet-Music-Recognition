// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

/** Lazily allocated slots for one system-end tie stroke cache. */
abstract class DenseTieStrokeSlots {
    private static final int SIZE = 512;
    int[] pixels, cutoffs, reaches, caps;
    float[] centers;

    final void allocateSlots() {
        pixels = new int[SIZE];
        cutoffs = new int[SIZE];
        reaches = new int[SIZE];
        caps = new int[SIZE];
        centers = new float[SIZE];
    }
}
