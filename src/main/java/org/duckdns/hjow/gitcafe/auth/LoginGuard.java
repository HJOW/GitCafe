package org.duckdns.hjow.gitcafe.auth;

import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.SettingKey;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.LoginFailDao;

/**
 * 비밀번호 오입력 횟수로 웹 로그인을 차단하는 클래스.
 *
 * <p>규칙: 판정 시간 범위(기본 5분) 안에 비밀번호를 정해진 횟수(기본 5회) 이상 틀리면,
 * 마지막으로 틀린 시각부터 같은 시간(기본 5분) 동안 로그인을 차단한다.
 * 이 판정을 <b>ID 기준</b>과 <b>접속자 IP 기준</b>으로 각각 하며, 둘 중 하나라도 걸리면 차단한다.
 * 횟수와 시간은 설정({@link SettingKey#LOGIN_FAIL_MAX_COUNT}, {@link SettingKey#LOGIN_FAIL_WINDOW_MINUTES})에서
 * 요청마다 읽으므로 화면에서 바꾼 값이 바로 적용된다.</p>
 *
 * <p>존재하지 않는 ID 로 시도한 경우는 기록하지 않는다. (AGENTS.md: ID 를 잘못 입력한 경우는 차단하지 않음)
 * 차단 중에 들어온 시도는 비밀번호를 확인하지 않으므로 새로 기록되지도 않는다.</p>
 *
 * <p>사용법: 로그인 처리 전에 {@link #blockedUntil(String, String)} 로 차단 여부를 보고,
 * 비밀번호가 틀리면 {@link #recordFailure(String, String)} 를 호출한다.</p>
 */
public final class LoginGuard {

    /** 오입력 기록을 보관하는 기간. 판정 시간 범위의 최댓값(1440분)의 두 배보다 길게 잡는다. (밀리초) */
    private static final long RETENTION_MS = TimeUnit.DAYS.toMillis(3);

    /** 기록이 있는 데이터베이스. */
    private final Database database;

    /** 차단 기준을 읽을 설정 객체. */
    private final DbSettings settings;

    /** 현재 시각(밀리초)을 알려주는 시계. */
    private final LongSupplier clock;

    /**
     * 시스템 시계를 쓰는 차단기를 만든다.
     *
     * @param database 기록이 있는 데이터베이스
     * @param settings 차단 기준을 읽을 설정 객체
     */
    public LoginGuard(Database database, DbSettings settings) {
        this(database, settings, System::currentTimeMillis);
    }

    /**
     * 지정한 시계를 쓰는 차단기를 만든다. 시간에 따른 동작을 시험할 때 쓴다.
     *
     * @param database 기록이 있는 데이터베이스
     * @param settings 차단 기준을 읽을 설정 객체
     * @param clock    현재 시각(밀리초)을 알려주는 시계
     */
    public LoginGuard(Database database, DbSettings settings, LongSupplier clock) {
        this.database = database;
        this.settings = settings;
        this.clock = clock;
    }

    /**
     * ID 또는 IP 가 차단 중인지 확인하고, 차단이 풀리는 시각을 반환한다.
     *
     * @param userId   로그인을 시도하는 ID
     * @param clientIp 접속자 IP
     * @return 차단이 풀리는 시각(밀리초). 차단 중이 아니면 0.
     * @throws SQLException 기록을 조회하지 못한 경우
     */
    public long blockedUntil(final String userId, final String clientIp) throws SQLException {
        final long now = clock.getAsLong();
        final int maxCount = settings.getInt(SettingKey.LOGIN_FAIL_MAX_COUNT);
        final long window = windowMillis();
        // 차단을 일으킨 실패는 지난 window 안에 있고, 그 묶음의 첫 실패는 그보다 window 이전까지 갈 수 있다.
        final long since = now - window * 2;
        long until = database.execute(conn -> {
            long byId = computeBlockedUntil(LoginFailDao.timesByUserId(conn, userId, since), maxCount, window);
            long byIp = computeBlockedUntil(LoginFailDao.timesByIp(conn, clientIp, since), maxCount, window);
            return Long.valueOf(Math.max(byId, byIp));
        }).longValue();
        return until > now ? until : 0L;
    }

    /**
     * 비밀번호 오입력 한 건을 기록한다. 보관 기간이 지난 기록도 함께 지운다.
     *
     * @param userId   로그인을 시도한 ID (존재하는 사용자의 ID)
     * @param clientIp 접속자 IP
     * @throws SQLException 기록하지 못한 경우
     */
    public void recordFailure(final String userId, final String clientIp) throws SQLException {
        final long now = clock.getAsLong();
        database.execute(conn -> {
            LoginFailDao.insert(conn, userId, clientIp, now);
            LoginFailDao.deleteOlderThan(conn, now - RETENTION_MS);
            return null;
        });
    }

    /**
     * 현재 설정의 차단 시간(판정 시간 범위와 같음)을 분 단위로 반환한다. 안내 문구에 쓴다.
     *
     * @return 차단 시간 (분)
     */
    public int windowMinutes() {
        return settings.getInt(SettingKey.LOGIN_FAIL_WINDOW_MINUTES);
    }

    /**
     * 판정 시간 범위를 밀리초로 반환한다.
     *
     * @return 판정 시간 범위 (밀리초)
     */
    private long windowMillis() {
        return TimeUnit.MINUTES.toMillis(windowMinutes());
    }

    /**
     * 오입력 시각 목록에서 차단이 풀리는 시각을 계산한다.
     * 연속된 maxCount 건의 실패가 window 안에 모두 들어가면, 그 마지막 실패 시각 + window 까지 차단한다.
     *
     * @param times    오입력 시각(밀리초) 목록. 오래된 순서여야 한다.
     * @param maxCount 차단 기준 횟수
     * @param window   판정 시간 범위이자 차단 시간 (밀리초)
     * @return 차단이 풀리는 시각 (밀리초). 차단 조건을 만족한 적이 없으면 0.
     */
    public static long computeBlockedUntil(List<Long> times, int maxCount, long window) {
        long until = 0L;
        for (int i = maxCount - 1; i < times.size(); i++) {
            long last = times.get(i).longValue();
            long first = times.get(i - maxCount + 1).longValue();
            if (last - first <= window) {
                until = Math.max(until, last + window);
            }
        }
        return until;
    }
}
