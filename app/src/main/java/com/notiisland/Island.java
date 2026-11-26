package com.notiisland;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import de.robv.android.xposed.XposedBridge;

/** 카메라 주변에 그려지는 알약 모양 아일랜드와 펼친 카드. */
final class Island {

    static final class Item {
        final String key, pkg;
        final CharSequence title, text, body, label;
        final PendingIntent intent;
        final Drawable icon;

        Item(String key, String pkg, CharSequence title, CharSequence text, CharSequence body,
             PendingIntent intent, Drawable icon, CharSequence label) {
            this.key = key;
            this.pkg = pkg;
            this.title = title;
            this.text = text;
            this.body = body;
            this.intent = intent;
            this.icon = icon;
            this.label = label;
        }
    }

    /** TYPE_NAVIGATION_BAR_PANEL — 시스템 UI의 화면 모서리 장식과 같은 층(상태 표시줄 위) */
    private static final int WINDOW_TYPE = 2024;

    private final Context base;
    private final Handler main;
    private Context wctx;
    private WindowManager wm;
    private FrameLayout root;
    private WindowManager.LayoutParams lp;
    private boolean attached;
    private boolean expanded;
    private int generation;
    private Item cur;
    private int durationSec = 5, xOffDp, yOffDp;

    private final Runnable hideTask = this::hide;

    Island(Context base, Handler main) {
        this.base = base;
        this.main = main;
    }

    // ---------- 공개 동작 ----------

