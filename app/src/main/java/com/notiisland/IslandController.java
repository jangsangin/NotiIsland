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
            island.show(item, prefs.getInt("duration", 5), prefs.getInt("card_timeout", 8));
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
