package com.notiisland;

import android.app.KeyguardManager;
import android.app.Notification;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Telephony;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/** 시스템 UI 프로세스 안에서 알림을 거르고 아일랜드에 넘긴다. */
final class IslandController {
    static final String MODULE_PKG = "com.notiisland";

    private static Context app;
    private static Handler main;
    private static XSharedPreferences prefs;
    private static Island island;
    private static ResidentTicker resident;
    private static String lastId;
    /** 시스템 UI의 알림 리스너 (알림 지우기에 사용) */
    static volatile NotificationListenerService listenerService;
    /** 같은 알림 키의 마지막 내용 — 내용이 그대로인 업데이트는 다시 띄우지 않음 */
    private static final Map<String, String> lastContent = new HashMap<>();

    private IslandController() {}

    static void init(Context c) {
        if (app != null) return;
        Context ac = c.getApplicationContext();
        app = ac != null ? ac : c;
        main = new Handler(Looper.getMainLooper());
        prefs = new XSharedPreferences(MODULE_PKG, "settings");
        island = new Island(app, main, new Island.Listener() {
            @Override
            public void onIdle() {
                if (resident != null) resident.refreshNow();
            }

            @Override
            public void onOpened(Island.Item item) {
                if (prefs.getBoolean("clear_after_open", false)) cancel(item.key);
            }

            @Override
            public void onOtpCopied(Island.Item item) {
                if (prefs.getBoolean("otp_mark_read", false)) markRead(item);
                if (prefs.getBoolean("otp_clear", false)) cancel(item.key);
            }

            @Override
            public void onTouched() {
                if (resident != null) resident.touched();
            }

            @Override
            public void onSwipeSwitch() {
                if (resident != null) resident.swipeSwitch();
            }

            @Override
            public void onShown(boolean shown) {
                applyStatusBar(shown);
            }
        });
        resident = new ResidentTicker(app, main, prefs, island, new MusicWatcher(app, main));
        try {
            resident.start();
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "상시 아일랜드 시작 실패: " + t);
        }
        XposedBridge.log(HookEntry.TAG + "초기화 완료, 설정 파일 읽기 가능: " + prefs.getFile().canRead());
    }

    static void onPosted(final StatusBarNotification sbn) {
        if (main == null) return;
        main.post(() -> handlePosted(sbn));
    }

    static void onRemoved(final StatusBarNotification sbn) {
        if (main == null) return;
        main.post(() -> {
            lastContent.remove(sbn.getKey());
            island.onRemoved(sbn.getKey());
        });
    }

    private static void reloadPrefs() {
        try {
            if (prefs.hasFileChanged()) prefs.reload();
        } catch (Throwable ignored) {
        }
    }

    private static Set<String> set(String key) {
        Set<String> s = prefs.getStringSet(key, Collections.emptySet());
        return s != null ? s : Collections.emptySet();
    }

    private static boolean isOtpApp(String pkg) {
        Set<String> otpApps = set("apps_otp");
        if (!otpApps.isEmpty()) return otpApps.contains(pkg);
        try {
            return pkg.equals(Telephony.Sms.getDefaultSmsPackage(app));
        } catch (Throwable t) {
            return false;
        }
    }

    private static String findOtp(StatusBarNotification sbn) {
        if (!prefs.getBoolean("otp_enabled", false) || !isOtpApp(sbn.getPackageName())) return null;
        Bundle ex = sbn.getNotification().extras;
        return Otp.find(ex.getCharSequence(Notification.EXTRA_TITLE),
                ex.getCharSequence(Notification.EXTRA_TEXT),
                ex.getCharSequence(Notification.EXTRA_BIG_TEXT));
    }

    /** 시스템 배너 차단: 이 알림을 아일랜드가 맡는다면 true */
    static boolean shouldBlockBanner(StatusBarNotification sbn) {
        try {
            if (prefs == null || sbn == null) return false;
            reloadPrefs();
            if (!prefs.getBoolean("enabled", true) || !prefs.getBoolean("block_banner", false)) return false;
            if ("a".equals(prefs.getString("mode", "b"))) return false;
            if (findOtp(sbn) != null) return true;
            return prefs.getBoolean("noti_enabled", true) && set("apps").contains(sbn.getPackageName());
        } catch (Throwable t) {
            return false;
        }
    }

    private static void handlePosted(StatusBarNotification sbn) {
        try {
            reloadPrefs();
            if (!prefs.getBoolean("enabled", true)) return;
            // A 방식(ColorOS 실시간 알림)일 때는 모듈 앱이 처리하므로 여기서는 그리지 않음
            if ("a".equals(prefs.getString("mode", "b"))) return;

            String pkg = sbn.getPackageName();
            Notification n = sbn.getNotification();
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;

            String otp = findOtp(sbn);
            if (otp == null) {
                if (!prefs.getBoolean("noti_enabled", true)) return;
                if (!set("apps").contains(pkg)) return;
                boolean ongoing = (n.flags & (Notification.FLAG_ONGOING_EVENT
                        | Notification.FLAG_FOREGROUND_SERVICE)) != 0;
                if (ongoing && !set("apps_ongoing").contains(pkg)) return;
            }

            // 같은 이벤트가 여러 리스너로 두 번 들어오는 경우 방지
            String id = sbn.getKey() + "|" + sbn.getPostTime();
            if (id.equals(lastId)) return;
            lastId = id;

            Bundle ex = n.extras;
            CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence text = ex.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
            if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;

            String content = String.valueOf(title) + "\u0000" + text;
            boolean first = !lastContent.containsKey(sbn.getKey());
            if (content.equals(lastContent.get(sbn.getKey()))) return;
            lastContent.put(sbn.getKey(), content);
            if (lastContent.size() > 300) lastContent.clear();

            KeyguardManager km = app.getSystemService(KeyguardManager.class);
            if (km != null && km.isKeyguardLocked() && !prefs.getBoolean("on_lock", false)) return;
            if (isDozing() && !prefs.getBoolean("on_aod", false)) return;
            if (prefs.getBoolean("hide_source_fg", true) && pkg.equals(foreground())) return;
            if (!prefs.getBoolean("show_landscape", false)
                    && app.getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE) return;

            Island.Item item = new Island.Item(
                    sbn.getKey(), pkg, title, text,
                    !TextUtils.isEmpty(big) ? big : text,
                    n.contentIntent, loadIcon(pkg, n), loadLabel(pkg));
            item.otpCode = otp;
            item.actions = n.actions;
            item.noHide = !prefs.getBoolean("noti_hide_after", true) || set("apps_nohide").contains(pkg);
            item.autoExpand = otp == null && first && set("apps_autoexpand").contains(pkg);
            applyLook(prefs, island);
            applyRules(prefs, island);
            updateSuppression();
            island.show(item, prefs.getInt("duration", 5), prefs.getInt("card_timeout", 5));
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "알림 처리 오류: " + t);
        }
    }

    /** 외관/레이아웃 설정과 배경 이미지를 아일랜드에 반영 */
    static void applyLook(XSharedPreferences p, Island isl) {
        Look look = Look.from(p);
        isl.setLook(look);
        boolean needImage = "image".equals(look.pillBg) || "image".equals(look.cardBg);
        isl.setBackgroundSpec(needImage, p.getLong("bg_ver", 0), p.getInt("bg_dim", 30));
    }

    /** 표시 규칙 중 아일랜드 안에서 쓰는 값 */
    static void applyRules(XSharedPreferences p, Island isl) {
        Island.Rules r = new Island.Rules();
        r.landNoExpand = p.getBoolean("land_no_expand", false);
        r.cardSource = p.getBoolean("card_source", false);
        r.swipePopup = p.getBoolean("card_swipe_popup", true);
        r.longPressOpen = p.getBoolean("long_press_open", false);
        r.swipeSwitch = p.getBoolean("swipe_switch", false);
        r.subShow = p.getString("sub_show", "all");
        isl.setRules(r);
        isl.setCardTimeout(p.getInt("card_timeout", 5));
    }

    // ---------------------------------------------------------------- 화면 상태

    static boolean isDozing() {
        try {
            android.os.PowerManager pm = app.getSystemService(android.os.PowerManager.class);
            return pm != null && !pm.isInteractive();
        } catch (Throwable t) {
            return false;
        }
    }

    private static String fgPkg;
    private static long fgAt;

    /** 맨 앞에 열린 앱 (0.5초 캐시) */
    @SuppressWarnings("deprecation")
    static String foreground() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - fgAt < 500) return fgPkg;
        fgAt = now;
        try {
            android.app.ActivityManager am = app.getSystemService(android.app.ActivityManager.class);
            java.util.List<android.app.ActivityManager.RunningTaskInfo> t = am.getRunningTasks(1);
            fgPkg = t != null && !t.isEmpty() && t.get(0).topActivity != null
                    ? t.get(0).topActivity.getPackageName() : null;
        } catch (Throwable e) {
            fgPkg = null;
        }
        return fgPkg;
    }

    private static volatile boolean shadeOpen;

    /** 알림 센터/제어 센터 펼침 정도 (시스템 UI 후킹에서 호출) */
    static void onShadeFraction(float f) {
        boolean open = f > 0.02f;
        if (open == shadeOpen || main == null) return;
        shadeOpen = open;
        main.post(IslandController::updateSuppression);
    }

    /** 알림 센터 열림 / 게임 모드 / 가로 화면 상태 표시줄 숨김 → 아일랜드 감추기 */
    static void updateSuppression() {
        if (island == null || prefs == null) return;
        try {
            boolean locked = false;
            KeyguardManager km = app.getSystemService(KeyguardManager.class);
            if (km != null) locked = km.isKeyguardLocked();
            boolean s = shadeOpen && !locked && prefs.getBoolean("hide_on_shade", true);
            if (!s && prefs.getBoolean("game_mode", false)) {
                String fg = foreground();
                s = fg != null && set("apps_game").contains(fg);
            }
            boolean land = app.getResources().getConfiguration().orientation
                    == Configuration.ORIENTATION_LANDSCAPE;
            if (!s && land && prefs.getBoolean("land_follow_sb", false)
                    && !prefs.getBoolean("land_show_hidden", true)) {
                android.view.WindowInsets wi = island.rootInsets();
                if (wi == null && sbRoot != null) wi = sbRoot.getRootWindowInsets();
                if (wi != null && !wi.isVisible(android.view.WindowInsets.Type.statusBars())) s = true;
            }
            island.setSuppressed(s);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "숨김 판단 오류: " + t);
        }
    }

    // ---------------------------------------------------------------- 상태 표시줄

    /** 시스템 UI 상태 표시줄 뷰 (PhoneStatusBarView 후킹에서 저장) */
    static volatile android.view.View sbRoot;
    private static final java.util.Set<android.view.View> sbHidden =
            Collections.newSetFromMap(new java.util.WeakHashMap<>());

    static void onStatusBarView(android.view.View v) {
        sbRoot = v;
        XposedBridge.log(HookEntry.TAG + "상태 표시줄 뷰 확보: " + v.getClass().getName());
    }

    static void applyStatusBar(boolean islandShown) {
        android.view.View root = sbRoot;
        if (root == null || prefs == null) return;
        try {
            sbItem(root, new String[]{"notification_icon_area", "notificationIcons", "notification_icon_area_inner"},
                    islandShown && prefs.getBoolean("sb_hide_noti", false));
            sbItem(root, new String[]{"clock", "left_clock"},
                    islandShown && prefs.getBoolean("sb_hide_clock", false));
            sbItem(root, new String[]{"system_icon_area", "status_bar_end_side_content", "system_icons"},
                    islandShown && prefs.getBoolean("sb_hide_right", false));
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "상태 표시줄 항목 숨기기 오류: " + t);
        }
    }

    private static void sbItem(android.view.View root, String[] names, boolean hide) {
        android.content.res.Resources r = root.getResources();
        for (String n : names) {
            int id = r.getIdentifier(n, "id", "com.android.systemui");
            if (id == 0) continue;
            android.view.View v = root.findViewById(id);
            if (v == null) continue;
            if (hide) {
                if (v.getAlpha() != 0f) v.setAlpha(0f);
                sbHidden.add(v);
            } else if (sbHidden.remove(v)) {
                v.setAlpha(1f);
            }
            return;
        }
    }

    /** 카메라 중심 왼쪽/오른쪽에서 가장 가까운 상태 표시줄 아이콘 경계. 없으면 -1 */
    static int[] statusBarBounds() {
        android.view.View root = sbRoot;
        int[] out = {-1, -1};
        if (root == null || !root.isAttachedToWindow()) return out;
        int w = app.getResources().getDisplayMetrics().widthPixels;
        int cx = w / 2;
        try {
            android.view.DisplayCutout dc = root.getDisplay() != null ? root.getDisplay().getCutout() : null;
            if (dc != null && dc.getBoundingRectTop() != null && !dc.getBoundingRectTop().isEmpty()) {
                cx = dc.getBoundingRectTop().centerX();
            }
        } catch (Throwable ignored) {
        }
        int[] lr = {-1, Integer.MAX_VALUE};
        walk(root, 1f, cx, w, lr, new int[2]);
        out[0] = lr[0];
        out[1] = lr[1] == Integer.MAX_VALUE ? -1 : lr[1];
        return out;
    }

    private static void walk(android.view.View v, float alpha, int cx, int screenW, int[] lr, int[] loc) {
        if (v.getVisibility() != android.view.View.VISIBLE) return;
        float a = alpha * v.getAlpha();
        if (a < 0.05f) return;
        if (v instanceof android.view.ViewGroup && ((android.view.ViewGroup) v).getChildCount() > 0) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), a, cx, screenW, lr, loc);
            return;
        }
        int vw = v.getWidth();
        if (vw <= 0 || v.getHeight() <= 0 || vw > screenW * 0.4f) return;
        if (!(v instanceof android.widget.TextView || v instanceof android.widget.ImageView
                || v.getBackground() != null)) return;
        if (v instanceof android.widget.TextView && TextUtils.isEmpty(((android.widget.TextView) v).getText())) return;
        v.getLocationOnScreen(loc);
        int l = loc[0], r = l + vw;
        if (r <= cx) lr[0] = Math.max(lr[0], r);
        else if (l >= cx) lr[1] = Math.min(lr[1], l);
    }

    // ---------------------------------------------------------------- 얼굴 인식

    private static long faceAt;
    private static int faceLast = -2;

    /** state: 0 인식 중, 1 성공, 2 실패, -1 취소 (얼굴 인식 후킹에서 호출) */
    static void onFace(int state) {
        if (main == null) return;
        main.post(() -> {
            try {
                reloadPrefs();
                if (!prefs.getBoolean("enabled", true) || !prefs.getBoolean("face_enabled", false)) return;
                if ("a".equals(prefs.getString("mode", "b"))) return;
                long now = android.os.SystemClock.elapsedRealtime();
                if (state == faceLast && now - faceAt < 400) return; // 여러 경로에서 같은 이벤트
                faceLast = state;
                faceAt = now;
                if (state == 0) {
                    KeyguardManager km = app.getSystemService(KeyguardManager.class);
                    if (km == null || !km.isKeyguardLocked() || isDozing()) return;
                    if (!prefs.getBoolean("face_scan", true)) return;
                }
                if (state == 1 && !prefs.getBoolean("face_ok", true)) return;
                if (state == 2 && !prefs.getBoolean("face_fail", true)) return;
                Island.FaceSpec f = new Island.FaceSpec();
                f.text = prefs.getBoolean("face_text", true);
                f.shake = prefs.getBoolean("face_shake", true);
                f.holdMs = prefs.getInt("face_hold", 900);
                String c = prefs.getString("face_color", "green");
                f.okColor = "blue".equals(c) ? 0xFF0A84FF : "white".equals(c) ? 0xFFFFFFFF : 0xFF34C759;
                applyLook(prefs, island);
                applyRules(prefs, island);
                island.showFace(state, f);
            } catch (Throwable t) {
                XposedBridge.log(HookEntry.TAG + "얼굴 인식 처리 오류: " + t);
            }
        });
    }

    private static void cancel(String key) {
        NotificationListenerService s = listenerService;
        if (s == null || key == null) return;
        try {
            s.cancelNotification(key);
        } catch (Throwable t) {
            XposedBridge.log(HookEntry.TAG + "알림 지우기 실패: " + t);
        }
    }

    private static void markRead(Island.Item item) {
        if (item.actions == null) return;
        for (Notification.Action a : item.actions) {
            if (a != null && a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ
                    && a.actionIntent != null) {
                try {
                    a.actionIntent.send();
                } catch (Throwable t) {
                    XposedBridge.log(HookEntry.TAG + "읽음 표시 실패: " + t);
                }
                return;
            }
        }
    }

    private static Drawable loadIcon(String pkg, Notification n) {
        try {
            return app.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable ignored) {
        }
        try {
            Icon small = n.getSmallIcon();
            if (small != null) return small.loadDrawable(app);
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static CharSequence loadLabel(String pkg) {
        try {
            PackageManager pm = app.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai);
        } catch (Throwable t) {
            return pkg;
        }
    }
}
