package org.duckdns.hjow.gitcafe.repo;

import java.io.File;
import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.locks.Lock;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.git.RepoStorage;

/**
 * 저장소의 DB 행과 bare 저장소 디렉토리를 함께 만들고 지우는 클래스. 둘 중 하나만 남지 않도록 실패하면 정리한다.
 *
 * <ul>
 *   <li>생성: DB 행 등록 → 디렉토리 생성 → 커밋. 커밋 전에 실패하면 롤백하고 만든 디렉토리를 지운다.</li>
 *   <li>삭제: 디렉토리를 휴지통으로 옮김 → DB 행 삭제 → 휴지통에서 지움. DB 삭제에 실패하면 디렉토리를 되돌린다.</li>
 * </ul>
 *
 * <p>입력 값의 형식 검증({@link org.duckdns.hjow.gitcafe.util.Validators})은 호출한 쪽에서 미리 해야 한다.</p>
 */
public final class RepoService {

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(RepoService.class.getName());

    /** 데이터베이스. */
    private final Database database;

    /** 저장소 디렉토리 관리자. */
    private final RepoStorage storage;

    /**
     * 저장소 서비스를 만든다.
     *
     * @param database 데이터베이스
     * @param storage  저장소 디렉토리 관리자
     */
    public RepoService(Database database, RepoStorage storage) {
        this.database = database;
        this.storage = storage;
    }

    /**
     * 저장소를 만든다.
     *
     * @param owner       소유자
     * @param repoId      고유ID
     * @param name        이름
     * @param description 설명
     * @return 만든 저장소
     * @throws RepoException 고유ID 가 이미 쓰이고 있거나, 같은 이름의 디렉토리가 남아 있는 경우
     * @throws SQLException  DB 작업에 실패한 경우
     * @throws IOException   디렉토리를 만들지 못한 경우
     */
    public RepoInfo create(User owner, final String repoId, String name, String description)
            throws RepoException, SQLException, IOException {
        if (database.execute(conn -> RepoDao.findByRepoId(conn, repoId)) != null) {
            throw new RepoException("이미 사용 중인 고유ID 입니다. (대소문자만 다른 고유ID 도 쓸 수 없습니다)");
        }
        if (storage.exists(repoId)) {
            LOG.warning("DB 에 없는 저장소 디렉토리가 남아 있어 저장소를 만들지 않았습니다: " + storage.directoryOf(repoId));
            throw new RepoException("같은 고유ID 의 저장소 파일이 남아 있어 만들 수 없습니다. 다른 고유ID 를 쓰거나 관리자에게 문의해 주세요.");
        }
        try (Connection conn = database.getConnection()) {
            conn.setAutoCommit(false);
            boolean created = false;
            boolean committed = false;
            try {
                RepoDao.insert(conn, repoId, name, description, owner.getUserNo());
                storage.create(repoId);
                created = true;
                conn.commit();
                committed = true;
            } catch (SQLException e) {
                if (Database.isUniqueViolation(e)) {
                    throw new RepoException("이미 사용 중인 고유ID 입니다. (대소문자만 다른 고유ID 도 쓸 수 없습니다)");
                }
                throw e;
            } finally {
                if (!committed) {
                    try {
                        conn.rollback();
                    } catch (SQLException e) {
                        LOG.log(Level.WARNING, "저장소 등록을 롤백하지 못했습니다.", e);
                    }
                    if (created && !storage.deleteTree(storage.directoryOf(repoId))) {
                        LOG.warning("실패한 저장소 생성의 디렉토리를 지우지 못했습니다: " + storage.directoryOf(repoId));
                    }
                }
                conn.setAutoCommit(true);
            }
        }
        return database.execute(conn -> RepoDao.findByRepoId(conn, repoId));
    }

    /**
     * 저장소를 지운다. DB 행, 권한 행, 디렉토리가 모두 지워진다.
     *
     * @param repo 지울 저장소
     * @throws RepoException 저장소 파일을 다른 요청이 쓰고 있어 옮기지 못한 경우 (아무것도 지우지 않은 상태)
     * @throws SQLException  DB 행을 지우지 못한 경우 (디렉토리는 원래 자리로 되돌린다)
     */
    public void delete(final RepoInfo repo) throws RepoException, SQLException {
        Lock lock = storage.lockFor(repo.getRepoId()).writeLock();
        if (!lock.tryLock()) {
            throw new RepoException("저장소 파일을 사용 중이라 지금은 삭제할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        }
        try {
            RepoInfo current = database.execute(conn -> RepoDao.findByRepoId(conn, repo.getRepoId()));
            if (current != null && current.getRepoNo() == repo.getRepoNo()) {
                deleteLocked(current);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * 쓰기 잠금 안에서 확인한 저장소의 DB 행과 파일을 지운다.
     *
     * @param repo 삭제할 저장소의 최신 DB 정보
     * @throws RepoException 저장소 디렉토리를 옮기지 못한 경우
     * @throws SQLException DB 행을 지우지 못한 경우
     */
    private void deleteLocked(RepoInfo repo) throws RepoException, SQLException {
        File trashed;
        try {
            trashed = storage.moveToTrash(repo.getRepoId());
        } catch (IOException e) {
            LOG.log(Level.WARNING, "저장소 디렉토리를 옮기지 못해 삭제하지 않았습니다: " + repo.getRepoId(), e);
            throw new RepoException("저장소 파일을 사용 중이라 지금은 삭제할 수 없습니다. 잠시 후 다시 시도해 주세요.");
        }
        if (trashed == null) {
            LOG.warning("저장소 디렉토리가 없어 DB 행만 지웁니다: " + repo.getRepoId());
        }
        try {
            database.execute(conn -> Boolean.valueOf(RepoDao.delete(conn, repo.getRepoNo())));
        } catch (SQLException e) {
            if (trashed != null) {
                try {
                    storage.restoreFromTrash(trashed, repo.getRepoId());
                } catch (IOException restoreError) {
                    LOG.log(Level.SEVERE, "저장소 디렉토리를 되돌리지 못했습니다. 휴지통에 있습니다: " + trashed, restoreError);
                }
            }
            throw e;
        }
        if (trashed != null && !storage.deleteTree(trashed)) {
            LOG.warning("휴지통의 저장소 파일을 다 지우지 못했습니다. 다음 기동 때 다시 지웁니다: " + trashed);
        }
    }
}