    void show(Item item, int durationSec, int xOffDp, int yOffDp) {
        try {
            ensureWindow();
            this.cur = item;
            this.durationSec = Math.max(2, durationSec);
            this.xOffDp = xOffDp;
            this.yOffDp = yOffDp;
            expanded = false;
            buildCollapsed();
            scheduleHide(this.durationSec * 1000L);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "표시 오류: " + t);
        }
    }

    void onRemoved(String key) {
        if (cur != null && key != null && key.equals(cur.key)) hide();
    }

    void hide() {
        main.removeCallbacks(hideTask);
        if (!attached) return;
        final int g = ++generation;
        View c = root.getChildCount() > 0 ? root.getChildAt(0) : null;
        Runnable remove = () -> {
            if (g != generation) return;
            try {
                wm.removeViewImmediate(root);
            } catch (Throwable ignored) {
            }
            attached = false;
            expanded = false;
            root.removeAllViews();
            cur = null;
        };
        if (c == null) {
            remove.run();
            return;
        }
        c.animate().cancel();
        c.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(160)
                .setInterpolator(new DecelerateInterpolator()).withEndAction(remove).start();
    }

    // ---------- 창/화면 정보 ----------

    private void ensureWindow() {
        if (wctx != null) return;
        DisplayManager dm = base.getSystemService(DisplayManager.class);
        Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        wctx = base.createDisplayContext(d).createWindowContext(WINDOW_TYPE, null);
        wm = wctx.getSystemService(WindowManager.class);

        root = new FrameLayout(wctx);
        root.setClipChildren(false);
        root.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                if (expanded) hide();
                return true;
            }
            return false;
        });
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                wctx.getResources().getDisplayMetrics()));
    }

    private Display display() {
        return wctx.getSystemService(DisplayManager.class).getDisplay(Display.DEFAULT_DISPLAY);
    }

    @SuppressWarnings("deprecation")
    private int screenWidth() {
        Point p = new Point();
        display().getRealSize(p);
        return p.x;
    }

    /** 화면 위쪽 카메라 구멍 위치. 없으면 null */
    private Rect topCutout() {
        try {
            DisplayCutout c = display().getCutout();
            if (c == null) return null;
            Rect r = c.getBoundingRectTop();
            if (r == null || r.isEmpty() || r.top > dp(80)) return null;
            return r;
        } catch (Throwable t) {
            return null;
        }
    }

    private WindowManager.LayoutParams newParams() {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                WINDOW_TYPE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        p.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        p.setFitInsetsTypes(0);
        p.setTitle("NotiIsland");
        return p;
    }

    private void attachOrUpdate(View content, boolean pop) {
        generation++; // 진행 중인 숨김 애니메이션 취소
        root.removeAllViews();
        root.addView(content);
        if (!attached) {
            wm.addView(root, lp);
            attached = true;
        } else {
            wm.updateViewLayout(root, lp);
        }
        content.setPivotY(0f);
        content.post(() -> content.setPivotX(content.getWidth() / 2f));
        content.setAlpha(0f);
        content.setScaleX(pop ? 0.6f : 0.92f);
        content.setScaleY(pop ? 0.6f : 0.92f);
        content.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(new OvershootInterpolator(1.1f)).start();
    }

    private void scheduleHide(long ms) {
        main.removeCallbacks(hideTask);
        main.postDelayed(hideTask, ms);
    }

    // ---------- 접힌 상태(알약) ----------

    private void buildCollapsed() {
        Rect cut = topCutout();
        int pillH = cut != null ? Math.max(cut.height() + dp(8), dp(30)) : dp(30);
        int iconSize = pillH - dp(10);
        int padSide = dp(10);
        int camGap = cut != null ? cut.width() + dp(12) : dp(8);

        LinearLayout row = new LinearLayout(wctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(padSide, 0, padSide + dp(4), 0);
        row.setMinimumHeight(pillH);
        row.setBackground(roundRect(pillH / 2f));

        ImageView icon = new ImageView(wctx);
        icon.setImageDrawable(cur.icon);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(iconSize, iconSize);

        View gap = new View(wctx);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(camGap, 1);

        TextView tv = new TextView(wctx);
        tv.setText(summary());
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setMaxWidth(dp(180));

        // 카메라가 화면 왼쪽 끝에 붙어 있으면 아이콘을 카메라 오른쪽에 둔다
        int leftPart = padSide + iconSize;
        boolean iconLeft = cut == null || cut.left - dp(6) - leftPart >= dp(4);
        if (iconLeft) {
            row.addView(icon, ilp);
            row.addView(gap, glp);
        } else {
            row.addView(gap, glp);
            ilp.setMarginEnd(dp(6));
            row.addView(icon, ilp);
        }
        row.addView(tv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        row.setOnClickListener(v -> expand());
        row.setOnLongClickListener(v -> {
            open();
            return true;
        });

        lp = newParams();
        if (cut != null) {
            lp.gravity = Gravity.TOP | Gravity.LEFT;
            int x = iconLeft ? cut.left - dp(6) - leftPart : cut.left - dp(6) - padSide;
            lp.x = Math.max(0, x) + dp(xOffDp);
            lp.y = Math.max(0, cut.centerY() - pillH / 2) + dp(yOffDp);
        } else {
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.x = dp(xOffDp);
            lp.y = dp(4) + dp(yOffDp);
        }
        attachOrUpdate(row, true);
    }

    private CharSequence summary() {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        if (!TextUtils.isEmpty(cur.title)) {
            sb.append(cur.title);
            sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        if (!TextUtils.isEmpty(cur.text)) {
            if (sb.length() > 0) sb.append("  ");
            sb.append(cur.text.toString().replace('\n', ' '));
        }
        return sb;
    }

    // ---------- 펼친 상태(카드) ----------

    private void expand() {
        if (cur == null) return;
        expanded = true;
        Rect cut = topCutout();
        int cardY = cut != null ? Math.max(0, cut.top - dp(4)) : dp(4);
        int topPad = cut != null ? (cut.bottom - cardY) + dp(10) : dp(16);

        LinearLayout card = new LinearLayout(wctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), topPad, dp(18), dp(16));
        card.setBackground(roundRect(dp(28)));

        LinearLayout header = new LinearLayout(wctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(wctx);
        icon.setImageDrawable(cur.icon);
        header.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titles = new LinearLayout(wctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        TextView label = text(cur.label, 11.5f, 0xFFAAAAAA, false, 1);
        TextView title = text(cur.title, 15.5f, Color.WHITE, true, 1);
        titles.addView(label);
        if (!TextUtils.isEmpty(cur.title)) titles.addView(title);
        header.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        if (!TextUtils.isEmpty(cur.body)) {
            TextView body = text(cur.body, 14f, 0xFFEEEEEE, false, 6);
            body.setPadding(0, dp(10), 0, 0);
            card.addView(body);
        }
        TextView hint = text("눌러서 열기", 11f, 0xFF888888, false, 1);
        hint.setPadding(0, dp(10), 0, 0);
        card.addView(hint);

        card.setOnClickListener(v -> open());

        lp = newParams();
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.width = screenWidth() - dp(24);
        lp.x = dp(12);
        lp.y = cardY;
        attachOrUpdate(card, false);
        scheduleHide(Math.max(8, durationSec * 2) * 1000L);
    }

    private TextView text(CharSequence s, float sp, int color, boolean bold, int maxLines) {
        TextView t = new TextView(wctx);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setMaxLines(maxLines);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    private GradientDrawable roundRect(float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.BLACK);
        g.setCornerRadius(radius);
        return g;
    }

    // ---------- 알림 열기 ----------

    private void open() {
        Item it = cur;
        hide();
        if (it == null || it.intent == null) return;
        try {
            Bundle opts = null;
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                opts = o.toBundle();
            }
            it.intent.send(base, 0, null, null, null, null, opts);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "알림 열기 실패: " + t);
        }
    }
}
