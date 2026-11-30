package org.duckdns.hjow.gitcafe.repo;

/**
 * 사용자가 저장소 하나에 대해 갖는 역할. {@link RepoAccess#roleOf} 로 정한다.
 *
 * <ul>
 *   <li>읽기(저장소 페이지, clone, fetch, pull): NONE 을 뺀 모든 역할</li>
 *   <li>쓰기(push): PUSH, OWNER, MASTER</li>
 *   <li>저장소 설정(사용자 관리, 삭제): OWNER 만 (마스터 관리자는 관리 메뉴에서 관리한다)</li>
 * </ul>
 */
public enum RepoRole {

    /** 권한 없음. */
    NONE("권한 없음"),

    /** 읽기 전용 권한을 받은 사용자. */
    READ("읽기 전용"),

    /** 푸시 허용 권한을 받은 사용자. */
    PUSH("푸시 허용"),

    /** 저장소 소유자. */
    OWNER("소유자"),

    /** 마스터 관리자 (소유자가 아닌 경우). */
    MASTER("마스터 관리자");

    /** 화면에 보여줄 한글 이름. */
    private final String label;

    /**
     * 역할을 정의한다.
     *
     * @param label 화면에 보여줄 한글 이름
     */
    RepoRole(String label) {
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
     * 저장소를 읽을 수 있는지 확인한다. (저장소 페이지 보기, clone, fetch, pull)
     *
     * @return 읽을 수 있으면 true
     */
    public boolean canRead() {
        return this != NONE;
    }

    /**
     * 저장소에 push 할 수 있는지 확인한다.
     *
     * @return push 할 수 있으면 true
     */
    public boolean canPush() {
        return this == PUSH || this == OWNER || this == MASTER;
    }

    /**
     * 저장소 소유자인지 확인한다. 저장소 설정 버튼과 설정 화면은 소유자에게만 허용한다.
     *
     * @return 소유자이면 true
     */
    public boolean isOwner() {
        return this == OWNER;
    }
}
