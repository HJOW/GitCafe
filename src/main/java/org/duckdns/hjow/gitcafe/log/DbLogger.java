package org.duckdns.hjow.gitcafe.log;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.SettingKey;
import org.duckdns.hjow.gitcafe.db.Database;

/**
 * 로그를 유형별로 DB(GC_LOG 테이블)에 기록하는 클래스. 관리 메뉴의 로그 조회 화면은 여기서 기록한 로그만 보여준다.
 *
 * <p>사용법</p>
 * <ul>
 *   <li>일반 기록: {@link #info(LogType, String, String, String)}, {@link #warn(LogType, String, String, String)}</li>
 *   <li>오류 기록: {@link #error(String, String, String, Throwable)}</li>
 *   <li>보관 기간이 지난 로그의 자동 삭제: 기동 시 {@link #startCleanup(DbSettings)}, 종료 시 {@link #stopCleanup()}</li>
 * </ul>
 *
 * <p>기록에 실패해도 예외를 던지지 않고 다시 시도하지도 않는다. 실패 사실만 파일 로그에 남긴다.
 * 초기설정 전이라 테이블이 없을 때는 조용히 건너뛴다.</p>
 *
 * <p>주의: 토큰이나 비밀번호 같은 비밀 값을 메시지나 상세 내용에 넣지 않는다.</p>
 */
public final class DbLogger {

    /** MESSAGE 컬럼의 최대 길이. 더 긴 메시지는 잘라서 저장한다. */
    public static final int MAX_MESSAGE_LENGTH = 1000;

    /** USER_ID 컬럼의 최대 길이. */
    public static final int MAX_USER_ID_LENGTH = 100;

    /** CLIENT_IP 컬럼의 최대 길이. */
    public static final int MAX_CLIENT_IP_LENGTH = 64;

    /** DETAIL 컬럼에 저장하는 최대 길이. 스택 트레이스가 지나치게 길어지는 것을 막는다. */
    public static final int MAX_DETAIL_LENGTH = 20000;

    /** 기동 후 첫 정리 작업까지 기다리는 시간. (분) */
    private static final long CLEANUP_INITIAL_DELAY_MINUTES = 1;

    /** 정리 작업의 실행 간격. (분) 하루 한 번이다. */
    private static final long CLEANUP_INTERVAL_MINUTES = 24 * 60;

    /** 이 클래스의 로거. DB 기록에 실패했을 때 파일 로그로 알리는 데 쓴다. */
    private static final Logger LOG = Logger.getLogger(DbLogger.class.getName());

    /** 로그 테이블이 있는 데이터베이스. */
    private final Database database;

    /** 보관 기간이 지난 로그를 주기적으로 지우는 스케줄러. 시작하지 않았으면 null. */
    private ScheduledExecutorService cleanupExecutor;

    /**
     * 지정한 데이터베이스에 로그를 기록하는 객체를 만든다.
     *
     * @param database 로그 테이블이 있는 데이터베이스
     */
    public DbLogger(Database database) {
        this.database = database;
    }

