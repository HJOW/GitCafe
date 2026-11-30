package org.duckdns.hjow.gitcafe.config;

import java.sql.SQLException;

import org.duckdns.hjow.gitcafe.auth.PasswordHash;
import org.duckdns.hjow.gitcafe.auth.PasswordHasher;
import org.duckdns.hjow.gitcafe.db.BoardDao;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.util.Validators;

/**
 * GitCafe 의 초기설정(최초 실행 후 마스터 관리자 계정 생성)을 수행하고 완료 여부를 판정하는 클래스.
 *
 * <p>초기설정에서 하는 일 (모두 끝나야 완료로 본다)</p>
 * <ol>
 *   <li>모든 테이블을 만든다. ({@link Database#createSchema()})</li>
 *   <li>하나의 트랜잭션으로 마스터 관리자(닉네임 MASTER), 기본 게시판 두 개(공지사항, 자유 게시판),
 *       실행 중 설정의 기본값을 저장한다.</li>
 * </ol>
 *
 * <p>완료 판정: DB 에 마스터 관리자가 있으면 완료이다. 도중에 실패하면 트랜잭션이 롤백되어 마스터가 없으므로
 * 다시 초기설정을 할 수 있다. (테이블 생성은 이미 있는 테이블을 건드리지 않는다)</p>
 */
public final class InitialSetup {

    /** 공지사항 게시판 이름. 로그인 직후 화면에 최근 게시글이 나오는 시스템 게시판이다. */
    public static final String NOTICE_BOARD_NAME = "공지사항";

    /** 자유 게시판 이름. */
    public static final String FREE_BOARD_NAME = "자유 게시판";

    /** 초기설정을 기록할 데이터베이스. */
    private final Database database;

    /** 초기설정 후 메모리 값을 비울 설정 객체. */
    private final DbSettings settings;

    /** 완료를 확인했으면 true. 한 번 true 가 되면 다시 DB 를 조회하지 않는다. */
    private volatile boolean complete;

    /**
     * 초기설정 처리기를 만든다.
     *
     * @param database 데이터베이스
     * @param settings 실행 중 설정
     */
    public InitialSetup(Database database, DbSettings settings) {
        this.database = database;
        this.settings = settings;
    }

    /**
     * 초기설정이 끝났는지 확인한다. 테이블이 있고 마스터 관리자가 등록되어 있으면 끝난 것이다.
     *
     * @return 초기설정이 끝났으면 true
     * @throws SQLException 확인에 실패한 경우
     */
    public boolean isComplete() throws SQLException {
        if (complete) {
            return true;
        }
        if (!database.isSchemaReady()) {
            return false;
        }
        if (database.execute(UserDao::existsMaster).booleanValue()) {
            complete = true;
        }
        return complete;
    }

    /**
     * 초기설정을 수행한다. 동시에 두 요청이 들어와도 하나만 수행된다.
     * 입력 값의 형식은 호출한 쪽이 {@link Validators} 로 미리 검사해야 한다.
     *
     * @param masterId       마스터 관리자의 로그인 ID
     * @param masterPassword 마스터 관리자의 비밀번호
     * @throws IllegalStateException 이미 초기설정이 끝난 경우
     * @throws SQLException          테이블 생성이나 저장에 실패한 경우
     */
    public synchronized void run(final String masterId, String masterPassword) throws SQLException {
        if (isComplete()) {
            throw new IllegalStateException("이미 초기설정이 끝났습니다.");
        }
        database.createSchema();
        final PasswordHash hash = PasswordHasher.hash(masterPassword);
        database.inTransaction(conn -> {
            UserDao.insert(conn, masterId, Validators.MASTER_NICKNAME, null, hash, true);
            BoardDao.insert(conn, NOTICE_BOARD_NAME, 1, true, true);
            BoardDao.insert(conn, FREE_BOARD_NAME, 2, false, false);
            DbSettings.writeDefaults(conn);
            return null;
        });
        settings.clearCache();
        complete = true;
    }
}
