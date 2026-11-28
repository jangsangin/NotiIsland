package com.notiisland;

import android.app.ActivityOptions;
import android.app.PendingIntent;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.ImageDecoder;
import android.graphics.drawable.AnimatedImageDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.content.res.ColorStateList;
import android.hardware.display.DisplayManager;
import android.media.session.MediaController;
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
import android.view.ViewOutlineProvider;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import de.robv.android.xposed.XposedBridge;

/**
 * 카메라 주변에 그려지는 아일랜드.
 * - 알림 모드: 앱 아이콘 | 카메라 | 제목·내용, 누르면 카드로 펼침
 * - 상시 모드: 왼쪽 정보 | 카메라 | 오른쪽 정보 (시간·배터리 등), 누르면 상세 카드
 * 알림이 오면 상시 표시를 잠시 덮고, 알림이 끝나면 상시 표시로 돌아간다.
 */
final class Island {

    static final class Item {
        final String key, pkg;
        final CharSequence title, text, body, label;
        final PendingIntent intent;
        final Drawable icon;
        String otpCode;          // 인증번호 (있으면 인증번호 아일랜드)
        boolean noHide;          // 머무는 시간이 지나도 숨기지 않음
        boolean autoExpand;      // 바로 카드로 펼침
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

    /** 상시 아일랜드에 표시할 내용 (매초 갱신) */
    static final class Resident {
        CharSequence left = "", right = "";
        int leftColor = Color.WHITE, rightColor = Color.WHITE;
        // 상세 카드용 (제목 / 설명 / 본문 / 주요 수치)
        CharSequence time = "", date = "", battery = "", network = "";
        boolean expandable = true;
        android.content.Intent tap;   // 누르면 열 화면 (null이면 카드 펼치기)
        int progress = -1;            // 0~100 진행 막대 (-1: 없음)
    }

    /** 음악 아일랜드 내용 */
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
        /** 알림 표시가 끝나 아일랜드가 비었을 때 */
        void onIdle();

        /** 사용자가 알림을 열었을 때 */
        default void onOpened(Item item) {
        }

        /** 인증번호를 복사했을 때 */
        default void onOtpCopied(Item item) {
        }
    }

    private static final int MODE_NONE = 0, MODE_NOTI = 1, MODE_RES = 2, MODE_MUSIC = 3;

    /** TYPE_NAVIGATION_BAR_PANEL — 시스템 UI의 화면 모서리 장식과 같은 층(상태 표시줄 위) */
    private static final int WINDOW_TYPE = 2024;

    private final Context base;
    private final Handler main;
    private final Listener listener;
    private Context wctx;
    private WindowManager wm;
    private FrameLayout root;
    private WindowManager.LayoutParams lp;
    private boolean attached;
    private boolean expanded;
    private int mode = MODE_NONE;
    private int generation;
    private Item cur;
    private Resident res;
    private int durationSec = 5, xOffDp, yOffDp, heightDp = 32, cardTimeoutSec = 8;

    // 상시 알약을 매초 다시 만들지 않고 글자만 바꾸기 위한 참조
    private TextView resLeft, resRight;
    private int resSide;

    private final Runnable hideTask = this::hide;
    private final Runnable collapseResTask = () -> {
        if (!expanded) return;
        if (mode == MODE_RES) buildResidentPill(true);
        else if (mode == MODE_MUSIC) buildMusicPill(true);
    };

    Island(Context base, Handler main, Listener listener) {
        this.base = base;
        this.main = main;
        this.listener = listener;
    }

    // ---------- 공통 설정 ----------

    void setGeometry(int xOffDp, int yOffDp, int heightDp) {
        this.xOffDp = xOffDp;
        this.yOffDp = yOffDp;
        this.heightDp = clamp(heightDp, 22, 48);
    }

    void setCardTimeout(int sec) {
        cardTimeoutSec = Math.max(3, sec);
    }

    boolean isShowingNotification() {
        return mode == MODE_NOTI;
    }

    // ---------- 알림 ----------

