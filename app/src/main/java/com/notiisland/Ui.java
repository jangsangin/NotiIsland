package com.notiisland;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** ColorOS 설정 스타일(회색 배경 + 흰 둥근 카드) UI 부품 모음. */
final class Ui {
    final Context c;
    final boolean dark;
    final int bg, card, text, sub, label, divider, blue, trackOff;

    Ui(Context c) {
        this.c = c;
        dark = (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        bg = dark ? 0xFF000000 : 0xFFF0F1F6;
        card = dark ? 0xFF1C1C1E : 0xFFFFFFFF;
        text = dark ? 0xFFFFFFFF : 0xFF111111;
        sub = dark ? 0xFF8E8E93 : 0xFF8A8A8E;
        label = dark ? 0xFF8E8E93 : 0xFF6E6E73;
        divider = dark ? 0xFF2C2C2E : 0xFFE6E6EB;
        blue = 0xFF0A6CFF;
        trackOff = dark ? 0xFF39393D : 0xFFE3E3E8;
    }

    int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v,
                c.getResources().getDisplayMetrics()));
    }

    /** 전체 화면(가장자리까지) 그리기 + 상태 표시줄/내비게이션/키보드 높이만큼 여백 처리 */
    void setupWindow(Activity a, View root) {
        Window w = a.getWindow();
        w.setDecorFitsSystemWindows(false);
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        w.getDecorView().setBackgroundColor(bg);
        WindowInsetsController ic = w.getInsetsController();
        if (ic != null) {
            int light = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                    | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            ic.setSystemBarsAppearance(dark ? 0 : light, light);
        }
        root.setOnApplyWindowInsetsListener((v, ins) -> {
            Insets bars = ins.getInsets(WindowInsets.Type.systemBars());
            Insets ime = ins.getInsets(WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, ime.bottom));
            return WindowInsets.CONSUMED;
        });
    }

    TextView tv(CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        return t;
    }

    /** 큰 제목 + (선택) 둥근 뒤로 가기 버튼 */
    View header(String title, Runnable back) {
        LinearLayout h = new LinearLayout(c);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setPadding(dp(20), dp(18), dp(20), dp(6));
        if (back != null) {
            TextView b = tv("←", 24, text);
            b.setGravity(Gravity.CENTER);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(card);
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), circle, null));
            b.setElevation(dp(2));
            b.setOnClickListener(v -> back.run());
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(48), dp(48));
            blp.setMarginEnd(dp(18));
            h.addView(b, blp);
        }
        TextView t = tv(title, 30, text);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        h.addView(t);
        return h;
    }

    TextView caption(CharSequence s) {
        TextView t = tv(s, 15, sub);
        t.setPadding(dp(24), dp(4), dp(24), dp(10));
        return t;
    }

    TextView section(String s) {
        TextView t = tv(s, 15, label);
        t.setPadding(dp(24), dp(22), dp(24), dp(10));
        return t;
    }

    /** 흰 둥근 카드. addRow로 행을 넣으면 사이에 구분선이 자동으로 들어감 */
    LinearLayout card() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(card);
        g.setCornerRadius(dp(26));
        l.setBackground(g);
        l.setClipToOutline(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(16), 0, dp(16), 0);
        l.setLayoutParams(lp);
        return l;
    }

    void addRow(LinearLayout card, View row) {
        if (card.getChildCount() > 0) {
            View d = new View(c);
            d.setBackgroundColor(divider);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(0.7f)));
            lp.setMargins(dp(22), 0, dp(22), 0);
            card.addView(d, lp);
        }
        card.addView(row);
    }

    private Drawable ripple() {
        return new RippleDrawable(ColorStateList.valueOf(dark ? 0x22FFFFFF : 0x14000000),
                null, new ColorDrawable(Color.WHITE));
    }

    private LinearLayout rowBase() {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(22), dp(20), dp(22), dp(20));
        r.setMinimumHeight(dp(72));
        return r;
    }

    private LinearLayout titles(CharSequence title, CharSequence subtitle) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(title, 18, text));
        if (!TextUtils.isEmpty(subtitle)) {
            TextView s = tv(subtitle, 14, sub);
            s.setPadding(0, dp(4), 0, 0);
            col.addView(s);
        }
        return col;
    }

    /** 제목/부제 + 오른쪽 값 + › */
    static final class NavRow {
        View view;
        TextView value, subtitle;
    }

    NavRow navRow(CharSequence title, CharSequence subtitle, CharSequence value,
                  boolean accent, View.OnClickListener click) {
        LinearLayout r = rowBase();
        LinearLayout col = titles(title, subtitle);
        if (accent) ((TextView) col.getChildAt(0)).setTextColor(blue);
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = tv(value == null ? "" : value, 16, sub);
        v.setPadding(dp(8), 0, dp(10), 0);
        r.addView(v);
        TextView chev = tv("›", 26, sub);
        r.addView(chev);
        r.setBackground(ripple());
        r.setOnClickListener(click);
        NavRow n = new NavRow();
        n.view = r;
        n.value = v;
        n.subtitle = col.getChildCount() > 1 ? (TextView) col.getChildAt(1) : null;
        return n;
    }

    /** iOS/ColorOS 스타일 파란 스위치 */
    Switch makeSwitch() {
        Switch s = new Switch(c);
        int border = dp(2);
        GradientDrawable on = new GradientDrawable();
        on.setColor(blue);
        on.setStroke(border, dark ? 0xFF4D94FF : 0xFF0052C7);   // 켜짐: 진한 파란 테두리
        on.setCornerRadius(dp(16));
        on.setSize(dp(54), dp(32));
        GradientDrawable off = new GradientDrawable();
        off.setColor(trackOff);
        off.setStroke(border, dark ? 0xFF5A5A5F : 0xFFC4C4CA);  // 꺼짐: 회색 테두리
        off.setCornerRadius(dp(16));
        off.setSize(dp(54), dp(32));
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, on);
        track.addState(new int[]{}, off);

        GradientDrawable knobOn = new GradientDrawable();
        knobOn.setShape(GradientDrawable.OVAL);
        knobOn.setColor(Color.WHITE);
        knobOn.setSize(dp(24), dp(24));
        GradientDrawable knobOff = new GradientDrawable();
        knobOff.setShape(GradientDrawable.OVAL);
        knobOff.setColor(Color.WHITE);
        knobOff.setStroke(Math.max(1, dp(1)), dark ? 0xFF5A5A5F : 0xFFC4C4CA);
        knobOff.setSize(dp(24), dp(24));
        StateListDrawable knob = new StateListDrawable();
        knob.addState(new int[]{android.R.attr.state_checked}, knobOn);
        knob.addState(new int[]{}, knobOff);
        s.setThumbDrawable(new InsetDrawable(knob, dp(4)));
        s.setTrackDrawable(track);
        s.setShowText(false);
        s.setSwitchMinWidth(dp(54));
        s.setThumbTintList(null);
        s.setTrackTintList(null);
        return s;
    }

    View switchRow(CharSequence title, CharSequence subtitle, boolean checked,
                   Switch.OnCheckedChangeListener l) {
        LinearLayout r = rowBase();
        r.addView(titles(title, subtitle),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch s = makeSwitch();
        s.setChecked(checked);
        s.setOnCheckedChangeListener(l);
        r.addView(s);
        r.setBackground(ripple());
        r.setOnClickListener(v -> s.toggle());
        return r;
    }

    interface IntCallback {
        void onValue(int v);
    }

    View sliderRow(CharSequence title, int min, int max, int value, String unit, IntCallback done) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(22), dp(18), dp(22), dp(10));

        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.addView(tv(title, 18, text),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = tv(value + unit, 16, sub);
        top.addView(val);
        col.addView(top);

        SeekBar bar = new SeekBar(c);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setProgressTintList(ColorStateList.valueOf(blue));
        bar.setThumbTintList(ColorStateList.valueOf(blue));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(trackOff));
        bar.setPadding(dp(4), dp(14), dp(4), dp(10));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean user) {
                val.setText(v + unit);
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
                done.onValue(s.getProgress());
            }
        });
        col.addView(bar);
        return col;
    }

    View spacer(int dpH) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(dpH)));
        return v;
    }

    // ---------- 스타 아일랜드 스타일 추가 부품 ----------

    /** 홈 상단: 오른쪽 둥근 버튼들 + 큰 제목 */
    View homeHeader(String title, String[] glyphs, Runnable[] actions) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.END);
        bar.setPadding(dp(16), dp(10), dp(16), 0);
        for (int i = 0; i < glyphs.length; i++) {
            final Runnable r = actions[i];
            TextView b = tv(glyphs[i], 22, text);
            b.setGravity(Gravity.CENTER);
            GradientDrawable circle = new GradientDrawable();
            circle.setShape(GradientDrawable.OVAL);
            circle.setColor(card);
            b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), circle, null));
            b.setElevation(dp(2));
            b.setOnClickListener(v -> r.run());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(52), dp(52));
            lp.setMarginStart(dp(12));
            bar.addView(b, lp);
        }
        col.addView(bar);
        TextView t = tv(title, 40, text);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setPadding(dp(24), dp(18), dp(24), dp(6));
        col.addView(t);
        return col;
    }

    /** 색 아이콘 + 제목 + › */
    View iconRow(String glyph, int color, CharSequence title, View.OnClickListener click) {
        LinearLayout r = rowBase();
        TextView ic = tv(glyph, 20, Color.WHITE);
        ic.setGravity(Gravity.CENTER);
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(10));
        ic.setBackground(g);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(36), dp(36));
        ilp.setMarginEnd(dp(18));
        r.addView(ic, ilp);
        r.addView(tv(title, 18, text), new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(tv("›", 26, sub));
        r.setBackground(ripple());
        r.setOnClickListener(click);
        return r;
    }

    /** 여러 값 중 하나 고르기 (값 옆에 ⌃⌄) */
    NavRow choiceRow(CharSequence title, CharSequence subtitle, String[] names, String[] keys,
                     SharedPreferences sp, String pref, String def, Runnable after) {
        NavRow[] holder = new NavRow[1];
        holder[0] = navRow(title, subtitle, nameOf(names, keys, sp.getString(pref, def)), false, v -> {
            String cur = sp.getString(pref, def);
            int checked = 0;
            for (int i = 0; i < keys.length; i++) if (keys[i].equals(cur)) checked = i;
            new AlertDialog.Builder(c)
                    .setTitle(title)
                    .setSingleChoiceItems(names, checked, (d, which) -> {
                        sp.edit().putString(pref, keys[which]).apply();
                        holder[0].value.setText(names[which] + "  ⌃⌄");
                        d.dismiss();
                        if (after != null) after.run();
                    }).show();
        });
        holder[0].value.setText(nameOf(names, keys, sp.getString(pref, def)) + "  ⌃⌄");
        return holder[0];
    }

    static String nameOf(String[] names, String[] keys, String key) {
        for (int i = 0; i < keys.length; i++) if (keys[i].equals(key)) return names[i];
        return names.length > 0 ? names[0] : "";
    }

    /** 앱 목록 선택 행 (개수 표시) */
    NavRow appsRow(Activity a, CharSequence title, CharSequence subtitle, String key) {
        NavRow n = navRow(title, subtitle, Prefs.apps(c, key).size() + "개", false, v -> {
            Intent i = new Intent(a, AppPickerActivity.class)
                    .putExtra("key", key).putExtra("title", title.toString());
            a.startActivity(i);
        });
        return n;
    }

    View pending(CharSequence what) {
        TextView t = tv(what, 14, sub);
        t.setPadding(dp(22), dp(18), dp(22), dp(18));
        return t;
    }
}
