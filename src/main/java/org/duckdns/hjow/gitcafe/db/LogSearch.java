package org.duckdns.hjow.gitcafe.db;

import java.time.LocalDate;

import org.duckdns.hjow.gitcafe.log.LogLevel;
import org.duckdns.hjow.gitcafe.log.LogType;

/**
 * 로그 조회 화면의 검색 조건. {@link LogDao} 에 넘긴다. 값이 null 이거나 비어 있는 조건은 쓰지 않는다.
 *
 * <ul>
 *   <li>유형: 지정한 유형의 로그만</li>
 *   <li>심각도: 지정한 심각도의 로그만</li>
 *   <li>기간: 시작일 0시부터 종료일 24시 전까지 (서버 시간대 기준, 양쪽 끝 날짜 포함)</li>
 *   <li>키워드: 메시지, 사용자 ID, 접속자 IP 중 하나에 들어 있으면 (대소문자 구분 없음)</li>
 * </ul>
 */
public final class LogSearch {

    /** 키워드의 최대 길이. 더 길면 잘라서 쓴다. */
    public static final int MAX_KEYWORD_LENGTH = 100;

    /** 로그 유형. null 이면 전체. */
    private final LogType type;

    /** 심각도. null 이면 전체. */
    private final LogLevel level;

    /** 기간 시작일. null 이면 제한 없음. */
    private final LocalDate from;

    /** 기간 종료일. null 이면 제한 없음. */
    private final LocalDate to;

    /** 키워드. 빈 문자열이면 쓰지 않는다. */
    private final String keyword;

    /**
     * 검색 조건을 만든다.
     *
     * @param type    로그 유형. null 이면 전체.
     * @param level   심각도. null 이면 전체.
     * @param from    기간 시작일. null 이면 제한 없음.
     * @param to      기간 종료일. null 이면 제한 없음.
     * @param keyword 키워드. null 이거나 비어 있으면 쓰지 않는다. 앞뒤 공백은 지우고 최대 길이를 넘으면 자른다.
     */
    public LogSearch(LogType type, LogLevel level, LocalDate from, LocalDate to, String keyword) {
        this.type = type;
        this.level = level;
        this.from = from;
        this.to = to;
        String trimmed = keyword == null ? "" : keyword.trim();
        this.keyword = trimmed.length() > MAX_KEYWORD_LENGTH ? trimmed.substring(0, MAX_KEYWORD_LENGTH) : trimmed;
    }

    /**
     * 로그 유형 조건을 반환한다.
     *
     * @return 로그 유형. 전체이면 null.
     */
    public LogType getType() {
        return type;
    }

    /**
     * 심각도 조건을 반환한다.
     *
     * @return 심각도. 전체이면 null.
     */
    public LogLevel getLevel() {
        return level;
    }

    /**
     * 기간 시작일을 반환한다.
     *
     * @return 시작일. 제한이 없으면 null.
     */
    public LocalDate getFrom() {
        return from;
    }

    /**
     * 기간 종료일을 반환한다.
     *
     * @return 종료일. 제한이 없으면 null.
     */
    public LocalDate getTo() {
        return to;
    }

    /**
     * 키워드를 반환한다.
     *
     * @return 키워드. 쓰지 않으면 빈 문자열.
     */
    public String getKeyword() {
        return keyword;
    }
}