    void show(Item item, int durationSec, int cardTimeoutSec) {
        try {
            ensureWindow();
            main.removeCallbacks(collapseResTask);
            this.cur = item;
            this.durationSec = Math.max(2, durationSec);
            this.cardTimeoutSec = Math.max(3, cardTimeoutSec);
            mode = MODE_NOTI;
            expanded = false;
            main.removeCallbacks(hideTask);
            if (item.otpCode != null) {
                buildOtpPill();
                scheduleHide(Math.max(30, this.durationSec) * 1000L);
                return;
            }
            buildNotiPill();
            if (item.autoExpand) expandNoti();
            else if (!item.noHide) scheduleHide(this.durationSec * 1000L);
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
        if (mode != MODE_NOTI) return;
        removeWindow(true, () -> {
            cur = null;
            mode = MODE_NONE;
            if (listener != null) listener.onIdle();
        });
    }

    // ---------- 상시 ----------

    /** 상시 내용 표시/갱신. 알림이 떠 있는 동안에는 내용만 기억해 둔다. */
    void showResident(Resident r) {
        try {
            ensureWindow();
            res = r;
            if (mode == MODE_NOTI) return;
            if (mode == MODE_RES && attached) {
                if (expanded) {
                    updateResidentCard();
                } else if (!updateResidentPill()) {
                    buildResidentPill(false);
                }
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
        if (mode != MODE_RES) return;
        main.removeCallbacks(collapseResTask);
        removeWindow(true, () -> {
            if (mode == MODE_RES) mode = MODE_NONE;
        });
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

    private void attachOrUpdate(View content, boolean animate, boolean pop) {
        generation++; // 진행 중인 숨김 애니메이션 취소
        root.removeAllViews();
        root.addView(content);
        if (!attached) {
            wm.addView(root, lp);
            attached = true;
        } else {
            wm.updateViewLayout(root, lp);
        }
        if (!animate) return;
        content.setPivotY(0f);
        content.post(() -> content.setPivotX(content.getWidth() / 2f));
        content.setAlpha(0f);
        content.setScaleX(pop ? 0.6f : 0.92f);
        content.setScaleY(pop ? 0.6f : 0.92f);
        content.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(260)
                .setInterpolator(new OvershootInterpolator(1.1f)).start();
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
            resLeft = resRight = null;
            if (after != null) after.run();
        };
        if (c == null || !animate) {
            remove.run();
            return;
        }
        c.animate().cancel();
        c.animate().alpha(0f).scaleX(0.85f).scaleY(0.85f).setDuration(160)
                .setInterpolator(new DecelerateInterpolator()).withEndAction(remove).start();
    }

    private void scheduleHide(long ms) {
        main.removeCallbacks(hideTask);
        main.postDelayed(hideTask, ms);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ---------- 알약 공통 배치 ----------

    /** 카메라 칸 너비 */
    private int camGap(Rect cut) {
        return cut != null ? clamp(cut.width() + dp(10), dp(24), dp(56)) : dp(12);
    }

    /** 좌우 칸 최대 너비 */
    private int maxSide(int camGap) {
        return Math.min(dp(170), Math.max(dp(24), (screenWidth() - camGap) / 2 - dp(30)));
    }

    /** 알약 창 위치: 화면 가로 중앙(카메라가 중앙에서 멀면 카메라 쪽) */
    private void placePill(Rect cut, int pillH) {
        int screenW = screenWidth();
        int camOffset = 0;
        if (cut != null && Math.abs(cut.centerX() - screenW / 2) > screenW * 0.15f) {
            camOffset = cut.centerX() - screenW / 2;
        }
        lp = newParams();
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.x = camOffset + dp(xOffDp);
        int baseY = cut != null ? Math.max(0, cut.centerY() - pillH / 2) : dp(4);
        lp.y = baseY + dp(yOffDp);
    }

    private LinearLayout pillRow(int pillH) {
        LinearLayout row = new LinearLayout(wctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), 0, dp(8), 0);
        row.setMinimumHeight(pillH);
        applyBg(row, pillH / 2f);
        return row;
    }

    private TextView pillText(CharSequence s, int gravity) {
        TextView tv = new TextView(wctx);
        tv.setText(s);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setGravity(Gravity.CENTER_VERTICAL | gravity);
        return tv;
    }

    private int textWidth(TextView tv) {
        return (int) Math.ceil(tv.getPaint().measureText(tv.getText().toString())) + dp(2);
    }

    // ---------- 알림 알약 / 카드 ----------

    private void buildNotiPill() {
        Rect cut = topCutout();
        int pillH = dp(heightDp);
        int iconSize = pillH - dp(8);
        int gap = camGap(cut);

        TextView tv = pillText(summary(), Gravity.START);
        int side = clamp(Math.max(iconSize, textWidth(tv)), iconSize, Math.max(iconSize, maxSide(gap)));

        LinearLayout row = pillRow(pillH);
        FrameLayout iconBox = new FrameLayout(wctx);
        ImageView icon = new ImageView(wctx);
        icon.setImageDrawable(cur.icon);
        iconBox.addView(icon, new FrameLayout.LayoutParams(iconSize, iconSize,
                Gravity.START | Gravity.CENTER_VERTICAL));
        row.addView(iconBox, new LinearLayout.LayoutParams(side, pillH));
        row.addView(new View(wctx), new LinearLayout.LayoutParams(gap, 1));
        row.addView(tv, new LinearLayout.LayoutParams(side, pillH));

        row.setOnClickListener(v -> expandNoti());
        row.setOnLongClickListener(v -> {
            open();
            return true;
        });

        placePill(cut, pillH);
        if (!loggedGeometry) {
            loggedGeometry = true;
            XposedBridge.log(HookEntry.TAG + "화면 너비=" + screenWidth() + " 카메라=" + cut
                    + " 알약 높이=" + pillH + " 카메라 칸=" + gap);
        }
        attachOrUpdate(row, true, true);
    }

    private boolean loggedGeometry;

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

    /** 카메라를 감싸는 카드의 위치 계산 */
    private int[] cardGeometry() {
        Rect cut = topCutout();
        int cardY = cut != null ? Math.max(0, cut.top - dp(4)) : dp(4);
        int topPad = cut != null ? (cut.bottom - cardY) + dp(10) : dp(16);
        return new int[]{cardY, topPad};
    }

    private LinearLayout cardBase(int topPad) {
        LinearLayout card = new LinearLayout(wctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), topPad, dp(18), dp(16));
        applyBg(card, dp(28));
        return card;
    }

    private void placeCard(int cardY) {
        lp = newParams();
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.width = screenWidth() - dp(24);
        lp.x = dp(12);
        lp.y = cardY;
    }

    private void expandNoti() {
        if (cur == null) return;
        expanded = true;
        int[] g = cardGeometry();
        LinearLayout card = cardBase(g[1]);

        LinearLayout header = new LinearLayout(wctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView icon = new ImageView(wctx);
        icon.setImageDrawable(cur.icon);
        header.addView(icon, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout titles = new LinearLayout(wctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(text(cur.label, 11.5f, 0xFFAAAAAA, false, 1));
        if (!TextUtils.isEmpty(cur.title)) titles.addView(text(cur.title, 15.5f, Color.WHITE, true, 1));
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
        if (cur.otpCode != null) {
            TextView copy = text("인증번호 " + cur.otpCode + " 복사", 15f, 0xFF0A84FF, true, 1);
            copy.setPadding(0, dp(12), 0, 0);
            copy.setOnClickListener(v -> copyOtp());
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

    private final Runnable collapseNotiTask = () -> {
        if (mode == MODE_NOTI && expanded && cur != null) {
            expanded = false;
            if (cur.otpCode != null) buildOtpPill();
            else buildNotiPill();
        }
    };

    // ---------- 인증번호 ----------

    private TextView otpText;

    private void buildOtpPill() {
        Rect cut = topCutout();
        int pillH = dp(heightDp);
        int iconSize = pillH - dp(8);
        int gap = camGap(cut);

        otpText = pillText(cur.otpCode, Gravity.START);
        otpText.setTypeface(Typeface.DEFAULT_BOLD);
        otpText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        otpText.setLetterSpacing(0.08f);
        int side = clamp(Math.max(iconSize, textWidth(otpText) + dp(30)), iconSize,
                Math.max(iconSize, maxSide(gap)));

        LinearLayout row = pillRow(pillH);
        FrameLayout iconBox = new FrameLayout(wctx);
        ImageView icon = new ImageView(wctx);
        icon.setImageDrawable(cur.icon);
        iconBox.addView(icon, new FrameLayout.LayoutParams(iconSize, iconSize,
                Gravity.START | Gravity.CENTER_VERTICAL));
        row.addView(iconBox, new LinearLayout.LayoutParams(side, pillH));
        row.addView(new View(wctx), new LinearLayout.LayoutParams(gap, 1));
        row.addView(otpText, new LinearLayout.LayoutParams(side, pillH));
        row.setOnClickListener(v -> copyOtp());
        row.setOnLongClickListener(v -> {
            expandNoti();
            return true;
        });
        placePill(cut, pillH);
        attachOrUpdate(row, true, true);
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
            buildOtpPill();
        }
        if (otpText != null) {
            otpText.setText("복사됨 ✓");
            otpText.setTextColor(0xFF34C759);
        }
        if (listener != null) listener.onOtpCopied(it);
        scheduleHide(1300);
    }

    // ---------- 상시 알약 / 카드 ----------

    private void buildResidentPill(boolean animate) {
        if (res == null) return;
        main.removeCallbacks(collapseResTask);
        boolean wasExpanded = expanded;
        expanded = false;
        Rect cut = topCutout();
        int pillH = dp(heightDp);
        int gap = camGap(cut);

        resLeft = pillText(res.left, Gravity.START);
        resLeft.setTypeface(Typeface.DEFAULT_BOLD);
        resLeft.setTextColor(res.leftColor);
        resRight = pillText(res.right, Gravity.END);
        resRight.setTypeface(Typeface.DEFAULT_BOLD);
        resRight.setTextColor(res.rightColor);
        resSide = sideFor(gap, pillH);

        LinearLayout row = pillRow(pillH);
        row.addView(resLeft, new LinearLayout.LayoutParams(resSide, pillH));
        row.addView(new View(wctx), new LinearLayout.LayoutParams(gap, 1));
        row.addView(resRight, new LinearLayout.LayoutParams(resSide, pillH));
        row.setOnClickListener(v -> {
            if (res.tap != null) {
                try {
                    base.startActivity(new android.content.Intent(res.tap)
                            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Throwable t) {
                    XposedBridge.log(HookEntry.TAG + "앱 열기 실패: " + t);
                }
            } else if (res.expandable) {
                expandResident();
            }
        });

        placePill(cut, pillH);
        attachOrUpdate(row, animate || wasExpanded, true);
    }

    /** 좌우 글자 중 넓은 쪽에 맞춘 칸 너비 (자주 흔들리지 않게 4dp 단위로 반올림) */
    private int sideFor(int gap, int pillH) {
        int min = pillH - dp(8);
        int w = Math.max(textWidth(resLeft), textWidth(resRight));
        int step = dp(4);
        w = ((w + step - 1) / step) * step;
        return clamp(w, min, Math.max(min, maxSide(gap)));
    }

    /** 글자만 바꿔서 갱신. 칸 너비가 바뀌어야 하면 false */
    private boolean updateResidentPill() {
        if (resLeft == null || resRight == null) return false;
        resLeft.setText(res.left);
        resLeft.setTextColor(res.leftColor);
        resRight.setText(res.right);
        resRight.setTextColor(res.rightColor);
        Rect cut = topCutout();
        int side = sideFor(camGap(cut), dp(heightDp));
        return side == resSide;
    }

    private TextView cardTime, cardDate, cardBattery, cardNet;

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

    private ProgressBar cardProg;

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

    // ---------- 음악 ----------

    private ImageView musArt;
    private SmoothText musText;
    private int lyricSpeedDp = 40;

    void setLyricSpeed(int dp) {
        lyricSpeedDp = clamp(dp, 10, 160);
        if (musText != null) musText.setSpeedDp(lyricSpeedDp);
    }
    private Object shownArt;
    private TextView cmTitle, cmArtist, cmLine, cmTrans, cmPos, cmDur;
    private ProgressBar cmProg;
    private ImageView cmPlay;

    void showMusic(Music m) {
        try {
            ensureWindow();
            mus = m;
            if (mode == MODE_NOTI) return;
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
        if (mode != MODE_MUSIC) return;
        main.removeCallbacks(collapseResTask);
        removeWindow(true, () -> {
            if (mode == MODE_MUSIC) mode = MODE_NONE;
        });
    }

    boolean isShowingMusic() {
        return mode == MODE_MUSIC;
    }

    private Music mus;

    private CharSequence musicLine() {
        if (mus.lyricOnPill && mus.hasLyric && !TextUtils.isEmpty(mus.line)) return mus.line;
        if (mus.fallbackTitle && !TextUtils.isEmpty(mus.artist)) return mus.title + " - " + mus.artist;
        return mus.title;
    }

    /** 커버를 배경으로 깔기 */
    private void applyCoverBg(View v, float radius) {
        if (mus.art == null) return;
        v.setBackground(new CropDrawable(new android.graphics.drawable.BitmapDrawable(
                wctx.getResources(), mus.art)));
        roundCorners(v, radius);
        v.setForeground(new ColorDrawable(0x88000000));
    }

    private void setArt(ImageView v) {
        if (mus.art != null) v.setImageBitmap(mus.art);
        else v.setImageDrawable(mus.appIcon);
        shownArt = mus.art != null ? mus.art : mus.appIcon;
    }

    private void roundCorners(View v, float radius) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        v.setClipToOutline(true);
    }

    private void buildMusicPill(boolean animate) {
        if (mus == null) return;
        main.removeCallbacks(collapseResTask);
        boolean wasExpanded = expanded;
        expanded = false;
        Rect cut = topCutout();
        int pillH = dp(heightDp);
        int iconSize = pillH - dp(8);
        int gap = camGap(cut);
        int side = clamp(dp(140), iconSize, Math.max(iconSize, maxSide(gap)));

        LinearLayout row = pillRow(pillH);
        FrameLayout artBox = new FrameLayout(wctx);
        musArt = new ImageView(wctx);
        musArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        roundCorners(musArt, dp(6));
        setArt(musArt);
        artBox.addView(musArt, new FrameLayout.LayoutParams(iconSize, iconSize,
                Gravity.START | Gravity.CENTER_VERTICAL));
        row.addView(artBox, new LinearLayout.LayoutParams(side, pillH));
        row.addView(new View(wctx), new LinearLayout.LayoutParams(gap, 1));

        musText = new SmoothText(wctx, 12.5f, lyricSpeedDp);
        musText.setText(musicLine());
        musText.setColor(mus.playing ? Color.WHITE : 0xFF9A9A9A);
        row.addView(musText, new LinearLayout.LayoutParams(side, pillH));

        row.setOnClickListener(v -> expandMusic());
        row.setOnLongClickListener(v -> {
            openMusic();
            return true;
        });
        if (mus.coverPillBg) applyCoverBg(row, pillH / 2f);
        musRing = null;
        if (mus.ring) {
            musRing = new RingDrawable(dp(2), Color.WHITE);
            musRing.setProgress(progressOf(mus));
            if (mus.coverPillBg && mus.art != null) {
                row.setForeground(new android.graphics.drawable.LayerDrawable(new Drawable[]{
                        new ColorDrawable(0x88000000), musRing}));
            } else {
                row.setForeground(musRing);
            }
        }
        shownCover = mus.art;
        placePill(cut, pillH);
        attachOrUpdate(row, animate || wasExpanded, true);
    }

    private RingDrawable musRing;
    private Bitmap shownCover;

    private static float progressOf(Music m) {
        return m.duration > 0 ? Math.min(1f, m.position / (float) m.duration) : 0f;
    }

    private void updateMusicPill() {
        if (musText == null || musArt == null) {
            buildMusicPill(false);
            return;
        }
        musText.setText(musicLine()); // 바뀐 줄이면 부드럽게 전환
        musText.setColor(mus.playing ? Color.WHITE : 0xFF9A9A9A);
        if (musRing != null) musRing.setProgress(progressOf(mus));
        if (mus.coverPillBg && mus.art != shownCover) {
            buildMusicPill(false);
            return;
        }
        Object art = mus.art != null ? mus.art : mus.appIcon;
        if (art != shownArt) setArt(musArt);
    }

    private ImageView ctlButton(int res, Runnable action) {
        ImageView b = new ImageView(wctx);
        b.setImageResource(res);
        b.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);
        b.setPadding(dp(6), dp(6), dp(6), dp(6));
        b.setOnClickListener(v -> {
            try {
                action.run();
            } catch (Throwable ignored) {
            }
            main.removeCallbacks(collapseResTask);
            main.postDelayed(collapseResTask, 10_000);
        });
        return b;
    }

    private void expandMusic() {
        if (mus == null) return;
        expanded = true;
        int[] g = cardGeometry();
        LinearLayout card = cardBase(g[1]);

        LinearLayout header = new LinearLayout(wctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ImageView art = new ImageView(wctx);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);
        roundCorners(art, mus.circleCover ? dp(28) : dp(10));
        setArt(art);
        if (mus.coverCardBg) applyCoverBg(card, dp(28));
        header.addView(art, new LinearLayout.LayoutParams(dp(56), dp(56)));
        LinearLayout titles = new LinearLayout(wctx);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(dp(14), 0, 0, 0);
        cmTitle = text(mus.title, 16f, Color.WHITE, true, 1);
        cmArtist = text(mus.artist, 13f, 0xFFAAAAAA, false, 1);
        titles.addView(cmTitle);
        titles.addView(cmArtist);
        header.addView(titles, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.setOnClickListener(v -> openMusic());
        card.addView(header);

        cmLine = text(mus.lyricOnCard && mus.hasLyric ? mus.line : "", 15f, Color.WHITE, false, 2);
        cmLine.setPadding(0, dp(12), 0, 0);
        cmTrans = text(mus.translation, 13f, 0xFFAAAAAA, false, 2);
        card.addView(cmLine);
        card.addView(cmTrans);
        boolean showLyric = mus.lyricOnCard && mus.hasLyric;
        cmLine.setVisibility(showLyric ? View.VISIBLE : View.GONE);
        cmTrans.setVisibility(!showLyric || TextUtils.isEmpty(mus.translation) ? View.GONE : View.VISIBLE);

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

    private void updateMusicCard() {
        if (cmTitle == null || mus == null) return;
        cmTitle.setText(mus.title);
        cmArtist.setText(mus.artist);
        boolean showLyric = mus.lyricOnCard && mus.hasLyric;
        cmLine.setText(showLyric ? mus.line : "");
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
        try {
            Bundle opts = null;
            if (Build.VERSION.SDK_INT >= 34) {
                ActivityOptions o = ActivityOptions.makeBasic();
                o.setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
                opts = o.toBundle();
            }
            mus.open.send(base, 0, null, null, null, null, opts);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "음악 앱 열기 실패: " + t);
        }
    }

    // ---------- 배경 (이미지 / GIF) ----------

    private Drawable bgInner;
    private boolean bgOn;
    private long bgVer = -1, bgLoading = -1, bgFailedVer = -1, bgFailedAt;
    private int bgDim = 30;

    /** 매 갱신마다 불러도 됨: 버전이 바뀔 때만 다시 읽는다 */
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
        long now = android.os.SystemClock.elapsedRealtime();
        if (ver == bgFailedVer && now - bgFailedAt < 10_000) return; // 실패 후 10초마다 재시도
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
                    bgFailedAt = android.os.SystemClock.elapsedRealtime();
                });
            }
        }, "NotiIsland-bg").start();
    }

    private void applyBg(View v, float radius) {
        if (bgOn && bgInner != null) {
            v.setBackground(new CropDrawable(bgInner));
            roundCorners(v, radius);
            v.setForeground(new ColorDrawable(Color.argb(bgDim * 255 / 100, 0, 0, 0)));
        } else {
            v.setBackground(roundRect(radius));
            v.setForeground(null);
        }
    }

    /** 상시/음악 알약이 떠 있으면 새 배경으로 다시 그림 */
    private void rebuildPersistent() {
        if (!attached || expanded) return;
        if (mode == MODE_RES) buildResidentPill(false);
        else if (mode == MODE_MUSIC) buildMusicPill(false);
    }

    // ---------- 공통 부품 ----------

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

    private void open() {
        Item it = cur;
        hide();
        if (it == null) return;
        if (listener != null) listener.onOpened(it);
        if (it.intent == null) return;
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
