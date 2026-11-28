package com.notiisland;

import android.animation.ObjectAnimator;
import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.ImageDecoder;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.hardware.display.DisplayManager;
import android.media.session.MediaController;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.WindowInsets;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XposedBridge;

/**
 * 카메라 주변에 그려지는 스타 아일랜드.
 * - 알림 / 인증번호 / 상시(스타·충전) / 음악 메인 아일랜드
 * - 알림이 떠 있는 동안 이전 상시 내용은 서브 아일랜드(작은 원)로 표시
 * - 누르면 확장 카드
 * 모양·크기·애니메이션은 모두 Look(외관/레이아웃 설정)을 따른다.
 */
final class Island {

    static final class Item {
        final String key, pkg;
        final CharSequence title, text, body, label;
        final PendingIntent intent;
        final Drawable icon;
        String otpCode;
        boolean noHide;
        boolean autoExpand;
        android.app.Notification.Action[] actions;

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

    static final class Resident {
        CharSequence left = "", right = "";
        int leftColor = Color.WHITE, rightColor = Color.WHITE;
        CharSequence time = "", date = "", battery = "", network = "";
        boolean expandable = true;
        android.content.Intent tap;
        int progress = -1;
    }

    static final class Music {
        CharSequence title, artist, line, translation;
        Bitmap art;
        Drawable appIcon;
        long position, duration;
        boolean playing, hasLyric;
        String pkg;
        PendingIntent open;
        MediaController.TransportControls controls;
        boolean lyricOnPill = true, lyricOnCard = true, fallbackTitle = true;
        boolean coverPillBg, coverCardBg, circleCover, ring;
    }

    interface Listener {
        void onIdle();

        default void onOpened(Item item) {
        }

        default void onOtpCopied(Item item) {
        }

        /** 아일랜드를 만졌을 때 (자동 숨김 시간 초기화) */
        default void onTouched() {
        }

        /** 메인 아일랜드 긴 변을 좌우로 밀었을 때 */
        default void onSwipeSwitch() {
        }

        /** 아일랜드가 화면에 보이기 시작/끝 (상태 표시줄 항목 숨기기) */
        default void onShown(boolean shown) {
        }
    }

    /** 표시 규칙 중 아일랜드 안에서 처리하는 것 */
    static final class Rules {
        boolean landNoExpand, cardSource, swipePopup = true, longPressOpen, swipeSwitch;
        String subShow = "all";
    }

    private static final int MODE_NONE = 0, MODE_NOTI = 1, MODE_RES = 2, MODE_MUSIC = 3, MODE_FACE = 4;
    private static final int WINDOW_TYPE = 2024; // TYPE_NAVIGATION_BAR_PANEL

    private final Context base;
    private final Handler main;
    private final Listener listener;
    private Context wctx;
    private WindowManager wm;
    private FrameLayout root, subRoot;
    private WindowManager.LayoutParams lp, subLp;
    private boolean attached, subAttached;
    private boolean expanded;
    private int mode = MODE_NONE, prevPersistent = MODE_NONE;
    private int generation;
    private Item cur;
    private Resident res;
    private Music mus;
    private Look L = new Look();
    private Rules R = new Rules();
    private boolean suppressed;
    private int avoidL = -1, avoidR = -1;
    private int durationSec = 5, cardTimeoutSec = 8, lyricSpeedDp = 40;
    private View blurTarget;
    private float blurRadiusPx;

    private final Runnable hideTask = this::hide;
    private final Runnable collapseResTask = () -> {
        if (!expanded) return;
        if (mode == MODE_RES) buildResidentPill(true);
        else if (mode == MODE_MUSIC) buildMusicPill(true);
    };
    private final Runnable collapseNotiTask = () -> {
        if (mode == MODE_NOTI && expanded && cur != null) {
            expanded = false;
            if (cur.otpCode != null) buildOtpPill(true);
            else buildNotiPill(true);
        }
    };

    Island(Context base, Handler main, Listener listener) {
        this.base = base;
        this.main = main;
        this.listener = listener;
    }

    // ======================================================================
    // 설정
    // ======================================================================

    void setLook(Look l) {
        boolean changed = !l.sig.equals(L.sig);
        L = l;
        if (changed) rebuildPersistent();
    }

    void setRules(Rules r) {
        R = r;
    }

    /** 알림 센터 열림·게임 모드 등: 창은 그대로 두고 보이지 않게 + 터치 통과 */
    void setSuppressed(boolean s) {
        if (s == suppressed) return;
        suppressed = s;
        applyVisibility();
    }

    /** 상태 표시줄 아이콘 피하기: 카메라 왼쪽/오른쪽에서 가장 가까운 아이콘 경계(px, 없으면 -1) */
    void setAvoid(int left, int right) {
        if (left == avoidL && right == avoidR) return;
        avoidL = left;
        avoidR = right;
        rebuildPersistent();
    }

    boolean isShownNow() {
        return attached && !suppressed;
    }

    WindowInsets rootInsets() {
        return attached ? root.getRootWindowInsets() : null;
    }

    private void applyVisibility() {
        int v = suppressed ? View.INVISIBLE : View.VISIBLE;
        if (root != null) root.setVisibility(v);
        if (subRoot != null) subRoot.setVisibility(v);
        try {
            if (attached) {
                touchable(lp);
                wm.updateViewLayout(root, lp);
            }
            if (subAttached) {
                touchable(subLp);
                wm.updateViewLayout(subRoot, subLp);
            }
        } catch (Throwable ignored) {
        }
        notifyShown();
    }

    private void touchable(WindowManager.LayoutParams p) {
        if (p == null) return;
        if (suppressed) p.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        else p.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
    }

    private boolean lastShown;

    private void notifyShown() {
        boolean now = isShownNow();
        if (now == lastShown) return;
        lastShown = now;
        if (listener != null) listener.onShown(now);
    }

    private boolean landscape() {
        return base.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    private boolean noExpand() {
        return R.landNoExpand && landscape();
    }

    void setCardTimeout(int sec) {
        cardTimeoutSec = Math.max(3, sec);
    }

    void setLyricSpeed(int dp) {
        lyricSpeedDp = clamp(dp, 10, 200);
        if (musText != null) musText.setSpeedDp(lyricSpeedDp);
    }

    boolean isShowingNotification() {
        return mode == MODE_NOTI;
    }

    boolean isShowingMusic() {
        return mode == MODE_MUSIC;
    }

    // ======================================================================
    // 알림
    // ======================================================================

    void show(Item item, int durationSec, int cardTimeoutSec) {
        try {
            ensureWindow();
            main.removeCallbacks(collapseResTask);
            main.removeCallbacks(collapseNotiTask);
            if (mode == MODE_FACE) {
                main.removeCallbacks(faceEndTask);
                if (faceIcon != null) faceIcon.stop();
                faceIcon = null;
                mode = MODE_NONE;
            }
            boolean continuing = mode == MODE_NOTI && attached && !expanded;
            if (mode == MODE_RES || mode == MODE_MUSIC) prevPersistent = mode;
            else if (mode != MODE_NOTI) prevPersistent = MODE_NONE;
            this.cur = item;
            this.durationSec = Math.max(2, durationSec);
            this.cardTimeoutSec = Math.max(3, cardTimeoutSec);
            mode = MODE_NOTI;
            expanded = false;
            main.removeCallbacks(hideTask);
            if (item.otpCode != null) {
                buildOtpPill(!continuing);
                if (continuing) textTransition(otpText, L.textTrans);
                scheduleHide(Math.max(30, this.durationSec) * 1000L);
            } else {
                buildNotiPill(!continuing);
                if (continuing) textTransition(notiText, L.textTrans);
                if (item.autoExpand) expandNoti();
                else if (!item.noHide) scheduleHide(this.durationSec * 1000L);
            }
            if (L.shake && root.getChildCount() > 0) shake(root.getChildAt(0));
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "표시 오류: " + t);
        }
    }

