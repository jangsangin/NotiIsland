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
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** 기능별 상세 설정 페이지. extra "page"로 어떤 페이지인지 정한다. */
public class PageActivity extends Activity {

    private Ui ui;
    private SharedPreferences sp;
    private LinearLayout page;
    private final List<Runnable> onResumeHooks = new ArrayList<>();
    private static final int REQ_BG = 7;

    // 상시/충전 아일랜드 글자 항목
    static final String[] TEXT_KEYS = {"none", "hm", "hms", "md", "fulldate", "week",
            "battery", "chgstate", "power", "eta", "net", "temp"};
    static final String[] TEXT_NAMES = {"비워 두기", "시간(시분)", "시간(시분초)", "날짜(월일)", "전체 날짜", "요일",
            "배터리 퍼센트", "충전 상태", "충전 전력", "예상 완충 시간", "네트워크 속도", "배터리 온도"};
    static final String[] ICON_KEYS = {"none", "clock", "calendar", "battery", "bolt", "net"};
    static final String[] ICON_NAMES = {"비워 두기", "시계", "달력", "배터리", "번개", "네트워크"};

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ui = new Ui(this);
        sp = Prefs.get(this);

        ScrollView scroll = new ScrollView(this);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);

        String id = getIntent().getStringExtra("page");
        if (id == null) id = "general";
        switch (id) {
            case "music": buildMusic(); break;
            case "noti": buildNoti(); break;
            case "face": buildFace(); break;
            case "res": buildResident(); break;
            case "charge": buildCharge(); break;
            case "weather": buildWeather(); break;
            case "look": buildLook(); break;
            case "layout": buildLayout(); break;
            case "rules": buildRules(); break;
            case "position": buildPosition(); break;
            default: buildGeneral(); break;
        }
        page.addView(ui.spacer(28));
        setContentView(scroll);
        ui.setupWindow(this, scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        for (Runnable r : onResumeHooks) r.run();
    }

    // ---------- 공통 헬퍼 ----------

    private void title(String t) {
        page.addView(ui.header(t, this::finish));
    }

    private LinearLayout card(String section) {
        if (section != null) page.addView(ui.section(section));
        else page.addView(ui.spacer(12));
        LinearLayout c = ui.card();
        page.addView(c);
        return c;
    }

    private void sw(LinearLayout c, String title, String sub, String key, boolean def) {
        ui.addRow(c, ui.switchRow(title, sub, sp.getBoolean(key, def),
                (b, on) -> sp.edit().putBoolean(key, on).apply()));
    }

    private void slider(LinearLayout c, String title, int min, int max, String key, int def, String unit) {
        ui.addRow(c, ui.sliderRow(title, min, max, sp.getInt(key, def), unit,
                v -> sp.edit().putInt(key, v).apply()));
    }

    private void choice(LinearLayout c, String title, String sub, String[] names, String[] keys,
                        String key, String def) {
        ui.addRow(c, ui.choiceRow(title, sub, names, keys, sp, key, def, null).view);
    }

    private void apps(LinearLayout c, String title, String sub, String key, String emptyText) {
        Ui.NavRow n = ui.appsRow(this, title, sub, key);
        onResumeHooks.add(() -> {
            int count = Prefs.apps(this, key).size();
            n.value.setText(count == 0 && emptyText != null ? emptyText : count + "개");
        });
        ui.addRow(c, n.view);
    }

    private void resetRow(String... keys) {
        LinearLayout c = card(null);
        ui.addRow(c, ui.navRow("기본 설정 복원", null, null, true, v ->
                new AlertDialog.Builder(this)
                        .setTitle("기본 설정 복원")
                        .setMessage("이 페이지의 설정을 기본값으로 되돌립니다.")
                        .setPositiveButton("복원", (d, w) -> {
                            SharedPreferences.Editor e = sp.edit();
                            for (String k : keys) e.remove(k);
                            e.apply();
                            recreate();
                        })
                        .setNegativeButton("취소", null).show()).view);
    }

    // ---------- 음악과 가사 ----------

    private void buildMusic() {
        title("음악과 가사");
        LinearLayout top = card(null);
        sw(top, "음악 표시 사용", null, "music_enabled", false);

        LinearLayout lyr = card("가사");
        sw(lyr, "가사 사용", null, "lyric_enabled", true);
        choice(lyr, "가사 언어", null, new String[]{"원문", "번역 우선", "원문 + 번역"},
                new String[]{"orig", "trans", "both"}, "lyric_lang", "orig");
        slider(lyr, "가사 스크롤 속도", 50, 250, "lyric_speed_pct", 100, "%");

        LinearLayout src = card("가사 출처");
        sw(src, "SuperLyric", "LSPosed 모듈 SuperLyric이 보내는 가사", "src_superlyric", true);

        LinearLayout main = card("메인 아일랜드 가사");
        sw(main, "메인 아일랜드에 가사 표시", "부드러운 스크롤로 표시", "lyric_main", true);
        sw(main, "가사 없을 때 곡 정보 표시", "「곡명 - 가수」를 흐르듯 표시", "lyric_fallback", true);

        LinearLayout cardC = card("확장 카드");
        sw(cardC, "확장 카드에 가사 표시", null, "lyric_card", true);
        sw(cardC, "커버를 카드 배경으로", null, "cover_card_bg", false);
        choice(cardC, "카드 커버 모양", null, new String[]{"둥근 사각형", "원형"},
                new String[]{"round", "circle"}, "cover_shape", "round");

        LinearLayout cov = card("메인 아일랜드 커버와 진행률");
        sw(cov, "커버를 메인 아일랜드 배경으로", null, "cover_pill_bg", false);
        sw(cov, "음악 진행 링", "메인 아일랜드 테두리를 따라 재생 진행률 표시", "music_ring", false);

        LinearLayout etc = card(null);
        slider(etc, "음악 종료 후 머무르기", 0, 120, "music_linger", 60, "초");

        resetRow("music_enabled", "lyric_enabled", "lyric_lang", "lyric_speed_pct", "src_superlyric",
                "lyric_main", "lyric_fallback", "lyric_card", "cover_card_bg", "cover_shape",
                "cover_pill_bg", "music_ring", "music_linger");
    }

    // ---------- 알림 아일랜드 ----------

    private void buildNoti() {
        title("알림 아일랜드");
        LinearLayout top = card(null);
        sw(top, "일반 알림을 아일랜드에 표시", null, "noti_enabled", true);

        LinearLayout gen = card("일반 알림");
        apps(gen, "알림 아일랜드 앱 선택", null, "apps", "선택 안 함");
        apps(gen, "상시 알림 허용 앱 선택", "음악·다운로드 같은 고정 알림도 표시할 앱", "apps_ongoing", null);

        LinearLayout keep = card("메인 아일랜드 유지 및 숨김");
        slider(keep, "알림이 메인 아일랜드에 머무는 시간", 2, 30, "duration", 5, "초");
        sw(keep, "머무는 시간이 끝나면 알림 숨기기", "끄면 알림이 지워질 때까지 남아 있음", "noti_hide_after", true);
        apps(keep, "자동 숨김에서 제외할 앱", null, "apps_nohide", null);

        LinearLayout exp = card("확장 카드");
        apps(exp, "첫 알림 자동 펼치기", "선택한 앱의 첫 알림은 카드로 바로 펼침", "apps_autoexpand", null);
        slider(exp, "카드 자동 접힘 대기 시간", 3, 30, "card_timeout", 8, "초");

        LinearLayout show = card("알림 표시");
        sw(show, "시스템 배너 차단", "아일랜드에 표시한 알림은 상단 팝업 배너를 띄우지 않음", "block_banner", false);

        LinearLayout open = card("열기와 읽음");
        sw(open, "연 뒤 알림 표시줄 기록 제거", null, "clear_after_open", false);

        LinearLayout otp = card("인증번호");
        sw(otp, "인증번호 아일랜드 표시", "누르면 인증번호 복사", "otp_enabled", false);
        apps(otp, "인증번호 앱 선택", null, "apps_otp", "문자만");
        sw(otp, "인증번호 복사 후 읽음으로 표시", null, "otp_mark_read", false);
        sw(otp, "인증번호 복사 후 알림 지우기", null, "otp_clear", false);

        resetRow("noti_enabled", "duration", "noti_hide_after", "card_timeout", "block_banner",
                "clear_after_open", "otp_enabled", "otp_mark_read", "otp_clear");
    }

    // ---------- 상시 스타 아일랜드 ----------

    private void buildResident() {
        title("상시 스타 아일랜드");
        LinearLayout top = card(null);
        sw(top, "사용", null, "res_enabled", false);

        LinearLayout main = card("메인 아일랜드");
        choice(main, "왼쪽 아이콘", null, ICON_NAMES, ICON_KEYS, "res_left_icon", "clock");
        choice(main, "왼쪽 글자", null, TEXT_NAMES, TEXT_KEYS, "res_left", "none");
        choice(main, "오른쪽 글자", null, TEXT_NAMES, TEXT_KEYS, "res_right", "hm");
        choice(main, "오른쪽 아이콘", null, ICON_NAMES, ICON_KEYS, "res_right_icon", "none");
        choice(main, "눌러서 열기", null, new String[]{"카드 펼치기", "시계 앱", "캘린더 앱"},
                new String[]{"card", "clock", "calendar"}, "res_tap", "card");
        slider(main, "메인 아일랜드 새로고침 간격", 1, 10, "res_interval", 1, "초");

        LinearLayout exp = card("확장 카드");
        sw(exp, "펼치기 허용", null, "res_expand", true);
        choice(exp, "카드 제목", null, TEXT_NAMES, TEXT_KEYS, "res_card_title", "hm");
        choice(exp, "카드 설명", null, TEXT_NAMES, TEXT_KEYS, "res_card_desc", "fulldate");
        choice(exp, "카드 본문", null, TEXT_NAMES, TEXT_KEYS, "res_card_body", "battery");
        choice(exp, "주요 수치", null, TEXT_NAMES, TEXT_KEYS, "res_card_value", "net");

        LinearLayout lock = card("잠금 화면");
        sw(lock, "잠금 화면에서 상시 내용 공개 표시", null, "res_lock", false);

        resetRow("res_enabled", "res_left_icon", "res_left", "res_right", "res_right_icon", "res_tap",
                "res_interval", "res_expand", "res_card_title", "res_card_desc", "res_card_body",
                "res_card_value", "res_lock");
    }

    // ---------- 상시 충전 아일랜드 ----------

    private void buildCharge() {
        title("상시 충전 아일랜드");
        LinearLayout top = card(null);
        sw(top, "사용", "충전하는 동안 계속 표시 (상시 스타 아일랜드보다 우선)", "chg_enabled", false);

        LinearLayout main = card("메인 아일랜드");
        choice(main, "왼쪽 아이콘", null, ICON_NAMES, ICON_KEYS, "chg_left_icon", "bolt");
        choice(main, "왼쪽 글자", null, TEXT_NAMES, TEXT_KEYS, "chg_left", "chgstate");
        choice(main, "오른쪽 글자", null, TEXT_NAMES, TEXT_KEYS, "chg_right", "battery");
        choice(main, "오른쪽 아이콘", null, ICON_NAMES, ICON_KEYS, "chg_right_icon", "battery");

        LinearLayout exp = card("확장 카드");
        sw(exp, "펼치기 허용", null, "chg_expand", true);
        choice(exp, "카드 설명", null, new String[]{"전력과 예상 완충 시간", "충전 상태", "배터리 온도"},
                new String[]{"power_eta", "chgstate", "temp"}, "chg_card_desc", "power_eta");
        choice(exp, "주요 수치", null, TEXT_NAMES, TEXT_KEYS, "chg_value", "battery");
        sw(exp, "배터리 진행 막대", null, "chg_progress", true);

        LinearLayout data = card("배터리 데이터");
        slider(data, "충전 새로고침 간격", 1, 10, "chg_interval", 2, "초");
        sw(data, "듀얼 셀 전력 추정", "전력 값이 셀 하나 기준이면 두 배로 추정", "chg_dual", false);

        resetRow("chg_enabled", "chg_left_icon", "chg_left", "chg_right", "chg_right_icon", "chg_expand",
                "chg_card_desc", "chg_value", "chg_progress", "chg_interval", "chg_dual");
    }

    // ---------- 준비 중 페이지 ----------

    private void buildFace() {
        title("얼굴 인식 아일랜드");
        LinearLayout c = card(null);
        c.addView(ui.pending("잠금 화면 얼굴 잠금 해제 때 아일랜드가 카드로 펼쳐지며 인식 애니메이션을 재생하는 기능입니다. 다음 업데이트에서 추가됩니다."));
    }

    private void buildWeather() {
        title("상시 스타 날씨 아일랜드");
        LinearLayout c = card(null);
        c.addView(ui.pending("기본 날씨 앱의 날씨·기온을 아일랜드에 상시 표시하는 기능입니다. 다음 업데이트에서 추가됩니다."));
    }

    // ---------- 일반 설정 ----------

    private void buildLook() {
        title("외관");
        String[] shapeN = {"둥근 사각형", "원형", "원본"};
        String[] shapeK = {"round", "circle", "orig"};

        LinearLayout ic = card("메인 아일랜드 아이콘과 글자");
        choice(ic, "메인 아일랜드 아이콘 모양", null, shapeN, shapeK, "lk_icon_shape", "round");
        choice(ic, "메인 아일랜드 커버와 프로필 사진 모양", null, new String[]{"둥근 사각형", "원형"},
                new String[]{"round", "circle"}, "lk_cover_shape", "round");
        choice(ic, "메인 아일랜드 글자 색상", null, Look.COLOR_NAMES, Look.COLOR_KEYS, "lk_text_color", "white");

        LinearLayout bg = card("메인 아일랜드 배경");
        choice(bg, "메인 아일랜드 배경", null,
                new String[]{"검정", "단색", "배경화면 색상 따라가기", "이미지 · 동적 배경(GIF)"},
                new String[]{"black", "color", "wallpaper", "image"}, "lk_pill_bg",
                sp.getBoolean("bg_enabled", false) ? "image" : "black");
        choice(bg, "단색 색상", "배경이나 카드가 「단색」일 때", Look.BG_COLOR_NAMES, Look.BG_COLOR_KEYS,
                "lk_pill_color", "charcoal");
        Ui.NavRow pick = ui.navRow("이미지 · GIF 선택", "메인 아일랜드와 카드가 「이미지」일 때 사용", "", false,
                v -> pickBackground());
        onResumeHooks.add(() -> pick.value.setText(
                new java.io.File(getFilesDir(), BgProvider.FILE_PREFIX + "island").exists() ? "선택됨" : "없음"));
        ui.addRow(bg, pick.view);
        slider(bg, "배경 어둡게", 0, 90, "bg_dim", 30, "%");

        String[] borderN = {"없음", "기본값", "흐르는 빛", "고정 밝은 테두리"};
        String[] borderK = {"none", "basic", "flow", "bright"};
        LinearLayout bd = card("메인 아일랜드 테두리 효과");
        choice(bd, "메인 아일랜드 테두리 효과", null, borderN, borderK, "lk_border", "basic");

        LinearLayout sub = card("서브 아일랜드");
        choice(sub, "서브 아일랜드 아이콘 모양", null, new String[]{"원형", "둥근 사각형"},
                new String[]{"circle", "round"}, "lk_sub_shape", "circle");
        choice(sub, "서브 아일랜드 색상", null, new String[]{"메인 아일랜드와 동일", "검정"},
                new String[]{"same", "black"}, "lk_sub_color", "same");
        sw(sub, "서브 아일랜드 테두리 효과", null, "lk_sub_border", true);

        LinearLayout cd = card("확장 카드 모양과 배경");
        autoSlider(cd, "카드 모서리", "lk_card_radius_auto", "lk_card_radius", 8, 48, 28, "dp");
        slider(cd, "카드 상단 검정 농도", 0, 100, "lk_card_top_black", 100, "%");
        choice(cd, "배경 유형", null, new String[]{"실시간 블러", "흐림 없음", "단색", "이미지"},
                new String[]{"blur", "black", "color", "image"}, "lk_card_bg", "blur");
        slider(cd, "블러 정도", 1, 100, "lk_blur", 24, "");
        slider(cd, "배경 마스크 농도", 0, 100, "lk_card_mask", 74, "%");

        LinearLayout cb = card("확장 카드 테두리와 그림자");
        choice(cb, "카드 테두리 효과", null, borderN, borderK, "lk_card_border", "basic");
        choice(cb, "카드 그림자", null, new String[]{"없음", "표준", "진하게"},
                new String[]{"none", "std", "strong"}, "lk_card_shadow", "std");

        resetRow("lk_icon_shape", "lk_cover_shape", "lk_text_color", "lk_pill_bg", "lk_pill_color", "bg_dim",
                "lk_border", "lk_sub_shape", "lk_sub_color", "lk_sub_border", "lk_card_radius_auto",
                "lk_card_radius", "lk_card_top_black", "lk_card_bg", "lk_blur", "lk_card_mask",
                "lk_card_border", "lk_card_shadow");
    }

    /** 「자동」 스위치 + 수동일 때만 보이는 슬라이더 */
    private void autoSlider(LinearLayout c, String title, String autoKey, String valKey,
                            int min, int max, int def, String unit) {
        android.view.View slider = ui.sliderRow(title + " (수동)", min, max, sp.getInt(valKey, def), unit,
                v -> sp.edit().putInt(valKey, v).apply());
        boolean auto = sp.getBoolean(autoKey, true);
        slider.setVisibility(auto ? android.view.View.GONE : android.view.View.VISIBLE);
        ui.addRow(c, ui.switchRow(title, "자동", auto, (b, on) -> {
            sp.edit().putBoolean(autoKey, on).apply();
            slider.setVisibility(on ? android.view.View.GONE : android.view.View.VISIBLE);
        }));
        c.addView(slider);
    }

    private void buildLayout() {
        title("레이아웃과 애니메이션");
        LinearLayout pos = card("위치");
        ui.addRow(pos, ui.navRow("위치 보정", null, null, false, v ->
                startActivity(new Intent(this, PageActivity.class).putExtra("page", "position"))).view);
        ui.addRow(pos, ui.navRow("가로 화면 표시", "표시 규칙에서 설정", null, false, v ->
                startActivity(new Intent(this, PageActivity.class).putExtra("page", "rules"))).view);

        LinearLayout main = card("메인 아일랜드 레이아웃");
        autoSlider(main, "메인 아일랜드 두께", "ly_thick_auto", "height", 20, 56, 32, "dp");
        autoSlider(main, "글자 크기", "ly_text_auto", "ly_text_sp", 9, 18, 13, "sp");
        autoSlider(main, "아이콘 크기", "ly_icon_auto", "ly_icon_dp", 12, 40, 24, "dp");
        slider(main, "최소 길이", 0, 100, "ly_min_len", 0, "%");
        slider(main, "최대 길이", 30, 100, "ly_max_len", 62, "%");
        slider(main, "내용과 카메라 간격", 0, 30, "ly_cam_gap", 8, "dp");
        slider(main, "내용과 가장자리 간격", 2, 30, "ly_edge", 12, "dp");
        choice(main, "메인 아일랜드 글자 위치", null, new String[]{"각각 가운데", "양 끝", "카메라 쪽"},
                new String[]{"center", "ends", "cam"}, "ly_text_pos", "center");
        sw(main, "글자가 카메라 영역 통과", "흐르는 글자가 카메라 아래를 지나감", "ly_pass_cam", false);

        LinearLayout sub = card("서브 아일랜드");
        slider(sub, "서브 아일랜드 크기", 50, 150, "ly_sub_size", 100, "%");
        slider(sub, "서브 아일랜드 간격", 0, 30, "ly_sub_gap", 8, "dp");

        LinearLayout cd = card("확장 카드");
        choice(cd, "확장 카드 위치", null, new String[]{"카메라 감싸기", "카메라 아래"},
                new String[]{"wrap", "below"}, "ly_card_pos", "below");
        slider(cd, "카드 여백", 0, 40, "ly_card_margin", 12, "dp");
        slider(cd, "카드와 카메라 간격", 0, 30, "ly_card_cam_gap", 5, "dp");

        LinearLayout an = card("공통 애니메이션");
        autoSlider(an, "애니메이션 속도", "an_auto", "an_speed", 25, 300, 100, "%");
        slider(an, "반동 강도", 0, 12, "an_bounce", 6, "dp");
        slider(an, "글자 스크롤 속도", 25, 300, "an_text_scroll", 100, "%");

        String[] transN = {"내용에 따라", "제자리 페이드", "상하 스크롤"};
        String[] transK = {"content", "fade", "scroll"};
        LinearLayout ma = card("메인 아일랜드 애니메이션");
        slider(ma, "누름 크기 변화", 0, 10, "an_press", 0, "%");
        sw(ma, "메인 아일랜드 알림 흔들림", null, "an_shake", false);
        choice(ma, "메인 아일랜드 글자 전환", null, transN, transK, "an_text_trans", "content");

        LinearLayout ca = card("확장 카드 애니메이션");
        choice(ca, "카드 글자 전환", null, transN, transK, "an_card_text_trans", "content");
        sw(ca, "적응형 버튼 누름", null, "an_adaptive_press", true);
        slider(ca, "카드 펼침 속도", 25, 300, "an_expand", 90, "%");
        slider(ca, "카드 접힘 속도", 25, 300, "an_collapse", 100, "%");
        slider(ca, "카드 표시 시 확대", 0, 20, "an_card_zoom", 4, "%");
        slider(ca, "카드 표시 시 내려옴", 0, 30, "an_card_drop", 4, "dp");

        resetRow("ly_thick_auto", "height", "ly_text_auto", "ly_text_sp", "ly_icon_auto", "ly_icon_dp",
                "ly_min_len", "ly_max_len", "ly_cam_gap", "ly_edge", "ly_text_pos", "ly_pass_cam",
                "ly_sub_size", "ly_sub_gap", "ly_card_pos", "ly_card_margin", "ly_card_cam_gap",
                "an_auto", "an_speed", "an_bounce", "an_text_scroll", "an_press", "an_shake",
                "an_text_trans", "an_card_text_trans", "an_adaptive_press", "an_expand", "an_collapse",
                "an_card_zoom", "an_card_drop");
    }

    private void buildPosition() {
        title("위치 보정");
        LinearLayout c = card("스타 아일랜드 위치");
        slider(c, "스타 아일랜드 좌우 위치", -100, 100, "x_offset", 0, "dp");
        slider(c, "스타 아일랜드 상하 위치", -20, 40, "y_offset", 0, "dp");
        page.addView(ui.caption("카메라 구멍을 기준으로 자동으로 맞춘 뒤, 남는 차이만 여기서 조절하세요."));
        resetRow("x_offset", "y_offset");
    }

    private void buildRules() {
        title("표시 규칙");
        LinearLayout c = card("표시 상황");
        sw(c, "잠금 화면 표시", null, "on_lock", false);
        sw(c, "가로 화면 표시", null, "show_landscape", false);
        resetRow("on_lock", "show_landscape");
    }

    // ---------- 모듈 · 권한 · 표시 방식 ----------

    private void buildGeneral() {
        title("모듈과 권한");
        LinearLayout c1 = card(null);
        sw(c1, "스타 아일랜드 켜기", "모든 아일랜드 기능 전체 스위치", "enabled", true);
        ui.addRow(c1, ui.choiceRow("알림 표시 방식", null,
                new String[]{"B · 직접 그리는 아일랜드 (LSPosed)", "A · ColorOS 실시간 알림"},
                new String[]{Prefs.MODE_DRAW, Prefs.MODE_LIVE}, sp, "mode", Prefs.MODE_DRAW, null).view);

        LinearLayout c2 = card("권한");
        ui.addRow(c2, ui.navRow("LSPosed 모듈", "적용 범위: 시스템 UI",
                Prefs.moduleActive ? "활성화됨" : "꺼짐", false, v -> { }).view);
        Ui.NavRow listener = ui.navRow("알림 접근", "A 방식에 필요", "", false,
                v -> startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
        onResumeHooks.add(() -> listener.value.setText(listenerGranted() ? "허용됨" : "허용 안 됨"));
        ui.addRow(c2, listener.view);
        ui.addRow(c2, ui.navRow("실시간 알림 허용", "A 방식: 이 앱의 실시간 알림을 켜 주세요", null, false,
                v -> startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()))).view);

        LinearLayout c3 = card("확인");
        ui.addRow(c3, ui.navRow("테스트 알림 보내기", null, null, true, v -> sendTest(false)).view);
        ui.addRow(c3, ui.navRow("인증번호 테스트 알림", null, null, true, v -> sendTest(true)).view);
        page.addView(ui.caption("처음 설치한 뒤나 업데이트 후에는 홈 오른쪽 위 ↻로 시스템 UI를 재시작하세요. AstraFlow 등 다른 아일랜드 모듈과 함께 켜면 서로 겹칠 수 있습니다."));
    }

    private boolean listenerGranted() {
        NotificationManager nm = getSystemService(NotificationManager.class);
        return nm.isNotificationListenerAccessGranted(new ComponentName(this, MirrorService.class));
    }

    private void sendTest(boolean otp) {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            return;
        }
        Prefs.setApp(this, "apps", getPackageName(), true);
        if (otp) Prefs.setApp(this, "apps_otp", getPackageName(), true);
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel(
                "test", "테스트", NotificationManager.IMPORTANCE_HIGH));
        PendingIntent pi = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class), PendingIntent.FLAG_IMMUTABLE);
        int code = 100000 + (int) (System.currentTimeMillis() % 900000);
        Notification n = new Notification.Builder(this, "test")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(otp ? "인증번호" : "알림 아일랜드")
                .setContentText(otp ? "[테스트] 인증번호는 [" + code + "] 입니다. 타인에게 알려주지 마세요."
                        : "테스트 알림 " + (System.currentTimeMillis() % 1000) + " — 아일랜드에 보이면 정상입니다")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build();
        nm.notify((int) (System.currentTimeMillis() % 100000), n);
        Toast.makeText(this, "테스트 알림을 보냈습니다", Toast.LENGTH_SHORT).show();
    }

    // ---------- 배경 선택 ----------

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
            boolean ok;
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
            if (ok) {
                out.delete();
                ok = tmp.renameTo(out);
            }
            final boolean done = ok;
            runOnUiThread(() -> {
                if (done) {
                    sp.edit().putLong("bg_ver", System.currentTimeMillis())
                            .putBoolean("bg_enabled", true).putString("lk_pill_bg", "image").apply();
                    Toast.makeText(this, "배경을 적용했습니다", Toast.LENGTH_SHORT).show();
                    recreate();
                } else {
                    Toast.makeText(this, "이미지를 가져오지 못했습니다 (30MB 이하만 가능)", Toast.LENGTH_LONG).show();
                }
            });
        }).start();
    }
}
