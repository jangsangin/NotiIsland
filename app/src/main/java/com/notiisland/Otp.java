package com.notiisland;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** 알림 글자에서 인증번호를 찾는다. 키워드가 있고 4~8자리 숫자가 있을 때만 인식. */
final class Otp {
    private static final Pattern KEYWORD = Pattern.compile(
            "인증|승인|확인\\s*번호|보안\\s*코드|일회용|비밀번호|코드|otp|verification|verify|passcode|code|验证码|校验码|动态密码",
            Pattern.CASE_INSENSITIVE);
    // 앞뒤에 숫자·하이픈·마침표·쉼표가 붙은 숫자(전화번호, 금액, 날짜)는 제외
    private static final Pattern NUMBER = Pattern.compile("(?<![0-9\\-.,:/])([0-9]{4,8})(?![0-9\\-.,:/])");

    private Otp() {}

    static String find(CharSequence... parts) {
        StringBuilder sb = new StringBuilder();
        for (CharSequence p : parts) if (p != null) sb.append(p).append(' ');
        String s = sb.toString();
        if (!KEYWORD.matcher(s).find()) return null;
        Matcher m = NUMBER.matcher(s);
        while (m.find()) {
            String code = m.group(1);
            int end = m.end();
            String after = s.substring(end, Math.min(s.length(), end + 2)).toLowerCase(Locale.ROOT);
            if (after.startsWith("원") || after.startsWith("년") || after.startsWith("월")
                    || after.startsWith("일") || after.startsWith("시") || after.startsWith("분")) continue;
            return code;
        }
        return null;
    }
}