    void onRemoved(String key) {
        if (mode == MODE_NOTI && cur != null && key != null && key.equals(cur.key)) hide();
    }

    /** 알림 표시 종료 → 창 제거 후 listener.onIdle() (상시 표시 복귀) */
    void hide() {
        main.removeCallbacks(hideTask);
        main.removeCallbacks(collapseNotiTask);
        if (mode != MODE_NOTI) return;
        removeSub();
        removeWindow(true, () -> {
            cur = null;
            mode = MODE_NONE;
            if (listener != null) listener.onIdle();
        });
    }

    // ======================================================================
    // 상시 / 음악
    // ======================================================================

    void showResident(Resident r) {
        try {
            ensureWindow();
            res = r;
            if (mode == MODE_FACE) return;
            if (mode == MODE_NOTI) {
                prevPersistent = MODE_RES;
                return;
            }
            if (mode == MODE_RES && attached) {
                if (expanded) updateResidentCard();
                else if (!updateResidentPill()) buildResidentPill(false);
                return;
            }
            mode = MODE_RES;
            expanded = false;
            buildResidentPill(true);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "상시 표시 오류: " + t);
        }
    }

    void hideResident() {
        if (mode == MODE_NOTI && prevPersistent == MODE_RES) prevPersistent = MODE_NONE;
        if (mode != MODE_RES) return;
        main.removeCallbacks(collapseResTask);
        removeWindow(true, () -> {
            if (mode == MODE_RES) mode = MODE_NONE;
        });
    }

