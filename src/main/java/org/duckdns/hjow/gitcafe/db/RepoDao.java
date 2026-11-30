package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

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
