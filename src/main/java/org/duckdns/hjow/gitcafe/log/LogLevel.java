package org.duckdns.hjow.gitcafe.log;

/**
 * DB 에 저장하는 로그의 심각도. GC_LOG 테이블의 LOG_LEVEL 컬럼에 이름 그대로 저장된다.
 */
public enum LogLevel {

    /** 정상적인 동작 기록. (예: 로그인 성공, push 완료) */
    INFO,

    /** 주의가 필요한 기록. (예: 로그인 실패, 차단, 권한 없는 접근) */
    WARN,

    /** 오류 기록. */
    ERROR
}