    void showMusic(Music m) {
        try {
            ensureWindow();
            mus = m;
            if (mode == MODE_FACE) return;
            if (mode == MODE_NOTI) {
                prevPersistent = MODE_MUSIC;
                return;
            }
            if (mode == MODE_MUSIC && attached) {
                if (expanded) updateMusicCard();
                else updateMusicPill();
                return;
            }
            main.removeCallbacks(collapseResTask);
            mode = MODE_MUSIC;
            expanded = false;
            buildMusicPill(true);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "음악 표시 오류: " + t);
        }
    }

    void hideMusic() {
        if (mode == MODE_NOTI && prevPersistent == MODE_MUSIC) prevPersistent = MODE_NONE;
        if (mode != MODE_MUSIC) return;
        main.removeCallbacks(collapseResTask);
        removeWindow(true, () -> {
            if (mode == MODE_MUSIC) mode = MODE_NONE;
        });
    }

    // ======================================================================
    // 창 / 화면 정보
    // ======================================================================

    private void ensureWindow() {
        if (wctx != null) return;
        DisplayManager dm = base.getSystemService(DisplayManager.class);
        Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
        wctx = base.createDisplayContext(d).createWindowContext(WINDOW_TYPE, null);
        wm = wctx.getSystemService(WindowManager.class);

        root = new FrameLayout(wctx) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent e) {
                if (gesture(e)) {
                    MotionEvent c = MotionEvent.obtain(e);
                    c.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(c);
                    c.recycle();
                    return true;
                }
                return super.dispatchTouchEvent(e);
            }
        };
        root.setClipChildren(false);
        root.setClipToPadding(false);
        root.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) {
                if (expanded) {
                    if (mode == MODE_RES) buildResidentPill(true);
                    else if (mode == MODE_MUSIC) buildMusicPill(true);
                    else if (cur != null && cur.noHide) collapseNotiTask.run();
                    else hide();
                }
                return true;
            }
            return false;
        });
        subRoot = new FrameLayout(wctx);
        subRoot.setClipChildren(false);
    }

    private float density() {
        return wctx.getResources().getDisplayMetrics().density;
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

    private int statusBarHeight() {
        int id = base.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? base.getResources().getDimensionPixelSize(id) : dp(28);
    }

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
        touchable(p);
        return p;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ======================================================================
    // 애니메이션
    // ======================================================================

    private float animMul() {
        return L.animAuto ? 1f : 100f / Math.max(25, L.animSpeed);
    }

    private OvershootInterpolator bounce() {
        return new OvershootInterpolator(Math.max(0f, L.bounce / 4f));
    }

    /** pop: 알약 등장 / !pop: 카드 펼침 */
    private void attachOrUpdate(View content, boolean animate, boolean pop) {
        generation++;
        root.removeAllViews();
        root.addView(content);
        if (!attached) {
            wm.addView(root, lp);
            attached = true;
        } else {
            wm.updateViewLayout(root, lp);
        }
        root.setVisibility(suppressed ? View.INVISIBLE : View.VISIBLE);
        notifyShown();
        if (blurTarget == content) applyBlur(content);
        if (!animate) return;
        content.setPivotY(0f);
        content.post(() -> content.setPivotX(content.getWidth() / 2f));
        content.setAlpha(0f);
        if (pop) {
            content.setScaleX(0.6f);
            content.setScaleY(0.6f);
            content.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration((long) (260 * animMul()))
                    .setInterpolator(bounce()).start();
        } else {
            float s = 1f - Math.max(0, L.cardZoom) / 100f;
            content.setScaleX(s);
            content.setScaleY(s);
            content.setTranslationY(-dp(L.cardDrop));
            content.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                    .setDuration((long) (300 * animMul() * 100f / Math.max(25, L.expandSpeed)))
                    .setInterpolator(bounce()).start();
        }
    }

    private void removeWindow(boolean animate, Runnable after) {
        if (!attached) {
            if (after != null) after.run();
            return;
        }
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
            notifyShown();
            resLeft = resRight = null;
            musText = null;
            musArt = null;
            if (after != null) after.run();
        };
        if (c == null || !animate) {
            remove.run();
            return;
        }
        float mul = animMul() * (expanded ? 100f / Math.max(25, L.collapseSpeed) : 1f);
        c.animate().cancel();
        c.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration((long) (170 * mul))
                .setInterpolator(new DecelerateInterpolator()).withEndAction(remove).start();
    }

    private void scheduleHide(long ms) {
        main.removeCallbacks(hideTask);
        main.postDelayed(hideTask, ms);
    }

    /** 누름 크기 변화 */
    private void press(View v, int pct) {
        if (pct <= 0) return;
        float s = 1f - pct / 100f;
        v.setOnTouchListener((vv, e) -> {
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) {
                vv.animate().scaleX(s).scaleY(s).setDuration(90).start();
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                vv.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(bounce()).start();
            }
            return false;
        });
    }

    private float downX, downY;
    private boolean gestureFired, tracking;

    /** 루트에서 본 제스처: 알약 좌우 밀기 → 내용 전환, 카드 아래로 밀기 → 팝업 창 */
    private boolean gesture(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = e.getRawX();
                downY = e.getRawY();
                gestureFired = false;
                tracking = true;
                if (listener != null) listener.onTouched();
                return false;
            case MotionEvent.ACTION_MOVE:
                if (gestureFired) return true;
                if (!tracking) return false;
                float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
                if (!expanded && R.swipeSwitch && (mode == MODE_RES || mode == MODE_MUSIC)
                        && Math.abs(dx) > dp(36) && Math.abs(dx) > Math.abs(dy) * 1.5f) {
                    gestureFired = true;
                    if (listener != null) listener.onSwipeSwitch();
                    return true;
                }
                if (expanded && R.swipePopup && (mode == MODE_NOTI || mode == MODE_MUSIC)
                        && dy > dp(56) && dy > Math.abs(dx) * 1.5f) {
                    gestureFired = true;
                    main.post(this::openPopup);
                    return true;
                }
                return false;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                tracking = false;
                boolean f = gestureFired;
                gestureFired = false;
                return f;
            default:
                return gestureFired;
        }
    }

    /** 펼친 카드의 앱을 팝업(자유 창) 으로 열기 */
    private void openPopup() {
        if (mode == MODE_NOTI && cur != null) {
            Item it = cur;
            hide();
            if (listener != null) listener.onOpened(it);
            if (it.intent != null) sendIntent(it.intent, "팝업 열기 실패: ", true);
        } else if (mode == MODE_MUSIC && mus != null && mus.open != null) {
            buildMusicPill(true);
            sendIntent(mus.open, "팝업 열기 실패: ", true);
        }
    }

    private void shake(View v) {
        float d = dp(5);
        ObjectAnimator a = ObjectAnimator.ofFloat(v, "translationX", 0, -d, d, -d * 0.7f, d * 0.7f, -d * 0.3f, 0);
        a.setDuration((long) (450 * animMul()));
        a.setStartDelay(120);
        a.start();
    }

    /** 글자 전환: content(내용에 따라: 위로 올라오며) / fade(제자리 페이드) / scroll(상하 스크롤) */
    private void textTransition(View t, String kind) {
        if (t == null) return;
        t.animate().cancel();
        t.setAlpha(0f);
        if ("fade".equals(kind)) {
            t.setTranslationY(0);
        } else {
            t.setTranslationY("scroll".equals(kind) ? dp(14) : dp(8));
        }
        t.animate().alpha(1f).translationY(0).setDuration((long) (240 * animMul()))
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    // ======================================================================
    // 외관: 크기 / 모양 / 배경 / 테두리
    // ======================================================================

    private int pillH(Rect cut) {
        if (L.thickAuto) {
            int h = cut != null ? cut.height() + dp(10) : dp(30);
            return clamp(h, dp(26), dp(40));
        }
        return dp(clamp(L.thickDp, 20, 56));
    }

    private float textSp(int pillH) {
        if (L.textAuto) return Math.max(11f, Math.min(15f, pillH / density() * 0.40f));
        return L.textSp;
    }

    private int iconSize(int pillH) {
        return L.iconAuto ? pillH - dp(8) : Math.min(dp(L.iconDp), pillH - dp(2));
    }

    private int camGap(Rect cut) {
        return cut != null ? cut.width() + 2 * dp(L.camGapDp) : 2 * dp(L.camGapDp);
    }

    private int edge() {
        return dp(L.edgeDp);
    }

    private int maxSide(int gap) {
        int total = screenWidth() * clamp(L.maxLen, 20, 100) / 100;
        int m = (total - gap - 2 * edge()) / 2;
        if ((avoidL >= 0 || avoidR >= 0) && !landscape()) {
            Rect cut = topCutout();
            int cx = (cut != null ? cut.centerX() : screenWidth() / 2) + dp(L.xOff);
            int half = Integer.MAX_VALUE;
            if (avoidL >= 0) half = Math.min(half, cx - avoidL);
            if (avoidR >= 0) half = Math.min(half, avoidR - cx);
            m = Math.min(m, half - dp(4) - gap / 2 - edge());
        }
        return Math.max(dp(24), m);
    }

    private int minSide(int gap) {
        if (L.minLen <= 0) return 0;
        int total = screenWidth() * clamp(L.maxLen, 20, 100) / 100 * L.minLen / 100;
        return Math.max(0, (total - gap - 2 * edge()) / 2);
    }

    private int fitSide(int want, int min, int gap) {
        int lo = Math.max(min, minSide(gap));
        return clamp(Math.max(want, lo), min, Math.max(min, maxSide(gap)));
    }

    private int leftGravity() {
        switch (L.textPos) {
            case "ends": return Gravity.START;
            case "cam": return Gravity.END;
            default: return Gravity.CENTER_HORIZONTAL;
        }
    }

    private int rightGravity() {
        switch (L.textPos) {
            case "ends": return Gravity.END;
            case "cam": return Gravity.START;
            default: return Gravity.CENTER_HORIZONTAL;
        }
    }

    private void roundCorners(View v, float radius) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(),
                        Math.min(radius, Math.min(view.getWidth(), view.getHeight()) / 2f));
            }
        });
        v.setClipToOutline(true);
    }

    private void shape(View v, int size, String shape) {
        if ("circle".equals(shape)) roundCorners(v, size / 2f);
        else if ("round".equals(shape)) roundCorners(v, size * 0.26f);
    }

    private GradientDrawable solid(int color, float radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius);
        return g;
    }

    private int wallColor;
    private long wallAt;

    /** 배경화면 주 색상을 어둡게 조정 */
    private int wallpaperColor() {
        long now = SystemClock.elapsedRealtime();
        if (wallColor != 0 && now - wallAt < 60_000) return wallColor;
        int c = 0xFF2C2C2E;
        try {
            WallpaperColors wc = WallpaperManager.getInstance(base)
                    .getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (wc != null) {
                int p = wc.getPrimaryColor().toArgb();
                float[] hsv = new float[3];
                Color.colorToHSV(p, hsv);
                hsv[2] = Math.min(hsv[2], 0.38f);
                c = Color.HSVToColor(hsv);
            }
        } catch (Throwable ignored) {
        }
        wallColor = c;
        wallAt = now;
        return c;
    }

    private int pillSolidColor() {
        switch (L.pillBg) {
            case "color": return L.pillColor;
            case "wallpaper": return wallpaperColor();
            default: return Color.BLACK;
        }
    }

    private Drawable layers(List<Drawable> list) {
        if (list.isEmpty()) return null;
        if (list.size() == 1) return list.get(0);
        return new LayerDrawable(list.toArray(new Drawable[0]));
    }

    /** 메인 아일랜드 배경 + 테두리 */
    private void applyPillBg(View v, float radius) {
        List<Drawable> fg = new ArrayList<>();
        if ("image".equals(L.pillBg) && bgInner != null) {
            v.setBackground(new CropDrawable(bgInner));
            fg.add(new ColorDrawable(Color.argb(bgDim * 255 / 100, 0, 0, 0)));
        } else {
            v.setBackground(solid(pillSolidColor(), radius));
        }
        roundCorners(v, radius);
        BorderDrawable b = BorderDrawable.of(L.border, radius, density());
        if (b != null) fg.add(b);
        v.setForeground(layers(fg));
    }

    private int cardRadius() {
        return L.cardRadiusAuto ? dp(30) : dp(L.cardRadius);
    }

    /** 확장 카드 배경: 실시간 블러 / 흐림 없음 / 단색 / 이미지 + 상단 검정 + 테두리 + 그림자 */
    private void applyCardBg(View card, float radius, int topBlackH) {
        blurTarget = null;
        int mask = Color.argb(clamp(L.cardMask, 0, 100) * 255 / 100, 0, 0, 0);
        List<Drawable> fg = new ArrayList<>();
        switch (L.cardBg) {
            case "image":
                if (bgInner != null) {
                    card.setBackground(new CropDrawable(bgInner));
                    fg.add(new ColorDrawable(Color.argb(bgDim * 255 / 100, 0, 0, 0)));
                } else {
                    card.setBackground(solid(Color.BLACK, radius));
                }
                break;
            case "color":
                card.setBackground(solid(L.pillColor, radius));
                break;
            case "black":
                card.setBackground(solid(Color.BLACK, radius));
                break;
            default: // blur
                card.setBackground(solid(Color.argb(235, 0, 0, 0), radius)); // 블러 실패 시 대체
                blurTarget = card;
                blurRadiusPx = dp(Math.max(1, L.blur));
                blurMask = mask;
                blurCorner = radius;
        }
        if (L.cardTopBlack > 0 && topBlackH > 0) {
            GradientDrawable top = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.argb(clamp(L.cardTopBlack, 0, 100) * 255 / 100, 0, 0, 0), 0x00000000});
            LayerDrawable ld = new LayerDrawable(new Drawable[]{top});
            ld.setLayerGravity(0, Gravity.TOP | Gravity.FILL_HORIZONTAL);
            ld.setLayerHeight(0, topBlackH);
            fg.add(ld);
        }
        BorderDrawable b = BorderDrawable.of(L.cardBorder, radius, density());
        if (b != null) fg.add(b);
        card.setForeground(layers(fg));
        roundCorners(card, radius);
        float elev = "strong".equals(L.cardShadow) ? dp(22) : "std".equals(L.cardShadow) ? dp(10) : 0;
        card.setElevation(elev);
    }

    private int blurMask;
    private float blurCorner;

    /** 시스템 UI 창의 실시간 배경 블러 (ViewRootImpl.createBackgroundBlurDrawable) */
    private void applyBlur(View card) {
        try {
            Method gv = View.class.getMethod("getViewRootImpl");
            Object vri = gv.invoke(root);
            if (vri == null) return;
            Object bbd = vri.getClass().getMethod("createBackgroundBlurDrawable").invoke(vri);
            bbd.getClass().getMethod("setBlurRadius", int.class).invoke(bbd, (int) blurRadiusPx);
            bbd.getClass().getMethod("setCornerRadius", float.class).invoke(bbd, blurCorner);
            bbd.getClass().getMethod("setColor", int.class).invoke(bbd, blurMask);
            card.setBackground((Drawable) bbd);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "실시간 블러 사용 불가, 검정 배경 사용: " + t);
        }
    }

    // ======================================================================
    // 배치
    // ======================================================================

    private int pillW;

    private void placePill(Rect cut, int pillH) {
        int screenW = screenWidth();
        int camOffset = 0;
        if (cut != null && Math.abs(cut.centerX() - screenW / 2) > screenW * 0.15f) {
            camOffset = cut.centerX() - screenW / 2;
        }
        root.setPadding(0, 0, 0, 0);
        lp = newParams();
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.x = camOffset + dp(L.xOff);
        int baseY = cut != null ? Math.max(0, cut.centerY() - pillH / 2) : dp(4);
        lp.y = baseY + dp(L.yOff);
    }

    private LinearLayout pillRow(int pillH) {
        LinearLayout row = new LinearLayout(wctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(edge(), 0, edge(), 0);
        row.setMinimumHeight(pillH);
        applyPillBg(row, pillH / 2f);
        press(row, L.press);
        return row;
    }

    private TextView pillText(CharSequence s, int gravity, int pillH) {
        TextView tv = new TextView(wctx);
        tv.setText(s);
        tv.setTextColor(L.textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp(pillH));
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER_VERTICAL | gravity);
        return tv;
    }

    private int textWidth(TextView tv) {
        return (int) Math.ceil(tv.getPaint().measureText(tv.getText().toString())) + dp(2);
    }

    private SmoothText smooth(CharSequence s, int pillH, float speedDp) {
        SmoothText t = new SmoothText(wctx, textSp(pillH), speedDp);
        t.setColor(L.textColor);
        t.setText(s);
        return t;
    }

    /** [왼쪽 칸 | 카메라 칸 | 오른쪽 칸]. 카메라 통과면 오른쪽 칸이 카메라 칸까지 차지 */
    private void addCells(LinearLayout row, View left, View right, int side, int gap, int pillH,
                          boolean rightPassesCam) {
        row.addView(left, new LinearLayout.LayoutParams(side, pillH));
        if (rightPassesCam) {
            row.addView(right, new LinearLayout.LayoutParams(side + gap, pillH));
        } else {
            row.addView(new View(wctx), new LinearLayout.LayoutParams(gap, 1));
            row.addView(right, new LinearLayout.LayoutParams(side, pillH));
        }
        pillW = 2 * edge() + 2 * side + gap;
    }

    private View iconCell(Drawable d, Bitmap bm, int pillH, String shapeKey) {
        int size = iconSize(pillH);
        FrameLayout box = new FrameLayout(wctx);
        ImageView icon = new ImageView(wctx);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (bm != null) icon.setImageBitmap(bm);
        else icon.setImageDrawable(d);
        shape(icon, size, shapeKey);
        box.addView(icon, new FrameLayout.LayoutParams(size, size, leftGravity() | Gravity.CENTER_VERTICAL));
        return box;
    }

    // ======================================================================
    // 서브 아일랜드 (알림이 떠 있는 동안 이전 상시 내용을 작은 원으로)
    // ======================================================================

    private void showSub(int pillH) {
        boolean allowed = "all".equals(R.subShow)
                || ("music".equals(R.subShow) && prevPersistent == MODE_MUSIC)
                || ("res".equals(R.subShow) && prevPersistent == MODE_RES);
        if (prevPersistent == MODE_NONE || expanded || !allowed) {
            removeSub();
            return;
        }
        int size = clamp(pillH * clamp(L.subSize, 50, 150) / 100, dp(16), dp(64));
        FrameLayout box = new FrameLayout(wctx);
        if (L.subColorSame && "image".equals(L.pillBg) && bgInner != null) {
            box.setBackground(new CropDrawable(bgInner));
        } else {
            box.setBackground(solid(L.subColorSame ? pillSolidColor() : Color.BLACK, size / 2f));
        }
        float radius = "circle".equals(L.subShape) ? size / 2f : size * 0.3f;
        roundCorners(box, radius);
        if (L.subBorder) box.setForeground(BorderDrawable.of(L.border, radius, density()));

        if (prevPersistent == MODE_MUSIC && mus != null && (mus.art != null || mus.appIcon != null)) {
            ImageView iv = new ImageView(wctx);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            if (mus.art != null) iv.setImageBitmap(mus.art);
            else iv.setImageDrawable(mus.appIcon);
            int inner = size - dp(6);
            shape(iv, inner, "circle".equals(L.subShape) ? "circle" : "round");
            box.addView(iv, new FrameLayout.LayoutParams(inner, inner, Gravity.CENTER));
        } else if (res != null) {
            String s = String.valueOf(res.left).trim();
            if (s.isEmpty()) s = String.valueOf(res.right).trim();
            TextView tv = new TextView(wctx);
            tv.setText(s.isEmpty() ? "●" : s.substring(0, Character.charCount(s.codePointAt(0))));
            tv.setTextColor(res.leftColor != Color.WHITE ? res.leftColor : L.textColor);
            tv.setTextSize(TypedValue.COMPLEX_UNIT_PX, size * 0.45f);
            tv.setGravity(Gravity.CENTER);
            box.addView(tv, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        }
        box.setOnClickListener(v -> hide()); // 누르면 알림을 접고 원래 내용으로

        int x = lp.x + pillW / 2 + dp(L.subGap) + size / 2;
        if (Math.abs(x) + size / 2 > screenWidth() / 2) {
            removeSub();
            return;
        }
        subLp = newParams();
        subLp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        subLp.x = x;
        subLp.y = lp.y + (pillH - size) / 2;
        subRoot.removeAllViews();
        subRoot.addView(box, new FrameLayout.LayoutParams(size, size));
        try {
            if (!subAttached) {
                wm.addView(subRoot, subLp);
                subAttached = true;
                box.setScaleX(0.3f);
                box.setScaleY(0.3f);
                box.setAlpha(0f);
                box.animate().scaleX(1f).scaleY(1f).alpha(1f).setStartDelay(80)
                        .setDuration((long) (260 * animMul())).setInterpolator(bounce()).start();
            } else {
                wm.updateViewLayout(subRoot, subLp);
            }
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "서브 아일랜드 오류: " + t);
        }
    }

    private void removeSub() {
        if (!subAttached) return;
        try {
            wm.removeViewImmediate(subRoot);
        } catch (Throwable ignored) {
        }
        subAttached = false;
        subRoot.removeAllViews();
    }

    // ======================================================================
    // 알림 알약 / 인증번호 / 카드
    // ======================================================================

    private SmoothText notiText;
    private boolean loggedGeometry;

    private String summary() {
        StringBuilder sb = new StringBuilder();
        if (!TextUtils.isEmpty(cur.title)) sb.append(cur.title);
        if (!TextUtils.isEmpty(cur.text)) {
            if (sb.length() > 0) sb.append("  ");
            sb.append(cur.text.toString().replace('\n', ' '));
        }
        return sb.toString();
    }

    private void buildNotiPill(boolean animate) {
        Rect cut = topCutout();
        int pillH = pillH(cut);
        int icon = iconSize(pillH);
        int gap = camGap(cut);

        notiText = smooth(summary(), pillH, 40f * L.textScroll / 100f);
        int side = fitSide(Math.max(icon, (int) notiText.measure(summary()) + dp(4)), icon, gap);

        LinearLayout row = pillRow(pillH);
        addCells(row, iconCell(cur.icon, null, pillH, L.iconShape), notiText, side, gap, pillH, L.passCam);
        row.setOnClickListener(v -> {
            if (noExpand()) open();
            else expandNoti();
        });
        if (R.longPressOpen) {
            row.setOnLongClickListener(v -> {
                open();
                return true;
            });
        }

        placePill(cut, pillH);
        if (!loggedGeometry) {
            loggedGeometry = true;
            XposedBridge.log(HookEntry.TAG + "화면 너비=" + screenWidth() + " 카메라=" + cut
                    + " 알약 높이=" + pillH + " 카메라 칸=" + gap);
        }
        attachOrUpdate(row, animate, true);
        showSub(pillH);
    }

    private TextView otpText;

    private void buildOtpPill(boolean animate) {
        Rect cut = topCutout();
        int pillH = pillH(cut);
        int icon = iconSize(pillH);
        int gap = camGap(cut);

        otpText = pillText(cur.otpCode, rightGravity(), pillH);
        otpText.setTypeface(Typeface.DEFAULT_BOLD);
        otpText.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp(pillH) + 1.5f);
        otpText.setLetterSpacing(0.08f);
        int side = fitSide(Math.max(icon, textWidth(otpText) + dp(24)), icon, gap);

        LinearLayout row = pillRow(pillH);
        addCells(row, iconCell(cur.icon, null, pillH, L.iconShape), otpText, side, gap, pillH, false);
        row.setOnClickListener(v -> copyOtp());
        row.setOnLongClickListener(v -> {
            if (R.longPressOpen) open();
            else if (!noExpand()) expandNoti();
            return true;
        });
        placePill(cut, pillH);
        attachOrUpdate(row, animate, true);
        showSub(pillH);
    }

    private void copyOtp() {
        Item it = cur;
        if (it == null || it.otpCode == null) return;
        try {
            android.content.ClipboardManager cm = base.getSystemService(android.content.ClipboardManager.class);
            android.content.ClipData clip = android.content.ClipData.newPlainText("인증번호", it.otpCode);
            android.os.PersistableBundle ex = new android.os.PersistableBundle();
            ex.putBoolean("android.content.extra.IS_SENSITIVE", true);
            clip.getDescription().setExtras(ex);
            cm.setPrimaryClip(clip);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "인증번호 복사 실패: " + t);
        }
        if (expanded) {
            expanded = false;
            buildOtpPill(true);
        }
        if (otpText != null) {
            otpText.setText("복사됨 ✓");
            otpText.setTextColor(0xFF34C759);
        }
        if (listener != null) listener.onOtpCopied(it);
        scheduleHide(1300);
    }

    /** 확장 카드 위치: [카드 y, 위쪽 안쪽 여백] */
    private int[] cardGeometry() {
        Rect cut = topCutout();
        if ("wrap".equals(L.cardPos) && cut != null) {
            int cardY = Math.max(0, cut.top - dp(4));
            int topPad = (cut.bottom - cardY) + dp(6) + dp(L.cardCamGap);
            return new int[]{cardY, topPad};
        }
        return new int[]{statusBarHeight() + dp(L.cardCamGap), dp(16)};
    }

    private LinearLayout cardBase(int topPad) {
        LinearLayout card = new LinearLayout(wctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), topPad, dp(18), dp(16));
        applyCardBg(card, cardRadius(), topPad + dp(18));
        return card;
    }

    private void placeCard(int cardY) {
        int margin = dp(clamp(L.cardMargin, 0, 40));
        int shadow = "none".equals(L.cardShadow) ? 0 : dp(24);
        root.setPadding(shadow, shadow, shadow, shadow);
        lp = newParams();
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.width = screenWidth() - 2 * margin + 2 * shadow;
        lp.x = margin - shadow;
        lp.y = cardY - shadow;
    }

    private void expandNoti() {
        if (cur == null) return;
        expanded = true;
        removeSub();
        int[] g = cardGeometry();
        LinearLayout card = cardBase(g[1]);

        LinearLayout header = new LinearLayout(wctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(wctx);
        icon.setImageDrawable(cur.icon);
        shape(icon, dp(40), L.iconShape);
        header.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout titles = new LinearLayout(wctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        if (R.cardSource) titles.addView(text(cur.label, 11.5f, 0xFFAAAAAA, false, 1));
        if (!TextUtils.isEmpty(cur.title)) titles.addView(text(cur.title, 15.5f, Color.WHITE, true, 1));
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        if (!TextUtils.isEmpty(cur.body)) {
            TextView body = text(cur.body, 14f, 0xFFEEEEEE, false, 6);
            body.setPadding(0, dp(10), 0, 0);
            card.addView(body);
        }
        TextView hint = text("눌러서 열기", 11f, 0xFF888888, false, 1);
        hint.setPadding(0, dp(10), 0, 0);
        card.addView(hint);
        if (cur.otpCode != null) {
            TextView copy = text("인증번호 " + cur.otpCode + " 복사", 15f, 0xFF0A84FF, true, 1);
            copy.setPadding(0, dp(12), 0, 0);
            copy.setOnClickListener(v -> copyOtp());
            if (L.adaptivePress) press(copy, 6);
            card.addView(copy);
        }
        card.setOnClickListener(v -> open());

        placeCard(g[0]);
        attachOrUpdate(card, true, false);
        main.removeCallbacks(hideTask);
        main.removeCallbacks(collapseNotiTask);
        if (cur.noHide) main.postDelayed(collapseNotiTask, cardTimeoutSec * 1000L);
        else scheduleHide(cardTimeoutSec * 1000L);
    }

    // ======================================================================
    // 상시 알약 / 카드
    // ======================================================================

    private TextView resLeft, resRight;
    private int resSide;

    private int resColor(int c) {
        return c == Color.WHITE ? L.textColor : c;
    }

    private void buildResidentPill(boolean animate) {
        if (res == null) return;
        main.removeCallbacks(collapseResTask);
        boolean wasExpanded = expanded;
        expanded = false;
        Rect cut = topCutout();
        int pillH = pillH(cut);
        int gap = camGap(cut);

        resLeft = pillText(res.left, leftGravity(), pillH);
        resLeft.setTypeface(Typeface.DEFAULT_BOLD);
        resLeft.setTextColor(resColor(res.leftColor));
        resRight = pillText(res.right, rightGravity(), pillH);
        resRight.setTypeface(Typeface.DEFAULT_BOLD);
        resRight.setTextColor(resColor(res.rightColor));
        resSide = sideFor(gap, pillH);

        LinearLayout row = pillRow(pillH);
        addCells(row, resLeft, resRight, resSide, gap, pillH, false);
        row.setOnClickListener(v -> {
            if (res.tap != null) {
                try {
                    base.startActivity(new android.content.Intent(res.tap)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable t) {
                    XposedBridge.log(HookEntry.TAG + "앱 열기 실패: " + t);
                }
            } else if (res.expandable && !noExpand()) {
                expandResident();
            }
        });
        placePill(cut, pillH);
        attachOrUpdate(row, animate || wasExpanded, true);
    }

    private int sideFor(int gap, int pillH) {
        int min = iconSize(pillH);
        int w = Math.max(textWidth(resLeft), textWidth(resRight));
        int step = dp(4);
        w = ((w + step - 1) / step) * step;
        return fitSide(w, min, gap);
    }

    private boolean updateResidentPill() {
        if (resLeft == null || resRight == null) return false;
        resLeft.setText(res.left);
        resLeft.setTextColor(resColor(res.leftColor));
        resRight.setText(res.right);
        resRight.setTextColor(resColor(res.rightColor));
        Rect cut = topCutout();
        return sideFor(camGap(cut), pillH(cut)) == resSide;
    }

    private TextView cardTime, cardDate, cardBattery, cardNet;
    private ProgressBar cardProg;

    private void expandResident() {
        if (res == null) return;
        expanded = true;
        int[] g = cardGeometry();
        LinearLayout card = cardBase(g[1]);

        cardTime = text(res.time, 34f, Color.WHITE, true, 1);
        cardDate = text(res.date, 14f, 0xFFAAAAAA, false, 1);
        card.addView(cardTime);
        card.addView(cardDate);
        LinearLayout info = new LinearLayout(wctx);
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(0, dp(12), 0, 0);
        cardBattery = text(res.battery, 15f, Color.WHITE, false, 1);
        cardNet = text(res.network, 15f, Color.WHITE, false, 1);
        cardNet.setPadding(0, dp(6), 0, 0);
        info.addView(cardBattery);
        info.addView(cardNet);
        card.addView(info);
        cardProg = new ProgressBar(wctx, null, android.R.attr.progressBarStyleHorizontal);
        cardProg.setMax(100);
        cardProg.setProgressTintList(ColorStateList.valueOf(0xFF34C759));
        cardProg.setProgressBackgroundTintList(ColorStateList.valueOf(0x44FFFFFF));
        LinearLayout.LayoutParams cpl = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(6));
        cpl.topMargin = dp(12);
        card.addView(cardProg, cpl);
        card.setOnClickListener(v -> buildResidentPill(true));

        updateResidentCard();
        placeCard(g[0]);
        attachOrUpdate(card, true, false);
        main.removeCallbacks(collapseResTask);
        main.postDelayed(collapseResTask, cardTimeoutSec * 1000L);
    }

    private void updateResidentCard() {
        if (cardTime == null) return;
        cardTime.setText(res.time);
        cardDate.setText(res.date);
        cardBattery.setText(res.battery);
        cardNet.setText(res.network);
        cardDate.setVisibility(TextUtils.isEmpty(res.date) ? View.GONE : View.VISIBLE);
        cardBattery.setVisibility(TextUtils.isEmpty(res.battery) ? View.GONE : View.VISIBLE);
        cardNet.setVisibility(TextUtils.isEmpty(res.network) ? View.GONE : View.VISIBLE);
        if (cardProg != null) {
            cardProg.setVisibility(res.progress >= 0 ? View.VISIBLE : View.GONE);
            if (res.progress >= 0) cardProg.setProgress(res.progress);
        }
    }

    // ======================================================================
    // 음악 알약 / 카드
    // ======================================================================

    private ImageView musArt;
    private SmoothText musText;
    private Object shownArt;
    private Bitmap shownCover;
    private RingDrawable musRing;
    private TextView cmTitle, cmArtist, cmLine, cmTrans, cmPos, cmDur;
    private ProgressBar cmProg;
    private ImageView cmPlay;

    private CharSequence musicLine() {
        if (mus.lyricOnPill && mus.hasLyric && !TextUtils.isEmpty(mus.line)) return mus.line;
        if (mus.fallbackTitle && !TextUtils.isEmpty(mus.artist)) return mus.title + " - " + mus.artist;
        return mus.title;
    }

    private void setArt(ImageView v) {
        if (mus.art != null) v.setImageBitmap(mus.art);
        else v.setImageDrawable(mus.appIcon);
        shownArt = mus.art != null ? mus.art : mus.appIcon;
    }

    private static float progressOf(Music m) {
        return m.duration > 0 ? Math.min(1f, m.position / (float) m.duration) : 0f;
    }

    private void buildMusicPill(boolean animate) {
        if (mus == null) return;
        main.removeCallbacks(collapseResTask);
        boolean wasExpanded = expanded;
        expanded = false;
        Rect cut = topCutout();
        int pillH = pillH(cut);
        int icon = iconSize(pillH);
        int gap = camGap(cut);
        int side = fitSide(dp(140), icon, gap);

        LinearLayout row = pillRow(pillH);
        View artCell = iconCell(mus.appIcon, mus.art, pillH, L.coverShape);
        musArt = (ImageView) ((FrameLayout) artCell).getChildAt(0);
        shownArt = mus.art != null ? mus.art : mus.appIcon;
        musText = smooth(musicLine(), pillH, lyricSpeedDp);
        musText.setColor(mus.playing ? L.textColor : 0xFF9A9A9A);
        addCells(row, artCell, musText, side, gap, pillH, L.passCam);

        row.setOnClickListener(v -> {
            if (noExpand()) openMusic();
            else expandMusic();
        });
        if (R.longPressOpen) {
            row.setOnLongClickListener(v -> {
                openMusic();
                return true;
            });
        }
        List<Drawable> fg = new ArrayList<>();
        if (mus.coverPillBg && mus.art != null) {
            row.setBackground(new CropDrawable(new BitmapDrawable(wctx.getResources(), mus.art)));
            fg.add(new ColorDrawable(0x88000000));
        }
        BorderDrawable b = BorderDrawable.of(L.border, pillH / 2f, density());
        if (b != null && !mus.ring) fg.add(b);
        musRing = null;
        if (mus.ring) {
            musRing = new RingDrawable(dp(2), Color.WHITE);
            musRing.setProgress(progressOf(mus));
            fg.add(musRing);
        }
        if (!fg.isEmpty() || mus.coverPillBg) row.setForeground(layers(fg));
        shownCover = mus.art;
        placePill(cut, pillH);
        attachOrUpdate(row, animate || wasExpanded, true);
    }

    private void updateMusicPill() {
        if (musText == null || musArt == null) {
            buildMusicPill(false);
            return;
        }
        musText.setText(musicLine());
        musText.setColor(mus.playing ? L.textColor : 0xFF9A9A9A);
        if (musRing != null) musRing.setProgress(progressOf(mus));
        if (mus.coverPillBg && mus.art != shownCover) {
            buildMusicPill(false);
            return;
        }
        Object art = mus.art != null ? mus.art : mus.appIcon;
        if (art != shownArt) setArt(musArt);
    }

    private ImageView ctlButton(int resId, Runnable action) {
        ImageView b = new ImageView(wctx);
        b.setImageResource(resId);
        b.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setPadding(dp(6), dp(6), dp(6), dp(6));
        b.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Throwable ignored) {
            }
            main.removeCallbacks(collapseResTask);
            main.postDelayed(collapseResTask, Math.max(10, cardTimeoutSec) * 1000L);
        });
        if (L.adaptivePress) press(b, 12);
        return b;
    }

    private void expandMusic() {
        if (mus == null) return;
        expanded = true;
        int[] g = cardGeometry();
        LinearLayout card = cardBase(g[1]);
        if (mus.coverCardBg && mus.art != null) {
            card.setBackground(new CropDrawable(new BitmapDrawable(wctx.getResources(), mus.art)));
            card.setForeground(new ColorDrawable(0x99000000));
            blurTarget = null;
        }

        LinearLayout header = new LinearLayout(wctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView art = new ImageView(wctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        roundCorners(art, mus.circleCover ? dp(28) : dp(10));
        setArt(art);
        header.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout titles = new LinearLayout(wctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, 0, 0);
        cmTitle = text(mus.title, 16f, Color.WHITE, true, 1);
        cmArtist = text(mus.artist, 13f, 0xFFAAAAAA, false, 1);
        titles.addView(cmTitle);
        titles.addView(cmArtist);
        header.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.setOnClickListener(v -> openMusic());
        card.addView(header);

        cmLine = text("", 15f, Color.WHITE, false, 2);
        cmLine.setPadding(0, dp(12), 0, 0);
        cmTrans = text("", 13f, 0xFFAAAAAA, false, 2);
        card.addView(cmLine);
        card.addView(cmTrans);

        cmProg = new ProgressBar(wctx, null, android.R.attr.progressBarStyleHorizontal);
        cmProg.setMax(1000);
        cmProg.setProgressTintList(ColorStateList.valueOf(Color.WHITE));
        cmProg.setProgressBackgroundTintList(ColorStateList.valueOf(0x44FFFFFF));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        plp.topMargin = dp(14);
        card.addView(cmProg, plp);

        LinearLayout times = new LinearLayout(wctx);
        times.setOrientation(LinearLayout.HORIZONTAL);
        times.setPadding(0, dp(4), 0, 0);
        cmPos = text("", 11.5f, 0xFFAAAAAA, false, 1);
        cmDur = text("", 11.5f, 0xFFAAAAAA, false, 1);
        cmDur.setGravity(Gravity.END);
        times.addView(cmPos, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        times.addView(cmDur, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(times);

        LinearLayout ctl = new LinearLayout(wctx);
        ctl.setOrientation(LinearLayout.HORIZONTAL);
        ctl.setGravity(Gravity.CENTER);
        ctl.setPadding(0, dp(6), 0, 0);
        ctl.addView(ctlButton(android.R.drawable.ic_media_previous,
                () -> mus.controls.skipToPrevious()), new LinearLayout.LayoutParams(dp(48), dp(48)));
        cmPlay = ctlButton(android.R.drawable.ic_media_pause, () -> {
            if (mus.playing) mus.controls.pause();
            else mus.controls.play();
        });
        LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(dp(56), dp(56));
        pl.setMargins(dp(28), 0, dp(28), 0);
        ctl.addView(cmPlay, pl);
        ctl.addView(ctlButton(android.R.drawable.ic_media_next,
                () -> mus.controls.skipToNext()), new LinearLayout.LayoutParams(dp(48), dp(48)));
        card.addView(ctl);

        lastCardLine = null;
        updateMusicCard();
        placeCard(g[0]);
        attachOrUpdate(card, true, false);
        main.removeCallbacks(collapseResTask);
        main.postDelayed(collapseResTask, Math.max(10, cardTimeoutSec) * 1000L);
    }

    private static String mmss(long ms) {
        long s = Math.max(0, ms / 1000);
        return (s / 60) + ":" + (s % 60 < 10 ? "0" : "") + (s % 60);
    }

    private CharSequence lastCardLine;

    private void updateMusicCard() {
        if (cmTitle == null || mus == null) return;
        cmTitle.setText(mus.title);
        cmArtist.setText(mus.artist);
        boolean showLyric = mus.lyricOnCard && mus.hasLyric;
        CharSequence line = showLyric ? mus.line : "";
        if (lastCardLine != null && !TextUtils.equals(line, lastCardLine)) {
            textTransition(cmLine, L.cardTextTrans);
            textTransition(cmTrans, L.cardTextTrans);
        }
        lastCardLine = line;
        cmLine.setText(line);
        cmLine.setVisibility(showLyric ? View.VISIBLE : View.GONE);
        cmTrans.setText(mus.translation);
        cmTrans.setVisibility(!showLyric || TextUtils.isEmpty(mus.translation) ? View.GONE : View.VISIBLE);
        cmProg.setProgress(mus.duration > 0 ? (int) (mus.position * 1000 / mus.duration) : 0);
        cmPos.setText(mmss(mus.position));
        cmDur.setText(mus.duration > 0 ? mmss(mus.duration) : "");
        cmPlay.setImageResource(mus.playing ? android.R.drawable.ic_media_pause
                : android.R.drawable.ic_media_play);
    }

    private void openMusic() {
        if (mus == null || mus.open == null) return;
        if (expanded) buildMusicPill(true);
        sendIntent(mus.open, "음악 앱 열기 실패: ");
    }

    // ======================================================================
    // 얼굴 인식
    // ======================================================================

    static final class FaceSpec {
        boolean text = true, shake = true;
        int okColor = 0xFF34C759;
        int holdMs = 900;
    }

    private FaceDrawable faceIcon;
    private TextView faceText;
    private final Runnable faceEndTask = this::endFace;

    /** state: FaceDrawable.SCAN / OK / FAIL, -1 = 중단(취소) */
    void showFace(int state, FaceSpec f) {
        try {
            ensureWindow();
            main.removeCallbacks(faceEndTask);
            if (state < 0) {
                if (mode == MODE_FACE && faceIcon != null && faceIcon.state() == FaceDrawable.SCAN) {
                    main.postDelayed(faceEndTask, 250);
                }
                return;
            }
            if (mode != MODE_FACE || !attached || faceIcon == null) {
                if (mode == MODE_RES || mode == MODE_MUSIC) prevPersistent = MODE_NONE;
                removeSub();
                main.removeCallbacks(hideTask);
                main.removeCallbacks(collapseResTask);
                mode = MODE_FACE;
                expanded = false;
                buildFacePill(state, f);
            } else {
                faceIcon.setState(state);
                setFaceText(state, f);
                if (state == FaceDrawable.FAIL && f.shake) shake(root.getChildAt(0));
            }
            if (state == FaceDrawable.OK) main.postDelayed(faceEndTask, Math.max(150, f.holdMs) + 380);
            else if (state == FaceDrawable.FAIL) main.postDelayed(faceEndTask, 1600);
            else main.postDelayed(faceEndTask, 8000); // 결과가 안 오면 정리
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "얼굴 인식 표시 오류: " + t);
        }
    }

    private void setFaceText(int state, FaceSpec f) {
        if (faceText == null) return;
        faceText.setText(state == FaceDrawable.OK ? "잠금 해제됨"
                : state == FaceDrawable.FAIL ? "다시 시도하세요" : "얼굴 인식 중");
        faceText.setTextColor(state == FaceDrawable.OK ? f.okColor
                : state == FaceDrawable.FAIL ? 0xFFFF453A : L.textColor);
        faceText.setVisibility(f.text ? View.VISIBLE : View.INVISIBLE);
        textTransition(faceText, "fade");
    }

    private void buildFacePill(int state, FaceSpec f) {
        Rect cut = topCutout();
        int pillH = pillH(cut);
        int icon = iconSize(pillH);
        int gap = camGap(cut);
        if (faceIcon != null) faceIcon.stop();
        faceIcon = new FaceDrawable(density(), f.okColor);
        faceIcon.setState(state);
        ImageView iv = new ImageView(wctx);
        iv.setImageDrawable(faceIcon);
        FrameLayout box = new FrameLayout(wctx);
        box.addView(iv, new FrameLayout.LayoutParams(icon, icon, leftGravity() | Gravity.CENTER_VERTICAL));
        faceText = pillText("", rightGravity(), pillH);
        faceText.setTypeface(Typeface.DEFAULT_BOLD);
        setFaceText(state, f);
        int side = f.text ? fitSide(Math.max(icon, (int) faceText.getPaint().measureText("다시 시도하세요") + dp(6)), icon, gap)
                : fitSide(icon, icon, gap);
        LinearLayout row = pillRow(pillH);
        addCells(row, box, faceText, side, gap, pillH, false);
        placePill(cut, pillH);
        attachOrUpdate(row, true, true);
    }

    /** 얼굴 표시 끝 → 원래(상시/음악) 내용으로 */
    private void endFace() {
        main.removeCallbacks(faceEndTask);
        if (mode != MODE_FACE) return;
        removeWindow(true, () -> {
            if (faceIcon != null) faceIcon.stop();
            faceIcon = null;
            faceText = null;
            if (mode == MODE_FACE) mode = MODE_NONE;
            if (listener != null) listener.onIdle();
        });
    }

    // ======================================================================
    // 배경 이미지 / GIF 불러오기
    // ======================================================================

    private Drawable bgInner;
    private boolean bgOn;
    private long bgVer = -1, bgLoading = -1, bgFailedVer = -1, bgFailedAt;
    private int bgDim = 30;

    void setBackgroundSpec(boolean on, long ver, int dimPct) {
        bgDim = clamp(dimPct, 0, 90);
        boolean changed = on != bgOn;
        bgOn = on;
        if (!on) {
            if (changed) rebuildPersistent();
            return;
        }
        if (ver == bgVer || ver == bgLoading) {
            if (changed) rebuildPersistent();
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (ver == bgFailedVer && now - bgFailedAt < 10_000) return;
        bgLoading = ver;
        new Thread(() -> {
            try {
                ImageDecoder.Source src = ImageDecoder.createSource(
                        base.getContentResolver(), BgProvider.uri("island"));
                Drawable d = ImageDecoder.decodeDrawable(src, (dec, info, s) -> {
                    int w = info.getSize().getWidth(), h = info.getSize().getHeight();
                    int max = 1080;
                    if (Math.max(w, h) > max) {
                        float k = max / (float) Math.max(w, h);
                        dec.setTargetSize(Math.max(1, (int) (w * k)), Math.max(1, (int) (h * k)));
                    }
                });
                main.post(() -> {
                    bgVer = ver;
                    bgLoading = -1;
                    if (bgInner instanceof AnimatedImageDrawable) ((AnimatedImageDrawable) bgInner).stop();
                    bgInner = d;
                    if (d instanceof AnimatedImageDrawable) {
                        ((AnimatedImageDrawable) d).setRepeatCount(AnimatedImageDrawable.REPEAT_INFINITE);
                        ((AnimatedImageDrawable) d).start();
                    }
                    rebuildPersistent();
                });
            } catch (Throwable t) {
                XposedBridge.log(HookEntry.TAG + "배경 불러오기 실패: " + t);
                main.post(() -> {
                    bgLoading = -1;
                    bgFailedVer = ver;
                    bgFailedAt = SystemClock.elapsedRealtime();
                });
            }
        }, "NotiIsland-bg").start();
    }

    private void rebuildPersistent() {
        if (!attached || expanded) return;
        if (mode == MODE_RES) buildResidentPill(false);
        else if (mode == MODE_MUSIC) buildMusicPill(false);
    }

    // ======================================================================
    // 공통
    // ======================================================================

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

    private void open() {
        Item it = cur;
        hide();
        if (it == null) return;
        if (listener != null) listener.onOpened(it);
        if (it.intent != null) sendIntent(it.intent, "알림 열기 실패: ");
    }

    private void sendIntent(PendingIntent pi, String errPrefix) {
        sendIntent(pi, errPrefix, false);
    }

    private void sendIntent(PendingIntent pi, String errPrefix, boolean popup) {
        try {
            ActivityOptions o = ActivityOptions.makeBasic();
            if (Build.VERSION.SDK_INT >= 34) {
                o.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            }
            if (popup) {
                try {
                    // 자유 창(팝업) 모드 = WINDOWING_MODE_FREEFORM(5)
                    ActivityOptions.class.getMethod("setLaunchWindowingMode", int.class).invoke(o, 5);
                    int w = screenWidth();
                    o.setLaunchBounds(new Rect(w / 10, w / 3, w * 9 / 10, w / 3 + w * 4 / 3));
                } catch (Throwable t) {
                    XposedBridge.log(HookEntry.TAG + "팝업 창 모드 사용 불가: " + t);
                }
            }
            Bundle opts = o.toBundle();
            pi.send(base, 0, null, null, null, null, opts);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + errPrefix + t);
        }
    }
}
