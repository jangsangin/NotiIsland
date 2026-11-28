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
import android.provider.AlarmClock;
import android.provider.CalendarContract;
import android.text.format.DateFormat;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import de.robv.android.xposed.XSharedPreferences;
import de.robv.android.xposed.XposedBridge;

/**
 * 화면이 켜져 있는 동안 주기적으로 상태를 모아 아일랜드에 넘긴다.
 * 우선순위: (알림) > 음악 > 상시 충전 > 상시 스타
 */
final class ResidentTicker {

    private static final int GREEN = 0xFF34C759, RED = 0xFFFF453A;

    private final Context ctx;
    private final Handler main;
    private final XSharedPreferences prefs;
    private final Island island;
    private final MusicWatcher music;
    private final BatteryManager bm;

    private boolean screenOn = true;
    private long delayMs = 1000;
    private int level = -1, temp10 = 0, plugged = 0, status = 0, voltageMv = 0;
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
            if (running()) main.postDelayed(this, delayMs);
        }
    };

    ResidentTicker(Context ctx, Handler main, XSharedPreferences prefs, Island island,
                   MusicWatcher music) {
        this.ctx = ctx;
        this.main = main;
        this.prefs = prefs;
        this.island = island;
        this.music = music;
        this.bm = ctx.getSystemService(BatteryManager.class);
    }

    void start() {
        IntentFilter f = new IntentFilter();
        f.addAction(Intent.ACTION_SCREEN_ON);
        f.addAction(Intent.ACTION_SCREEN_OFF);
        f.addAction(Intent.ACTION_BATTERY_CHANGED);
        f.addAction(Intent.ACTION_USER_PRESENT);
        f.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        f.addAction(Intent.ACTION_POWER_CONNECTED);
        f.addAction(Intent.ACTION_POWER_DISCONNECTED);
        ctx.registerReceiver(new BroadcastReceiver() {
            @Override
            public void onReceive(Context c, Intent i) {
                String a = i.getAction();
                if (Intent.ACTION_BATTERY_CHANGED.equals(a)) {
                    readBattery(i);
                } else if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                    screenOn = false;
                    main.removeCallbacks(tick);
                    if (aodAllowed()) {
                        main.postDelayed(tick, 500);
                    } else {
                        island.hideResident();
                        island.hideMusic();
                    }
                } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                    if (!screenOn) {
                        screenOn = true;
                        lastRx = -1;
                        refreshNow();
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

    void refreshNow() {
        main.removeCallbacks(tick);
        if (running()) main.post(tick);
    }

    // ---------- AOD ----------

    private boolean aodAllowed() {
        try {
            if (prefs.hasFileChanged()) prefs.reload();
        } catch (Throwable ignored) {
        }
        return prefs.getBoolean("on_aod", false);
    }

    /** 화면이 AOD(저전력 표시) 상태인지 */
    private boolean displayDoze() {
        try {
            android.hardware.display.DisplayManager dm =
                    ctx.getSystemService(android.hardware.display.DisplayManager.class);
            int st = dm.getDisplay(android.view.Display.DEFAULT_DISPLAY).getState();
            return st == android.view.Display.STATE_DOZE || st == android.view.Display.STATE_DOZE_SUSPEND
                    || st == android.view.Display.STATE_ON_SUSPEND;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean running() {
        return screenOn || (prefs.getBoolean("on_aod", false) && displayDoze());
    }

    // ---------- 자동 숨김 / 내용 전환 ----------

    private long lastChangeAt = android.os.SystemClock.elapsedRealtime();
    private String lastContentKey = "";
    private boolean preferOther;

    void touched() {
        lastChangeAt = android.os.SystemClock.elapsedRealtime();
    }

    void swipeSwitch() {
        preferOther = !preferOther;
        touched();
        refreshNow();
    }

    /** 내용 종류(곡·충전 상태 등)가 바뀌면 자동 숨김 시계를 다시 시작 */
    private boolean idleHidden(String key, String pkg) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (!key.equals(lastContentKey)) {
            lastContentKey = key;
            lastChangeAt = now;
        }
        if (!prefs.getBoolean("idle_hide", false)) return false;
        if (pkg != null) {
            java.util.Set<String> ex = prefs.getStringSet("apps_idle_exclude", null);
            if (ex != null && ex.contains(pkg)) return false;
        }
        return now - lastChangeAt > 30_000;
    }

    // ---------- 수집 ----------

    private void readBattery(Intent i) {
        int lv = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (lv >= 0 && sc > 0) level = Math.round(lv * 100f / sc);
        temp10 = i.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0);
        plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        status = i.getIntExtra(BatteryManager.EXTRA_STATUS, 0);
        voltageMv = i.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0);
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

    /** 충전 전력(W). 기기마다 전류 단위가 달라 µA/mA를 추정해서 처리 */
    private float powerW() {
        if (bm == null || voltageMv <= 0) return 0f;
        long cur = Math.abs((long) bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW));
        if (cur == 0 || cur == Integer.MAX_VALUE) return 0f;
        float amps = cur < 20_000 ? cur / 1000f : cur / 1_000_000f;
        float w = amps * voltageMv / 1000f;
        if (prefs.getBoolean("chg_dual", false)) w *= 2f;
        return w;
    }

    private String eta() {
        if (bm == null || !charging()) return "";
        if (status == BatteryManager.BATTERY_STATUS_FULL || level >= 100) return "완충됨";
        long ms = bm.computeChargeTimeRemaining();
        if (ms <= 0) return "예상 시간 계산 중";
        long min = Math.max(1, ms / 60000);
        return min >= 60 ? "약 " + (min / 60) + "시간 " + (min % 60) + "분 후 완충" : "약 " + min + "분 후 완충";
    }

    private String chargeState() {
        if (!charging()) return "충전 안 함";
        if (status == BatteryManager.BATTERY_STATUS_FULL || level >= 100) return "완충";
        switch (plugged) {
            case BatteryManager.BATTERY_PLUGGED_WIRELESS:
                return "무선 충전 중";
            case BatteryManager.BATTERY_PLUGGED_USB:
                return "USB 충전 중";
            default:
                return "충전 중";
        }
    }

    private String text(String key, Date now) {
        boolean h24 = DateFormat.is24HourFormat(ctx);
        switch (key) {
            case "hm":
                return new SimpleDateFormat(h24 ? "HH:mm" : "h:mm", Locale.KOREAN).format(now);
            case "hms":
                return new SimpleDateFormat(h24 ? "HH:mm:ss" : "h:mm:ss", Locale.KOREAN).format(now);
            case "md":
                return new SimpleDateFormat("M월 d일", Locale.KOREAN).format(now);
            case "fulldate":
                return new SimpleDateFormat("yyyy년 M월 d일 EEEE", Locale.KOREAN).format(now);
            case "week":
                return new SimpleDateFormat("EEEE", Locale.KOREAN).format(now);
            case "battery":
                return level >= 0 ? level + "%" : "";
            case "chgstate":
                return chargeState();
            case "power": {
                float w = powerW();
                return w > 0 ? String.format(Locale.US, "%.1fW", w) : "";
            }
            case "eta":
                return eta();
            case "net":
                return "↓" + speed(rxSpeed);
            case "temp":
                return temp10 != 0 ? String.format(Locale.US, "%.1f℃", temp10 / 10f) : "";
            default:
                return "";
        }
    }

    private static String icon(String key) {
        switch (key) {
            case "clock": return "◷";
            case "calendar": return "▦";
            case "battery": return "▮";
            case "bolt": return "⚡";
            case "net": return "⇅";
            default: return "";
        }
    }

    private static String join(String a, String b) {
        if (a.isEmpty()) return b;
        if (b.isEmpty()) return a;
        return a + " " + b;
    }

    private int batteryColor() {
        if (charging()) return GREEN;
        if (level >= 0 && level <= 20) return RED;
        return Color.WHITE;
    }

    private void applyLook() {
        IslandController.applyLook(prefs, island);
    }

    // ---------- 갱신 ----------

    private void update() {
        try {
            if (prefs.hasFileChanged()) prefs.reload();
        } catch (Throwable ignored) {
        }
        boolean locked = false;
        KeyguardManager km = ctx.getSystemService(KeyguardManager.class);
        if (km != null) locked = km.isKeyguardLocked();
        boolean land = ctx.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        boolean dozing = !screenOn;
        if (dozing && !(prefs.getBoolean("on_aod", false) && displayDoze())) {
            island.hideMusic();
            island.hideResident();
            return;
        }

        boolean base = prefs.getBoolean("enabled", true)
                && !"a".equals(prefs.getString("mode", "b"))
                && (prefs.getBoolean("show_landscape", false) || !land)
                && (!locked || prefs.getBoolean("on_lock", false));
        applyLook();
        IslandController.applyRules(prefs, island);
        IslandController.updateSuppression();
        island.setLyricSpeed(40 * prefs.getInt("lyric_speed_pct", 100) / 100);
        if (prefs.getBoolean("avoid_sb_icons", true) && !land) {
            int[] lr = IslandController.statusBarBounds();
            island.setAvoid(lr[0], lr[1]);
        } else {
            island.setAvoid(-1, -1);
        }
        IslandController.applyStatusBar(island.isShownNow());
        String fg = prefs.getBoolean("hide_source_fg", true) ? IslandController.foreground() : null;

        // 1) 음악
        Island.Music m = null;
        if (base && music != null && prefs.getBoolean("music_enabled", false)) {
            boolean lyric = prefs.getBoolean("lyric_enabled", true) && prefs.getBoolean("src_superlyric", true);
            long linger = prefs.getBoolean("music_stay", false) ? prefs.getInt("music_linger", 60) * 1000L : 2000L;
            m = music.snapshot(lyric, prefs.getString("lyric_lang", "orig"), linger);
            if (m != null && m.pkg != null && m.pkg.equals(fg)) m = null; // 음악 앱을 열어 둔 상태
        }
        boolean otherAvailable = base && ((charging() && prefs.getBoolean("chg_enabled", false))
                || (prefs.getBoolean("res_enabled", false) && (!locked || prefs.getBoolean("res_lock", false))));
        if (m == null || !otherAvailable) preferOther = false;
        if (m != null && !preferOther) {
            if (idleHidden("m:" + m.title, m.pkg)) {
                delayMs = 1000;
                island.hideMusic();
                island.hideResident();
                return;
            }
            m.lyricOnPill = prefs.getBoolean("lyric_main", true);
            m.fallbackTitle = prefs.getBoolean("lyric_fallback", true);
            m.lyricOnCard = prefs.getBoolean("lyric_card", true);
            m.coverPillBg = prefs.getBoolean("cover_pill_bg", false);
            m.coverCardBg = prefs.getBoolean("cover_card_bg", false);
            m.circleCover = "circle".equals(prefs.getString("cover_shape", "round"));
            m.ring = prefs.getBoolean("music_ring", false);
            delayMs = dozing ? 1000 : 250;
            island.showMusic(m);
            return;
        }
        island.hideMusic(); // 음악 없음, 또는 좌우 밀기로 상시 내용 선택

        Date now = new Date();
        sampleNet();

        // 2) 상시 충전
        if (base && charging() && prefs.getBoolean("chg_enabled", false)) {
            if (idleHidden("c", null)) {
                delayMs = 1000;
                island.hideResident();
                return;
            }
            Island.Resident r = new Island.Resident();
            String lt = text(prefs.getString("chg_left", "chgstate"), now);
            String rt = text(prefs.getString("chg_right", "battery"), now);
            r.left = join(icon(prefs.getString("chg_left_icon", "bolt")), lt);
            r.right = join(rt, icon(prefs.getString("chg_right_icon", "battery")));
            r.leftColor = GREEN;
            r.rightColor = GREEN;
            r.time = chargeState();
            String desc = prefs.getString("chg_card_desc", "power_eta");
            if ("power_eta".equals(desc)) {
                r.date = join(text("power", now), eta());
            } else {
                r.date = text(desc, now);
            }
            r.battery = text(prefs.getString("chg_value", "battery"), now);
            r.network = "";
            r.progress = prefs.getBoolean("chg_progress", true) ? Math.max(0, level) : -1;
            r.expandable = prefs.getBoolean("chg_expand", true);
            delayMs = Math.max(dozing ? 5 : 1, prefs.getInt("chg_interval", 2)) * 1000L;
            island.showResident(r);
            return;
        }

        // 3) 상시 스타
        boolean want = base && prefs.getBoolean("res_enabled", false)
                && (!locked || prefs.getBoolean("res_lock", false));
        if (!want) {
            delayMs = 1000;
            island.hideMusic();
            island.hideResident();
            return;
        }
        if (idleHidden("s", null)) {
            delayMs = 1000;
            island.hideResident();
            return;
        }
        String lk = prefs.getString("res_left", "none"), rk = prefs.getString("res_right", "hm");
        Island.Resident r = new Island.Resident();
        r.left = join(icon(prefs.getString("res_left_icon", "clock")), text(lk, now));
        r.right = join(text(rk, now), icon(prefs.getString("res_right_icon", "none")));
        r.leftColor = "battery".equals(lk) ? batteryColor() : Color.WHITE;
        r.rightColor = "battery".equals(rk) ? batteryColor() : Color.WHITE;
        r.time = text(prefs.getString("res_card_title", "hm"), now);
        r.date = text(prefs.getString("res_card_desc", "fulldate"), now);
        r.battery = text(prefs.getString("res_card_body", "battery"), now);
        r.network = text(prefs.getString("res_card_value", "net"), now);
        r.expandable = prefs.getBoolean("res_expand", true);
        String tap = prefs.getString("res_tap", "card");
        if ("clock".equals(tap)) {
            r.tap = new Intent(AlarmClock.ACTION_SHOW_ALARMS);
        } else if ("calendar".equals(tap)) {
            r.tap = new Intent(Intent.ACTION_VIEW, CalendarContract.CONTENT_URI.buildUpon()
                    .appendPath("time").appendPath(String.valueOf(System.currentTimeMillis())).build());
        }
        delayMs = Math.max(dozing ? 5 : 1, prefs.getInt("res_interval", 1)) * 1000L;
        island.showResident(r);
    }
}
