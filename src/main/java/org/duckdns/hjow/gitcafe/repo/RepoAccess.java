package org.duckdns.hjow.gitcafe.repo;

import java.sql.Connection;
import java.sql.SQLException;

import org.duckdns.hjow.gitcafe.db.PermType;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.RepoPermDao;
import org.duckdns.hjow.gitcafe.db.User;

/**
 * 저장소 권한 판정 공통 로직. 웹 화면(저장소 페이지, 설정)과 Git Smart HTTP 가 모두 이 판정을 쓴다.
 *
 * <p>판정 순서: 잠긴 사용자 → NONE, 소유자 → OWNER, 마스터 관리자 → MASTER,
 * 권한 행(GC_REPO_PERM)이 있으면 → READ 또는 PUSH, 그 밖에는 → NONE</p>
 */
public final class RepoAccess {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private RepoAccess() {
    }

    /**
     * 사용자가 저장소에 대해 갖는 역할을 정한다.
     *
     * @param conn DB 연결
     * @param repo 저장소
     * @param user 사용자. null 이면 NONE.
     * @return 역할
     * @throws SQLException 권한 조회에 실패한 경우
     */
    public static RepoRole roleOf(Connection conn, RepoInfo repo, User user) throws SQLException {
        if (user == null || user.isLocked()) {
            return RepoRole.NONE;
        }
        if (repo.getOwnerNo() == user.getUserNo()) {
            return RepoRole.OWNER;
        }
        if (user.isMaster()) {
            return RepoRole.MASTER;
        }
        PermType perm = RepoPermDao.find(conn, repo.getRepoNo(), user.getUserNo());
        if (perm == PermType.PUSH) {
            return RepoRole.PUSH;
        }
        if (perm == PermType.READ) {
            return RepoRole.READ;
        }
        return RepoRole.NONE;
    }
}
