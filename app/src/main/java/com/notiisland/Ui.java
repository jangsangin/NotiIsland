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

    private TextView circleButton(String glyph, float sp, Runnable action) {
        TextView b = tv(glyph, sp, text);
        b.setGravity(Gravity.CENTER);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(card);
        b.setBackground(new RippleDrawable(ColorStateList.valueOf(0x22000000), circle, null));
        b.setElevation(dp(3));
        b.setOnClickListener(v -> action.run());
        return b;
    }

    /** 위: 둥근 ← 와 ? 버튼, 아래: 큰 굵은 제목 */
    View header(String title, Runnable back) {
        return header(title, back, null);
    }

    View header(String title, Runnable back, Runnable help) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(18), dp(12), dp(18), 0);
        if (back != null) bar.addView(circleButton("←", 22, back), new LinearLayout.LayoutParams(dp(48), dp(48)));
        bar.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        if (help != null) bar.addView(circleButton("?", 20, help), new LinearLayout.LayoutParams(dp(48), dp(48)));
        col.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(60)));
        TextView t = tv(title, 36, text);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        t.setPadding(dp(24), dp(16), dp(24), dp(8));
        col.addView(t);
        return col;
    }

    TextView caption(CharSequence s) {
        TextView t = tv(s, 15, sub);
        t.setPadding(dp(24), dp(4), dp(24), dp(10));
        return t;
    }

    TextView section(String s) {
        TextView t = tv(s, 13, label);
        t.setPadding(dp(26), dp(20), dp(24), dp(8));
        return t;
    }

    /** 흰 둥근 카드. addRow로 행을 넣으면 사이에 구분선이 자동으로 들어감 */
    LinearLayout card() {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setColor(card);
        g.setCornerRadius(dp(22));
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
            lp.setMargins(dp(20), 0, dp(20), 0);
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
        r.setPadding(dp(20), dp(15), dp(20), dp(15));
        r.setMinimumHeight(dp(58));
        return r;
    }

    private LinearLayout titles(CharSequence title, CharSequence subtitle) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv(title, 17, text));
        TextView s = tv(subtitle == null ? "" : subtitle, 13, sub);
        s.setPadding(0, dp(3), 0, 0);
        s.setVisibility(TextUtils.isEmpty(subtitle) ? View.GONE : View.VISIBLE);
        col.addView(s);
        return col;
    }

    /** 제목/부제 + 오른쪽 값 + › */
    static final class NavRow {
        View view;
        TextView value, subtitle, chevron;
        LinearLayout row;
    }

    /** 의존 항목처럼 흐리게 + 누름 막기 */
    static void setRowEnabled(View row, boolean on) {
        row.setAlpha(on ? 1f : 0.42f);
        setEnabledDeep(row, on);
    }

    private static void setEnabledDeep(View v, boolean on) {
        v.setEnabled(on);
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) setEnabledDeep(g.getChildAt(i), on);
        }
    }

    NavRow navRow(CharSequence title, CharSequence subtitle, CharSequence value,
                  boolean accent, View.OnClickListener click) {
        LinearLayout r = rowBase();
        LinearLayout col = titles(title, subtitle);
        if (accent) ((TextView) col.getChildAt(0)).setTextColor(blue);
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView v = tv(value == null ? "" : value, 15, sub);
        v.setPadding(dp(8), 0, dp(6), 0);
        r.addView(v);
        TextView chev = tv("›", 24, sub);
        r.addView(chev);
        r.setBackground(ripple());
        r.setOnClickListener(click);
        NavRow n = new NavRow();
        n.view = r;
        n.value = v;
        n.subtitle = (TextView) col.getChildAt(1);
        n.chevron = chev;
        n.row = r;
        return n;
    }

    /** ColorOS 스타일 스위치 (얇은 테두리) */
    Switch makeSwitch() {
        Switch s = new Switch(c);
        int w = dp(52), h = dp(30);
        GradientDrawable on = new GradientDrawable();
        on.setColor(blue);
        on.setStroke(Math.max(1, dp(1)), dark ? 0xFF4D94FF : 0xFF0057D9);
        on.setCornerRadius(h / 2f);
        on.setSize(w, h);
        GradientDrawable off = new GradientDrawable();
        off.setColor(dark ? 0xFF39393D : 0xFFE1E1E6);
        off.setStroke(Math.max(1, dp(1)), dark ? 0xFF55555A : 0xFFCFCFD5);
        off.setCornerRadius(h / 2f);
        off.setSize(w, h);
        StateListDrawable track = new StateListDrawable();
        track.addState(new int[]{android.R.attr.state_checked}, on);
        track.addState(new int[]{}, off);

        GradientDrawable knob = new GradientDrawable();
        knob.setShape(GradientDrawable.OVAL);
        knob.setColor(Color.WHITE);
        knob.setSize(dp(22), dp(22));
        s.setThumbDrawable(new InsetDrawable(knob, dp(4)));
        s.setTrackDrawable(track);
        s.setShowText(false);
        s.setSwitchMinWidth(w);
        s.setThumbTintList(null);
        s.setTrackTintList(null);
        return s;
    }

    static final class SwitchRow {
        View view;
        Switch sw;
        TextView subtitle;
    }

    SwitchRow switchRowEx(CharSequence title, CharSequence subtitle, boolean checked,
                          Switch.OnCheckedChangeListener l) {
        LinearLayout r = rowBase();
        LinearLayout col = titles(title, subtitle);
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch s = makeSwitch();
        s.setChecked(checked);
        s.setOnCheckedChangeListener(l);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.setMarginStart(dp(12));
        r.addView(s, slp);
        r.setBackground(ripple());
        r.setOnClickListener(v -> s.toggle());
        SwitchRow sr = new SwitchRow();
        sr.view = r;
        sr.sw = s;
        sr.subtitle = (TextView) col.getChildAt(1);
        return sr;
    }

    View switchRow(CharSequence title, CharSequence subtitle, boolean checked,
                   Switch.OnCheckedChangeListener l) {
        return switchRowEx(title, subtitle, checked, l).view;
    }

    interface IntCallback {
        void onValue(int v);
    }

    View sliderRow(CharSequence title, int min, int max, int value, String unit, IntCallback done) {
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(20), dp(16), dp(20), dp(12));

        String u = unit.isEmpty() || unit.equals("%") || unit.equals("dp") || unit.equals("sp")
                || unit.equals("ms") ? unit : " " + unit;
        LinearLayout top = new LinearLayout(c);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(tv(title, 17, text),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView val = tv(value + u, 15, sub);
        top.addView(val);
        col.addView(top);

        int th = dp(18);
        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(dark ? 0xFF39393D : 0xFFE6E6EB);
        trackBg.setCornerRadius(th / 2f);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(blue);
        fill.setCornerRadius(th / 2f);
        android.graphics.drawable.ClipDrawable clip =
                new android.graphics.drawable.ClipDrawable(fill, Gravity.START, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable prog =
                new android.graphics.drawable.LayerDrawable(new Drawable[]{trackBg, clip});
        prog.setId(0, android.R.id.background);
        prog.setId(1, android.R.id.progress);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(Color.WHITE);
        thumb.setStroke(dp(3), blue);
        thumb.setSize(dp(20), dp(20));

        SeekBar bar = new SeekBar(c);
        bar.setMin(min);
        bar.setMax(max);
        bar.setProgressDrawable(prog);
        bar.setThumb(thumb);
        bar.setThumbOffset(0);
        bar.setSplitTrack(false);
        bar.setMinHeight(th);
        bar.setMaxHeight(th);
        bar.setProgress(value);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int v, boolean user) {
                val.setText(v + u);
            }

            public void onStartTrackingTouch(SeekBar s) {
            }

            public void onStopTrackingTouch(SeekBar s) {
                done.onValue(s.getProgress());
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        blp.setMargins(-dp(8), dp(10), -dp(8), 0);
        col.addView(bar, blp);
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
        TextView t = tv(title, 36, text);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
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
        r.addView(tv(title, 17, text), new LinearLayout.LayoutParams(0,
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
                        holder[0].value.setText(names[which]);
                        d.dismiss();
                        if (after != null) after.run();
                    }).show();
        });
        holder[0].value.setText(nameOf(names, keys, sp.getString(pref, def)));
        upDown(holder[0]);
        return holder[0];
    }

    /** › 를 작은 ︿﹀ 두 줄로 바꿈 */
    private void upDown(NavRow n) {
        LinearLayout r = n.row;
        int idx = r.indexOfChild(n.chevron);
        r.removeView(n.chevron);
        LinearLayout ud = new LinearLayout(c);
        ud.setOrientation(LinearLayout.VERTICAL);
        ud.setGravity(Gravity.CENTER);
        TextView u = tv("︿", 10, sub);
        TextView d = tv("﹀", 10, sub);
        u.setIncludeFontPadding(false);
        d.setIncludeFontPadding(false);
        ud.addView(u);
        ud.addView(d);
        r.addView(ud, idx);
        n.chevron = null;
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