    /**
     * 로그 한 건을 DB 에 기록한다. 실패해도 예외를 던지지 않으며 다시 시도하지 않는다.
     *
     * @param type     로그 유형
     * @param level    심각도
     * @param userId   관련 사용자 ID. 없으면 null.
     * @param clientIp 접속자 IP. 없으면 null.
     * @param message  한 줄 요약 메시지
     * @param detail   상세 내용(스택 트레이스 등). 없으면 null.
     */
    public void log(LogType type, LogLevel level, String userId, String clientIp, String message, String detail) {
        if (type == null || level == null) {
            return;
        }
        try {
            if (!database.isSchemaReady()) {
                return;
            }
            try (Connection conn = database.getConnection();
                 PreparedStatement ps = conn.prepareStatement(
                         "INSERT INTO GC_LOG (LOG_TYPE, LOG_LEVEL, USER_ID, CLIENT_IP, MESSAGE, DETAIL, CREATED_AT)"
                                 + " VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                ps.setString(1, type.name());
                ps.setString(2, level.name());
                setNullableString(ps, 3, truncate(userId, MAX_USER_ID_LENGTH));
                setNullableString(ps, 4, truncate(clientIp, MAX_CLIENT_IP_LENGTH));
                ps.setString(5, truncate(message == null ? "" : message, MAX_MESSAGE_LENGTH));
                String detailText = truncate(detail, MAX_DETAIL_LENGTH);
                if (detailText == null) {
                    ps.setNull(6, Types.CLOB);
                } else {
                    ps.setString(6, detailText);
                }
                ps.setTimestamp(7, new Timestamp(System.currentTimeMillis()));
                ps.executeUpdate();
            }
        } catch (Exception e) {
            // 기록 실패 시 다시 시도하지 않는다. 실패 사실만 파일 로그에 남긴다.
            LOG.log(Level.WARNING, "DB 로그 기록에 실패했습니다. (유형: " + type + ")", e);
        }
    }

    /**
     * 정상 동작 로그(INFO)를 기록한다.
     *
     * @param type     로그 유형
     * @param userId   관련 사용자 ID. 없으면 null.
     * @param clientIp 접속자 IP. 없으면 null.
     * @param message  한 줄 요약 메시지
     */
    public void info(LogType type, String userId, String clientIp, String message) {
        log(type, LogLevel.INFO, userId, clientIp, message, null);
    }

    /**
     * 주의가 필요한 로그(WARN)를 기록한다.
     *
     * @param type     로그 유형
     * @param userId   관련 사용자 ID. 없으면 null.
     * @param clientIp 접속자 IP. 없으면 null.
     * @param message  한 줄 요약 메시지
     */
    public void warn(LogType type, String userId, String clientIp, String message) {
        log(type, LogLevel.WARN, userId, clientIp, message, null);
    }

    /**
     * 오류 로그(유형 ERROR, 심각도 ERROR)를 기록한다. 예외의 스택 트레이스를 상세 내용으로 저장한다.
     *
     * @param userId   관련 사용자 ID. 없으면 null.
     * @param clientIp 접속자 IP. 없으면 null.
     * @param message  한 줄 요약 메시지
     * @param error    발생한 예외. 없으면 null.
     */
    public void error(String userId, String clientIp, String message, Throwable error) {
        log(LogType.ERROR, LogLevel.ERROR, userId, clientIp, message, stackTraceOf(error));
    }

    /**
     * 지정한 일수보다 오래된 로그를 지운다.
     *
     * @param days 보관 일수. 1 이상이어야 한다.
     * @return 지운 로그 건수. 테이블이 없거나 실패하면 0.
     */
    public int purgeOlderThan(int days) {
        if (days < 1) {
            throw new IllegalArgumentException("보관 일수는 1 이상이어야 합니다: " + days);
        }
        try {
            if (!database.isSchemaReady()) {
                return 0;
            }
            long cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(days);
            try (Connection conn = database.getConnection();
                 PreparedStatement ps = conn.prepareStatement("DELETE FROM GC_LOG WHERE CREATED_AT < ?")) {
                ps.setTimestamp(1, new Timestamp(cutoff));
                return ps.executeUpdate();
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "오래된 DB 로그를 지우지 못했습니다.", e);
            return 0;
        }
    }

    /**
     * 보관 기간이 지난 로그를 하루 한 번 지우는 작업을 시작한다. 기동 1분 뒤에 처음 실행된다.
     * 보관 기간은 실행할 때마다 설정({@link SettingKey#LOG_RETENTION_DAYS})에서 읽으므로 화면에서 바꾼 값이 반영된다.
     * 이미 시작했으면 아무 일도 하지 않는다.
     *
     * @param settings 보관 기간을 읽을 설정 객체
     */
    public synchronized void startCleanup(final DbSettings settings) {
        if (cleanupExecutor != null) {
            return;
        }
        ThreadFactory threadFactory = r -> {
            Thread thread = new Thread(r, "gitcafe-log-cleanup");
            thread.setDaemon(true);
            return thread;
        };
        cleanupExecutor = Executors.newSingleThreadScheduledExecutor(threadFactory);
        cleanupExecutor.scheduleAtFixedRate(() -> {
            try {
                int days = settings.getInt(SettingKey.LOG_RETENTION_DAYS);
                int deleted = purgeOlderThan(days);
                if (deleted > 0) {
                    LOG.info("보관 기간(" + days + "일)이 지난 DB 로그 " + deleted + "건을 지웠습니다.");
                }
            } catch (RuntimeException e) {
                LOG.log(Level.WARNING, "DB 로그 정리 작업 중 오류가 발생했습니다.", e);
            }
        }, CLEANUP_INITIAL_DELAY_MINUTES, CLEANUP_INTERVAL_MINUTES, TimeUnit.MINUTES);
    }

    /**
     * 로그 정리 작업을 멈춘다. 프로그램 종료 시 호출한다.
     */
    public synchronized void stopCleanup() {
        if (cleanupExecutor != null) {
            cleanupExecutor.shutdownNow();
            cleanupExecutor = null;
        }
    }

    /**
     * 예외의 스택 트레이스를 문자열로 만든다.
     *
     * @param error 예외. null 일 수 있다.
     * @return 스택 트레이스 문자열. 예외가 null 이면 null.
     */
    public static String stackTraceOf(Throwable error) {
        if (error == null) {
            return null;
        }
        StringWriter sw = new StringWriter();
        PrintWriter pw = new PrintWriter(sw);
        error.printStackTrace(pw);
        pw.flush();
        return sw.toString();
    }

    /**
     * 문자열이 최대 길이를 넘으면 잘라낸다.
     *
     * @param text      원본 문자열. null 일 수 있다.
     * @param maxLength 최대 길이
     * @return 최대 길이 이하의 문자열. 원본이 null 이면 null.
     */
    private static String truncate(String text, int maxLength) {
        if (text == null || text.length() <= maxLength) {
            return text;
        }
        return text.substring(0, maxLength);
    }

    /**
     * 문자열 파라미터를 지정한다. 값이 null 이면 SQL NULL 로 지정한다.
     *
     * @param ps    SQL 문
     * @param index 파라미터 순번 (1 부터)
     * @param value 값. null 일 수 있다.
     * @throws SQLException 파라미터를 지정하지 못한 경우
     */
    private static void setNullableString(PreparedStatement ps, int index, String value) throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.VARCHAR);
        } else {
            ps.setString(index, value);
        }
    }
}
