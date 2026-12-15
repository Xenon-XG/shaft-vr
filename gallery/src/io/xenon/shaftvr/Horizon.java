/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import android.view.SurfaceView;

/**
 * OS-provided API only. No proprietary implementation is compiled into this app.
 * Fail to a single ordinary image if either API surface is missing or denied.
 * Always invoked on the UI thread before rendering the first affected buffer.
 */
final class Horizon {
    private Horizon() {}

    static boolean stereo(SurfaceView surface, boolean enabled) {
        try {
            if (metavr.os.Build.Version.getApiVersion() < 207) return false;
            metavr.view.SurfaceViewExt.setStereoComposition(surface, enabled
                    ? metavr.view.SurfaceControlExt.STEREO_COMPOSITION_SIDE_BY_SIDE
                    : metavr.view.SurfaceControlExt.STEREO_COMPOSITION_MONO);
            return enabled;
        } catch (LinkageError | RuntimeException notAvailable) {
            return false;
        }
    }
}
