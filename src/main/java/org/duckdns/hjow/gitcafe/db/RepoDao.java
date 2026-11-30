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
 * GC_REPO 테이블(저장소)을 읽고 쓰는 메소드 모음. 조회 결과에는 소유자 닉네임이 함께 들어 있다.
 *
 * <p>호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.
 * REPO_ID 컬럼은 대소문자를 구분하지 않으므로 조회할 때도 대소문자와 상관없이 찾는다.</p>
 */
public final class RepoDao {

    /** 저장소 조회에 공통으로 쓰는 SELECT 절. {@link #read(ResultSet)} 의 컬럼 순서와 맞춰야 한다. */
    private static final String SELECT = "SELECT r.REPO_NO, r.REPO_ID, r.NAME, r.DESCRIPTION, r.OWNER_NO, u.NICKNAME,"
            + " r.CREATED_AT FROM GC_REPO r JOIN GC_USER u ON u.USER_NO = r.OWNER_NO";

    /** 저장소 목록의 정렬 순서: 소유자 닉네임, 이름, 고유ID. */
    private static final String ORDER = " ORDER BY u.NICKNAME, r.NAME, r.REPO_ID";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private RepoDao() {
    }

    /**
     * 고유ID 로 저장소를 찾는다. (대소문자 구분 없음)
     *
     * @param conn   DB 연결
     * @param repoId 고유ID
     * @return 저장소. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static RepoInfo findByRepoId(Connection conn, String repoId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT + " WHERE r.REPO_ID = ?")) {
            ps.setString(1, repoId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? read(rs) : null;
            }
        }
    }

    /**
     * 저장소를 등록한다. 입력 값의 형식 검증은 호출한 쪽에서 미리 해야 한다.
     *
     * @param conn        DB 연결
     * @param repoId      고유ID
     * @param name        이름
     * @param description 설명 (빈 문자열 가능)
     * @param ownerNo     소유자 사용자 일련번호
     * @return 새 저장소의 일련번호
     * @throws SQLException 등록에 실패한 경우 (고유ID 중복 포함. {@link Database#isUniqueViolation(SQLException)} 로 구분)
     */
    public static long insert(Connection conn, String repoId, String name, String description, long ownerNo)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO GC_REPO (REPO_ID, NAME, DESCRIPTION, OWNER_NO, CREATED_AT) VALUES (?, ?, ?, ?, ?)",
                new String[] {"REPO_NO"})) {
            ps.setString(1, repoId);
            ps.setString(2, name);
            ps.setString(3, description == null ? "" : description);
            ps.setLong(4, ownerNo);
            ps.setTimestamp(5, new Timestamp(System.currentTimeMillis()));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("새 저장소의 일련번호를 얻지 못했습니다.");
                }
                return keys.getLong(1);
            }
        }
    }

    /**
     * 저장소를 지운다. 권한 행(GC_REPO_PERM)은 외래 키 설정에 따라 함께 지워진다.
     *
     * @param conn   DB 연결
     * @param repoNo 저장소 일련번호
     * @return 지운 행이 있으면 true
     * @throws SQLException 삭제에 실패한 경우
     */
    public static boolean delete(Connection conn, long repoNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_REPO WHERE REPO_NO = ?")) {
            ps.setLong(1, repoNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 저장소의 소유자를 바꾼다. (관리 &gt; 저장소 관리)
     *
     * @param conn    DB 연결
     * @param repoNo  저장소 일련번호
     * @param ownerNo 새 소유자의 사용자 일련번호
     * @return 바뀐 행이 있으면 true
     * @throws SQLException 수정에 실패한 경우
     */
    public static boolean updateOwner(Connection conn, long repoNo, long ownerNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE GC_REPO SET OWNER_NO = ? WHERE REPO_NO = ?")) {
            ps.setLong(1, ownerNo);
            ps.setLong(2, repoNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 사용자가 소유한 저장소 수를 센다. 사용자를 지우기 전에 확인한다.
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 소유한 저장소 수
     * @throws SQLException 조회에 실패한 경우
     */
    public static int countOwnedBy(Connection conn, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM GC_REPO WHERE OWNER_NO = ?")) {
            ps.setLong(1, userNo);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        }
    }

    /**
     * 사용자별 소유 저장소 수를 센다. (관리 &gt; 사용자 관리 화면)
     *
     * @param conn DB 연결
     * @return 사용자 일련번호 → 소유 저장소 수. 저장소가 없는 사용자는 들어 있지 않다.
     * @throws SQLException 조회에 실패한 경우
     */
    public static Map<Long, Integer> countOwnedByAll(Connection conn) throws SQLException {
        Map<Long, Integer> counts = new HashMap<Long, Integer>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT OWNER_NO, COUNT(*) FROM GC_REPO GROUP BY OWNER_NO");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                counts.put(Long.valueOf(rs.getLong(1)), Integer.valueOf(rs.getInt(2)));
            }
        }
        return counts;
    }

    /**
     * 사용자가 소유한 저장소 목록을 반환한다. (관리 &gt; 사용자 관리의 사용자 화면)
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 저장소 목록 (이름 순서). 없으면 빈 목록.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<RepoInfo> listOwnedBy(Connection conn, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT + " WHERE r.OWNER_NO = ?" + ORDER)) {
            ps.setLong(1, userNo);
            return readList(ps);
        }
    }

    /**
     * 사용자가 소유했거나 접근 권한(읽기 전용, 푸시 허용)을 받은 저장소 목록을 반환한다. 저장소 메뉴를 만드는 데 쓴다.
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 저장소 목록 (소유자 닉네임, 이름 순서). 없으면 빈 목록.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<RepoInfo> listAccessible(Connection conn, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT + " WHERE r.OWNER_NO = ? OR EXISTS"
                + " (SELECT 1 FROM GC_REPO_PERM p WHERE p.REPO_NO = r.REPO_NO AND p.USER_NO = ?)" + ORDER)) {
            ps.setLong(1, userNo);
            ps.setLong(2, userNo);
            return readList(ps);
        }
    }

    /**
     * 모든 저장소 목록을 반환한다. 마스터 관리자의 저장소 메뉴와 저장소 관리 화면에 쓴다.
     *
     * @param conn DB 연결
     * @return 저장소 목록 (소유자 닉네임, 이름 순서). 없으면 빈 목록.
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<RepoInfo> listAll(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT + ORDER)) {
            return readList(ps);
        }
    }

    /**
     * 조회문을 실행해 저장소 목록을 만든다.
     *
     * @param ps 실행할 조회문
     * @return 저장소 목록
     * @throws SQLException 조회에 실패한 경우
     */
    private static List<RepoInfo> readList(PreparedStatement ps) throws SQLException {
        List<RepoInfo> repos = new ArrayList<RepoInfo>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                repos.add(read(rs));
            }
        }
        return repos;
    }

    /**
     * 조회 결과의 현재 행을 저장소 객체로 만든다. 컬럼 순서는 {@link #SELECT} 와 같다.
     *
     * @param rs 조회 결과
     * @return 저장소
     * @throws SQLException 값을 읽지 못한 경우
     */
    static RepoInfo read(ResultSet rs) throws SQLException {
        return new RepoInfo(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getLong(5),
                rs.getString(6), rs.getTimestamp(7));
    }
}
