package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * GC_LOG 테이블(DB 로그)을 조회하는 메소드 모음. 로그 조회 화면에 쓴다. 로그 기록은 {@link org.duckdns.hjow.gitcafe.log.DbLogger} 가 한다.
 *
 * <p>검색 조건은 {@link LogSearch} 로 넘긴다. 결과는 기록 일시가 늦은 것부터 나온다.
 * 호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.</p>
 */
public final class LogDao {

    /** 로그 목록 조회의 열 목록과 FROM 절. 상세 내용은 읽지 않고 있는지만 확인한다. {@link #read(ResultSet, boolean)} 와 순서를 맞춘다. */
    private static final String SELECT_SUMMARY = "SELECT LOG_NO, LOG_TYPE, LOG_LEVEL, USER_ID, CLIENT_IP, MESSAGE,"
            + " CREATED_AT, CASE WHEN DETAIL IS NULL THEN FALSE ELSE TRUE END FROM GC_LOG";

    /** 로그 한 건 조회의 열 목록과 FROM 절. 상세 내용까지 읽는다. */
    private static final String SELECT_FULL = "SELECT LOG_NO, LOG_TYPE, LOG_LEVEL, USER_ID, CLIENT_IP, MESSAGE,"
            + " CREATED_AT, CASE WHEN DETAIL IS NULL THEN FALSE ELSE TRUE END, DETAIL FROM GC_LOG";

    /** 정렬 순서: 기록 일시가 늦은 것부터. */
    private static final String ORDER = " ORDER BY CREATED_AT DESC, LOG_NO DESC";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private LogDao() {
    }

    /**
     * 검색 조건에 맞는 로그 수를 센다.
     *
     * @param conn   DB 연결
     * @param search 검색 조건
     * @return 로그 수
     * @throws SQLException 조회에 실패한 경우
     */
    public static long count(Connection conn, LogSearch search) throws SQLException {
        List<Object> params = new ArrayList<Object>();
        String where = where(search, params);
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM GC_LOG" + where)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        }
    }

    /**
     * 검색 조건에 맞는 로그 한 쪽을 기록 일시가 늦은 것부터 읽는다. 상세 내용은 읽지 않는다.
     *
     * @param conn   DB 연결
     * @param search 검색 조건
     * @param offset 건너뛸 로그 수 (0 이상)
     * @param limit  읽을 최대 로그 수 (1 이상)
     * @return 로그 목록. 없으면 빈 목록.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<LogEntry> list(Connection conn, LogSearch search, int offset, int limit) throws SQLException {
        List<Object> params = new ArrayList<Object>();
        String where = where(search, params);
        params.add(Integer.valueOf(Math.max(0, offset)));
        params.add(Integer.valueOf(Math.max(1, limit)));
        List<LogEntry> entries = new ArrayList<LogEntry>();
        try (PreparedStatement ps = conn.prepareStatement(SELECT_SUMMARY + where + ORDER
                + " OFFSET ? ROWS FETCH NEXT ? ROWS ONLY")) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    entries.add(read(rs, false));
                }
            }
        }
        return entries;
    }

    /**
     * 로그 한 건을 상세 내용까지 읽는다.
     *
     * @param conn  DB 연결
     * @param logNo 로그 일련번호
     * @return 로그. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static LogEntry findByNo(Connection conn, long logNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT_FULL + " WHERE LOG_NO = ?")) {
            ps.setLong(1, logNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs, true) : null;
            }
        }
    }

    /**
     * 검색 조건으로 WHERE 절을 만든다. 값은 SQL 에 직접 넣지 않고 파라미터 목록에 차례로 담는다.
     *
     * @param search 검색 조건
     * @param params 파라미터를 담을 목록
     * @return " WHERE ..." 형식의 WHERE 절. 조건이 없으면 빈 문자열.
     */
    static String where(LogSearch search, List<Object> params) {
        List<String> conditions = new ArrayList<String>();
        if (search.getType() != null) {
            conditions.add("LOG_TYPE = ?");
            params.add(search.getType().name());
        }
        if (search.getLevel() != null) {
            conditions.add("LOG_LEVEL = ?");
            params.add(search.getLevel().name());
        }
        if (search.getFrom() != null) {
            conditions.add("CREATED_AT >= ?");
            params.add(Timestamp.valueOf(search.getFrom().atStartOfDay()));
        }
        if (search.getTo() != null) {
            conditions.add("CREATED_AT < ?");
            params.add(Timestamp.valueOf(search.getTo().plusDays(1).atStartOfDay()));
        }
        if (!search.getKeyword().isEmpty()) {
            String pattern = "%" + escapeLike(search.getKeyword().toLowerCase(Locale.ROOT)) + "%";
            conditions.add("(LOWER(MESSAGE) LIKE ? ESCAPE '\\' OR LOWER(USER_ID) LIKE ? ESCAPE '\\'"
                    + " OR LOWER(CLIENT_IP) LIKE ? ESCAPE '\\')");
            params.add(pattern);
            params.add(pattern);
            params.add(pattern);
        }
        if (conditions.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(" WHERE ");
        for (int i = 0; i < conditions.size(); i++) {
            if (i > 0) {
                sb.append(" AND ");
            }
            sb.append(conditions.get(i));
        }
        return sb.toString();
    }

    /**
     * LIKE 검색어 안의 특수 문자(%, _, \)를 글자 그대로 찾도록 \ 로 이스케이프한다.
     *
     * @param text 검색어
     * @return 이스케이프한 검색어
     */
    static String escapeLike(String text) {
        StringBuilder sb = new StringBuilder(text.length() + 8);
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '%' || c == '_' || c == '\\') {
                sb.append('\\');
            }
            sb.append(c);
        }
        return sb.toString();
    }

    /**
     * 파라미터 목록을 SQL 문에 차례로 지정한다.
     *
     * @param ps     SQL 문
     * @param params 파라미터 목록 (String, Timestamp, Integer)
     * @throws SQLException 파라미터를 지정하지 못한 경우
     */
    private static void bind(PreparedStatement ps, List<Object> params) throws SQLException {
        for (int i = 0; i < params.size(); i++) {
            Object value = params.get(i);
            if (value instanceof Timestamp) {
                ps.setTimestamp(i + 1, (Timestamp) value);
            } else if (value instanceof Integer) {
                ps.setInt(i + 1, ((Integer) value).intValue());
            } else {
                ps.setString(i + 1, String.valueOf(value));
            }
        }
    }

    /**
     * 조회 결과의 현재 행을 로그 객체로 만든다.
     *
     * @param rs         조회 결과
     * @param withDetail 9번째 열에 상세 내용이 있으면 true
     * @return 로그
     * @throws SQLException 값을 읽지 못한 경우
     */
    private static LogEntry read(ResultSet rs, boolean withDetail) throws SQLException {
        return new LogEntry(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), withDetail ? rs.getString(9) : null, rs.getBoolean(8), rs.getTimestamp(7));
    }
}
