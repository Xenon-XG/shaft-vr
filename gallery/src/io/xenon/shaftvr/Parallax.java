/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import java.util.Arrays;
import java.util.concurrent.CancellationException;

/**
 * Depth-image-based rendering. Forward splat from the source to one eye at a time.
 * Resolve collisions with the near layer. Reconstruct disoccluded strips from the
 * farther visible edge, never by stretching the silhouette across the gap.
 */
final class Parallax {
    private Parallax() {}
    // Max difference between the two eyes is 1.6% of the displayed art width.
    static final float PER_EYE = .008f;

    static int[] view(int[] source, int width, int height, DepthMap depth,
                      float signedStrength, float convergence) {
        if (width < 1 || height < 1 || (long) width * height != source.length ||
                !Float.isFinite(signedStrength) || !Float.isFinite(convergence)) {
            throw new IllegalArgumentException("Invalid projection");
        }
        if (signedStrength == 0f || depth.flat() || width == 1) return source.clone();
        float distance = Math.max(-1f, Math.min(1f, signedStrength)) * PER_EYE * width;
        float plane = Math.max(0f, Math.min(1f, convergence));
        int[] target = new int[source.length];
        float[] z = new float[width], coverage = new float[width];
        float step = 1f / (width - 1), rowStep = 1f / Math.max(1, height - 1);
        float edge = 1f / Math.max(1f, 2f * Math.abs(distance));
        for (int y = 0; y < height; y++) {
            if ((y & 31) == 0 && Thread.currentThread().isInterrupted()) throw new CancellationException();
            int start = width * y;
            Arrays.fill(z, -1f);
            float v = y * rowStep;
            for (int x = 0; x < width; x++) {
                float d = depth.sample(x * step, v);
                // A soft window at the left/right borders avoids cutting stereo subjects at the frame.
                float fade = Math.min(1f, Math.min(x, width - x - 1) * edge);
                float dest = x + distance * (d - plane) * fade;
                int left = (int) dest;
                float alpha = dest - left;
                int color = source[start + x];
                add(target, start, left, color, d, 1 - alpha, z, coverage);
                if (alpha > .001f && left + 1 < width) {
                    add(target, start, left + 1, color, d, alpha, z, coverage);
                }
            }
            // Depth discontinuities create horizontal holes. Subpixel gaps on an almost
            // coplanar surface use a blend; a large depth step borrows only the far side.
            for (int x = 0; x < width; x++) {
                if (z[x] >= 0) continue;
                int l = x - 1, r = x + 1;
                while (r < width && z[r] < 0) r++;
                for (int i = x; i < r; i++) {
                    if (l < 0 && r == width) target[start + i] = source[start + i];
                    else if (l < 0) target[start + i] = target[start + r];
                    else if (r == width) target[start + i] = target[start + l];
                    else if (Math.abs(z[l] - z[r]) < .05f) {
                        target[start + i] = mix(target[start + l], target[start + r], (float) (i - l) / (r - l));
                    } else target[start + i] = target[start + (z[l] < z[r] ? l : r)];
                }
                x = r - 1;
            }
        }
        return target;
    }

    private static void add(int[] out, int start, int x, int color, float depth, float weight,
                            float[] z, float[] coverage) {
        if (weight < .001f) return;
        int i = start + x;
        if (depth > z[x] + .045f) {
            z[x] = depth;
            coverage[x] = weight;
            out[i] = color;
        } else if (depth >= z[x] - .045f) {
            float sum = coverage[x] + weight;
            out[i] = mix(out[i], color, weight / sum);
            z[x] = Math.max(z[x], depth);
            coverage[x] = sum;
        }
    }

    private static int mix(int a, int b, float f) {
        if (a == b) return a;
        int k = Math.round(256f * f), j = 256 - k;
        int rb = (((a & 0x00ff00ff) * j + (b & 0x00ff00ff) * k) >>> 8) & 0x00ff00ff;
        int ag = (((a >>> 8 & 0x00ff00ff) * j + (b >>> 8 & 0x00ff00ff) * k)) & 0xff00ff00;
        return rb | ag;
    }
}
