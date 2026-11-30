package org.duckdns.hjow.gitcafe.db;

import java.sql.Timestamp;

/**
 * 저장소에 권한을 받은 사용자 한 명. GC_REPO_PERM 의 행과 그 사용자의 ID, 닉네임을 함께 담는다. {@link RepoPermDao} 가 만든다.
 */
public final class RepoPermission {

    /** 사용자 일련번호. */
    private final long userNo;

    /** 사용자 로그인 ID. */
    private final String userId;

    /** 사용자 닉네임. */
    private final String nickname;

    /** 권한 종류. */
    private final PermType type;

    /** 권한을 준 일시. */
    private final Timestamp createdAt;

    /**
     * 권한 객체를 만든다.
     *
     * @param userNo    사용자 일련번호
     * @param userId    로그인 ID
     * @param nickname  닉네임
     * @param type      권한 종류
     * @param createdAt 권한을 준 일시
     */
    public RepoPermission(long userNo, String userId, String nickname, PermType type, Timestamp createdAt) {
        this.userNo = userNo;
        this.userId = userId;
        this.nickname = nickname;
        this.type = type;
        this.createdAt = createdAt;
    }

    /**
     * 사용자 일련번호를 반환한다.
     *
     * @return 사용자 일련번호
     */
    public long getUserNo() {
        return userNo;
    }

    /**
     * 로그인 ID 를 반환한다.
     *
     * @return 로그인 ID
     */
    public String getUserId() {
        return userId;
    }

    /**
     * 닉네임을 반환한다.
     *
     * @return 닉네임
     */
    public String getNickname() {
        return nickname;
    }

    /**
     * 권한 종류를 반환한다.
     *
     * @return 권한 종류
     */
    public PermType getType() {
        return type;
    }

    /**
     * 권한을 준 일시를 반환한다.
     *
     * @return 일시
     */
    public Timestamp getCreatedAt() {
        return createdAt;
    }
}
