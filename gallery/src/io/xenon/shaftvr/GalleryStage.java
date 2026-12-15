/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;

/** Frame-on-demand renderer. Each eye has its own art viewport but identical UI coordinates. */
final class GalleryStage extends SurfaceView implements SurfaceHolder.Callback2 {
    interface Controls {
        void toggleChrome();
        void page(int delta);
        void focus(float x, float y);
        void preview(float direction);
        void compositionChanged();
    }
    enum Mode { FLAT, DEPTH, SBS }

    private final Controls controls;
    private final GestureDetector gestures;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final RectF center = new RectF(), leftCard = new RectF(), rightCard = new RectF();
    private final Rect source = new Rect();
    private final Path circle = new Path();
    private final float dp;
    private final Runnable request = () -> { pending = false; drawNow(); };
    private boolean live, pending, stereo, immersive, loupe, dragging, reversed;
    private boolean retryMode, dark, wings = true, half, swap, holdingLens;
    private int count, current, magnification = 2;
    private float lensX, lensY, dragOrigin, focusX, focusY;
    private boolean focusMarker;
    private Bitmap original, leftEye, rightEye, previous, following, previewImage;
    private Mode mode = Mode.FLAT;
    private int ambient = 0xff163248;
    private Shader background;

    GalleryStage(Context context, Controls controls) {
        super(context);
        this.controls = controls;
        dp = getResources().getDisplayMetrics().density;
        boolean chinese = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        setContentDescription(chinese ? "画廊画面。点按对焦，长按拖动放大，双击隐藏或恢复控制栏。"
                : "Artwork. Tap to focus, hold to magnify, double tap to show or hide controls.");
        setClickable(true);
        setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        gestures = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onDown(MotionEvent e) {
                dragOrigin = e.getX();
                dragging = false;
                if (loupe && center.contains(e.getX(), e.getY())) moveLens(e);
                return true;
            }

            @Override public void onLongPress(MotionEvent e) {
                if (original == null || !center.contains(e.getX(), e.getY())) return;
                holdingLens = true;
                moveLens(e);
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            }

            @Override public boolean onSingleTapConfirmed(MotionEvent e) {
                if (!live) return false;
                float x = e.getX(), y = e.getY();
                if (leftCard.contains(x, y)) controls.page(reversed ? 1 : -1);
                else if (rightCard.contains(x, y)) controls.page(reversed ? -1 : 1);
                else if (loupe && center.contains(x, y)) moveLens(e);
                else if (mode == Mode.DEPTH && original != null && center.contains(x, y) && !immersive) {
                    focusX = (x - center.left) / center.width();
                    focusY = (y - center.top) / center.height();
                    focusMarker = true;
                    postDelayed(hideMarker, 850);
                    controls.focus(focusX, focusY);
                    schedule();
                } else performClick();
                return true;
            }

            @Override public boolean onDoubleTap(MotionEvent e) { return performClick(); }

            @Override public boolean onScroll(MotionEvent e1, MotionEvent e2, float dx, float dy) {
                if (e1 == null || !center.contains(e1.getX(), e1.getY())) return false;
                if (holdingLens || loupe) { moveLens(e2); return true; }
                if (!stereo && mode == Mode.DEPTH && leftEye != null) {
                    dragging = true;
                    float delta = (e2.getX() - dragOrigin) / Math.max(1f, center.width() * .28f);
                    controls.preview(Math.min(1f, Math.max(-1f, delta)));
                    return true;
                }
                return false;
            }
        });
        getHolder().addCallback(this);
        // The OS doubles the actual buffer width, not the Android view's display width.
        // Flat images are duplicated exactly into both eyes to avoid mode-switch flashes.
        stereo = Horizon.stereo(this, true);
    }

    private final Runnable hideMarker = () -> { focusMarker = false; schedule(); };

    @Override public boolean performClick() {
        super.performClick();
        controls.toggleChrome();
        return true;
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE && (holdingLens || loupe)) moveLens(event);
        gestures.onTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP ||
                event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            if (dragging) { dragging = false; controls.preview(0f); }
            if (holdingLens) { holdingLens = false; schedule(); }
        }
        return true;
    }

    private void moveLens(MotionEvent event) {
        lensX = Math.max(center.left, Math.min(center.right, event.getX()));
        lensY = Math.max(center.top, Math.min(center.bottom, event.getY()));
        schedule();
    }

    boolean isStereo() { return stereo; }
    boolean hasPair() { return leftEye != null && rightEye != null; }

    void page(int index, int total, Bitmap image) {
        original = image;
        current = index;
        count = total;
        previous = following = null;
        holdingLens = dragging = focusMarker = false;
        lensX = lensY = 0;
        pair(null, null);
        if (image != null) {
            int red = 0, green = 0, blue = 0;
            for (int y = 1; y <= 5; y++) for (int x = 1; x <= 5; x++) {
                int color = image.getPixel(x * image.getWidth() / 6, y * image.getHeight() / 6);
                red += Color.red(color); green += Color.green(color); blue += Color.blue(color);
            }
            ambient = Color.rgb(10 + red / 106, 14 + green / 100, 20 + blue / 98);
        }
        background = null;
        schedule();
    }

    void thumbnail(int delta, Bitmap image) {
        if (delta < 0) previous = image; else following = image;
        schedule();
    }

    void pair(Bitmap left, Bitmap right) {
        leftEye = left;
        rightEye = right;
        previewImage = null;
        schedule();
    }

    void previewImage(Bitmap image) { previewImage = image; schedule(); }
    void previewEye(boolean left) { previewImage(left != swap ? leftEye : rightEye); }

    void options(Mode mode, boolean immersive, boolean wings, boolean rtl,
                 boolean dark, boolean swap, boolean half, int lens) {
        this.mode = mode;
        this.immersive = immersive;
        this.wings = wings;
        reversed = rtl;
        this.dark = dark;
        this.swap = swap;
        this.half = half;
        loupe = lens > 0;
        magnification = Math.max(2, lens);
        if (loupe && !center.contains(lensX, lensY)) { lensX = center.centerX(); lensY = center.centerY(); }
        schedule();
    }

    private void schedule() {
        if (live && !pending) { pending = true; postOnAnimation(request); }
    }
    @Override public void surfaceCreated(SurfaceHolder holder) {
        live = true;
        controls.compositionChanged();
        schedule();
    }
    @Override public void surfaceChanged(SurfaceHolder holder, int fmt, int w, int h) { schedule(); }
    @Override public void surfaceRedrawNeeded(SurfaceHolder holder) { drawNow(); }
    @Override public void surfaceDestroyed(SurfaceHolder holder) {
        live = pending = false;
        removeCallbacks(request);
        removeCallbacks(hideMarker);
    }
    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        super.onSizeChanged(w, h, oldW, oldH);
        background = null;
        schedule();
    }

    private void drawNow() {
        int width = getWidth(), height = getHeight();
        if (!live || width == 0 || height == 0) return;
        SurfaceHolder holder = getHolder();
        Canvas canvas = null;
        boolean needsMono = false;
        try {
            canvas = android.os.Build.VERSION.SDK_INT >= 26
                    ? holder.lockHardwareCanvas() : holder.lockCanvas();
            if (canvas == null) return;
            float ratio = (float) canvas.getWidth() / width;
            if (stereo && (Math.abs(ratio - 2f) > .08f ||
                    Math.abs((float) canvas.getHeight() / height - 1f) > .08f)) {
                // Never accidentally show a packed pair on a 2D surface. During resize
                // SurfaceView may briefly still hand us a buffer of the previous size.
                canvas.drawColor(0xff090e16);
                if (!retryMode) { retryMode = true; schedule(); }
                else needsMono = true;
            } else {
                retryMode = false;
                int eyes = stereo ? 2 : 1;
                canvas.scale((float)canvas.getWidth() / (eyes * width), (float)canvas.getHeight() / height);
                layoutScene(width, height);
                for (int eye = 0; eye < eyes; eye++) {
                    int save = canvas.save();
                    canvas.translate(eye * width, 0);
                    canvas.clipRect(0, 0, width, height);
                    paintScene(canvas, width, height, eye);
                    canvas.restoreToCount(save);
                }
            }
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            // Surface invalidated by resize/pause between callbacks.
        } finally {
            if (canvas != null) {
                try { holder.unlockCanvasAndPost(canvas); }
                catch (IllegalArgumentException | IllegalStateException ignored) { /* destroyed */ }
            }
        }
        if (needsMono) {
            stereo = Horizon.stereo(this, false);
            controls.compositionChanged();
            schedule();
        }
    }

    private void layoutScene(int w, int h) {
        center.setEmpty(); leftCard.setEmpty(); rightCard.setEmpty();
        if (original == null) return;
        boolean flanks = wings && !immersive && count > 1 && w >= 615 * dp && w > h * 1.24f;
        float spacing = immersive ? 0 : Math.min(22 * dp, h * .045f);
        float margin = flanks ? w * .192f : spacing;
        float artWidth = original.getWidth();
        if (mode == Mode.SBS && !half) artWidth *= .5f;
        fit(center, w * .5f, h * .5f, w - margin * 2, h - spacing * 2, artWidth, original.getHeight());
        if (flanks) {
            float cw = w * .15f, ch = h * .52f;
            if (reversed ? current < count - 1 : current > 0) {
                leftCard.set(w * .02f, (h-ch)/2, w * .02f + cw, (h+ch)/2);
            }
            if (reversed ? current > 0 : current < count - 1) {
                rightCard.set(w * .98f - cw, (h-ch)/2, w * .98f, (h+ch)/2);
            }
        }
    }

    private static void fit(RectF box, float cx, float cy, float w, float h, float iw, float ih) {
        float s = Math.min(w / iw, h / ih);
        box.set(cx-iw*s/2, cy-ih*s/2, cx+iw*s/2, cy+ih*s/2);
    }

    private void paintScene(Canvas canvas, int w, int h, int eye) {
        if (dark) canvas.drawColor(0xff030405);
        else {
            if (background == null) background = new RadialGradient(
                    w*.5f, h*.51f, Math.max(1f, .55f * w), ambient, 0xff090e16, Shader.TileMode.CLAMP);
            paint.setShader(background);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);
        }
        if (original == null || center.isEmpty()) return;
        drawCard(canvas, leftCard, reversed ? following : previous, reversed ? 1 : -1, eye);
        drawCard(canvas, rightCard, reversed ? previous : following, reversed ? -1 : 1, eye);
        if (!immersive) {
            paint.setColor(0x325ab9bf);
            canvas.drawRoundRect(center.left-2, center.top-2, center.right+2, center.bottom+2, 4, 4, paint);
        }
        Bitmap visible = original;
        if (mode == Mode.DEPTH && hasPair()) {
            if (stereo) visible = ((eye == 0) != swap) ? leftEye : rightEye;
            else if (previewImage != null) visible = previewImage;
        }
        imageSource(visible, eye);
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(visible, source, center, paint);
        if (focusMarker && mode == Mode.DEPTH) {
            float x = center.left + center.width() * focusX, y = center.top + center.height() * focusY;
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(3 * dp);
            paint.setColor(0x99091525);
            canvas.drawCircle(x, y, 16 * dp, paint);
            paint.setStrokeWidth(1.5f * dp);
            paint.setColor(0xff8affd6);
            canvas.drawCircle(x, y, 16 * dp, paint);
            paint.setStyle(Paint.Style.FILL);
        }
        if (holdingLens || loupe) drawLens(canvas, w, h, eye);
    }

    private void imageSource(Bitmap bitmap, int eye) {
        source.set(0, 0, bitmap.getWidth(), bitmap.getHeight());
        if (mode == Mode.SBS) {
            int halfWidth = bitmap.getWidth() / 2;
            if (halfWidth > 0) {
                if ((eye == 0) != swap) source.right = halfWidth;
                else source.left = bitmap.getWidth() - halfWidth;
            }
        }
    }

    private void drawCard(Canvas canvas, RectF card, Bitmap art, int delta, int eye) {
        if (card.isEmpty()) return;
        float r = Math.min(18 * dp, card.width() / 10);
        int save = canvas.save();
        // Cards are a shallow rear layer, not head-tracked geometry.
        if (stereo) canvas.translate((eye == 0 ? -1 : 1) * getWidth() * .0015f, 0);
        paint.setColor(0x98202a39);
        canvas.drawRoundRect(card, r, r, paint);
        int direction = reversed ? -delta : delta;
        if (art != null) {
            RectF box = new RectF();
            imageSource(art, eye);
            float artW = source.width() * (mode == Mode.SBS && half ? 2 : 1);
            fit(box, card.centerX(), card.centerY() - 10 * dp,
                    card.width() * .9f, Math.max(1f, card.height() - 46 * dp), artW, source.height());
            paint.setAlpha(208);
            canvas.drawBitmap(art, source, box, paint);
            paint.setAlpha(255);
        }
        paint.setTextSize(Math.min(16 * dp, card.width() / 6));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setColor(0xffc6d5de);
        int number = current + delta + 1;
        canvas.drawText(direction < 0 ? "‹   " + number : number + "   ›",
                card.centerX(), card.bottom - 13 * dp, paint);
        canvas.restoreToCount(save);
    }

    private void drawLens(Canvas canvas, int w, int h, int eye) {
        float x = center.contains(lensX, lensY) ? lensX : center.centerX();
        float y = center.contains(lensX, lensY) ? lensY : center.centerY();
        float radius = Math.min(Math.min(w, h) * .205f, 132 * dp);
        float cx = Math.max(radius + 4, Math.min(w - radius - 4, x));
        float cy = y > h * .49f ? y - radius * .8f : y + radius * .8f;
        cy = Math.max(radius + 4, Math.min(h - radius - 4, cy));
        circle.reset();
        circle.addCircle(cx, cy, radius, Path.Direction.CW);
        int save = canvas.save();
        canvas.clipPath(circle);
        canvas.drawColor(0xff07121e);
        canvas.translate(cx, cy);
        canvas.scale(magnification, magnification);
        canvas.translate(-x, -y);
        // Sample the sharp decoded source, not the downsampled AI projection.
        imageSource(original, eye);
        paint.setColor(Color.WHITE);
        canvas.drawBitmap(original, source, center, paint);
        canvas.restoreToCount(save);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * dp);
        paint.setColor(0xffacffe5);
        canvas.drawCircle(cx, cy, radius, paint);
        paint.setStyle(Paint.Style.FILL);
    }
}
