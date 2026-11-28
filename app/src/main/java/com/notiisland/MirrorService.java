package com.notiisland;

import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * A 방식: 선택한 앱의 알림을 Android 16 「실시간 알림(Live Updates)」 형식으로 다시 올린다.
 * ColorOS / OxygenOS 16 이상은 이런 알림을 카메라 주변 실시간 알림(유동 섬)으로 보여 준다.
 */
public class MirrorService extends NotificationListenerService {

    static final String CHANNEL = "live_mirror";
    /** Notification.EXTRA_REQUEST_PROMOTED_ONGOING (API 36) */
    private static final String EXTRA_PROMOTED = "android.requestPromotedOngoing";
    /** Notification.EXTRA_SHORT_CRITICAL_TEXT (API 36) — 캡슐에 들어가는 짧은 글자 */
    private static final String EXTRA_SHORT_TEXT = "android.shortCriticalText";

    private final Handler main = new Handler(Looper.getMainLooper());
    /** 원본 알림 키 → 미러 알림 ID */
    private final Map<String, Integer> mirrors = new HashMap<>();
    private final Map<String, String> lastContent = new HashMap<>();
    private NotificationManager nm;

    @Override
    public void onCreate() {
        super.onCreate();
        nm = getSystemService(NotificationManager.class);
        NotificationChannel ch = new NotificationChannel(CHANNEL, "실시간 알림 미러",
                NotificationManager.IMPORTANCE_DEFAULT);
        ch.setSound(null, null);
        ch.enableVibration(false);
        ch.setShowBadge(false);
        ch.setDescription("선택한 앱의 알림을 실시간 알림으로 다시 표시합니다 (소리 없음)");
        nm.createNotificationChannel(ch);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            handle(sbn);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn) {
        if (getPackageName().equals(sbn.getPackageName())
                && CHANNEL.equals(sbn.getNotification().getChannelId())) return;
        lastContent.remove(sbn.getKey());
        Integer id = mirrors.remove(sbn.getKey());
        if (id != null) nm.cancel(id);
    }

    private void handle(StatusBarNotification sbn) {
        Notification n = sbn.getNotification();
        // 자기가 올린 미러 알림은 무시
        if (getPackageName().equals(sbn.getPackageName()) && CHANNEL.equals(n.getChannelId())) return;

        SharedPreferences sp = Prefs.get(this);
        if (!sp.getBoolean("enabled", true) || !sp.getBoolean("noti_enabled", true)) return;
        if (!Prefs.MODE_LIVE.equals(sp.getString("mode", Prefs.MODE_DRAW))) return;
        Set<String> apps = sp.getStringSet("apps", null);
        if (apps == null || !apps.contains(sbn.getPackageName())) return;

        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        boolean ongoing = (n.flags & (Notification.FLAG_ONGOING_EVENT
                | Notification.FLAG_FOREGROUND_SERVICE)) != 0;
        Set<String> ongoingApps = sp.getStringSet("apps_ongoing", null);
        if (ongoing && (ongoingApps == null || !ongoingApps.contains(sbn.getPackageName()))) return;

        Bundle ex = n.extras;
        CharSequence title = ex.getCharSequence(Notification.EXTRA_TITLE);
        CharSequence text = ex.getCharSequence(Notification.EXTRA_TEXT);
        CharSequence big = ex.getCharSequence(Notification.EXTRA_BIG_TEXT);
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;

        String content = title + "\u0000" + text;
        if (content.equals(lastContent.get(sbn.getKey()))) return;
        lastContent.put(sbn.getKey(), content);
        if (lastContent.size() > 300) lastContent.clear();

        KeyguardManager km = getSystemService(KeyguardManager.class);
        if (km != null && km.isKeyguardLocked() && !sp.getBoolean("on_lock", false)) return;

        CharSequence label = appLabel(sbn.getPackageName());
        CharSequence shownTitle = !TextUtils.isEmpty(title) ? title : label;

        Bundle extras = new Bundle();
        extras.putBoolean(EXTRA_PROMOTED, true);
        extras.putCharSequence(EXTRA_SHORT_TEXT, shorten(shownTitle, 12));

        Notification.Builder b = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(smallIcon(n))
                .setContentTitle(shownTitle)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle()
                        .bigText(!TextUtils.isEmpty(big) ? big : text))
                .setSubText(label)
                .setOngoing(true)            // 실시간 알림 조건
                .setOnlyAlertOnce(true)
                .setShowWhen(true)
                .setWhen(sbn.getPostTime())
                .setTimeoutAfter(Math.max(5, sp.getInt("duration", 5)) * 1000L)
                .addExtras(extras);
        Bitmap large = appIconBitmap(sbn.getPackageName());
        if (large != null) b.setLargeIcon(large);
        if (n.contentIntent != null) b.setContentIntent(n.contentIntent);

        int id = mirrors.containsKey(sbn.getKey())
                ? mirrors.get(sbn.getKey())
                : (sbn.getKey().hashCode() & 0x3fffffff) | 1;
        mirrors.put(sbn.getKey(), id);
        nm.notify(id, b.build());

        // 시간이 지나면 정리 (setTimeoutAfter 보조)
        final String key = sbn.getKey();
        main.postDelayed(() -> {
            Integer cur = mirrors.get(key);
            if (cur != null && cur == id) mirrors.remove(key);
        }, Math.max(5, sp.getInt("duration", 5)) * 1000L + 500);
    }

    private static CharSequence shorten(CharSequence s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.subSequence(0, max) + "…";
    }

    private CharSequence appLabel(String pkg) {
        try {
            PackageManager pm = getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai);
        } catch (Throwable t) {
            return pkg;
        }
    }

    private Icon smallIcon(Notification n) {
        try {
            Icon src = n.getSmallIcon();
            if (src != null) {
                Drawable d = src.loadDrawable(this);
                Bitmap bm = toBitmap(d, 96);
                if (bm != null) return Icon.createWithBitmap(bm);
            }
        } catch (Throwable ignored) {
        }
        return Icon.createWithResource(this, android.R.drawable.ic_dialog_info);
    }

    private Bitmap appIconBitmap(String pkg) {
        try {
            return toBitmap(getPackageManager().getApplicationIcon(pkg), 144);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Bitmap toBitmap(Drawable d, int size) {
        if (d == null) return null;
        Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        d.setBounds(0, 0, size, size);
        d.draw(c);
        return bm;
    }
}
