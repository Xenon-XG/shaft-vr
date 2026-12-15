/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.concurrent.CancellationException;

/** Decoder and model staging. All methods run on gallery-owned workers, never the UI thread. */
final class GalleryImages {
    private GalleryImages() {}

    static Bitmap demo(Context app, int index, boolean thumbnail) throws IOException {
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = thumbnail ? 4 : 1;
        try (InputStream s = app.getAssets().open("postcard-" + index + ".png")) {
            return require(BitmapFactory.decodeStream(s, null, opts));
        }
    }

    static Bitmap load(Context app, Uri uri, boolean thumbnail) throws IOException {
        if (uri == null) throw new IOException("No image");
        if (Build.VERSION.SDK_INT >= 28) return Api28.decode(app, uri, thumbnail);
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inJustDecodeBounds = true;
        try (InputStream s = app.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(s, null, opts);
        }
        int w = opts.outWidth, h = opts.outHeight;
        float scale = scale(w, h, thumbnail);
        opts.inSampleSize = 1;
        while (scale * opts.inSampleSize < .75f) opts.inSampleSize *= 2;
        opts.inJustDecodeBounds = false;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        int orientation = 1;
        try (InputStream s = app.getContentResolver().openInputStream(uri)) {
            if (s != null) orientation = new ExifInterface(s).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1);
        } catch (IOException ignored) {
            // PNG and some other formats on API 24 do not expose EXIF.
        }
        Bitmap b;
        try (InputStream s = app.getContentResolver().openInputStream(uri)) {
            b = require(BitmapFactory.decodeStream(s, null, opts));
        }
        Matrix m = new Matrix();
        switch (orientation) {
            case 2: m.setScale(-1, 1); break;
            case 3: m.setRotate(180); break;
            case 4: m.setScale(1, -1); break;
            case 5: m.setRotate(90); m.postScale(-1, 1); break;
            case 6: m.setRotate(90); break;
            case 7: m.setRotate(-90); m.postScale(-1, 1); break;
            case 8: m.setRotate(-90); break;
            default: return b;
        }
        return Bitmap.createBitmap(b, 0, 0, b.getWidth(), b.getHeight(), m, true);
    }

    private static final class Api28 {
        static Bitmap decode(Context app, Uri uri, boolean thumbnail) throws IOException {
            ImageDecoder.Source input = ImageDecoder.createSource(app.getContentResolver(), uri);
            return require(ImageDecoder.decodeBitmap(input, (decoder, info, source) -> {
                int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                float factor = scale(w, h, thumbnail);
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                decoder.setTargetSize(Math.max(1, Math.round(w * factor)), Math.max(1, Math.round(h * factor)));
            }));
        }
    }

    private static float scale(int w, int h, boolean thumb) {
        if (w < 1 || h < 1) throw new IllegalArgumentException("Invalid image dimensions");
        int maxSide = thumb ? 420 : 2688;
        int maxPixels = thumb ? 150_000 : 3_000_000;
        return Math.min(1f, Math.min((float) maxSide / Math.max(w, h),
                (float) Math.sqrt(maxPixels / ((double) w * h))));
    }

    private static Bitmap require(Bitmap b) throws IOException {
        if (b == null) throw new IOException("Image decode failed");
        return b;
    }

    static int[] pixels(Bitmap b) {
        int w = b.getWidth(), h = b.getHeight();
        int[] result = new int[w * h];
        b.getPixels(result, 0, w, 0, 0, w, h);
        return result;
    }

    static DepthMap infer(Bitmap image, DepthEstimator estimator) throws Exception {
        int[] size = DepthEstimator.shape(image.getWidth(), image.getHeight());
        Bitmap small = Bitmap.createScaledBitmap(image, size[0], size[1], true);
        int[] px = pixels(small);
        if (small != image) small.recycle();
        return estimator.infer(px, size[0], size[1]);
    }

    /** Keep one immutable, bounded source raster in the worker for re-focusing without inference. */
    static final class Projection {
        private final int[] colors;
        private final int w, h;
        private final DepthMap map;
        Projection(Bitmap image, DepthMap map) {
            float factor = Math.min(1f, (float) Math.sqrt(1_700_000.0 / (image.getWidth() * image.getHeight())));
            w = Math.max(1, Math.round(image.getWidth() * factor));
            h = Math.max(1, Math.round(image.getHeight() * factor));
            Bitmap small = Bitmap.createScaledBitmap(image, w, h, true);
            colors = pixels(small);
            if (small != image) small.recycle();
            this.map = map;
        }
        Bitmap eye(float side, float plane) {
            int[] pixels = Parallax.view(colors, w, h, map, side, plane);
            return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888);
        }
    }

    /** Verified copy for ORT; no content, file names, prompts or model requests leave this module. */
    static File model(Context app) throws Exception {
        File dir = app.getCodeCacheDir();
        File path = new File(dir, "vr-" + DepthEstimator.SHA256 + ".onnx");
        if (valid(path)) return path;
        File part = File.createTempFile("vr-depth-", ".tmp", dir);
        try {
            try (InputStream in = app.getAssets().open(DepthEstimator.ASSET);
                 FileOutputStream out = new FileOutputStream(part)) {
                byte[] buffer = new byte[65536];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    if (Thread.currentThread().isInterrupted()) throw new CancellationException();
                    out.write(buffer, 0, n);
                }
            }
            if (!valid(part)) throw new IOException("Depth model checksum mismatch");
            if (!part.renameTo(path) && !valid(path)) throw new IOException("Failed to stage depth model");
            return path;
        } finally {
            if (part.exists()) part.delete();
        }
    }

    private static boolean valid(File file) throws Exception {
        if (!file.isFile() || file.length() != DepthEstimator.MODEL_BYTES) return false;
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buffer = new byte[65536];
            int n;
            while ((n = in.read(buffer)) >= 0) digest.update(buffer, 0, n);
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(Integer.toHexString(0x100 | (b & 255)).substring(1));
        return DepthEstimator.SHA256.contentEquals(hex);
    }
}
