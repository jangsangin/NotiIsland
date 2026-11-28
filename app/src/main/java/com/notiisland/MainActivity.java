package com.notiisland;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

/** 메인 설정 화면 (ColorOS 설정 스타일). */
public class MainActivity extends Activity {

    private Ui ui;
    private SharedPreferences sp;
    private Ui.NavRow appsRow, modeRow, listenerRow;
    private LinearLayout drawOnlyCard, residentCard, musicCard;
    private Ui.NavRow resLeftRow, resRightRow, bgRow;
    private static final int REQ_BG = 7;

    private static final String[] RES_KEYS = {"time", "date", "battery", "net", "none"};
    private static final String[] RES_NAMES = {"시간", "날짜", "배터리", "네트워크 속도", "비움"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new Ui(this);
        sp = Prefs.get(this);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);

        page.addView(ui.header("알림 아일랜드", null));
        page.addView(ui.caption("v" + versionName() + " · Powered By LeSeraphim"));

        // ---- 기능 ----
        LinearLayout c1 = ui.card();
        ui.addRow(c1, ui.switchRow("알림 아일랜드 켜기", null,
                sp.getBoolean("enabled", true),
                (b, on) -> sp.edit().putBoolean("enabled", on).apply()));
        modeRow = ui.navRow("표시 방식", modeDesc(), null, false, v -> chooseMode());
        ui.addRow(c1, modeRow.view);
        appsRow = ui.navRow("아일랜드에 띄울 앱", null, "", false,
                v -> startActivity(new Intent(this, AppPickerActivity.class)));
        ui.addRow(c1, appsRow.view);
        page.addView(c1);

        // ---- 상시 아일랜드 ----
        page.addView(ui.section("상시 아일랜드"));
        residentCard = ui.card();
        ui.addRow(residentCard, ui.switchRow("상시 아일랜드 켜기",
                "알림이 없을 때도 카메라 주변에 정보를 계속 표시 (B 방식)",
                sp.getBoolean("res_enabled", false),
                (b, on) -> sp.edit().putBoolean("res_enabled", on).apply()));
        resLeftRow = ui.navRow("왼쪽 표시", null, "", false, v -> chooseResItem("res_left", "time"));
        ui.addRow(residentCard, resLeftRow.view);
        resRightRow = ui.navRow("오른쪽 표시", null, "", false, v -> chooseResItem("res_right", "battery"));
        ui.addRow(residentCard, resRightRow.view);
        ui.addRow(residentCard, ui.switchRow("충전 중에만 표시", null,
                sp.getBoolean("res_charging_only", false),
                (b, on) -> sp.edit().putBoolean("res_charging_only", on).apply()));
        page.addView(residentCard);
        page.addView(ui.caption("상시 아일랜드를 누르면 시간·배터리·네트워크 상세 카드가 펼쳐집니다. 알림이 오면 알림이 먼저 보이고 끝나면 다시 돌아옵니다."));

        // ---- 음악과 가사 ----
        page.addView(ui.section("음악과 가사"));
        musicCard = ui.card();
        ui.addRow(musicCard, ui.switchRow("음악 아일랜드 켜기",
                "재생 중인 곡의 커버와 가사를 아일랜드에 표시 (B 방식)",
                sp.getBoolean("music_enabled", false),
                (b, on) -> sp.edit().putBoolean("music_enabled", on).apply()));
        ui.addRow(musicCard, ui.switchRow("가사 표시", "SuperLyric 모듈이 보내는 가사를 표시",
                sp.getBoolean("lyric_enabled", true),
                (b, on) -> sp.edit().putBoolean("lyric_enabled", on).apply()));
        ui.addRow(musicCard, ui.sliderRow("가사 스크롤 속도", 10, 120, sp.getInt("lyric_speed", 40), "dp/s",
                v -> sp.edit().putInt("lyric_speed", v).apply()));
        ui.addRow(musicCard, ui.switchRow("번역 함께 표시", "펼친 카드에서 가사 번역을 아래에 표시",
                sp.getBoolean("lyric_translation", false),
                (b, on) -> sp.edit().putBoolean("lyric_translation", on).apply()));
        page.addView(musicCard);
        page.addView(ui.caption("가사는 SuperLyric(LSPosed 모듈)을 설치하고 사용하는 음악 앱과 시스템 프레임워크를 적용 범위에 체크해야 받을 수 있습니다. 가사가 없으면 곡명 - 가수가 흐르듯 표시됩니다. 우선순위: 알림 > 음악 > 상시 정보."));

