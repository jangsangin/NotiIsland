package com.notiisland;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** 모듈 설정 화면: 기능 스위치, 위치·시간 조절, 아일랜드에 띄울 앱 선택. */
public class MainActivity extends Activity {

    private SharedPreferences sp;
    private boolean moduleActive;
    private final List<AppRow> all = new ArrayList<>();
    private final List<AppRow> shown = new ArrayList<>();
    private AppAdapter adapter;
    private String filter = "";

    static final class AppRow {
        String pkg;
        CharSequence label;
        Drawable icon;
    }

    @SuppressWarnings({"deprecation", "WorldReadableFiles"})
    private SharedPreferences openPrefs() {
        try {
            // LSPosed(xposedsharedprefs)가 활성화되어 있어야 허용됨
            SharedPreferences p = getSharedPreferences("settings", Context.MODE_WORLD_READABLE);
            moduleActive = true;
            return p;
        } catch (SecurityException e) {
            moduleActive = false;
            return getSharedPreferences("settings", Context.MODE_PRIVATE);
        }
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                getResources().getDisplayMetrics()));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        sp = openPrefs();

        LinearLayout rootView = new LinearLayout(this);
        rootView.setOrientation(LinearLayout.VERTICAL);
        rootView.setPadding(dp(16), dp(16), dp(16), 0);
        rootView.setFitsSystemWindows(true);

        TextView status = new TextView(this);
        status.setText(moduleActive
                ? "모듈 활성화됨 · 적용 범위: 시스템 UI"
                : "LSPosed에서 모듈이 활성화되지 않았습니다. 활성화 후 이 앱을 다시 여세요.");
        status.setTextColor(moduleActive ? 0xFF2E9E5B : 0xFFD9534F);
        status.setPadding(0, 0, 0, dp(8));
        rootView.addView(status);

        rootView.addView(sw("알림 아일랜드 사용", "enabled", true));
        rootView.addView(sw("잠금 화면에서도 표시", "on_lock", false));
        rootView.addView(sw("진행 중(상시) 알림도 표시", "ongoing", false));
        rootView.addView(seek("표시 시간", "duration", 2, 15, 5, "초"));
        rootView.addView(seek("아일랜드 높이", "height", 22, 48, 32, "dp"));
        rootView.addView(seek("가로 위치 보정", "x_offset", -100, 100, 0, "dp"));
        rootView.addView(seek("세로 위치 보정", "y_offset", -20, 40, 0, "dp"));

        Button test = new Button(this);
        test.setText("테스트 알림 보내기");
        test.setOnClickListener(v -> sendTest());
        rootView.addView(test);

        TextView hint = new TextView(this);
        hint.setText("설정은 다음 알림부터 바로 적용됩니다. 처음 설치한 뒤에는 시스템 UI를 한 번 재시작하세요.");
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        hint.setPadding(0, dp(4), 0, dp(8));
        rootView.addView(hint);

        EditText search = new EditText(this);
        search.setHint("앱 검색");
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {}
            public void afterTextChanged(Editable s) {
                filter = s.toString().trim().toLowerCase(Locale.ROOT);
                applyFilter();
            }
        });
        rootView.addView(search);

        ListView list = new ListView(this);
        adapter = new AppAdapter();
        list.setAdapter(adapter);
        rootView.addView(list, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        setContentView(rootView);
        loadApps();
    }

    // ---------- 설정 위젯 ----------

    private View sw(String label, String key, boolean def) {
        Switch s = new Switch(this);
        s.setText(label);
        s.setChecked(sp.getBoolean(key, def));
        s.setPadding(0, dp(6), 0, dp(6));
        s.setOnCheckedChangeListener((b, on) -> sp.edit().putBoolean(key, on).apply());
        return s;
    }

    private View seek(String label, String key, int min, int max, int def, String unit) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(4), 0, dp(4));
        TextView t = new TextView(this);
        int cur = sp.getInt(key, def);
        t.setText(label + ": " + cur + unit);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(cur);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean user) {
                t.setText(label + ": " + v + unit);
            }
            public void onStartTrackingTouch(SeekBar s) {}
            public void onStopTrackingTouch(SeekBar s) {
                sp.edit().putInt(key, s.getProgress()).apply();
            }
        });
        box.addView(t);
        box.addView(bar);
        return box;
    }

    // ---------- 앱 목록 ----------

    private Set<String> selected() {
        return new HashSet<>(sp.getStringSet("apps", new HashSet<>()));
    }

    private void setSelected(String pkg, boolean on) {
        Set<String> s = selected();
        if (on) s.add(pkg); else s.remove(pkg);
        sp.edit().putStringSet("apps", s).apply();
    }

    private void loadApps() {
        new Thread(() -> {
            PackageManager pm = getPackageManager();
            Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = pm.queryIntentActivities(i, 0);
            Set<String> seen = new HashSet<>();
            List<AppRow> rows = new ArrayList<>();
            for (ResolveInfo ri : ris) {
                String pkg = ri.activityInfo.packageName;
                if (!seen.add(pkg)) continue;
                AppRow r = new AppRow();
                r.pkg = pkg;
                r.label = ri.loadLabel(pm);
                r.icon = ri.loadIcon(pm);
                rows.add(r);
            }
            Set<String> sel = selected();
            Collator col = Collator.getInstance(Locale.KOREAN);
            rows.sort((a, b) -> {
                boolean sa = sel.contains(a.pkg), sb = sel.contains(b.pkg);
                if (sa != sb) return sa ? -1 : 1;
                return col.compare(a.label.toString(), b.label.toString());
            });
            runOnUiThread(() -> {
                all.clear();
                all.addAll(rows);
                applyFilter();
            });
        }).start();
    }

    private void applyFilter() {
        shown.clear();
        for (AppRow r : all) {
            if (filter.isEmpty()
                    || r.label.toString().toLowerCase(Locale.ROOT).contains(filter)
                    || r.pkg.toLowerCase(Locale.ROOT).contains(filter)) {
                shown.add(r);
            }
        }
        if (adapter != null) adapter.notifyDataSetChanged();
    }

    private final class AppAdapter extends BaseAdapter {
        public int getCount() { return shown.size(); }
        public Object getItem(int p) { return shown.get(p); }
        public long getItemId(int p) { return p; }

        public View getView(int pos, View cv, ViewGroup parent) {
            LinearLayout row;
            ImageView icon;
            TextView name;
            CheckBox cb;
            if (cv == null) {
                row = new LinearLayout(MainActivity.this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, dp(6), 0, dp(6));
                icon = new ImageView(MainActivity.this);
                row.addView(icon, new LinearLayout.LayoutParams(dp(36), dp(36)));
                name = new TextView(MainActivity.this);
                name.setPadding(dp(12), 0, dp(8), 0);
                row.addView(name, new LinearLayout.LayoutParams(0,
                        ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                cb = new CheckBox(MainActivity.this);
                cb.setClickable(false);
                cb.setFocusable(false);
                row.addView(cb);
                row.setTag(new Object[]{icon, name, cb});
            } else {
                row = (LinearLayout) cv;
            }
            Object[] h = (Object[]) row.getTag();
            icon = (ImageView) h[0];
            name = (TextView) h[1];
            cb = (CheckBox) h[2];

            AppRow r = shown.get(pos);
            icon.setImageDrawable(r.icon);
            name.setText(r.label + "\n" + r.pkg);
            cb.setChecked(selected().contains(r.pkg));
            final CheckBox fcb = cb;
            row.setOnClickListener(v -> {
                boolean on = !fcb.isChecked();
                fcb.setChecked(on);
                setSelected(r.pkg, on);
            });
            return row;
        }
    }

    // ---------- 테스트 알림 ----------

    private void sendTest() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            return;
        }
        setSelected(getPackageName(), true); // 테스트용으로 이 앱 자신을 목록에 추가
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
    }
}
