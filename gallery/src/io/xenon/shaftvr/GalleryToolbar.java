/* Shaft VR • SPDX-License-Identifier: GPL-2.0-only */
package io.xenon.shaftvr;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** Large panel controls: stable previous/next targets; overflow stays reachable on narrow windows. */
final class GalleryToolbar {
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT, FULL = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int ACCENT = 0xff9af3d0, INK = 0xff071721, PANEL = 0xff0b111b;
    private final GalleryActivity host;
    final LinearLayout root, top, bottom;
    private final TextView heading, subtitle, back, open, flat, depth, sbs, strength, lens, settings;
    private final TextView previous, next, hint;
    private final FrameLayout stage;
    private final ProgressBar progress;
    private final boolean chinese;

    GalleryToolbar(GalleryActivity context, GalleryStage surface, boolean chinese) {
        host = context;
        this.chinese = chinese;
        root = column();
        root.setBackgroundColor(PANEL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets;
        });
        top = row();
        top.setPadding(px(10), px(6), px(10), px(6));
        back = button(t("返回", "Back"), host::finish);
        top.addView(back);
        LinearLayout titles = column();
        titles.setGravity(Gravity.CENTER_VERTICAL);
        titles.setPadding(px(12), 0, px(8), 0);
        heading = label(17, Color.WHITE, true);
        subtitle = label(13, 0xffb0c3cb, false);
        subtitle.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        titles.addView(heading);
        titles.addView(subtitle);
        top.addView(titles, new LinearLayout.LayoutParams(0, WRAP, 1));
        open = button(t("导入", "Open"), host::pick);
        top.addView(open);
        settings = button(t("选项", "More"), host::menu);
        top.addView(settings);
        root.addView(top, FULL, WRAP);

