package org.duckdns.hjow.gitcafe.log;

/**
 * DB 에 저장하는 로그의 유형. GC_LOG 테이블의 LOG_TYPE 컬럼에 이름 그대로 저장된다.
 *
 * <p>로그 조회 화면에서 이 유형으로 필터링한다.</p>
 */
public enum LogType {

    /** 인증 관련 로그: 로그인 성공, 로그인 실패, 차단, 로그아웃, git 인증 실패. */
    AUTH("인증"),

    /** git 접근 로그: clone/fetch, push. */
    GIT("Git"),

    /** 관리 작업 감사 기록: 사용자, 저장소, 게시판, 설정 변경, 토큰 발급과 무효화 등. */
    ADMIN("관리"),

    /** 처리 중 발생한 오류. */
    ERROR("오류");

    /** 화면에 보여줄 한글 이름. */
    private final String label;

    /**
     * 로그 유형을 정의한다.
     *
     * @param label 화면에 보여줄 한글 이름
     */
    LogType(String label) {
        this.label = label;
    }

    /**
     * 화면에 보여줄 한글 이름을 반환한다.
     *
     * @return 한글 이름
     */
    public String getLabel() {
        return label;
    }
}
