package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * GC_BOARD 테이블(게시판)을 읽고 쓰는 메소드 모음.
 *
 * <p>호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.
 * 시스템 게시판(공지사항)은 {@link #delete(Connection, long)} 로 지워지지 않는다.</p>
 */
public final class BoardDao {

    /** 게시판 조회에 공통으로 쓰는 SELECT 절. {@link #read(ResultSet)} 의 컬럼 순서와 맞춰야 한다. */
    private static final String SELECT = "SELECT BOARD_NO, NAME, SORT_ORDER, ADMIN_ONLY_WRITE, IS_SYSTEM FROM GC_BOARD";

    /** 게시판 목록의 정렬 순서. */
    private static final String ORDER = " ORDER BY SORT_ORDER, BOARD_NO";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private BoardDao() {
    }

    /**
     * 게시판을 만든다.
     *
     * @param conn           DB 연결
     * @param name           게시판 이름
     * @param sortOrder      표시 순서
     * @param adminOnlyWrite 관리자만 글을 등록할 수 있게 하려면 true
     * @param system         삭제할 수 없는 시스템 게시판이면 true
     * @return 새 게시판의 일련번호
     * @throws SQLException 등록에 실패한 경우
     */
    public static long insert(Connection conn, String name, int sortOrder, boolean adminOnlyWrite, boolean system)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO GC_BOARD (NAME, SORT_ORDER, ADMIN_ONLY_WRITE, IS_SYSTEM, CREATED_AT) VALUES (?, ?, ?, ?, ?)",
                new String[] {"BOARD_NO"})) {
            ps.setString(1, name);
            ps.setInt(2, sortOrder);
            ps.setBoolean(3, adminOnlyWrite);
            ps.setBoolean(4, system);
            ps.setTimestamp(5, new Timestamp(System.currentTimeMillis()));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("새 게시판의 일련번호를 얻지 못했습니다.");
                }
                return keys.getLong(1);
            }
        }
    }

    /**
     * 모든 게시판을 표시 순서대로 반환한다. 커뮤니티 메뉴를 만드는 데 쓴다.
     *
     * @param conn DB 연결
     * @return 게시판 목록. 없으면 빈 목록.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<Board> listAll(Connection conn) throws SQLException {
        List<Board> boards = new ArrayList<Board>();
        try (PreparedStatement ps = conn.prepareStatement(SELECT + ORDER);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                boards.add(read(rs));
            }
        }
        return boards;
    }

    /**
     * 시스템 게시판(공지사항)을 찾는다. 여러 개이면 가장 먼저 만든 것을 반환한다.
     *
     * @param conn DB 연결
     * @return 시스템 게시판. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Board findSystemBoard(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                SELECT + " WHERE IS_SYSTEM = TRUE ORDER BY BOARD_NO FETCH FIRST 1 ROWS ONLY");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? read(rs) : null;
        }
    }

    /**
     * 게시판 일련번호로 게시판을 찾는다.
     *
     * @param conn    DB 연결
     * @param boardNo 게시판 일련번호
     * @return 게시판. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Board findByNo(Connection conn, long boardNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT + " WHERE BOARD_NO = ?")) {
            ps.setLong(1, boardNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    /**
     * 표시 순서의 최댓값을 구한다. 새 게시판의 기본 표시 순서(최댓값 + 1)를 정하는 데 쓴다.
     *
     * @param conn DB 연결
     * @return 표시 순서의 최댓값. 게시판이 없으면 0.
     * @throws SQLException 조회에 실패한 경우
     */
    public static int maxSortOrder(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COALESCE(MAX(SORT_ORDER), 0) FROM GC_BOARD");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /**
     * 게시판의 설정(이름, 표시 순서, 관리자만 등록 허용 여부)을 바꾼다. 시스템 게시판 여부는 바꾸지 않는다.
     *
     * @param conn           DB 연결
     * @param boardNo        게시판 일련번호
     * @param name           새 이름
     * @param sortOrder      새 표시 순서
     * @param adminOnlyWrite 관리자만 글을 등록할 수 있게 하려면 true
     * @return 바뀐 행이 있으면 true. 없는 게시판이면 false.
     * @throws SQLException 수정에 실패한 경우
     */
    public static boolean update(Connection conn, long boardNo, String name, int sortOrder, boolean adminOnlyWrite)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE GC_BOARD SET NAME = ?, SORT_ORDER = ?, ADMIN_ONLY_WRITE = ? WHERE BOARD_NO = ?")) {
            ps.setString(1, name);
            ps.setInt(2, sortOrder);
            ps.setBoolean(3, adminOnlyWrite);
            ps.setLong(4, boardNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 게시판을 지운다. 게시글은 외래 키 설정에 따라 함께 지워진다. 시스템 게시판(공지사항)은 지우지 않는다.
     *
     * @param conn    DB 연결
     * @param boardNo 게시판 일련번호
     * @return 지운 행이 있으면 true. 없는 게시판이거나 시스템 게시판이면 false.
     * @throws SQLException 삭제에 실패한 경우
     */
    public static boolean delete(Connection conn, long boardNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_BOARD WHERE BOARD_NO = ? AND IS_SYSTEM = FALSE")) {
            ps.setLong(1, boardNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 조회 결과의 현재 행을 게시판 객체로 만든다. 컬럼 순서는 {@link #SELECT} 와 같다.
     *
     * @param rs 조회 결과
     * @return 게시판
     * @throws SQLException 값을 읽지 못한 경우
     */
    private static Board read(ResultSet rs) throws SQLException {
        return new Board(rs.getLong(1), rs.getString(2), rs.getInt(3), rs.getBoolean(4), rs.getBoolean(5));
    }
}
