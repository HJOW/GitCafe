package org.duckdns.hjow.gitcafe.db;

/**
 * GC_BOARD 테이블의 행 하나(게시판 하나)를 나타내는 읽기 전용 객체. {@link BoardDao} 가 만든다.
 */
public final class Board {

    /** 게시판 일련번호 (PK). 게시판 주소(/board/{번호})에 쓰인다. */
    private final long boardNo;

    /** 게시판 이름. */
    private final String name;

    /** 메뉴에 표시하는 순서. 작은 값이 먼저 나온다. */
    private final int sortOrder;

    /** true 이면 관리자만 글을 등록할 수 있다. */
    private final boolean adminOnlyWrite;

    /** true 이면 시스템 게시판(공지사항)이라 삭제할 수 없다. */
    private final boolean system;

    /**
     * 게시판 객체를 만든다.
     *
     * @param boardNo        게시판 일련번호
     * @param name           게시판 이름
     * @param sortOrder      표시 순서
     * @param adminOnlyWrite 관리자만 등록 허용 여부
     * @param system         시스템 게시판 여부
     */
    public Board(long boardNo, String name, int sortOrder, boolean adminOnlyWrite, boolean system) {
        this.boardNo = boardNo;
        this.name = name;
        this.sortOrder = sortOrder;
        this.adminOnlyWrite = adminOnlyWrite;
        this.system = system;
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
     * 게시판 이름을 반환한다.
     *
     * @return 게시판 이름
     */
    public String getName() {
        return name;
    }

    /**
     * 표시 순서를 반환한다.
     *
     * @return 표시 순서
     */
    public int getSortOrder() {
        return sortOrder;
    }

    /**
     * 관리자만 글을 등록할 수 있는 게시판인지 확인한다.
     *
     * @return 관리자만 등록할 수 있으면 true
     */
    public boolean isAdminOnlyWrite() {
        return adminOnlyWrite;
    }

    /**
     * 시스템 게시판(삭제 불가)인지 확인한다.
     *
     * @return 시스템 게시판이면 true
     */
    public boolean isSystem() {
        return system;
    }
}
