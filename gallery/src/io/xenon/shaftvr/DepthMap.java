/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import java.util.Arrays;

/** Relative inverse depth, not metres: a larger value is nearer to the viewer. */
final class DepthMap {
    final int width, height;
    private final float[] data;
    private final float spread;

    private DepthMap(int width, int height, float[] data, float spread) {
        this.width = width;
        this.height = height;
        this.data = data;
        this.spread = spread;
    }

    /** Winsorise the 2% tails. Don't amplify numerical noise into false relief. */
    static DepthMap normalize(float[] values, int width, int height) {
        if (width < 1 || height < 1 || (long) width * height != values.length) {
            throw new IllegalArgumentException("Invalid depth shape");
        }
        float[] sorted = values.clone();
        for (float v : sorted) {
            if (!Float.isFinite(v)) throw new IllegalArgumentException("Non-finite depth");
        }
        Arrays.sort(sorted);
        int tail = sorted.length / 50;
        float lo = sorted[tail], hi = sorted[sorted.length - 1 - tail];
        float spread = hi - lo;
        if (spread < Math.max(1e-5f, 0.005f * Math.abs(hi))) {
            Arrays.fill(values, .5f);
            spread = 0f;
        } else {
            for (int i = 0; i < values.length; i++) values[i] = unit((values[i] - lo) / spread);
        }
        return new DepthMap(width, height, values, spread);
    }

    boolean flat() { return spread == 0f; }

    float sample(float u, float v) {
        float sx = unit(u) * (width - 1), sy = unit(v) * (height - 1);
        int x = (int) sx, y = (int) sy;
        int x1 = Math.min(x + 1, width - 1), y1 = Math.min(y + 1, height - 1);
        int a = y * width, b = y1 * width;
        float fx = sx - x, fy = sy - y;
        float top = data[a + x] + fx * (data[a + x1] - data[a + x]);
        float bottom = data[b + x] + fx * (data[b + x1] - data[b + x]);
        return top + fy * (bottom - top);
    }

    private static float unit(float n) { return Math.min(1f, Math.max(0f, n)); }
}
