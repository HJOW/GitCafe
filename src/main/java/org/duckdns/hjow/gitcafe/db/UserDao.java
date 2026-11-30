package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;

import org.duckdns.hjow.gitcafe.auth.PasswordHash;

/**
 * GC_USER 테이블을 읽고 쓰는 메소드 모음.
 *
 * <p>모든 메소드는 호출한 쪽이 넘겨준 연결을 쓰고, 연결을 닫거나 커밋하지 않는다.
 * 보통 {@code database.execute(conn -> UserDao.findByUserId(conn, id))} 처럼 호출한다.</p>
 *
 * <p>USER_ID, NICKNAME, EMAIL 컬럼은 대소문자를 구분하지 않으므로 조회할 때도 대소문자와 상관없이 찾는다.</p>
 */
public final class UserDao {

    /** 사용자 조회에 공통으로 쓰는 SELECT 절. {@link #read(ResultSet)} 의 컬럼 순서와 맞춰야 한다. */
    private static final String SELECT = "SELECT USER_NO, USER_ID, NICKNAME, EMAIL, PW_HASH, PW_SALT, PW_ITERATIONS,"
            + " IS_MASTER, IS_LOCKED, CREATED_AT, UPDATED_AT FROM GC_USER";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private UserDao() {
    }

    /**
     * 로그인 ID 로 사용자를 찾는다. (대소문자 구분 없음)
     *
     * @param conn   DB 연결
     * @param userId 로그인 ID
     * @return 사용자. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static User findByUserId(Connection conn, String userId) throws SQLException {
        if (userId == null) {
            return null;
        }
        try (PreparedStatement ps = conn.prepareStatement(SELECT + " WHERE USER_ID = ?")) {
            ps.setString(1, userId);
            return readOne(ps);
        }
    }

    /**
     * 사용자 일련번호로 사용자를 찾는다.
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 사용자. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    public static User findByNo(Connection conn, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SELECT + " WHERE USER_NO = ?")) {
            ps.setLong(1, userNo);
            return readOne(ps);
        }
    }

    /**
     * 마스터 관리자가 등록되어 있는지 확인한다. 초기설정 완료 여부를 판정하는 데 쓴다.
     *
     * @param conn DB 연결
     * @return 마스터 관리자가 있으면 true
     * @throws SQLException 조회에 실패한 경우
     */
    public static boolean existsMaster(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM GC_USER WHERE IS_MASTER = TRUE");
             ResultSet rs = ps.executeQuery()) {
            return rs.next() && rs.getInt(1) > 0;
        }
    }

    /**
     * 같은 닉네임(대소문자 구분 없음)을 쓰는 다른 사용자가 있는지 확인한다.
     *
     * @param conn         DB 연결
     * @param nickname     확인할 닉네임
     * @param exceptUserNo 검사에서 뺄 사용자 일련번호 (본인 정보를 수정할 때 본인). 없으면 0.
     * @return 다른 사용자가 이미 쓰고 있으면 true
     * @throws SQLException 조회에 실패한 경우
     */
    public static boolean existsNickname(Connection conn, String nickname, long exceptUserNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM GC_USER WHERE NICKNAME = ? AND USER_NO <> ?")) {
            ps.setString(1, nickname);
            ps.setLong(2, exceptUserNo);
            return count(ps) > 0;
        }
    }

    /**
     * 같은 이메일(대소문자 구분 없음)을 쓰는 다른 사용자가 있는지 확인한다.
     *
     * @param conn         DB 연결
     * @param email        확인할 이메일
     * @param exceptUserNo 검사에서 뺄 사용자 일련번호. 없으면 0.
     * @return 다른 사용자가 이미 쓰고 있으면 true
     * @throws SQLException 조회에 실패한 경우
     */
    public static boolean existsEmail(Connection conn, String email, long exceptUserNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM GC_USER WHERE EMAIL = ? AND USER_NO <> ?")) {
            ps.setString(1, email);
            ps.setLong(2, exceptUserNo);
            return count(ps) > 0;
        }
    }

    /**
     * 사용자를 등록한다. 입력 값의 형식 검증은 호출한 쪽에서 미리 해야 한다.
     *
     * @param conn     DB 연결
     * @param userId   로그인 ID
     * @param nickname 닉네임
     * @param email    이메일. 마스터 관리자는 null 이어도 된다.
     * @param password 비밀번호 해시 결과
     * @param master   마스터 관리자이면 true
     * @return 새 사용자의 일련번호
     * @throws SQLException 등록에 실패한 경우 (ID, 닉네임, 이메일 중복 포함. {@link Database#isUniqueViolation(SQLException)} 로 구분)
     */
    public static long insert(Connection conn, String userId, String nickname, String email, PasswordHash password,
            boolean master) throws SQLException {
        Timestamp now = new Timestamp(System.currentTimeMillis());
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO GC_USER (USER_ID, NICKNAME, EMAIL, PW_HASH, PW_SALT, PW_ITERATIONS, IS_MASTER, IS_LOCKED,"
                        + " CREATED_AT, UPDATED_AT) VALUES (?, ?, ?, ?, ?, ?, ?, FALSE, ?, ?)",
                new String[] {"USER_NO"})) {
            ps.setString(1, userId);
            ps.setString(2, nickname);
            if (email == null) {
                ps.setNull(3, Types.VARCHAR);
            } else {
                ps.setString(3, email);
            }
            ps.setString(4, password.getHash());
            ps.setString(5, password.getSalt());
            ps.setInt(6, password.getIterations());
            ps.setBoolean(7, master);
            ps.setTimestamp(8, now);
            ps.setTimestamp(9, now);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("새 사용자의 일련번호를 얻지 못했습니다.");
                }
                return keys.getLong(1);
            }
        }
    }

    /**
     * 사용자의 닉네임과 이메일을 바꾼다.
     *
     * @param conn     DB 연결
     * @param userNo   사용자 일련번호
     * @param nickname 새 닉네임
     * @param email    새 이메일. 마스터 관리자는 null 이어도 된다.
     * @return 바뀐 행이 있으면 true
     * @throws SQLException 수정에 실패한 경우 (닉네임, 이메일 중복 포함)
     */
    public static boolean updateProfile(Connection conn, long userNo, String nickname, String email)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE GC_USER SET NICKNAME = ?, EMAIL = ?, UPDATED_AT = ? WHERE USER_NO = ?")) {
            ps.setString(1, nickname);
            if (email == null) {
                ps.setNull(2, Types.VARCHAR);
            } else {
                ps.setString(2, email);
            }
            ps.setTimestamp(3, new Timestamp(System.currentTimeMillis()));
            ps.setLong(4, userNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 사용자의 비밀번호를 바꾼다.
     *
     * @param conn     DB 연결
     * @param userNo   사용자 일련번호
     * @param password 새 비밀번호의 해시 결과
     * @return 바뀐 행이 있으면 true
     * @throws SQLException 수정에 실패한 경우
     */
    public static boolean updatePassword(Connection conn, long userNo, PasswordHash password) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE GC_USER SET PW_HASH = ?, PW_SALT = ?, PW_ITERATIONS = ?, UPDATED_AT = ? WHERE USER_NO = ?")) {
            ps.setString(1, password.getHash());
            ps.setString(2, password.getSalt());
            ps.setInt(3, password.getIterations());
            ps.setTimestamp(4, new Timestamp(System.currentTimeMillis()));
            ps.setLong(5, userNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 사용자를 잠그거나 잠금을 푼다. 마스터 관리자는 잠기지 않는다.
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @param locked true 이면 잠그고, false 이면 잠금을 푼다.
     * @return 바뀐 행이 있으면 true. 마스터 관리자이거나 없는 사용자이면 false.
     * @throws SQLException 수정에 실패한 경우
     */
    public static boolean setLocked(Connection conn, long userNo, boolean locked) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE GC_USER SET IS_LOCKED = ?, UPDATED_AT = ? WHERE USER_NO = ? AND IS_MASTER = FALSE")) {
            ps.setBoolean(1, locked);
            ps.setTimestamp(2, new Timestamp(System.currentTimeMillis()));
            ps.setLong(3, userNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 모든 사용자를 반환한다. 마스터 관리자가 맨 앞이고 나머지는 ID 순서이다. (관리 &gt; 사용자 관리 화면)
     *
     * @param conn DB 연결
     * @return 사용자 목록
     * @throws SQLException 조회에 실패한 경우
     */
    public static List<User> listAll(Connection conn) throws SQLException {
        List<User> users = new ArrayList<User>();
        try (PreparedStatement ps = conn.prepareStatement(SELECT + " ORDER BY IS_MASTER DESC, USER_ID");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                users.add(read(rs));
            }
        }
        return users;
    }

    /**
     * 사용자를 지운다. 토큰과 저장소 권한 행은 외래 키 설정에 따라 함께 지워지고, 게시글은 작성자가 비워진 채 남는다.
     * 마스터 관리자는 지우지 않는다.
     *
     * @param conn   DB 연결
     * @param userNo 사용자 일련번호
     * @return 지운 행이 있으면 true. 마스터 관리자이거나 없는 사용자이면 false.
     * @throws SQLException 삭제에 실패한 경우 (소유한 저장소가 있으면 외래 키 위반.
     *                      {@link Database#isForeignKeyViolation(SQLException)} 로 구분)
     */
    public static boolean delete(Connection conn, long userNo) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_USER WHERE USER_NO = ? AND IS_MASTER = FALSE")) {
            ps.setLong(1, userNo);
            return ps.executeUpdate() > 0;
        }
    }

    /**
     * 조회 결과의 첫 행을 사용자 객체로 만든다.
     *
     * @param ps 실행할 조회문
     * @return 사용자. 결과가 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    private static User readOne(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? read(rs) : null;
        }
    }

    /**
     * 조회 결과의 현재 행을 사용자 객체로 만든다. 컬럼 순서는 {@link #SELECT} 와 같다.
     *
     * @param rs 조회 결과
     * @return 사용자
     * @throws SQLException 값을 읽지 못한 경우
     */
    static User read(ResultSet rs) throws SQLException {
        return new User(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5),
                rs.getString(6), rs.getInt(7), rs.getBoolean(8), rs.getBoolean(9), rs.getTimestamp(10),
                rs.getTimestamp(11));
    }

    /**
     * COUNT 조회문을 실행해 결과 숫자를 반환한다.
     *
     * @param ps COUNT 조회문
     * @return 조회된 개수
     * @throws SQLException 조회에 실패한 경우
     */
    private static int count(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }
}
