package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.HashSet;
import java.util.Set;

import org.duckdns.hjow.gitcafe.auth.SecureTokens;

/**
 * GC_TOKEN 테이블(git 인증용 토큰)을 읽고 쓰는 메소드 모음.
 *
 * <p>토큰은 사용자당 하나이고 평문으로 저장한다. (PROGRESS.md 1.2 절) 행이 없으면 미발급 또는 무효화된 상태이다.
 * 토큰 값은 로그나 오류 메시지에 절대 넣지 않는다.</p>
 *
 * <p>호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.</p>
 */
public final class TokenDao {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private TokenDao() {
    }

    /**
     * 사용자의 토큰을 조회한다.
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 토큰 정보. 발급되지 않았거나 무효화되었으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static TokenInfo find(Connection conn, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT TOKEN, ISSUED_AT FROM GC_TOKEN WHERE USER_NO = ?")) {
            ps.setLong(1, userNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? new TokenInfo(rs.getString(1), rs.getTimestamp(2)) : null;
            }
        }
    }

    /**
     * 토큰을 발급받은 사용자의 일련번호를 모두 반환한다. 관리 &gt; 사용자 관리 화면에서 토큰 발급 여부를 보여주는 데 쓴다.
     * 토큰 값은 읽지 않는다.
     *
     * @param conn DB 연결
     * @return 토큰이 있는 사용자의 일련번호 집합
     * @throws SQLException 조회에 실패한 경우
     */
    public static Set<Long> listUserNos(Connection conn) throws SQLException {
        Set<Long> userNos = new HashSet<Long>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT USER_NO FROM GC_TOKEN");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                userNos.add(Long.valueOf(rs.getLong(1)));
            }
        }
        return userNos;
    }

    /**
     * 새 난수 토큰을 발급한다. 이미 토큰이 있으면 새 토큰으로 바꾼다. (재발급)
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 새로 발급한 토큰 (64자 16진수)
     * @throws SQLException 저장에 실패한 경우
     */
    public static String issue(Connection conn, long userNo) throws SQLException {
        String token = SecureTokens.newToken();
        try (PreparedStatement ps = conn.prepareStatement(
                "MERGE INTO GC_TOKEN (USER_NO, TOKEN, ISSUED_AT) KEY (USER_NO) VALUES (?, ?, ?)")) {
            ps.setLong(1, userNo);
            ps.setString(2, token);
            ps.setTimestamp(3, new Timestamp(System.currentTimeMillis()));
            ps.executeUpdate();
        }
        return token;
    }

    /**
     * 사용자의 토큰을 무효화(삭제)한다. 사용자는 정보수정 화면에서 다시 발급받아야 한다.
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 삭제한 토큰이 있으면 true
     * @throws SQLException 삭제에 실패한 경우
     */
    public static boolean revoke(Connection conn, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_TOKEN WHERE USER_NO = ?")) {
            ps.setLong(1, userNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 발급된 토큰과 발급 일시. {@link TokenDao#find(Connection, long)} 가 만든다.
     */
    public static final class TokenInfo {

        /** 토큰 (64자 16진수). */
        private final String token;

        /** 발급 일시. */
        private final Timestamp issuedAt;

        /**
         * 토큰 정보를 만든다.
         *
         * @param token    토큰
         * @param issuedAt 발급 일시
         */
        public TokenInfo(String token, Timestamp issuedAt) {
            this.token = token;
            this.issuedAt = issuedAt;
        }

        /**
         * 토큰을 반환한다.
         *
         * @return 64자 16진수 토큰
         */
        public String getToken() {
            return token;
        }

        /**
         * 발급 일시를 반환한다.
         *
         * @return 발급 일시
         */
        public Timestamp getIssuedAt() {
            return issuedAt;
        }
    }
}
