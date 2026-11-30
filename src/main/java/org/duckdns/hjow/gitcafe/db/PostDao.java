package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GC_POST 테이블(게시글)을 읽고 쓰는 메소드 모음. 조회 결과에는 작성자 닉네임이 함께 들어 있다.
 *
 * <p>호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.
 * 게시글 목록({@link #listPage(Connection, long, int, int)})은 본문을 읽지 않는다.</p>
 *
 * <p>게시글은 작성 일시가 늦은 것부터 보여준다. 로그인 직후 화면의 공지사항({@link #findLatest(Connection, long)})도
 * 같은 순서의 첫 글이다.</p>
 */
public final class PostDao {

    /** 게시글 조회에 공통으로 쓰는 열 목록 앞부분. 본문 열이 들어갈 자리는 {@link #select(String)} 가 채운다. */
    private static final String SELECT_HEAD = "SELECT p.POST_NO, p.BOARD_NO, p.TITLE, ";

    /** 게시글 조회에 공통으로 쓰는 열 목록 뒷부분과 FROM 절. {@link #read(ResultSet)} 의 컬럼 순서와 맞춰야 한다. */
    private static final String SELECT_TAIL = ", p.AUTHOR_NO, u.NICKNAME, p.CREATED_AT, p.UPDATED_AT"
            + " FROM GC_POST p LEFT JOIN GC_USER u ON u.USER_NO = p.AUTHOR_NO";

    /** 본문까지 읽는 조회문. */
    private static final String SELECT_FULL = select("p.CONTENT");

    /** 본문을 읽지 않는 조회문. (목록용. 본문 자리는 빈 문자열) */
    private static final String SELECT_SUMMARY = select("''");

    /** 게시글 정렬 순서: 작성 일시가 늦은 것부터. */
    private static final String ORDER = " ORDER BY p.CREATED_AT DESC, p.POST_NO DESC";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private PostDao() {
    }

    /**
     * 본문 열 자리에 지정한 식을 넣은 조회문을 만든다.
     *
     * @param contentColumn 본문 열 자리에 넣을 SQL 식
     * @return 조회문 (WHERE 절 없음)
     */
    private static String select(String contentColumn) {
        return SELECT_HEAD + contentColumn + SELECT_TAIL;
    }

    /**
     * 게시판에서 가장 최근에 등록된 게시글을 찾는다. 로그인 직후 화면의 공지사항 문구에 쓴다.
     *
     * @param conn    DB 연결
     * @param boardNo 게시판 일련번호
     * @return 가장 최근 게시글 (본문 포함). 게시글이 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Post findLatest(Connection conn, long boardNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT_FULL
                + " WHERE p.BOARD_NO = ?" + ORDER + " FETCH FIRST 1 ROWS ONLY")) {
            ps.setLong(1, boardNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    /**
     * 게시글 하나를 본문까지 읽는다.
     *
     * @param conn   DB 연결
     * @param postNo 게시글 일련번호
     * @return 게시글. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Post findByNo(Connection conn, long postNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT_FULL + " WHERE p.POST_NO = ?")) {
            ps.setLong(1, postNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    /**
     * 게시판의 게시글 수를 센다.
     *
     * @param conn    DB 연결
     * @param boardNo 게시판 일련번호
     * @return 게시글 수
     * @throws SQLException 조회에 실패한 경우
     */
    public static long countByBoard(Connection conn, long boardNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM GC_POST WHERE BOARD_NO = ?")) {
            ps.setLong(1, boardNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /**
     * 모든 게시판의 게시글 수를 센다. 게시판 관리 화면에 쓴다.
     *
     * @param conn DB 연결
     * @return 게시판 일련번호 → 게시글 수. 게시글이 없는 게시판은 들어 있지 않다.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Map<Long, Long> countAllBoards(Connection conn) throws SQLException {
        Map<Long, Long> counts = new HashMap<Long, Long>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT BOARD_NO, COUNT(*) FROM GC_POST GROUP BY BOARD_NO");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                counts.put(Long.valueOf(rs.getLong(1)), Long.valueOf(rs.getLong(2)));
            }
        }
        return counts;
    }

    /**
     * 게시판의 게시글 한 쪽을 작성 일시가 늦은 것부터 읽는다. 본문은 읽지 않는다.
     *
     * @param conn    DB 연결
     * @param boardNo 게시판 일련번호
     * @param offset  건너뛸 게시글 수 (0 이상)
     * @param limit   읽을 최대 게시글 수 (1 이상)
     * @return 게시글 목록 (본문은 빈 문자열). 없으면 빈 목록.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<Post> listPage(Connection conn, long boardNo, int offset, int limit) throws SQLException {
        List<Post> posts = new ArrayList<Post>();
        try (PreparedStatement ps = conn.prepareStatement(SELECT_SUMMARY + " WHERE p.BOARD_NO = ?" + ORDER
                + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY")) {
            ps.setLong(1, boardNo);
            ps.setInt(2, Math.max(0, offset));
            ps.setInt(3, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    posts.add(read(rs));
                }
            }
        }
        return posts;
    }

    /**
     * 게시글을 등록한다. 입력 값의 형식 검증은 호출한 쪽에서 미리 해야 한다.
     *
     * @param conn     DB 연결
     * @param boardNo  게시판 일련번호
     * @param title    제목
     * @param content  본문 (Markdown 원문)
     * @param authorNo 작성자 사용자 일련번호
     * @return 새 게시글의 일련번호
     * @throws SQLException 등록에 실패한 경우 (게시판이 없으면 외래 키 위반)
     */
    public static long insert(Connection conn, long boardNo, String title, String content, long authorNo)
            throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO GC_POST (BOARD_NO, TITLE, CONTENT, AUTHOR_NO, CREATED_AT, UPDATED_AT) VALUES (?, ?, ?, ?, ?, ?)",
                new String[] {"POST_NO"})) {
            ps.setLong(1, boardNo);
            ps.setString(2, title);
            ps.setString(3, content);
            ps.setLong(4, authorNo);
            ps.setTimestamp(5, now);
            ps.setTimestamp(6, now);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("새 게시글의 일련번호를 얻지 못했습니다.");
                }
                return keys.getLong(1);
            }
        }
    }

    /**
     * 게시글의 제목과 본문을 고친다. 수정 일시도 지금으로 바뀐다.
     *
     * @param conn    DB 연결
     * @param postNo  게시글 일련번호
     * @param title   새 제목
     * @param content 새 본문 (Markdown 원문)
     * @return 바뀐 행이 있으면 true. 그 사이에 글이 지워졌으면 false.
     * @throws SQLException 수정에 실패한 경우
     */
    public static boolean update(Connection conn, long postNo, String title, String content) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE GC_POST SET TITLE = ?, CONTENT = ?, UPDATED_AT = ? WHERE POST_NO = ?")) {
            ps.setString(1, title);
            ps.setString(2, content);
            ps.setTimestamp(3, new Timestamp(System.currentTimeMillis()));
            ps.setLong(4, postNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 게시글을 지운다.
     *
     * @param conn   DB 연결
     * @param postNo 게시글 일련번호
     * @return 지운 행이 있으면 true
     * @throws SQLException 삭제에 실패한 경우
     */
    public static boolean delete(Connection conn, long postNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_POST WHERE POST_NO = ?")) {
            ps.setLong(1, postNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 조회 결과의 현재 행을 게시글 객체로 만든다. 컬럼 순서는 {@link #SELECT_HEAD}, {@link #SELECT_TAIL} 과 같다.
     *
     * @param rs 조회 결과
     * @return 게시글
     * @throws SQLException 값을 읽지 못한 경우
     */
    private static Post read(ResultSet rs) throws SQLException {
        long authorNo = rs.getLong(5);
        Long author = rs.wasNull() ? null : Long.valueOf(authorNo);
        return new Post(rs.getLong(1), rs.getLong(2), rs.getString(3), rs.getString(4), author, rs.getString(6),
                rs.getTimestamp(7), rs.getTimestamp(8));
    }
}