        stage = new FrameLayout(context);
        stage.addView(surface, FULL, FULL);
        progress = new ProgressBar(context);
        progress.setIndeterminateTintList(ColorStateList.valueOf(ACCENT));
        stage.addView(progress, new FrameLayout.LayoutParams(px(42), px(42), Gravity.CENTER));
        hint = label(14, ACCENT, true);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(px(16), px(7), px(16), px(7));
        hint.setBackground(pill(0xe8192332, 0x334e726d));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER_HORIZONTAL | Gravity.BOTTOM);
        p.bottomMargin = px(14);
        p.leftMargin = p.rightMargin = px(8);
        stage.addView(hint, p);
        hint.setVisibility(View.GONE);
        root.addView(stage, new LinearLayout.LayoutParams(FULL, 0, 1));

        bottom = row();
        bottom.setPadding(px(8), px(7), px(8), px(9));
        previous = button("‹", () -> host.page(host.rtl ? 1 : -1));
        next = button("›", () -> host.page(host.rtl ? -1 : 1));
        previous.setTextSize(32);
        next.setTextSize(32);
        bottom.addView(previous);
        HorizontalScrollView rail = new HorizontalScrollView(context);
        rail.setFillViewport(true);
        rail.setHorizontalScrollBarEnabled(false);
        rail.setClipToPadding(false);
        rail.setPadding(px(4), 0, px(4), 0);
        LinearLayout tools = row();
        tools.setGravity(Gravity.CENTER);
        flat = button(t("原图", "Flat"), () -> host.setMode(GalleryStage.Mode.FLAT));
        depth = button(t("AI 立体", "AI depth"), () -> host.setMode(GalleryStage.Mode.DEPTH));
        sbs = button("SBS", () -> host.setMode(GalleryStage.Mode.SBS));
        sbs.setContentDescription(t("并排双目照片", "Side-by-side stereo photo"));
        strength = button("", host::strength);
        lens = button("", host::lens);
        for (TextView v : new TextView[]{flat, depth, sbs, strength, lens, button(t("净屏", "Hide"), host::toggleChrome)}) {
            tools.addView(v);
        }
        rail.addView(tools, new FrameLayout.LayoutParams(WRAP, WRAP));
        bottom.addView(rail, new LinearLayout.LayoutParams(0, WRAP, 1));
        bottom.addView(next);
        root.addView(bottom, FULL, WRAP);
    }

    void update(String title, String status, int index, int count, GalleryStage.Mode mode,
                int level, int zoom, boolean immersive, boolean loading, boolean failed) {
        top.setVisibility(immersive ? View.GONE : View.VISIBLE);
        bottom.setVisibility(immersive ? View.GONE : View.VISIBLE);
        heading.setText((index + 1) + " / " + count + "     " + title);
        subtitle.setText(status);
        subtitle.setContentDescription(status);
        progress.setVisibility(loading ? View.VISIBLE : View.GONE);
        boolean reverse = host.rtl;
        previous.setContentDescription((reverse ? t("下一页", "Next") : t("上一页", "Previous")));
        next.setContentDescription((reverse ? t("上一页", "Previous") : t("下一页", "Next")));
        enabled(previous, reverse ? index + 1 < count : index > 0);
        enabled(next, reverse ? index > 0 : index + 1 < count);
        selected(flat, mode == GalleryStage.Mode.FLAT);
        selected(depth, mode == GalleryStage.Mode.DEPTH);
        selected(sbs, mode == GalleryStage.Mode.SBS);
        strength.setText(t("景深 ", "Depth ") + level + "/3");
        strength.setVisibility(mode == GalleryStage.Mode.DEPTH ? View.VISIBLE : View.GONE);
        lens.setText(zoom == 0 ? t("鉴赏镜", "Loupe") : zoom + "×");
        selected(lens, zoom != 0);
        if (failed) {
            hint.setText(t("图片未能载入 · 点此重试", "Could not load · Tap to retry"));
            hint.setOnClickListener(v -> host.retry());
            hint.setVisibility(View.VISIBLE);
        } else {
            hint.setOnClickListener(null);
            hint.setVisibility(View.GONE);
        }
    }

    private String t(String zh, String en) { return chinese ? zh : en; }
    private int px(int n) { return Math.round(n * host.getResources().getDisplayMetrics().density); }
    private LinearLayout column() {
        LinearLayout v = new LinearLayout(host);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }
    private LinearLayout row() {
        LinearLayout v = new LinearLayout(host);
        v.setOrientation(LinearLayout.HORIZONTAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private TextView label(int sp, int color, boolean bold) {
        TextView text = new TextView(host);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        text.setTextColor(color);
        text.setSingleLine(true);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setTypeface(Typeface.create("sans-serif-medium", bold ? Typeface.BOLD : Typeface.NORMAL));
        return text;
    }
    private TextView button(String caption, Runnable action) {
        TextView v = label(16, Color.WHITE, true);
        v.setText(caption);
        v.setGravity(Gravity.CENTER);
        v.setMinWidth(px(53));
        v.setMinHeight(px(52));
        v.setPadding(px(14), px(6), px(14), px(6));
        v.setFocusable(true);
        v.setOnClickListener(view -> action.run());
        v.setOnFocusChangeListener((view, focused) -> selected(v, v.isSelected()));
        v.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName("android.widget.Button");
            }
        });
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(WRAP, WRAP);
        params.leftMargin = params.rightMargin = px(3);
        v.setLayoutParams(params);
        selected(v, false);
        return v;
    }
    private GradientDrawable pill(int color, int border) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(px(18));
        d.setStroke(Math.max(1, px(1)), border);
        return d;
    }
    private void selected(TextView v, boolean active) {
        v.setSelected(active);
        v.setTextColor(active ? INK : 0xffe4eff8);
        int color = active ? ACCENT : 0xff182435;
        int border = v.hasFocus() ? 0xfff6cc86 : active ? ACCENT : 0xff28384a;
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x446fffc1), pill(color, border), null));
    }
    private static void enabled(View v, boolean enabled) {
        v.setEnabled(enabled);
        v.setAlpha(enabled ? 1f : .34f);
    }
}
