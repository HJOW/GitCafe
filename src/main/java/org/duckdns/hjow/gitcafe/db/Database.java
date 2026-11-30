package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.h2.jdbcx.JdbcConnectionPool;

/**
 * H2 파일 데이터베이스(~/.gitcafe/db/gitcafe)의 연결을 관리하는 클래스.
 *
 * <p>사용법</p>
 * <ol>
 *   <li>기동 시 {@link #open()} 을 한 번 호출한다.</li>
 *   <li>DB 작업이 필요할 때마다 {@link #getConnection()} 으로 연결을 빌리고, 반드시 try-with-resources 로 닫아 반납한다.</li>
 *   <li>종료 시 {@link #close()} 를 호출해 데이터 파일을 정상적으로 닫는다.</li>
 * </ol>
 *
 * <p>테이블은 기동할 때가 아니라 초기설정을 수행할 때 {@link #createSchema()} 로 만든다.
 * 그 전에는 {@link #isSchemaReady()} 가 false 를 반환한다.</p>
 */
public final class Database {

    /** 동시에 빌려줄 수 있는 최대 연결 수. */
    public static final int MAX_CONNECTIONS = 30;

    /** 연결이 모두 사용 중일 때 빈 연결을 기다리는 최대 시간. (초) */
    public static final int CONNECTION_WAIT_SECONDS = 10;

    /** H2 오류 코드: 다른 프로세스가 DB 파일을 쓰고 있음 (DATABASE_ALREADY_OPEN_1). */
    private static final int H2_ERROR_DATABASE_IN_USE = 90020;

    /** H2 접속 계정 이름. DB 파일은 이 프로그램만 직접 열기 때문에 고정 계정을 쓴다. */
    private static final String DB_USER = "sa";

    /** H2 접속 비밀번호. */
    private static final String DB_PASSWORD = "";

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(Database.class.getName());

    /** DB 파일 위치를 알려주는 GitCafe 데이터 디렉토리. */
    private final GitCafeHome home;

    /** H2 가 제공하는 연결 풀. 열려 있지 않으면 null. */
    private JdbcConnectionPool pool;

    /** 테이블이 만들어져 있는 것을 확인했으면 true. 한 번 true 가 되면 다시 확인하지 않는다. */
    private volatile boolean schemaReady;

    /**
     * 지정한 데이터 디렉토리 아래의 DB 파일을 사용하는 객체를 만든다. 이 시점에는 DB 를 열지 않는다.
     *
     * @param home GitCafe 데이터 디렉토리
     */
    public Database(GitCafeHome home) {
        this.home = home;
    }

    /**
     * DB 파일을 열고 연결 풀을 준비한다. DB 파일이 없으면 새로 만든다. 이미 열려 있으면 아무 일도 하지 않는다.
     *
     * @throws SQLException DB 를 열 수 없는 경우 (다른 GitCafe 가 같은 파일을 사용 중인 경우 포함)
     */
    public synchronized void open() throws SQLException {
        if (pool != null) {
            return;
        }
        JdbcConnectionPool created = JdbcConnectionPool.create(buildUrl(), DB_USER, DB_PASSWORD);
        created.setMaxConnections(MAX_CONNECTIONS);
        created.setLoginTimeout(CONNECTION_WAIT_SECONDS);
        try (Connection conn = created.getConnection()) {
            schemaReady = Schema.exists(conn);
        } catch (SQLException e) {
            created.dispose();
            throw e;
        }
        pool = created;
    }

    /**
     * H2 접속 URL 을 만든다. JVM 종료 시 H2 가 스스로 닫히지 않게 하고(DB_CLOSE_ON_EXIT=FALSE),
     * 대신 {@link #close()} 에서 닫는다.
     *
     * @return JDBC URL
     * @throws SQLException DB 경로에 URL 에 쓸 수 없는 문자(;)가 있는 경우
     */
    private String buildUrl() throws SQLException {
        String path = home.getDbFile().getAbsolutePath().replace('\\', '/');
        if (path.indexOf(';') >= 0) {
            throw new SQLException("DB 경로에 세미콜론(;)이 있어 H2 를 열 수 없습니다: " + path);
        }
        return "jdbc:h2:file:" + path + ";DB_CLOSE_ON_EXIT=FALSE";
    }

    /**
     * 연결 풀에서 DB 연결을 하나 빌린다. 다 쓴 뒤 반드시 {@link Connection#close()} 로 반납해야 한다.
     *
     * @return DB 연결 (자동 커밋 상태)
     * @throws SQLException DB 가 열려 있지 않거나 연결을 얻지 못한 경우
     */
    public Connection getConnection() throws SQLException {
        JdbcConnectionPool current;
        synchronized (this) {
            current = pool;
        }
        if (current == null) {
            throw new SQLException("데이터베이스가 열려 있지 않습니다.");
        }
        return current.getConnection();
    }

