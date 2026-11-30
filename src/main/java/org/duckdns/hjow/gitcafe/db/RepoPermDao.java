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
 * GC_REPO_PERM 테이블(저장소 접근 권한)을 읽고 쓰는 메소드 모음.
 *
 * <p>소유자와 마스터 관리자는 행이 없어도 모든 권한이 있다. 이 테이블에는 그 밖의 사용자에게 준 권한만 둔다.
 * 호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.</p>
 */
public final class RepoPermDao {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private RepoPermDao() {
    }

    /**
     * 사용자가 저장소에 받은 권한을 조회한다.
     *
     * @param conn   DB 연결
     * @param repoNo 저장소 일련번호
     * @param userNo 사용자 일련번호
     * @return 권한 종류. 권한을 받지 않았으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static PermType find(Connection conn, long repoNo, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT PERM_TYPE FROM GC_REPO_PERM WHERE REPO_NO = ? AND USER_NO = ?")) {
            ps.setLong(1, repoNo);
            ps.setLong(2, userNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? PermType.parse(rs.getString(1)) : null;
            }
        }
    }

    /**
     * 저장소에 권한을 받은 사용자 목록을 반환한다. 소유자와 마스터 관리자는 빠진다. (저장소 설정 > 사용자 관리 화면)
     *
     * @param conn   DB 연결
     * @param repoNo 저장소 일련번호
     * @return 권한 목록 (ID 순서). 없으면 빈 목록.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<RepoPermission> listForRepo(Connection conn, long repoNo) throws SQLException {
        List<RepoPermission> list = new ArrayList<RepoPermission>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT p.USER_NO, u.USER_ID, u.NICKNAME, p.PERM_TYPE, p.CREATED_AT"
                        + " FROM GC_REPO_PERM p JOIN GC_USER u ON u.USER_NO = p.USER_NO"
                        + " JOIN GC_REPO r ON r.REPO_NO = p.REPO_NO"
                        + " WHERE p.REPO_NO = ? AND p.USER_NO <> r.OWNER_NO AND u.IS_MASTER = FALSE"
                        + " ORDER BY u.USER_ID")) {
            ps.setLong(1, repoNo);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(new RepoPermission(rs.getLong(1), rs.getString(2), rs.getString(3),
                            PermType.parse(rs.getString(4)), rs.getTimestamp(5)));
                }
            }
        }
        return list;
    }

    /**
     * 저장소별로 권한을 받은 사용자 수를 센다. {@link #listForRepo(Connection, long)} 와 같이 소유자와 마스터 관리자는 빼고 센다.
     * (관리 &gt; 저장소 관리 화면)
     *
     * @param conn DB 연결
     * @return 저장소 일련번호 → 권한을 받은 사용자 수. 아무도 없는 저장소는 들어 있지 않다.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Map<Long, Integer> countByRepo(Connection conn) throws SQLException {
        Map<Long, Integer> counts = new HashMap<Long, Integer>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT p.REPO_NO, COUNT(*) FROM GC_REPO_PERM p JOIN GC_USER u ON u.USER_NO = p.USER_NO"
                        + " JOIN GC_REPO r ON r.REPO_NO = p.REPO_NO"
                        + " WHERE p.USER_NO <> r.OWNER_NO AND u.IS_MASTER = FALSE GROUP BY p.REPO_NO");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                counts.put(Long.valueOf(rs.getLong(1)), Integer.valueOf(rs.getInt(2)));
            }
        }
        return counts;
    }

    /**
     * 사용자에게 저장소 권한을 준다.
     *
     * @param conn   DB 연결
     * @param repoNo 저장소 일련번호
     * @param userNo 사용자 일련번호
     * @param type   권한 종류
     * @throws SQLException 저장에 실패한 경우 (이미 권한이 있으면 고유 제약 위반)
     */
    public static void insert(Connection conn, long repoNo, long userNo, PermType type) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO GC_REPO_PERM (REPO_NO, USER_NO, PERM_TYPE, CREATED_AT) VALUES (?, ?, ?, ?)")) {
            ps.setLong(1, repoNo);
            ps.setLong(2, userNo);
            ps.setString(3, type.name());
            ps.setTimestamp(4, new Timestamp(System.currentTimeMillis()));
            ps.executeUpdate();
        }
    }

    /**
     * 이미 준 권한의 종류를 바꾼다.
     *
     * @param conn   DB 연결
     * @param repoNo 저장소 일련번호
     * @param userNo 사용자 일련번호
     * @param type   새 권한 종류
     * @return 바뀐 행이 있으면 true. 권한을 받은 적이 없으면 false.
     * @throws SQLException 수정에 실패한 경우
     */
    public static boolean update(Connection conn, long repoNo, long userNo, PermType type) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE GC_REPO_PERM SET PERM_TYPE = ? WHERE REPO_NO = ? AND USER_NO = ?")) {
            ps.setString(1, type.name());
            ps.setLong(2, repoNo);
            ps.setLong(3, userNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 권한을 철회한다.
     *
     * @param conn   DB 연결
     * @param repoNo 저장소 일련번호
     * @param userNo 사용자 일련번호
     * @return 지운 행이 있으면 true
     * @throws SQLException 삭제에 실패한 경우
     */
    public static boolean delete(Connection conn, long repoNo, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_REPO_PERM WHERE REPO_NO = ? AND USER_NO = ?")) {
            ps.setLong(1, repoNo);
            ps.setLong(2, userNo);
            return ps.executeUpdate() > 0;
        }
    }
}
