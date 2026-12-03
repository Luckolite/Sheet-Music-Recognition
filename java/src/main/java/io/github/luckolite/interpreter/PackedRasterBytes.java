// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.nio.ByteOrder;
import java.util.Arrays;

/** Uses JVM array views for raster bytes used by the shared beam threshold. */
final class PackedRasterBytes {
    // Keep the narrow unmasked rest-component walk selected by this raster backend.
    static final boolean PREFER_PACKED_REST_WALK = false;

    private static final VarHandle WORDS =
            MethodHandles.byteArrayViewVarHandle(long[].class, ByteOrder.LITTLE_ENDIAN);

    // Keep the ending-bracket run scan on its measured raster backend.
    static final boolean PREFER_PACKED_VOLTA_WALK = true;

    // Use packed white-run rejection on the JVM array-view backend.
    static final boolean PREFER_PACKED_REPEAT_DOT_SCAN = true;

    static final boolean PREFER_PACKED_TUPLET_WINDOW = true;

    static final boolean PREFER_PACKED_DIRECTION_SCAN = true;

    private PackedRasterBytes() {}

    static long readLittleEndian(byte[] raster, int offset) {
        return (long) WORDS.get(raster, offset);
    }

    static void writeLittleEndian(byte[] raster, int offset, long value) {
        WORDS.set(raster, offset, value);
    }

    static boolean sameRange(byte[] raster, int first, int second, int length) {
        return Arrays.mismatch(raster, first, first + length, raster, second, second + length) < 0;
    }
}
