package org.duckdns.hjow.gitcafe.db;

import java.sql.Timestamp;

/**
 * GC_LOG 테이블의 행 하나(DB 로그 한 건)를 나타내는 읽기 전용 객체. {@link LogDao} 가 만든다.
 *
 * <p>목록 조회 결과에는 상세 내용을 넣지 않는다. ({@link #getDetail()} 가 null) 상세 내용이 있는지는
 * {@link #hasDetail()} 로 알 수 있고, 내용은 {@link LogDao#findByNo(java.sql.Connection, long)} 로 다시 읽는다.</p>
 */
public final class LogEntry {

    /** 로그 일련번호 (PK). */
    private final long logNo;

    /** 로그 유형 이름. (AUTH, GIT, ADMIN, ERROR) */
    private final String type;

    /** 심각도 이름. (INFO, WARN, ERROR) */
    private final String level;

    /** 관련 사용자 ID. 없으면 null. */
    private final String userId;

    /** 접속자 IP. 없으면 null. */
    private final String clientIp;

    /** 한 줄 요약 메시지. */
    private final String message;

    /** 상세 내용(스택 트레이스 등). 없거나 목록 조회 결과이면 null. */
    private final String detail;

    /** 상세 내용이 있으면 true. */
    private final boolean hasDetail;

    /** 기록 일시. */
    private final Timestamp createdAt;

    /**
     * 로그 객체를 만든다.
     *
     * @param logNo     로그 일련번호
     * @param type      로그 유형 이름
     * @param level     심각도 이름
     * @param userId    관련 사용자 ID. 없으면 null.
     * @param clientIp  접속자 IP. 없으면 null.
     * @param message   한 줄 요약 메시지
     * @param detail    상세 내용. 없거나 읽지 않았으면 null.
     * @param hasDetail 상세 내용이 있으면 true
     * @param createdAt 기록 일시
     */
    public LogEntry(long logNo, String type, String level, String userId, String clientIp, String message,
            String detail, boolean hasDetail, Timestamp createdAt) {
        this.logNo = logNo;
        this.type = type;
        this.level = level;
        this.userId = userId;
        this.clientIp = clientIp;
        this.message = message == null ? "" : message;
        this.detail = detail;
        this.hasDetail = hasDetail;
        this.createdAt = createdAt;
    }

    /**
     * 로그 일련번호를 반환한다.
     *
     * @return 로그 일련번호
     */
    public long getLogNo() {
        return logNo;
    }

    /**
     * 로그 유형 이름을 반환한다.
     *
     * @return 유형 이름 (AUTH, GIT, ADMIN, ERROR)
     */
    public String getType() {
        return type;
    }

    /**
     * 심각도 이름을 반환한다.
     *
     * @return 심각도 이름 (INFO, WARN, ERROR)
     */
    public String getLevel() {
        return level;
    }

    /**
     * 관련 사용자 ID 를 반환한다.
     *
     * @return 사용자 ID. 없으면 null.
     */
    public String getUserId() {
        return userId;
    }

    /**
     * 접속자 IP 를 반환한다.
     *
     * @return 접속자 IP. 없으면 null.
     */
    public String getClientIp() {
        return clientIp;
    }

    /**
     * 한 줄 요약 메시지를 반환한다.
     *
     * @return 메시지. 없으면 빈 문자열.
     */
    public String getMessage() {
        return message;
    }

    /**
     * 상세 내용을 반환한다.
     *
     * @return 상세 내용. 없거나 목록 조회 결과이면 null.
     */
    public String getDetail() {
        return detail;
    }

    /**
     * 상세 내용이 있는지 확인한다.
     *
     * @return 상세 내용이 있으면 true
     */
    public boolean hasDetail() {
        return hasDetail;
    }

    /**
     * 기록 일시를 반환한다.
     *
     * @return 기록 일시
     */
    public Timestamp getCreatedAt() {
        return createdAt;
    }
}
