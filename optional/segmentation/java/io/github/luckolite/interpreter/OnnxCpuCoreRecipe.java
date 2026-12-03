// Copyright 2026 Luckolite
// SPDX-License-Identifier: Apache-2.0
package io.github.luckolite.interpreter;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Reassembles the CPU core graph using an unchanged span of checksummed v3 weights. */
final class OnnxCpuCoreRecipe {
    private static final int MAGIC = 0x4f434731; // OCG1
    private static final int HEADER_BYTES = 4 * Integer.BYTES;
    private static final int MAX_RECIPE_BYTES = 32 * 1024;
    private static final String RECIPE_SHA256 =
            "4d85461b07f70aefd0dcfa68c6f5928b7417c7fd917468e247c2bcd7fdae22e2";
    private static final String CORE_SHA256 =
            "c798d856e00835a90b1e0dad162f7df29216069597eddbce658f3018fa85756c";

    private OnnxCpuCoreRecipe() {}

    static byte[] materialize(byte[] stock, byte[] recipe) throws IOException {
        if (recipe.length < HEADER_BYTES || recipe.length > MAX_RECIPE_BYTES
                || !RECIPE_SHA256.equals(sha256(recipe)))
            throw new IOException("Invalid CPU core recipe");
        if (!NativeSegmentation.MODEL_SHA256.equals(sha256(stock)))
            throw new IOException("CPU core requires the pinned stock segmentation graph");
        var header = ByteBuffer.wrap(recipe);
        if (header.getInt() != MAGIC) throw new IOException("Unknown CPU core recipe version");
        int offset = header.getInt(), size = header.getInt(), prefix = header.getInt();
        int body = recipe.length - HEADER_BYTES;
        if (size < 1 || offset < 0 || offset > stock.length - size
                || prefix < 0 || prefix > body)
            throw new IOException("Invalid CPU core graph span");
        var graph = new byte[Math.addExact(size, body)];
        System.arraycopy(recipe, HEADER_BYTES, graph, 0, prefix);
        System.arraycopy(stock, offset, graph, prefix, size);
        System.arraycopy(recipe, HEADER_BYTES + prefix, graph, prefix + size, body - prefix);
        if (!CORE_SHA256.equals(sha256(graph))) throw new IOException("CPU core graph checksum mismatch");
        return graph;
    }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
