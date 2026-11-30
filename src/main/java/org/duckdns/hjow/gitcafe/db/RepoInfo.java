package org.duckdns.hjow.gitcafe.db;

import java.sql.Timestamp;

/**
 * GC_REPO 테이블의 행 하나(저장소 하나)와 소유자 닉네임을 나타내는 읽기 전용 객체. {@link RepoDao} 가 만든다.
 *
 * <p>저장소의 실제 파일(bare 저장소)은 ~/.gitcafe/repos/{@link #getRepoId()}.git 에 있다.
 * 디렉토리 경로를 만들 때는 주소에서 받은 값이 아니라 반드시 이 객체의 고유ID(DB 에 저장된 대소문자 그대로)를 쓴다.</p>
 */
public final class RepoInfo {

    /** 저장소 일련번호 (PK). */
    private final long repoNo;

    /** 고유ID. 대소문자를 구분하지 않고 고유하다. */
    private final String repoId;

    /** 저장소 이름. 중복될 수 있다. */
    private final String name;

    /** 저장소 설명. 없으면 빈 문자열. */
    private final String description;

    /** 소유자 사용자 일련번호. */
    private final long ownerNo;

    /** 소유자 닉네임. */
    private final String ownerNickname;

    /** 생성 일시. */
    private final Timestamp createdAt;

    /**
     * 저장소 객체를 만든다.
     *
     * @param repoNo        저장소 일련번호
     * @param repoId        고유ID
     * @param name          이름
     * @param description   설명
     * @param ownerNo       소유자 일련번호
     * @param ownerNickname 소유자 닉네임
     * @param createdAt     생성 일시
     */
    public RepoInfo(long repoNo, String repoId, String name, String description, long ownerNo, String ownerNickname,
            Timestamp createdAt) {
        this.repoNo = repoNo;
        this.repoId = repoId;
        this.name = name;
        this.description = description == null ? "" : description;
        this.ownerNo = ownerNo;
        this.ownerNickname = ownerNickname;
        this.createdAt = createdAt;
    }

    /**
     * 저장소 일련번호를 반환한다.
     *
     * @return 저장소 일련번호
     */
    public long getRepoNo() {
        return repoNo;
    }

    /**
     * 고유ID 를 반환한다. 등록할 때 입력한 대소문자 그대로이다.
     *
     * @return 고유ID
     */
    public String getRepoId() {
        return repoId;
    }

    /**
     * 저장소 이름을 반환한다.
     *
     * @return 이름
     */
    public String getName() {
        return name;
    }

    /**
     * 저장소 설명을 반환한다.
     *
     * @return 설명. 없으면 빈 문자열.
     */
    public String getDescription() {
        return description;
    }

    /**
     * 소유자의 사용자 일련번호를 반환한다.
     *
     * @return 소유자 일련번호
     */
    public long getOwnerNo() {
        return ownerNo;
    }

    /**
     * 소유자 닉네임을 반환한다.
     *
     * @return 소유자 닉네임
     */
    public String getOwnerNickname() {
        return ownerNickname;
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
     * 메뉴와 제목에 쓰는 "소유자닉네임/저장소이름" 형식의 표시 이름을 반환한다.
     *
     * @return 표시 이름 (이스케이프 전)
     */
    public String getDisplayName() {
        return ownerNickname + "/" + name;
    }
}
