package org.duckdns.hjow.gitcafe.db;

import java.sql.Timestamp;

/**
 * GC_POST 테이블의 행 하나(게시글 하나)와 작성자 닉네임을 나타내는 읽기 전용 객체. {@link PostDao} 가 만든다.
 */
public final class Post {

    /** 게시글 일련번호 (PK). */
    private final long postNo;

    /** 게시판 일련번호. */
    private final long boardNo;

    /** 제목. */
    private final String title;

    /** 본문 (Markdown 원문). */
    private final String content;

    /** 작성자 닉네임. 작성자가 삭제되었으면 null. */
    private final String authorNickname;

    /** 작성 일시. */
    private final Timestamp createdAt;

    /**
     * 게시글 객체를 만든다.
     *
     * @param postNo         게시글 일련번호
     * @param boardNo        게시판 일련번호
     * @param title          제목
     * @param content        본문 (Markdown 원문)
     * @param authorNickname 작성자 닉네임. 작성자가 삭제되었으면 null.
     * @param createdAt      작성 일시
     */
    public Post(long postNo, long boardNo, String title, String content, String authorNickname, Timestamp createdAt) {
        this.postNo = postNo;
        this.boardNo = boardNo;
        this.title = title;
        this.content = content == null ? "" : content;
        this.authorNickname = authorNickname;
        this.createdAt = createdAt;
    }

    /**
     * 게시글 일련번호를 반환한다.
     *
     * @return 게시글 일련번호
     */
    public long getPostNo() {
        return postNo;
    }

    /**
     * 게시판 일련번호를 반환한다.
     *
     * @return 게시판 일련번호
     */
    public long getBoardNo() {
        return boardNo;
    }

    /**
     * 제목을 반환한다.
     *
     * @return 제목
     */
    public String getTitle() {
        return title;
    }

    /**
     * 본문(Markdown 원문)을 반환한다.
     *
     * @return 본문. 없으면 빈 문자열.
     */
    public String getContent() {
        return content;
    }

    /**
     * 작성자 닉네임을 반환한다.
     *
     * @return 작성자 닉네임. 작성자가 삭제되었으면 null.
     */
    public String getAuthorNickname() {
        return authorNickname;
    }

    /**
     * 작성 일시를 반환한다.
     *
     * @return 작성 일시
     */
    public Timestamp getCreatedAt() {
        return createdAt;
    }
}
