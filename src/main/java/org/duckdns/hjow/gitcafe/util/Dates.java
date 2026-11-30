package org.duckdns.hjow.gitcafe.util;

import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * 화면에 날짜와 시각을 표시하는 유틸리티 클래스. 서버의 기본 시간대를 쓴다.
 */
public final class Dates {

    /** 화면 표시 형식. (예: 2026-11-30 14:05) */
    private static final String PATTERN = "yyyy-MM-dd HH:mm";

    /** 초까지 보여주는 화면 표시 형식. 로그 조회 화면에 쓴다. (예: 2026-11-30 14:05:09) */
    private static final String PATTERN_SECONDS = "yyyy-MM-dd HH:mm:ss";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Dates() {
    }

    /**
     * 날짜를 "yyyy-MM-dd HH:mm" 형식으로 바꾼다.
     *
     * @param date 날짜 (java.sql.Timestamp 도 된다). null 이면 빈 문자열.
     * @return 형식에 맞춘 문자열
     */
    public static String format(Date date) {
        if (date == null) {
            return "";
        }
        // SimpleDateFormat 은 여러 스레드가 함께 쓰면 안전하지 않으므로 매번 만든다.
        return new SimpleDateFormat(PATTERN).format(date);
    }

    /**
     * 날짜를 "yyyy-MM-dd HH:mm:ss" 형식으로 바꾼다. 로그처럼 초 단위가 필요한 곳에 쓴다.
     *
     * @param date 날짜 (java.sql.Timestamp 도 된다). null 이면 빈 문자열.
     * @return 형식에 맞춘 문자열
     */
    public static String formatSeconds(Date date) {
        if (date == null) {
            return "";
        }
        return new SimpleDateFormat(PATTERN_SECONDS).format(date);
    }
}
