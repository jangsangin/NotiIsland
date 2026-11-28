package com.notiisland;

import android.content.SharedPreferences;

/** 「외관」과 「레이아웃과 애니메이션」 설정 묶음. 시스템 UI 쪽에서 매 갱신마다 만든다. */
final class Look {
    // 외관 › 메인 아일랜드 아이콘과 글자
    String iconShape = "round", coverShape = "round";
    int textColor = 0xFFFFFFFF;
    // 외관 › 메인 아일랜드 배경 / 테두리
    String pillBg = "black";
    int pillColor = 0xFF2C2C2E;
    String border = "basic";
    // 외관 › 서브 아일랜드
    String subShape = "circle";
    boolean subColorSame = true, subBorder = true;
    // 외관 › 확장 카드
    boolean cardRadiusAuto = true;
    int cardRadius = 28, cardTopBlack = 100, blur = 24, cardMask = 74;
    String cardBg = "blur", cardBorder = "basic", cardShadow = "std";
    // 레이아웃 › 위치
    int xOff, yOff;
    // 레이아웃 › 메인 아일랜드
    boolean thickAuto = true, textAuto = true, iconAuto = true, passCam;
    int thickDp = 32, iconDp = 24, minLen = 0, maxLen = 62, camGapDp = 8, edgeDp = 12;
    float textSp = 13f;
    String textPos = "center";
    // 레이아웃 › 서브 아일랜드
    int subSize = 100, subGap = 8;
    // 레이아웃 › 확장 카드
    String cardPos = "below";
    int cardMargin = 12, cardCamGap = 5;
    // 애니메이션
    boolean animAuto = true, shake, adaptivePress = true;
    int animSpeed = 100, bounce = 6, textScroll = 100, press = 0;
    String textTrans = "content", cardTextTrans = "content";
    int expandSpeed = 90, collapseSpeed = 100, cardZoom = 4, cardDrop = 4;

    String sig = "";

    static final String[] COLOR_KEYS = {"white", "gray", "blue", "yellow", "green", "pink"};
    static final String[] COLOR_NAMES = {"흰색", "연한 회색", "하늘색", "노란색", "연두색", "분홍색"};
    static final int[] COLOR_VALUES = {0xFFFFFFFF, 0xFFC7C7CC, 0xFF8AC7FF, 0xFFFFD60A, 0xFFB4F07A, 0xFFFF9EC7};

    static final String[] BG_COLOR_KEYS = {"charcoal", "navy", "purple", "wine", "forest"};
    static final String[] BG_COLOR_NAMES = {"진회색", "남색", "보라색", "와인색", "숲색"};
    static final int[] BG_COLOR_VALUES = {0xFF2C2C2E, 0xFF1C2541, 0xFF3A1F5D, 0xFF4A1C24, 0xFF173A2B};

    private static int pick(String key, String[] keys, int[] values, int def) {
        for (int i = 0; i < keys.length; i++) if (keys[i].equals(key)) return values[i];
        return def;
    }

    static Look from(SharedPreferences p) {
        Look l = new Look();
        l.iconShape = p.getString("lk_icon_shape", "round");
        l.coverShape = p.getString("lk_cover_shape", "round");
        l.textColor = pick(p.getString("lk_text_color", "white"), COLOR_KEYS, COLOR_VALUES, 0xFFFFFFFF);
        String bgDefault = p.getBoolean("bg_enabled", false) ? "image" : "black";
        l.pillBg = p.getString("lk_pill_bg", bgDefault);
        l.pillColor = pick(p.getString("lk_pill_color", "charcoal"), BG_COLOR_KEYS, BG_COLOR_VALUES, 0xFF2C2C2E);
        l.border = p.getString("lk_border", "basic");
        l.subShape = p.getString("lk_sub_shape", "circle");
        l.subColorSame = "same".equals(p.getString("lk_sub_color", "same"));
        l.subBorder = p.getBoolean("lk_sub_border", true);
        l.cardRadiusAuto = p.getBoolean("lk_card_radius_auto", true);
        l.cardRadius = p.getInt("lk_card_radius", 28);
        l.cardTopBlack = p.getInt("lk_card_top_black", 100);
        l.cardBg = p.getString("lk_card_bg", "blur");
        l.blur = p.getInt("lk_blur", 24);
        l.cardMask = p.getInt("lk_card_mask", 74);
        l.cardBorder = p.getString("lk_card_border", "basic");
        l.cardShadow = p.getString("lk_card_shadow", "std");

        l.xOff = p.getInt("x_offset", 0);
        l.yOff = p.getInt("y_offset", 0);
        l.thickAuto = p.getBoolean("ly_thick_auto", true);
        l.thickDp = p.getInt("height", 32);
        l.textAuto = p.getBoolean("ly_text_auto", true);
        l.textSp = p.getInt("ly_text_sp", 13);
        l.iconAuto = p.getBoolean("ly_icon_auto", true);
        l.iconDp = p.getInt("ly_icon_dp", 24);
        l.minLen = p.getInt("ly_min_len", 0);
        l.maxLen = p.getInt("ly_max_len", 62);
        l.camGapDp = p.getInt("ly_cam_gap", 8);
        l.edgeDp = p.getInt("ly_edge", 12);
        l.textPos = p.getString("ly_text_pos", "center");
        l.passCam = p.getBoolean("ly_pass_cam", false);
        l.subSize = p.getInt("ly_sub_size", 100);
        l.subGap = p.getInt("ly_sub_gap", 8);
        l.cardPos = p.getString("ly_card_pos", "below");
        l.cardMargin = p.getInt("ly_card_margin", 12);
        l.cardCamGap = p.getInt("ly_card_cam_gap", 5);

        l.animAuto = p.getBoolean("an_auto", true);
        l.animSpeed = p.getInt("an_speed", 100);
        l.bounce = p.getInt("an_bounce", 6);
        l.textScroll = p.getInt("an_text_scroll", 100);
        l.press = p.getInt("an_press", 0);
        l.shake = p.getBoolean("an_shake", false);
        l.textTrans = p.getString("an_text_trans", "content");
        l.cardTextTrans = p.getString("an_card_text_trans", "content");
        l.adaptivePress = p.getBoolean("an_adaptive_press", true);
        l.expandSpeed = p.getInt("an_expand", 90);
        l.collapseSpeed = p.getInt("an_collapse", 100);
        l.cardZoom = p.getInt("an_card_zoom", 4);
        l.cardDrop = p.getInt("an_card_drop", 4);

        // 알약 모양에 영향을 주는 값만 묶어서, 바뀌었을 때 상시 알약을 다시 그린다
        l.sig = l.iconShape + l.coverShape + l.textColor + l.pillBg + l.pillColor + l.border
                + l.subShape + l.subColorSame + l.subBorder + l.xOff + "," + l.yOff + l.thickAuto + l.thickDp
                + l.textAuto + l.textSp + l.iconAuto + l.iconDp + l.minLen + "," + l.maxLen + ","
                + l.camGapDp + "," + l.edgeDp + l.textPos + l.passCam + l.press;
        return l;
    }
}
