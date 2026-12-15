/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.Window;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * A normal, resizable Android activity with one optional stereoscopic panel.
 * The offline APK and the in-Shaft entry use the same UI, decoder and renderer.
 * No background service, storage permission, gallery scan, prefetch across works or network client.
 */
public class GalleryActivity extends Activity implements GalleryStage.Controls {
    @FunctionalInterface public interface ImageSource {
        Uri resolve(boolean thumbnail) throws Exception;
    }
    public static final class Page {
        final String title;
        final ImageSource source;
        final int postcard;
        final boolean canPreview;
        public Page(String title, boolean canPreview, ImageSource source) {
            this.title = title;
            this.source = source;
            this.canPreview = canPreview;
            postcard = -1;
        }
        private Page(String title, int postcard) {
            this.title = title;
            this.source = null;
            this.postcard = postcard;
            this.canPreview = true;
        }
        Bitmap read(Context app, boolean thumbnail) throws Exception {
            if (source == null) return GalleryImages.demo(app, postcard, thumbnail);
            return GalleryImages.load(app, source.resolve(thumbnail), thumbnail);
        }
    }

    private static final int PICK = 892, MAX_IMPORTED = 60;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService pages = Executors.newSingleThreadExecutor();
    private final ExecutorService sides = Executors.newSingleThreadExecutor();
    private final ExecutorService estimates = Executors.newSingleThreadExecutor();
    private final ExecutorService project = Executors.newSingleThreadExecutor();
    private Future<?> pageJob, sideJob, aiJob, pairJob, previewJob;
    private GalleryStage stage;
    private GalleryToolbar bar;
    private List<Page> album = Collections.emptyList();
    private final ArrayList<Uri> picked = new ArrayList<>();
    private GalleryStage.Mode mode = GalleryStage.Mode.FLAT;
    private Bitmap original;
    private DepthMap depth;
    private GalleryImages.Projection projection;
    private DepthEstimator estimator; // only read/written on 'estimates'
    private int index, zoom, strength = 2;
    private volatile int generation, renderToken, previewToken;
    private int previewStep;
    private float plane = .48f;
    private boolean immersive, dark, swap, half, chinese, demo, failed, inferring, projecting;
    private boolean wings = true, pairConfirmed;
    boolean rtl;
    private volatile boolean closed;
    private String error;

