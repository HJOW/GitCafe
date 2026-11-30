package org.duckdns.hjow.gitcafe.db;

import java.sql.Timestamp;

/**
 * GC_USER 테이블의 행 하나(사용자 한 명)를 나타내는 읽기 전용 객체. {@link UserDao} 가 만든다.
 *
 * <p>값을 바꾸려면 이 객체를 고치지 않고 {@link UserDao} 의 수정 메소드를 호출한 뒤 다시 조회한다.</p>
 */
public final class User {

    /** 사용자 일련번호 (PK). */
    private final long userNo;

    /** 로그인 ID. 대소문자를 구분하지 않고 고유하다. */
    private final String userId;

    /** 닉네임. 대소문자를 구분하지 않고 고유하다. */
    private final String nickname;

    /** 이메일. 마스터 관리자만 null 일 수 있다. */
    private final String email;

    /** 비밀번호 해시 (16진수). */
    private final String pwHash;

    /** 비밀번호 salt (16진수). */
    private final String pwSalt;

    /** 비밀번호 해시의 PBKDF2 반복 횟수. */
    private final int pwIterations;

    /** 마스터 관리자이면 true. */
    private final boolean master;

    /** 잠긴 사용자이면 true. 잠긴 사용자는 웹 로그인과 git 접근이 모두 막힌다. */
    private final boolean locked;

    /** 생성 일시. */
    private final Timestamp createdAt;

    /** 마지막 수정 일시. */
    private final Timestamp updatedAt;

    /**
     * 사용자 객체를 만든다. {@link UserDao} 가 조회 결과로 만든다.
     *
     * @param userNo       사용자 일련번호
     * @param userId       로그인 ID
     * @param nickname     닉네임
     * @param email        이메일. 없으면 null.
     * @param pwHash       비밀번호 해시
     * @param pwSalt       비밀번호 salt
     * @param pwIterations PBKDF2 반복 횟수
     * @param master       마스터 관리자 여부
     * @param locked       잠금 여부
     * @param createdAt    생성 일시
     * @param updatedAt    마지막 수정 일시
     */
    public User(long userNo, String userId, String nickname, String email, String pwHash, String pwSalt,
            int pwIterations, boolean master, boolean locked, Timestamp createdAt, Timestamp updatedAt) {
        this.userNo = userNo;
        this.userId = userId;
        this.nickname = nickname;
        this.email = email;
        this.pwHash = pwHash;
        this.pwSalt = pwSalt;
        this.pwIterations = pwIterations;
        this.master = master;
        this.locked = locked;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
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
     * 로그인 ID 를 반환한다. 등록할 때 입력한 대소문자 그대로이다.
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
     * 이메일을 반환한다.
     *
     * @return 이메일. 등록되지 않았으면 null.
     */
    public String getEmail() {
        return email;
    }

    /**
     * 비밀번호 해시를 반환한다.
     *
     * @return 16진수 해시
     */
    public String getPwHash() {
        return pwHash;
    }

    /**
     * 비밀번호 salt 를 반환한다.
     *
     * @return 16진수 salt
     */
    public String getPwSalt() {
        return pwSalt;
    }

    /**
     * 비밀번호 해시의 반복 횟수를 반환한다.
     *
     * @return PBKDF2 반복 횟수
     */
    public int getPwIterations() {
        return pwIterations;
    }

    /**
     * 마스터 관리자인지 확인한다.
     *
     * @return 마스터 관리자이면 true
     */
    public boolean isMaster() {
        return master;
    }

    /**
     * 잠긴 사용자인지 확인한다.
     *
     * @return 잠겨 있으면 true
     */
    public boolean isLocked() {
        return locked;
    }

    /**
     * 생성 일시를 반환한다.
     *
     * @return 생성 일시
     */
    public Timestamp getCreatedAt() {
        return createdAt;
    }

    /**
     * 마지막 수정 일시를 반환한다.
     *
     * @return 마지막 수정 일시
     */
    public Timestamp getUpdatedAt() {
        return updatedAt;
    }
}