        // ---- 외관 ----
        page.addView(ui.section("외관"));
        LinearLayout look = ui.card();
        ui.addRow(look, ui.switchRow("배경 이미지 사용", "아일랜드와 펼친 카드 배경을 이미지나 GIF로",
                sp.getBoolean("bg_enabled", false),
                (b, on) -> sp.edit().putBoolean("bg_enabled", on).apply()));
        bgRow = ui.navRow("배경 선택", "갤러리에서 이미지·움직이는 GIF 선택", "", false, v -> pickBackground());
        ui.addRow(look, bgRow.view);
        ui.addRow(look, ui.sliderRow("배경 어둡게", 0, 90, sp.getInt("bg_dim", 30), "%",
                v -> sp.edit().putInt("bg_dim", v).apply()));
        page.addView(look);

        // ---- 권한 ----
        page.addView(ui.section("권한"));
        LinearLayout c2 = ui.card();
        ui.addRow(c2, ui.navRow("LSPosed 모듈", "직접 그리는 방식(B)에 필요 · 적용 범위: 시스템 UI",
                Prefs.moduleActive ? "활성화됨" : "꺼짐", false, v -> { }).view);
        listenerRow = ui.navRow("알림 접근", "ColorOS 실시간 알림 방식(A)에 필요", "", false,
                v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        ui.addRow(c2, listenerRow.view);
        ui.addRow(c2, ui.navRow("실시간 알림 허용", "A 방식: 이 앱의 실시간 알림(Live Updates)을 켜 주세요",
                null, false, v -> openAppNotificationSettings()).view);
        page.addView(c2);

        // ---- 표시 ----
        page.addView(ui.section("표시"));
        LinearLayout c3 = ui.card();
        ui.addRow(c3, ui.switchRow("잠금 화면에서도 표시", null, sp.getBoolean("on_lock", false),
                (b, on) -> sp.edit().putBoolean("on_lock", on).apply()));
        ui.addRow(c3, ui.switchRow("진행 중(상시) 알림도 표시", "음악, 다운로드 같은 고정 알림",
                sp.getBoolean("ongoing", false),
                (b, on) -> sp.edit().putBoolean("ongoing", on).apply()));
        ui.addRow(c3, ui.sliderRow("표시 시간", 2, 15, sp.getInt("duration", 5), "초",
                v -> sp.edit().putInt("duration", v).apply()));
        page.addView(c3);

        // ---- 직접 그리기(B) 전용 ----
        page.addView(ui.section("모양 · 위치 (직접 그리는 방식)"));
        drawOnlyCard = ui.card();
        ui.addRow(drawOnlyCard, ui.sliderRow("아일랜드 높이", 22, 48, sp.getInt("height", 32), "dp",
                v -> sp.edit().putInt("height", v).apply()));
        ui.addRow(drawOnlyCard, ui.sliderRow("가로 위치 보정", -100, 100, sp.getInt("x_offset", 0), "dp",
                v -> sp.edit().putInt("x_offset", v).apply()));
        ui.addRow(drawOnlyCard, ui.sliderRow("세로 위치 보정", -20, 40, sp.getInt("y_offset", 0), "dp",
                v -> sp.edit().putInt("y_offset", v).apply()));
        page.addView(drawOnlyCard);

        // ---- 테스트 ----
        page.addView(ui.section("확인"));
        LinearLayout c5 = ui.card();
        ui.addRow(c5, ui.navRow("테스트 알림 보내기", "설정한 방식으로 아일랜드가 뜨는지 확인",
                null, true, v -> sendTest()).view);
        page.addView(c5);
        page.addView(ui.caption("B 방식은 처음 설치한 뒤 시스템 UI를 한 번 재시작해야 합니다. 설정 변경은 다음 알림부터 바로 적용됩니다."));
        page.addView(ui.spacer(24));

        setContentView(scroll);
        ui.setupWindow(this, scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        int n = Prefs.apps(this).size();
        appsRow.value.setText(n + "개 선택됨");
        listenerRow.value.setText(listenerGranted() ? "허용됨" : "허용 안 됨");
        modeRow.subtitle.setText(modeDesc());
        boolean draw = Prefs.MODE_DRAW.equals(Prefs.mode(this));
        drawOnlyCard.setAlpha(draw ? 1f : 0.45f);
        residentCard.setAlpha(draw ? 1f : 0.45f);
        musicCard.setAlpha(draw ? 1f : 0.45f);
        bgRow.value.setText(new java.io.File(getFilesDir(), BgProvider.FILE_PREFIX + "island").exists()
                ? "선택됨" : "없음");
        resLeftRow.value.setText(resName(sp.getString("res_left", "time")));
        resRightRow.value.setText(resName(sp.getString("res_right", "battery")));
    }

    private void pickBackground() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*");
        startActivityForResult(i, REQ_BG);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_BG || res != RESULT_OK || data == null || data.getData() == null) return;
        Uri src = data.getData();
        new Thread(() -> {
            boolean ok = false;
            java.io.File out = new java.io.File(getFilesDir(), BgProvider.FILE_PREFIX + "island");
            java.io.File tmp = new java.io.File(getFilesDir(), "bg_tmp");
            try (java.io.InputStream in = getContentResolver().openInputStream(src);
                 java.io.OutputStream os = new java.io.FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                long total = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    total += n;
                    if (total > 30L * 1024 * 1024) throw new java.io.IOException("too large");
                    os.write(buf, 0, n);
                }
                ok = true;
            } catch (Exception e) {
                ok = false;
            }
            if (ok) ok = tmp.renameTo(out);
            final boolean done = ok;
            runOnUiThread(() -> {
                if (done) {
                    sp.edit().putLong("bg_ver", System.currentTimeMillis())
                            .putBoolean("bg_enabled", true).apply();
                    Toast.makeText(this, "배경을 적용했습니다. 잠시 후 아일랜드에 반영됩니다", Toast.LENGTH_SHORT).show();
                    recreate();
                } else {
                    Toast.makeText(this, "이미지를 가져오지 못했습니다 (30MB 이하만 가능)", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }

    private static String resName(String key) {
        for (int i = 0; i < RES_KEYS.length; i++) if (RES_KEYS[i].equals(key)) return RES_NAMES[i];
        return "비움";
    }

    private void chooseResItem(String pref, String def) {
        String cur = sp.getString(pref, def);
        int checked = 0;
        for (int i = 0; i < RES_KEYS.length; i++) if (RES_KEYS[i].equals(cur)) checked = i;
        new AlertDialog.Builder(this)
                .setTitle(pref.equals("res_left") ? "왼쪽 표시" : "오른쪽 표시")
                .setSingleChoiceItems(RES_NAMES, checked, (d, which) -> {
                    sp.edit().putString(pref, RES_KEYS[which]).apply();
                    d.dismiss();
                    onResume();
                })
                .show();
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }

    private String modeDesc() {
        return Prefs.MODE_LIVE.equals(Prefs.mode(this))
                ? "A · ColorOS 실시간 알림에 표시"
                : "B · 직접 그리는 아일랜드";
    }

    private void chooseMode() {
        String[] items = {
                "B · 직접 그리는 아일랜드 (LSPosed)",
                "A · ColorOS 실시간 알림 (알림 접근 필요)"
        };
        int checked = Prefs.MODE_LIVE.equals(Prefs.mode(this)) ? 1 : 0;
        new AlertDialog.Builder(this)
                .setTitle("표시 방식")
                .setSingleChoiceItems(items, checked, (d, which) -> {
                    sp.edit().putString("mode", which == 1 ? Prefs.MODE_LIVE : Prefs.MODE_DRAW).apply();
                    d.dismiss();
                    onResume();
                    if (which == 1 && !listenerGranted()) {
                        Toast.makeText(this, "A 방식은 「알림 접근」 허용이 필요합니다", Toast.LENGTH_LONG).show();
                    }
                })
                .show();
    }

    private boolean listenerGranted() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm.isNotificationListenerAccessGranted(new ComponentName(this, MirrorService.class));
    }

    private void openAppNotificationSettings() {
        Intent i = new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName());
        startActivity(i);
    }

    private void sendTest() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            return;
        }
        Prefs.setApp(this, getPackageName(), true); // 테스트용으로 이 앱 자신을 목록에 추가
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                "test", "테스트", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        Notification n = new Notification.Builder(this, "test")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("알림 아일랜드")
                .setContentText("테스트 알림 " + (System.currentTimeMillis() % 1000)
                        + " — 아일랜드에 보이면 정상입니다")
                .setStyle(new Notification.BigTextStyle().bigText(
                        "펼친 카드에서는 긴 내용이 여러 줄로 표시됩니다. 카드를 누르면 이 화면이 열립니다."))
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        nm.notify((int) (System.currentTimeMillis() % 100000), n);
        Toast.makeText(this, "테스트 알림을 보냈습니다", Toast.LENGTH_SHORT).show();
        onResume();
    }
}