    /** Subclasses may supply a trusted, already-authorized work. No exported intent fields are used. */
    protected List<Page> initialPages() { return Collections.emptyList(); }
    protected int initialIndex() { return 0; }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        getWindow().setStatusBarColor(0xff0b111b);
        getWindow().setNavigationBarColor(0xff0b111b);
        chinese = getResources().getConfiguration().getLocales().get(0).getLanguage().equals("zh");
        stage = new GalleryStage(this, this);
        bar = new GalleryToolbar(this, stage, chinese);
        setContentView(bar.root);
        int start = initialIndex();
        if (state != null) {
            ArrayList<Uri> restored = state.getParcelableArrayList("local");
            if (restored != null) picked.addAll(restored);
            demo = state.getBoolean("demo");
            start = state.getInt("index");
            mode = GalleryStage.Mode.valueOf(state.getString("mode", "FLAT"));
            rtl = state.getBoolean("rtl");
            wings = state.getBoolean("wings", true);
            dark = state.getBoolean("dark");
            half = state.getBoolean("half");
            swap = state.getBoolean("swap");
            strength = state.getInt("strength", 2);
        }
        if (!picked.isEmpty()) album = localPages();
        else if (!demo) album = initialPages();
        if (album.isEmpty()) {
            album = postcards();
            demo = true;
            if (state == null) mode = GalleryStage.Mode.DEPTH;
        }
        show(Math.max(0, Math.min(album.size()-1, start)));
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putParcelableArrayList("local", new ArrayList<>(picked));
        out.putBoolean("demo", demo);
        out.putInt("index", index);
        out.putString("mode", mode.name());
        out.putBoolean("rtl", rtl);
        out.putBoolean("wings", wings);
        out.putBoolean("dark", dark);
        out.putBoolean("half", half);
        out.putBoolean("swap", swap);
        out.putInt("strength", strength);
    }

    private List<Page> postcards() {
        List<Page> work = new ArrayList<>();
        work.add(new Page(t("晚风来信 · 灯塔", "Postcards · The beacon"), 0));
        work.add(new Page(t("晚风来信 · 潮汐", "Postcards · High tide"), 1));
        work.add(new Page(t("晚风来信 · 夜航", "Postcards · Last crossing"), 2));
        return work;
    }

    private List<Page> localPages() {
        List<Page> work = new ArrayList<>();
        for (Uri uri : picked) {
            work.add(new Page(t("我的展厅 · 本地图片", "Personal gallery · Local image"), true, thumbnail -> uri));
        }
        return work;
    }

    void pick() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*")
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(intent, PICK);
        } catch (ActivityNotFoundException noDocuments) {
            try {
                startActivityForResult(intent.setAction(Intent.ACTION_GET_CONTENT), PICK);
            } catch (ActivityNotFoundException none) {
                toast(t("系统没有可用的图片选择器", "No image picker is installed."));
            }
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK || result != RESULT_OK || data == null) return;
        LinkedHashSet<Uri> incoming = new LinkedHashSet<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            int limit = Math.min(MAX_IMPORTED, clip.getItemCount());
            for (int i = 0; i < limit; i++) retainContent(clip.getItemAt(i).getUri(), incoming);
            if (clip.getItemCount() > limit) toast(t("仅载入前 60 张", "Loaded the first 60 photos."));
        } else retainContent(data.getData(), incoming);
        if (incoming.isEmpty()) { toast(t("无法读取所选图片", "No readable images selected.")); return; }
        picked.clear();
        picked.addAll(incoming);
        album = localPages();
        demo = false;
        swap = half = pairConfirmed = false;
        mode = GalleryStage.Mode.FLAT;
        show(0);
    }

    private static void retainContent(Uri uri, LinkedHashSet<Uri> output) {
        if (uri != null && "content".equals(uri.getScheme()) && uri.toString().length() <= 2048) output.add(uri);
    }

    private static void cancel(Future<?> task) {
        if (task != null && !task.isDone()) task.cancel(true);
    }

    private void show(int target) {
        if (target < 0 || target >= album.size()) return;
        int ticket = ++generation;
        cancel(pageJob); cancel(sideJob); cancel(aiJob);
        cancelProjection();
        index = target;
        plane = .48f;
        original = null;
        depth = null;
        projection = null;
        failed = inferring = false;
        error = null;
        stage.page(index, album.size(), null);
        refresh();
        Page current = album.get(index);
        Context app = getApplicationContext();
        pageJob = pages.submit(() -> {
            try {
                Bitmap image = current.read(app, false);
                main.post(() -> {
                    if (closed || ticket != generation) return;
                    original = image;
                    stage.page(index, album.size(), image);
                    if (mode == GalleryStage.Mode.SBS && original.getWidth() < 2) mode = GalleryStage.Mode.FLAT;
                    loadWings();
                    refresh();
                    if (mode == GalleryStage.Mode.DEPTH) infer();
                });
            } catch (Exception | OutOfMemoryError | LinkageError unavailable) {
                main.post(() -> {
                    if (closed || ticket != generation) return;
                    failed = true;
                    immersive = false;
                    refresh();
                });
            }
        });
    }

    void retry() { show(index); }

    private void loadWings() {
        cancel(sideJob);
        if (!wings || immersive || album.size() < 2 || !album.get(index).canPreview ||
                getResources().getConfiguration().screenWidthDp < 615) return;
        int ticket = generation, here = index;
        List<Page> work = album;
        Context app = getApplicationContext();
        sideJob = sides.submit(() -> {
            for (int delta : new int[]{-1, 1}) {
                int neighbor = here + delta;
                if (closed || ticket != generation || Thread.currentThread().isInterrupted()) return;
                if (neighbor < 0 || neighbor >= work.size() || !work.get(neighbor).canPreview) continue;
                try {
                    Bitmap image = work.get(neighbor).read(app, true);
                    main.post(() -> {
                        if (!closed && ticket == generation && wings) stage.thumbnail(delta, image);
                    });
                } catch (Exception | OutOfMemoryError | LinkageError ignored) {
                    // A missing wing remains a numbered navigation target. Never fail the main work.
                }
            }
        });
    }

    private void infer() {
        if (original == null || inferring || mode != GalleryStage.Mode.DEPTH) return;
        if (projection != null) { makePair(); return; }
        Bitmap image = original;
        if ((long) Math.max(image.getWidth(), image.getHeight()) >
                7L * Math.min(image.getWidth(), image.getHeight())) {
            failDepth(t("长条图片保留原图，避免深度变形", "Panorama kept flat to prevent warping."));
            return;
        }
        Context app = getApplicationContext();
        int ticket = generation;
        inferring = true;
        error = null;
        refresh();
        aiJob = estimates.submit(() -> {
            try {
                if (closed || ticket != generation) return;
                if (estimator == null) estimator = new DepthEstimator(GalleryImages.model(app).getAbsolutePath());
                if (closed || ticket != generation) return;
                DepthMap result = GalleryImages.infer(image, estimator);
                if (closed || ticket != generation) return;
                GalleryImages.Projection pixels = result.flat() ? null : new GalleryImages.Projection(image, result);
                main.post(() -> {
                    if (closed || ticket != generation) return;
                    inferring = false;
                    if (pixels == null) {
                        if (mode == GalleryStage.Mode.DEPTH) failDepth(t("景深不足，保留原图", "No usable depth. Showing original."));
                        return;
                    }
                    depth = result;
                    projection = pixels;
                    if (mode == GalleryStage.Mode.DEPTH) makePair();
                });
            } catch (Exception | OutOfMemoryError | LinkageError unavailable) {
                main.post(() -> {
                    if (closed || ticket != generation) return;
                    inferring = false;
                    if (mode == GalleryStage.Mode.DEPTH) failDepth(t("本机估深失败，已恢复原图 · 点 AI 立体重试",
                            "Depth unavailable. Original restored. Tap AI depth to retry."));
                });
            }
        });
    }

    private void failDepth(String message) {
        cancelProjection();
        mode = GalleryStage.Mode.FLAT;
        stage.pair(null, null);
        error = message;
        immersive = false;
        refresh();
    }

    private void cancelProjection() {
        renderToken++;
        previewToken++;
        cancel(pairJob); cancel(previewJob);
        projecting = false;
        previewStep = 0;
    }

    private void makePair() {
        if (projection == null || mode != GalleryStage.Mode.DEPTH) return;
        cancelProjection();
        int token = renderToken;
        GalleryImages.Projection pixels = projection;
        float amount = strength / 3f;
        float center = plane;
        projecting = true;
        refresh();
        pairJob = project.submit(() -> {
            try {
                Bitmap left = pixels.eye(amount, center);
                if (closed || token != renderToken) return;
                Bitmap right = pixels.eye(-amount, center);
                main.post(() -> {
                    if (closed || token != renderToken) return;
                    projecting = false;
                    stage.pair(left, right);
                    refresh();
                });
            } catch (Exception | OutOfMemoryError unavailable) {
                main.post(() -> {
                    if (!closed && token == renderToken) failDepth(t("画面过大，已恢复原图", "Showing original. Try a smaller image."));
                });
            }
        });
    }

    @Override public void preview(float direction) {
        if (mode != GalleryStage.Mode.DEPTH || projection == null || projecting || stage.isStereo()) return;
        int step = Math.round(direction * 5);
        if (step == previewStep) return;
        previewStep = step;
        int token = ++previewToken;
        cancel(previewJob);
        if (step == 0) { stage.previewImage(null); return; }
        // A full drag can use the two already-rendered eye images immediately.
        if (Math.abs(step) == 5) { stage.previewEye(step > 0); return; }
        GalleryImages.Projection pixels = projection;
        float amount = step / 5f * strength / 3f * (swap ? -1 : 1);
        float center = plane;
        previewJob = project.submit(() -> {
            try {
                Bitmap view = pixels.eye(amount, center);
                main.post(() -> { if (!closed && token == previewToken) stage.previewImage(view); });
            } catch (Exception | OutOfMemoryError ignored) {
                // Drag preview can be cancelled on every pointer move. Keep the source intact.
            }
        });
    }

    @Override public void focus(float u, float v) {
        if (depth == null) return;
        plane = depth.sample(u, v);
        makePair();
    }

    @Override public void page(int delta) { show(index + delta); }
    @Override public void compositionChanged() { if (bar != null && !album.isEmpty()) refresh(); }

    void setMode(GalleryStage.Mode selected) {
        if (selected == GalleryStage.Mode.SBS && original != null && original.getWidth() < 2) return;
        if (mode == selected && error == null) return;
        if (selected == GalleryStage.Mode.SBS && !pairConfirmed) {
            new AlertDialog.Builder(this)
                    .setTitle(t("仅适合左右眼并排照片", "Side-by-side pairs only"))
                    .setMessage(t("普通单图请选 AI 立体。把普通图片从中间切开会让双眼看到不同内容，可能造成不适。",
                            "Use AI depth for ordinary pictures. Splitting an unrelated image between your eyes can be uncomfortable."))
                    .setNegativeButton(t("取消", "Cancel"), null)
                    .setPositiveButton(t("打开双图", "Open pair"), (dialog, which) -> {
                        pairConfirmed = true;
                        setMode(GalleryStage.Mode.SBS);
                    }).show();
            return;
        }
        cancelProjection();
        mode = selected;
        error = null;
        stage.pair(null, null);
        if (mode == GalleryStage.Mode.DEPTH) infer();
        refresh();
    }

    void strength() {
        strength = strength % 3 + 1;
        if (projection != null) makePair(); else refresh();
    }

    void lens() { zoom = zoom == 0 ? 2 : zoom == 2 ? 4 : 0; refresh(); }
    @Override public void toggleChrome() {
        if (failed) return;
        immersive = !immersive;
        if (!immersive && original != null) loadWings();
        refresh();
    }

    private void refresh() {
        if (closed || album.isEmpty()) return;
        stage.options(mode, immersive, wings, rtl, dark, swap, half, zoom);
        boolean loading = original == null && !failed;
        String status;
        if (failed) status = t("可切换其他页，或重新选择文件", "Try another page or open a different image.");
        else if (loading) status = t("加载中…", "Loading…");
        else if (error != null) status = error;
        else if (zoom > 0) status = t("拖动鉴赏镜 · 再点切换倍率或关闭", "Drag the loupe · Tap its control to cycle or close.");
        else if (mode == GalleryStage.Mode.FLAT) status = t("平面 · 按住拖动放大，双击净屏", "Flat · Hold to magnify · Double tap to hide controls");
        else if (mode == GalleryStage.Mode.SBS) {
            status = (half ? t("半幅", "Half") : t("全幅", "Full")) + " SBS · " +
                    (stage.isStereo() ? (swap ? t("右左眼", "R/L") : t("左右眼", "L/R")) :
                            (swap ? t("单眼预览 · 右图", "Mono · right image") : t("单眼预览 · 左图", "Mono · left image")));
        } else if (inferring) status = t("正在设备上估算景深…", "Estimating depth on device…");
        else if (projecting) status = t("正在生成左右眼画面…", "Preparing both eyes…");
        else if (stage.isStereo()) status = t("AI 双目 · 点按对焦，长按放大", "AI stereo · Tap to focus · Hold to magnify");
        else status = t("单目预览 · 左右拖动看视差，点按对焦", "Mono preview · Drag for parallax · Tap to focus");
        bar.update(album.get(index).title, status, index, album.size(), mode, strength, zoom,
                immersive, loading, failed);
    }

    private String checkbox(boolean enabled, String name) { return (enabled ? "✓   " : "     ") + name; }
    void menu() {
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        if (album.size() > 1) {
            labels.add(checkbox(wings, t("三联展台 · 宽窗口", "Triptych · Wide panels")));
            actions.add(() -> { wings = !wings; loadWings(); refresh(); });
            labels.add(checkbox(rtl, t("向左翻页 · 日漫顺序", "Right-to-left reading")));
            actions.add(() -> { rtl = !rtl; refresh(); });
        }
        labels.add(checkbox(dark, t("深黑背景", "Black backdrop")));
        actions.add(() -> { dark = !dark; refresh(); });
        if (mode == GalleryStage.Mode.SBS) {
            labels.add(checkbox(half, t("半幅 SBS · 横向还原", "Half SBS · Restore horizontal width")));
            actions.add(() -> { half = !half; refresh(); });
        }
        if (mode != GalleryStage.Mode.FLAT) {
            labels.add(checkbox(swap, t("交换左右眼", "Swap eyes")));
            actions.add(() -> { swap = !swap; refresh(); });
        }
        labels.add(t("恢复舒适设置", "Reset comfort settings"));
        actions.add(() -> {
            rtl = half = dark = swap = false;
            wings = true;
            strength = 2;
            zoom = 0;
            plane = .48f;
            setMode(GalleryStage.Mode.FLAT);
            loadWings();
            refresh();
        });
        if (!demo) {
            labels.add(t("体验内置画展", "Open sample exhibition"));
            actions.add(() -> {
                picked.clear(); demo = true; album = postcards();
                mode = GalleryStage.Mode.DEPTH; swap = half = false; show(0);
            });
        }
        labels.add(t("使用说明与来源", "Tips and credits"));
        actions.add(this::help);
        new AlertDialog.Builder(this).setTitle("Shaft VR")
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton(t("关闭", "Close"), null).show();
    }

    private void help() {
        String info = stage.isStereo()
                ? t("已请求 Horizon OS 原生双目面板。", "Horizon OS stereo panel requested.")
                : t("当前为普通面板。AI 图左右拖动可看单目视差，SBS 仅显示一眼。", "Standard panel. Drag for mono parallax; SBS shows one eye.");
        new AlertDialog.Builder(this).setTitle(t("观画指南", "Viewing guide"))
                .setMessage(info + "\n\n" + t(
                        "普通插画选 AI 立体，点主体让它停在屏幕平面；景深可调三档。文字或轮廓异常时切回原图。SBS 只用于本身已有左右眼的照片，选项可切换半幅或交换左右眼。\n\n按住图片拖动放大，双击净屏。肩键翻页，X 切换平面和 AI，Y 净屏。双目需要 Horizon OS SDK 207+，不包含头部位置追踪。若感到不适请暂停。\n\n估深在设备上完成，不上传图片。原作品和系统云盘取图仍可能联网。打开本地相册仅在本次会话有效。",
                        "Choose AI depth for a normal image. Tap the subject to set its screen plane. Return to flat for text or inaccurate edges. Use SBS only for existing stereo pairs; adjust half-width or swap eyes in More.\n\nHold and drag to magnify. Double tap to hide controls. Shoulders change pages, X toggles AI, Y hides controls. Stereo needs Horizon OS SDK 207+. No positional head tracking. Pause if uncomfortable.\n\nInference is local. Loading an artwork or cloud-backed file may use the network. Local files are not retained as an album.")
                        + "\n\nDepth Anything V2 Small · ONNX Community (uint8)\nONNX Runtime · Microsoft\nShaft VR · GPL-2.0 · CeuiLiSA/Pixiv-Shaft")
                .setPositiveButton(t("知道了", "Done"), null).show();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (event.getRepeatCount() == 0) {
            switch (keyCode) {
                case KeyEvent.KEYCODE_BUTTON_L1:
                case KeyEvent.KEYCODE_PAGE_UP: page(rtl ? 1 : -1); return true;
                case KeyEvent.KEYCODE_BUTTON_R1:
                case KeyEvent.KEYCODE_PAGE_DOWN: page(rtl ? -1 : 1); return true;
                case KeyEvent.KEYCODE_BUTTON_X:
                    setMode(mode == GalleryStage.Mode.DEPTH ? GalleryStage.Mode.FLAT : GalleryStage.Mode.DEPTH);
                    return true;
                case KeyEvent.KEYCODE_BUTTON_Y: toggleChrome(); return true;
                case KeyEvent.KEYCODE_BUTTON_B: onBackPressed(); return true;
                case KeyEvent.KEYCODE_MENU: menu(); return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override public void onBackPressed() {
        if (immersive) toggleChrome();
        else if (zoom != 0) { zoom = 0; refresh(); }
        else finish();
    }

    @Override protected void onDestroy() {
        closed = true;
        generation++;
        cancelProjection();
        cancel(pageJob); cancel(sideJob); cancel(aiJob);
        pages.shutdownNow(); sides.shutdownNow(); project.shutdownNow();
        // Queue closure behind any in-flight native session.run(). Closing it concurrently can crash ORT.
        estimates.execute(() -> {
            try { if (estimator != null) estimator.close(); } catch (Exception ignored) {}
            estimator = null;
        });
        estimates.shutdown();
        main.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private String t(String zh, String en) { return chinese ? zh : en; }
    private void toast(String text) { Toast.makeText(this, text, Toast.LENGTH_LONG).show(); }
}
