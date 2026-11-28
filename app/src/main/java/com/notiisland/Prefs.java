package com.notiisland;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashSet;
import java.util.Set;

/** 모듈 앱 쪽 설정 저장소. LSPosed가 켜져 있으면 시스템 UI에서도 읽을 수 있게 저장된다. */
final class Prefs {
    static final String MODE_DRAW = "b";   // 직접 그리는 아일랜드
    static final String MODE_LIVE = "a";   // ColorOS 실시간 알림(Live Update)

    private static SharedPreferences cached;
    static boolean moduleActive;

    private Prefs() {}

    @SuppressWarnings({"deprecation", "WorldReadableFiles"})
    static synchronized SharedPreferences get(Context c) {
        if (cached != null) return cached;
        Context app = c.getApplicationContext() != null ? c.getApplicationContext() : c;
        try {
            cached = app.getSharedPreferences("settings", Context.MODE_WORLD_READABLE);
            moduleActive = true;
        } catch (SecurityException e) {
            cached = app.getSharedPreferences("settings", Context.MODE_PRIVATE);
            moduleActive = false;
        }
        return cached;
    }

    static Set<String> apps(Context c) {
        return apps(c, "apps");
    }

    static Set<String> apps(Context c, String key) {
        return new HashSet<>(get(c).getStringSet(key, new HashSet<>()));
    }

    static void setApp(Context c, String pkg, boolean on) {
        setApp(c, "apps", pkg, on);
    }

    static void setApp(Context c, String key, String pkg, boolean on) {
        Set<String> s = apps(c, key);
        if (on) s.add(pkg);
        else s.remove(pkg);
        get(c).edit().putStringSet(key, s).apply();
    }

    static String mode(Context c) {
        return get(c).getString("mode", MODE_DRAW);
    }
}
