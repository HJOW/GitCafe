package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * GC_POST 테이블(게시글)을 읽고 쓰는 메소드 모음. 조회 결과에는 작성자 닉네임이 함께 들어 있다.
 *
 * <p>호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.
 * 현재는 로그인 직후 화면에 필요한 조회만 있다. 게시판 기능(단계 7)에서 목록, 쓰기, 수정, 삭제를 추가한다.</p>
 */
public final class PostDao {

    /** 게시글 조회에 공통으로 쓰는 SELECT 절. {@link #read(ResultSet)} 의 컬럼 순서와 맞춰야 한다. */
    private static final String SELECT = "SELECT p.POST_NO, p.BOARD_NO, p.TITLE, p.CONTENT, u.NICKNAME, p.CREATED_AT"
            + " FROM GC_POST p LEFT JOIN GC_USER u ON u.USER_NO = p.AUTHOR_NO";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private PostDao() {
    }

    /**
     * 게시판에서 가장 최근에 등록된 게시글을 찾는다. 로그인 직후 화면의 공지사항 문구에 쓴다.
     *
     * @param conn    DB 연결
     * @param boardNo 게시판 일련번호
     * @return 가장 최근 게시글. 게시글이 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Post findLatest(Connection conn, long boardNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT
                + " WHERE p.BOARD_NO = ? ORDER BY p.CREATED_AT DESC, p.POST_NO DESC FETCH FIRST 1 ROWS ONLY")) {
            ps.setLong(1, boardNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    /**
     * 조회 결과의 현재 행을 게시글 객체로 만든다. 컬럼 순서는 {@link #SELECT} 와 같다.
     *
     * @param rs 조회 결과
     * @return 게시글
     * @throws SQLException 값을 읽지 못한 경우
     */
    private static Post read(ResultSet rs) throws SQLException {
        return new Post(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getTimestamp(6));
    }
}
