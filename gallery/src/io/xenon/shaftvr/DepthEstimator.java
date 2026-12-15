/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.util.Collections;

/** A single, serially owned CPU session. The caller provides the bundled, verified model path. */
final class DepthEstimator implements AutoCloseable {
    static final String ASSET = "depth-v2-small-uint8.onnx";
    static final String SHA256 = "fcf51f1b230362b28690bb9d1809bf0431f29cad20534e3f589bd7285547f20d";
    static final int MODEL_BYTES = 27_258_801;
    private final OrtEnvironment environment;
    private final OrtSession session;

    DepthEstimator(String path) throws OrtException {
        environment = OrtEnvironment.getEnvironment();
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setIntraOpNumThreads(3);
            options.setInterOpNumThreads(1);
            options.setMemoryPatternOptimization(false);
            session = environment.createSession(path, options);
        }
    }

    /** Patch-aligned input. Cap the long edge instead of stretching panoramas to a square. */
    static int[] shape(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid image dimensions");
        float scale = 518f / Math.max(width, height);
        int w = Math.max(1, Math.round(width * scale / 14f)) * 14;
        int h = Math.max(1, Math.round(height * scale / 14f)) * 14;
        return new int[]{w, h};
    }

    DepthMap infer(int[] argb, int width, int height) throws OrtException {
        if (width < 14 || height < 14 || width > 518 || height > 518 || width % 14 != 0 ||
                height % 14 != 0 || width * height != argb.length) {
            throw new IllegalArgumentException("Expected patch-aligned RGB input");
        }
        int count = argb.length;
        FloatBuffer input = ByteBuffer.allocateDirect(3 * count * 4)
                .order(ByteOrder.nativeOrder()).asFloatBuffer();
        for (int i = 0; i < count; i++) {
            int p = argb[i];
            float a = ((p >>> 24) & 255) / 255f;
            float backdrop = (1 - a) * .5f;
            input.put(i, (((p >> 16 & 255) / 255f * a + backdrop) - .485f) / .229f);
            input.put(i + count, (((p >> 8 & 255) / 255f * a + backdrop) - .456f) / .224f);
            input.put(i + count * 2, (((p & 255) / 255f * a + backdrop) - .406f) / .225f);
        }
        try (OnnxTensor pixels = OnnxTensor.createTensor(
                environment, input, new long[]{1, 3, height, width});
             OrtSession.Result out = session.run(Collections.singletonMap("pixel_values", pixels))) {
            OnnxTensor depth = (OnnxTensor) out.get(0);
            long[] dims = depth.getInfo().getShape();
            if (dims.length != 3 || dims[0] != 1 || dims[1] != height || dims[2] != width) {
                throw new IllegalStateException("Unexpected prediction dimensions");
            }
            float[] values = new float[count];
            depth.getFloatBuffer().get(values);
            return DepthMap.normalize(values, width, height);
        }
    }

    @Override public void close() throws OrtException {
        // The environment singleton also belongs to Shaft OCR. Do not close it here.
        session.close();
    }
}
