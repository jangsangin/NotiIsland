package com.notiisland;

import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.TrafficStats;
import android.os.BatteryManager;
import android.os.Handler;
import android.os.PowerManager;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/**
 * 상시 아일랜드: 화면이 켜져 있는 동안 1초마다 정보를 모아 아일랜드에 넘긴다.
 * 시간·날짜·배터리·충전·네트워크 속도는 모두 공개 Android API로 읽는다.
 */
final class ResidentTicker {

    static final String[] ITEMS = {"time", "date", "battery", "net", "none"};

    private static final int GREEN = 0xFF34C759, RED = 0xFFFF453A;

    private final Context ctx;
    private final Handler main;
    private final XSharedPreferences prefs;
    private final Island island;
    private final MusicWatcher music;
    private boolean fast;

    private boolean screenOn = true;
    private int level = -1, temp10 = 0, plugged = 0, status = 0;
    private long lastRx = -1, lastTx = -1, lastTs;
    private long rxSpeed, txSpeed;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                update();
            } catch (Throwable t) {
                XposedBridge.log(HookEntry.TAG + "상시 갱신 오류: " + t);
            }
            if (screenOn) main.postDelayed(this, fast ? 250 : 1000);
        }
    };

    ResidentTicker(Context ctx, Handler main, XSharedPreferences prefs, Island island,
                   MusicWatcher music) {
        this.ctx = ctx;
        this.main = main;
        this.prefs = prefs;
        this.island = island;
        this.music = music;
    }

    void start() {
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (Intent.ACTION_BATTERY_CHANGED.equals(a)) {
                    readBattery(i);
                } else if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                    screenOn = false;
                    main.removeCallbacks(tick);
                    island.hideResident();
                    island.hideMusic();
                } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                    if (!screenOn) {
                        screenOn = true;
                        lastRx = -1;
                        main.removeCallbacks(tick);
                        main.post(tick);
                    }
                } else {
                    refreshNow();
                }
            }
        }, f, null, main, Context.RECEIVER_EXPORTED);

        if (music != null) music.start(this::refreshNow);

        PowerManager pm = ctx.getSystemService(PowerManager.class);
        screenOn = pm == null || pm.isInteractive();
        if (screenOn) main.post(tick);
    }

    /** 알림 표시가 끝났을 때 등, 바로 다시 그리기 */
    void refreshNow() {
        main.removeCallbacks(tick);
        if (screenOn) main.post(tick);
    }

    private void readBattery(Intent i) {
        int lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (lv >= 0 && sc > 0) level = Math.round(lv * 100f / sc);
        temp10 = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
    }

    private boolean charging() {
        return plugged != 0;
    }

    private void sampleNet() {
        long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes();
        long now = System.currentTimeMillis();
        if (lastRx >= 0 && rx >= lastRx && tx >= lastTx && now > lastTs) {
            float sec = (now - lastTs) / 1000f;
            rxSpeed = (long) ((rx - lastRx) / sec);
            txSpeed = (long) ((tx - lastTx) / sec);
        }
        lastRx = rx;
        lastTx = tx;
        lastTs = now;
    }

    private static String speed(long bps) {
        if (bps < 1024) return bps + " B/s";
        if (bps < 1024 * 1024) return (bps / 1024) + " KB/s";
        return String.format(Locale.US, "%.1f MB/s", bps / 1048576f);
    }

    private void update() {
        try {
            if (prefs.hasFileChanged()) prefs.reload();
        } catch (Throwable ignored) {
        }
        // 공통 조건: 모듈 켜짐, B 방식, 세로 화면, 잠금 화면 허용
        boolean base = prefs.getBoolean("enabled", true)
                && !"a".equals(prefs.getString("mode", "b"))
                && ctx.getResources().getConfiguration().orientation
                != Configuration.ORIENTATION_LANDSCAPE;
        if (base) {
            KeyguardManager km = ctx.getSystemService(KeyguardManager.class);
            if (km != null && km.isKeyguardLocked() && !prefs.getBoolean("on_lock", false)) base = false;
        }
        island.setGeometry(prefs.getInt("x_offset", 0), prefs.getInt("y_offset", 0),
                prefs.getInt("height", 32));
        island.setBackgroundSpec(prefs.getBoolean("bg_enabled", false),
                prefs.getLong("bg_ver", 0), prefs.getInt("bg_dim", 30));
        island.setLyricSpeed(prefs.getInt("lyric_speed", 40));

        // 1순위(알림 다음): 음악
        Island.Music m = null;
        if (base && music != null && prefs.getBoolean("music_enabled", false)) {
            m = music.snapshot(prefs.getBoolean("lyric_enabled", true),
                    prefs.getBoolean("lyric_translation", false));
        }
        fast = m != null;
        if (m != null) {
            island.showMusic(m);
            return;
        }

        // 2순위: 상시 정보
        boolean want = base && prefs.getBoolean("res_enabled", false);
        if (want && prefs.getBoolean("res_charging_only", false) && !charging()) want = false;
        if (!want) {
            island.hideMusic();
            island.hideResident();
            return;
        }

        sampleNet();
        Date now = new Date();
        boolean h24 = DateFormat.is24HourFormat(ctx);
        String time = new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", Locale.KOREAN).format(now);
        String date = new SimpleDateFormat("M월 d일 (E)", Locale.KOREAN).format(now);

        Island.Resident r = new Island.Resident();
        String leftKey = prefs.getString("res_left", "time");
        String rightKey = prefs.getString("res_right", "battery");
        r.left = item(leftKey, time, date);
        r.right = item(rightKey, time, date);
        r.leftColor = color(leftKey);
        r.rightColor = color(rightKey);

        r.time = new SimpleDateFormat(h24 ? "HH:mm:ss" : "a h:mm:ss", Locale.KOREAN).format(now);
        r.date = new SimpleDateFormat("yyyy년 M월 d일 EEEE", Locale.KOREAN).format(now);
        StringBuilder b = new StringBuilder("배터리 ");
        b.append(level >= 0 ? level + "%" : "—");
        if (charging()) {
            b.append(status == BatteryManager.BATTERY_STATUS_FULL ? " · 완충" : " · 충전 중");
        }
        if (temp10 != 0) b.append(String.format(Locale.US, " · %.1f℃", temp10 / 10f));
        r.battery = b;
        r.network = "네트워크 ↓ " + speed(rxSpeed) + "  ↑ " + speed(txSpeed);

        island.showResident(r); // 알림이 떠 있는 동안에는 내용만 기억했다가 끝나면 표시
    }

    private CharSequence item(String key, String time, String date) {
        switch (key) {
            case "time":
                return time;
            case "date":
                return date;
            case "battery":
                if (level < 0) return "";
                return (charging() ? "⚡" : "") + level + "%";
            case "net":
                return "↓" + speed(rxSpeed);
            default:
                return "";
        }
    }

    private int color(String key) {
        if (!"battery".equals(key) || level < 0) return Color.WHITE;
        if (charging()) return GREEN;
        if (level <= 20) return RED;
        return Color.WHITE;
    }
}
