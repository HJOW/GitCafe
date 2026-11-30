package org.duckdns.hjow.gitcafe.repo;

import java.sql.Connection;
import java.sql.SQLException;

import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.PermType;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.RepoPermDao;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.i18n.Msg;

/**
 * 저장소 권한 부여와 소유자 변경 규칙을 모은 클래스. 저장소 설정 화면(소유자)과 관리 &gt; 저장소 관리 화면(마스터)이 함께 쓴다.
 *
 * <p>각 메소드는 규칙에 맞지 않으면 안내 문구({@link Msg})를 반환하고, 처리했으면 null 을 반환한다.
 * 넘겨받은 연결을 쓰며 커밋하지 않는다. 여러 변경을 한 번에 하는 {@link #changeOwner} 는
 * {@link Database#inTransaction} 안에서 호출한다.</p>
 */
public final class RepoPermissions {

    /** 이미 목록에 있는 사용자를 추가하려 할 때의 안내 문구 키. */
    private static final String ALREADY_LISTED = "repo.perm.alreadyListed";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private RepoPermissions() {
    }

    /**
     * 사용자 ID 로 찾은 사용자에게 저장소 권한을 준다.
     * 소유자, 마스터 관리자, 이미 권한을 받은 사용자, 없는 ID 는 거부한다. ID 의 대소문자는 구분하지 않는다.
     *
     * @param conn   DB 연결
     * @param repo   저장소
     * @param userId 권한을 줄 사용자의 ID (앞뒤 공백을 지운 값, 비어 있지 않아야 한다)
     * @param type   권한 종류
     * @return 거부한 경우 안내 문구, 권한을 주었으면 null
     * @throws SQLException DB 작업에 실패한 경우
     */
    public static Msg grant(Connection conn, RepoInfo repo, String userId, PermType type) throws SQLException {
        User target = UserDao.findByUserId(conn, userId);
        if (target == null) {
            return Msg.of("repo.perm.noSuchUser", userId);
        }
        if (target.getUserNo() == repo.getOwnerNo()) {
            return Msg.of("repo.perm.ownerHasAll");
        }
        if (target.isMaster()) {
            return Msg.of("repo.perm.masterHasAll");
        }
        if (RepoPermDao.find(conn, repo.getRepoNo(), target.getUserNo()) != null) {
            return Msg.of(ALREADY_LISTED);
        }
        try {
            RepoPermDao.insert(conn, repo.getRepoNo(), target.getUserNo(), type);
        } catch (SQLException e) {
            if (Database.isUniqueViolation(e)) {
                return Msg.of(ALREADY_LISTED);
            }
            throw e;
        }
        return null;
    }

    /**
     * 저장소의 소유자를 사용자 ID 로 찾은 사용자로 바꾼다. 새 소유자가 따로 받아 둔 권한 행은 지운다. (소유자는 모든 권한이 있으므로)
     * 이전 소유자에게는 권한이 남지 않는다. 필요하면 권한을 다시 준다. 잠긴 사용자는 소유자로 지정하지 않는다.
     *
     * @param conn   DB 연결 (트랜잭션 안이어야 한다)
     * @param repo   저장소
     * @param userId 새 소유자의 ID (앞뒤 공백을 지운 값)
     * @return 거부한 경우 안내 문구, 바꿨으면 null
     * @throws SQLException DB 작업에 실패한 경우
     */
    public static Msg changeOwner(Connection conn, RepoInfo repo, String userId) throws SQLException {
        if (userId == null || userId.isEmpty()) {
            return Msg.of("repo.owner.idRequired");
        }
        User target = UserDao.findByUserId(conn, userId);
        if (target == null) {
            return Msg.of("repo.perm.noSuchUser", userId);
        }
        if (target.getUserNo() == repo.getOwnerNo()) {
            return Msg.of("repo.owner.alreadyOwner");
        }
        if (target.isLocked()) {
            return Msg.of("repo.owner.locked");
        }
        RepoPermDao.delete(conn, repo.getRepoNo(), target.getUserNo());
        if (!RepoDao.updateOwner(conn, repo.getRepoNo(), target.getUserNo())) {
            return Msg.of("repo.owner.repoGone");
        }
        return null;
    }
}