    /**
     * 연결을 하나 빌려 작업을 수행하고 반납한다. 연결은 자동 커밋 상태이다.
     *
     * <p>사용법: {@code User user = database.execute(conn -> UserDao.findByUserId(conn, id));}</p>
     *
     * @param <T>  작업 결과의 타입
     * @param work 수행할 작업
     * @return 작업 결과
     * @throws SQLException 연결을 얻지 못했거나 작업에 실패한 경우
     */
    public <T> T execute(SqlWork<T> work) throws SQLException {
        try (Connection conn = getConnection()) {
            return work.run(conn);
        }
    }

    /**
     * 연결을 하나 빌려 하나의 트랜잭션으로 작업을 수행한다.
     * 작업이 정상적으로 끝나면 커밋하고, 예외가 나면 롤백한 뒤 예외를 그대로 던진다.
     *
     * @param <T>  작업 결과의 타입
     * @param work 수행할 작업
     * @return 작업 결과
     * @throws SQLException 연결을 얻지 못했거나 작업 또는 커밋에 실패한 경우
     */
    public <T> T inTransaction(SqlWork<T> work) throws SQLException {
        try (Connection conn = getConnection()) {
            conn.setAutoCommit(false);
            boolean committed = false;
            try {
                T result = work.run(conn);
                conn.commit();
                committed = true;
                return result;
            } finally {
                if (!committed) {
                    try {
                        conn.rollback();
                    } catch (SQLException e) {
                        LOG.log(Level.WARNING, "트랜잭션을 롤백하지 못했습니다.", e);
                    }
                }
                // 연결 풀에 반납하기 전에 기본 상태(자동 커밋)로 되돌린다.
                conn.setAutoCommit(true);
            }
        }
    }

    /**
     * 예외가 고유 제약(UNIQUE, PRIMARY KEY) 위반 때문에 생긴 것인지 확인한다.
     * 중복 검사 직후 다른 요청이 같은 값을 먼저 등록한 경우를 알아내는 데 쓴다.
     *
     * @param e 확인할 예외
     * @return 고유 제약 위반이면 true
     */
    public static boolean isUniqueViolation(SQLException e) {
        for (SQLException current = e; current != null; current = current.getNextException()) {
            if ("23505".equals(current.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 예외가 "다른 프로세스가 DB 파일을 쓰고 있음" (H2 오류 90020) 때문에 생긴 것인지 확인한다.
     * 실행 중인 GitCafe 가 있는데 같은 데이터 경로로 다시 실행하거나 백업/복원 도구를 실행한 경우이다.
     *
     * @param e 확인할 예외
     * @return 다른 프로세스가 DB 를 쓰고 있어서 열지 못한 경우 true
     */
    public static boolean isInUse(SQLException e) {
        for (SQLException current = e; current != null; current = current.getNextException()) {
            if (current.getErrorCode() == H2_ERROR_DATABASE_IN_USE) {
                return true;
            }
        }
        return false;
    }

    /**
     * 예외가 외래 키 제약 위반(다른 행이 참조하고 있는 행을 지우려 한 경우 등) 때문에 생긴 것인지 확인한다.
     * 소유한 저장소가 있는 사용자를 지우려 한 경우를 알아내는 데 쓴다.
     *
     * @param e 확인할 예외
     * @return 외래 키 제약 위반이면 true
     */
    public static boolean isForeignKeyViolation(SQLException e) {
        for (SQLException current = e; current != null; current = current.getNextException()) {
            String state = current.getSQLState();
            if ("23503".equals(state) || "23506".equals(state)) {
                return true;
            }
        }
        return false;
    }

    /**
     * GitCafe 테이블이 만들어져 있는지 확인한다. 초기설정 전에는 false 이다.
     *
     * @return 테이블이 있으면 true. DB 가 닫혀 있거나 확인에 실패하면 false.
     */
    public boolean isSchemaReady() {
        if (schemaReady) {
            return true;
        }
        try (Connection conn = getConnection()) {
            if (Schema.exists(conn)) {
                schemaReady = true;
            }
        } catch (SQLException e) {
            LOG.log(Level.FINE, "테이블 존재 여부를 확인하지 못했습니다.", e);
        }
        return schemaReady;
    }

    /**
     * GitCafe 가 사용하는 모든 테이블을 만든다. 초기설정을 수행할 때 호출한다. 이미 있는 테이블은 건드리지 않는다.
     *
     * @throws SQLException 테이블을 만들지 못한 경우
     */
    public void createSchema() throws SQLException {
        try (Connection conn = getConnection()) {
            Schema.create(conn);
        }
        schemaReady = true;
    }

    /**
     * 연결 풀을 정리하고 DB 파일을 닫는다. 프로그램 종료 시 호출한다. 이미 닫혀 있으면 아무 일도 하지 않는다.
     */
    public synchronized void close() {
        if (pool != null) {
            pool.dispose();
            pool = null;
        }
    }
}
