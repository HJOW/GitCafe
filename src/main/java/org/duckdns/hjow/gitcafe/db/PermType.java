package org.duckdns.hjow.gitcafe.db;

/**
 * 저장소 접근 권한의 종류. GC_REPO_PERM 테이블의 PERM_TYPE 컬럼에 이름 그대로 저장된다.
 *
 * <p>소유자와 마스터 관리자는 권한 행이 없어도 모든 권한이 있으므로 이 값을 쓰지 않는다.</p>
 */
public enum PermType {

    /** 읽기 전용: clone, fetch, pull 과 저장소 페이지 보기. */
    READ("읽기 전용"),

    /** 푸시 허용: 읽기 전용 권한에 더해 push. */
    PUSH("푸시 허용");

    /** 화면에 보여줄 한글 이름. */
    private final String label;

    /**
     * 권한 종류를 정의한다.
     *
     * @param label 화면에 보여줄 한글 이름
     */
    PermType(String label) {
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

    /**
     * 문자열을 권한 종류로 바꾼다. 폼에서 받은 값을 검사할 때 쓴다.
     *
     * @param value 권한 이름 (READ 또는 PUSH)
     * @return 권한 종류. 알 수 없는 값이면 null.
     */
    public static PermType parse(String value) {
        for (PermType type : values()) {
            if (type.name().equals(value)) {
                return type;
            }
        }
        return null;
    }
}
