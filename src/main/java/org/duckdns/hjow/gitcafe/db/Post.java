package org.duckdns.hjow.gitcafe.db;

import java.sql.Timestamp;

/**
 * GC_POST 테이블의 행 하나(게시글 하나)와 작성자 닉네임을 나타내는 읽기 전용 객체. {@link PostDao} 가 만든다.
 *
 * <p>게시글 목록을 조회할 때는 본문을 읽지 않으므로 {@link #getContent()} 가 빈 문자열이다.
 * 본문이 필요하면 {@link PostDao#findByNo(java.sql.Connection, long)} 로 다시 조회한다.</p>
 */
public final class Post {

    /** 게시글 일련번호 (PK). */
    private final long postNo;

    /** 게시판 일련번호. */
    private final long boardNo;

    /** 제목. */
    private final String title;

    /** 본문 (Markdown 원문). 목록 조회 결과에서는 빈 문자열이다. */
    private final String content;

    /** 작성자 사용자 일련번호. 작성자가 삭제되었으면 null. */
    private final Long authorNo;

    /** 작성자 닉네임. 작성자가 삭제되었으면 null. */
    private final String authorNickname;

    /** 작성 일시. */
    private final Timestamp createdAt;

    /** 마지막 수정 일시. 고친 적이 없으면 작성 일시와 같다. */
    private final Timestamp updatedAt;

    /**
     * 게시글 객체를 만든다.
     *
     * @param postNo         게시글 일련번호
     * @param boardNo        게시판 일련번호
     * @param title          제목
     * @param content        본문 (Markdown 원문). 없으면 null.
     * @param authorNo       작성자 사용자 일련번호. 작성자가 삭제되었으면 null.
     * @param authorNickname 작성자 닉네임. 작성자가 삭제되었으면 null.
     * @param createdAt      작성 일시
     * @param updatedAt      마지막 수정 일시
     */
    public Post(long postNo, long boardNo, String title, String content, Long authorNo, String authorNickname,
            Timestamp createdAt, Timestamp updatedAt) {
        this.postNo = postNo;
        this.boardNo = boardNo;
        this.title = title;
        this.content = content == null ? "" : content;
        this.authorNo = authorNo;
        this.authorNickname = authorNickname;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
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
     * @return 본문. 없거나 목록 조회 결과이면 빈 문자열.
     */
    public String getContent() {
        return content;
    }

    /**
     * 작성자의 사용자 일련번호를 반환한다.
     *
     * @return 작성자 일련번호. 작성자가 삭제되었으면 null.
     */
    public Long getAuthorNo() {
        return authorNo;
    }

    /**
     * 지정한 사용자가 이 글의 작성자인지 확인한다.
     *
     * @param userNo 사용자 일련번호
     * @return 작성자이면 true. 작성자가 삭제된 글이면 항상 false.
     */
    public boolean isAuthor(long userNo) {
        return authorNo != null && authorNo.longValue() == userNo;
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
     * 화면에 보여줄 작성자 이름을 반환한다.
     *
     * @return 작성자 닉네임. 작성자가 삭제되었으면 "(삭제된 사용자)".
     */
    public String getAuthorDisplayName() {
        return authorNickname == null ? "(삭제된 사용자)" : authorNickname;
    }

    /**
     * 작성 일시를 반환한다.
     *
     * @return 작성 일시
     */
    public Timestamp getCreatedAt() {
        return createdAt;
    }

    /**
     * 마지막 수정 일시를 반환한다.
     *
     * @return 마지막 수정 일시. 고친 적이 없으면 작성 일시와 같다.
     */
    public Timestamp getUpdatedAt() {
        return updatedAt;
    }

    /**
     * 작성한 뒤 고친 적이 있는지 확인한다.
     *
     * @return 수정 일시가 작성 일시보다 늦으면 true
     */
    public boolean isEdited() {
        return updatedAt != null && createdAt != null && updatedAt.after(createdAt);
    }
}
