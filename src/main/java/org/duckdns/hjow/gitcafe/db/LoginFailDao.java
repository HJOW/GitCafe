package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * GC_LOGIN_FAIL 테이블(비밀번호 오입력 기록)을 읽고 쓰는 메소드 모음. 로그인 차단 판정에 쓴다.
 *
 * <p>호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.</p>
 */
public final class LoginFailDao {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private LoginFailDao() {
    }

    /**
     * 비밀번호 오입력 한 건을 기록한다.
     *
     * @param conn     DB 연결
     * @param userId   로그인을 시도한 ID
     * @param clientIp 접속자 IP
     * @param failedAt 발생 일시 (밀리초)
     * @throws SQLException 기록에 실패한 경우
     */
    public static void insert(Connection conn, String userId, String clientIp, long failedAt) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO GC_LOGIN_FAIL (USER_ID, CLIENT_IP, FAILED_AT) VALUES (?, ?, ?)")) {
            ps.setString(1, userId);
            ps.setString(2, clientIp);
            ps.setTimestamp(3, new Timestamp(failedAt));
            ps.executeUpdate();
        }
    }

    /**
     * 지정한 ID 의 오입력 발생 시각을 오래된 순서로 반환한다. (ID 대소문자 구분 없음)
     *
     * @param conn   DB 연결
     * @param userId 로그인 ID
     * @param since  이 시각(밀리초) 이후의 기록만 조회한다.
     * @return 발생 시각(밀리초) 목록. 오래된 순서.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<Long> timesByUserId(Connection conn, String userId, long since) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT FAILED_AT FROM GC_LOGIN_FAIL WHERE USER_ID = ? AND FAILED_AT > ? ORDER BY FAILED_AT")) {
            ps.setString(1, userId);
            ps.setTimestamp(2, new Timestamp(since));
            return readTimes(ps);
        }
    }

    /**
     * 지정한 IP 의 오입력 발생 시각을 오래된 순서로 반환한다.
     *
     * @param conn     DB 연결
     * @param clientIp 접속자 IP
     * @param since    이 시각(밀리초) 이후의 기록만 조회한다.
     * @return 발생 시각(밀리초) 목록. 오래된 순서.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<Long> timesByIp(Connection conn, String clientIp, long since) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT FAILED_AT FROM GC_LOGIN_FAIL WHERE CLIENT_IP = ? AND FAILED_AT > ? ORDER BY FAILED_AT")) {
            ps.setString(1, clientIp);
            ps.setTimestamp(2, new Timestamp(since));
            return readTimes(ps);
        }
    }

    /**
     * 지정한 ID 의 비밀번호 오입력 기록을 모두 지운다. 사용자를 삭제할 때 쓴다. (대소문자 구분 없음)
     *
     * @param conn   DB 연결
     * @param userId 사용자 ID
     * @return 지운 기록 수
     * @throws SQLException 삭제에 실패한 경우
     */
    public static int deleteByUserId(Connection conn, String userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_LOGIN_FAIL WHERE USER_ID = ?")) {
            ps.setString(1, userId);
            return ps.executeUpdate();
        }
    }

    /**
     * 지정한 시각보다 오래된 기록을 지운다.
     *
     * @param conn   DB 연결
     * @param before 이 시각(밀리초)보다 오래된 기록을 지운다.
     * @return 지운 건수
     * @throws SQLException 삭제에 실패한 경우
     */
    public static int deleteOlderThan(Connection conn, long before) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_LOGIN_FAIL WHERE FAILED_AT < ?")) {
            ps.setTimestamp(1, new Timestamp(before));
            return ps.executeUpdate();
        }
    }

    /**
     * 조회문을 실행해 첫 번째 컬럼의 시각을 밀리초 목록으로 읽는다.
     *
     * @param ps 실행할 조회문
     * @return 시각(밀리초) 목록
     * @throws SQLException 조회에 실패한 경우
     */
    private static List<Long> readTimes(PreparedStatement ps) throws SQLException {
        List<Long> times = new ArrayList<Long>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                times.add(Long.valueOf(rs.getTimestamp(1).getTime()));
            }
        }
        return times;
    }
}
