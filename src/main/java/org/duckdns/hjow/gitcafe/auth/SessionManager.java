package org.duckdns.hjow.gitcafe.auth;

import java.util.Iterator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.SettingKey;

/**
 * 웹 세션을 서버 메모리에 보관하고 관리하는 클래스. 서버를 재시작하면 모든 사용자가 로그아웃된다.
 *
 * <p>사용법</p>
 * <ul>
 *   <li>로그인 성공: {@link #create(long)} 로 세션을 만들고 그 ID 를 {@link #COOKIE_NAME} 쿠키로 내려보낸다.</li>
 *   <li>요청마다: 쿠키 값으로 {@link #find(String)} 를 호출한다. 만료되었으면 null 이 돌아온다.</li>
 *   <li>로그아웃: {@link #invalidate(String)}</li>
 *   <li>사용자를 잠그거나 삭제할 때, 비밀번호를 바꿀 때: {@link #invalidateUser(long, String)}</li>
 * </ul>
 *
 * <p>만료 시간은 마지막 요청 시각부터 계산하며, 값은 요청마다 설정({@link SettingKey#SESSION_TIMEOUT_MINUTES})에서 읽어
 * 화면에서 바꾼 값이 바로 반영된다. 만료된 세션은 1분에 한 번 정리한다.</p>
 */
public final class SessionManager {

    /** 세션 ID 를 담는 쿠키의 이름. */
    public static final String COOKIE_NAME = "GCSESSION";

    /** 만료된 세션을 정리하는 최소 간격. (밀리초) */
    private static final long SWEEP_INTERVAL_MS = 60_000L;

    /** 만료 시간을 읽을 설정 객체. */
    private final DbSettings settings;

    /** 현재 시각(밀리초)을 알려주는 시계. 테스트에서는 가짜 시계를 넣을 수 있다. */
    private final LongSupplier clock;

    /** 세션 ID → 세션. */
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<String, Session>();

    /** 마지막으로 만료 세션을 정리한 시각 (밀리초). */
    private volatile long lastSweep;

    /**
     * 시스템 시계를 쓰는 세션 관리자를 만든다.
     *
     * @param settings 만료 시간을 읽을 설정 객체
     */
    public SessionManager(DbSettings settings) {
        this(settings, System::currentTimeMillis);
    }

    /**
     * 지정한 시계를 쓰는 세션 관리자를 만든다. 만료 동작을 시험할 때 쓴다.
     *
     * @param settings 만료 시간을 읽을 설정 객체
     * @param clock    현재 시각(밀리초)을 알려주는 시계
     */
    public SessionManager(DbSettings settings, LongSupplier clock) {
        this.settings = settings;
        this.clock = clock;
        this.lastSweep = clock.getAsLong();
    }

    /**
     * 새 세션을 만든다. 세션 ID 와 CSRF 토큰은 새 난수이다.
     *
     * @param userNo 로그인한 사용자의 일련번호
     * @return 새 세션
     */
    public Session create(long userNo) {
        long now = clock.getAsLong();
        sweepIfDue(now);
        while (true) {
            Session session = new Session(SecureTokens.newToken(), userNo, SecureTokens.newToken(), now);
            if (sessions.putIfAbsent(session.getId(), session) == null) {
                return session;
            }
        }
    }

    /**
     * 세션 ID 로 세션을 찾는다. 찾으면 마지막 요청 시각을 갱신한다.
     *
     * @param id 세션 ID (쿠키 값). null 이거나 형식이 맞지 않으면 바로 null 을 반환한다.
     * @return 유효한 세션. 없거나 만료되었으면 null (만료된 세션은 이때 지운다).
     */
    public Session find(String id) {
        if (!SecureTokens.isTokenFormat(id)) {
            return null;
        }
        long now = clock.getAsLong();
        sweepIfDue(now);
        Session session = sessions.get(id);
        if (session == null) {
            return null;
        }
        if (isExpired(session, now, timeoutMillis())) {
            sessions.remove(id, session);
            return null;
        }
        session.touch(now);
        return session;
    }

    /**
     * 세션을 없앤다. (로그아웃)
     *
     * @param id 세션 ID. 없는 세션이면 아무 일도 하지 않는다.
     */
    public void invalidate(String id) {
        if (id != null) {
            sessions.remove(id);
        }
    }

    /**
     * 지정한 사용자의 세션을 모두 없앤다. 사용자를 잠그거나 삭제할 때, 비밀번호를 바꿀 때 쓴다.
     *
     * @param userNo   사용자 일련번호
     * @param exceptId 남겨 둘 세션의 ID (비밀번호를 바꾼 본인의 현재 세션). 없으면 null.
     * @return 없앤 세션 수
     */
    public int invalidateUser(long userNo, String exceptId) {
        int removed = 0;
        for (Iterator<Session> it = sessions.values().iterator(); it.hasNext();) {
            Session session = it.next();
            if (session.getUserNo() == userNo && !session.getId().equals(exceptId)) {
                it.remove();
                removed++;
            }
        }
        return removed;
    }

    /**
     * 보관 중인 세션 수를 반환한다. (아직 정리되지 않은 만료 세션 포함)
     *
     * @return 세션 수
     */
    public int size() {
        return sessions.size();
    }

    /**
     * 설정에서 세션 만료 시간을 읽어 밀리초로 반환한다.
     *
     * @return 만료 시간 (밀리초)
     */
    private long timeoutMillis() {
        return TimeUnit.MINUTES.toMillis(settings.getInt(SettingKey.SESSION_TIMEOUT_MINUTES));
    }

    /**
     * 세션이 만료되었는지 확인한다.
     *
     * @param session 확인할 세션
     * @param now     현재 시각 (밀리초)
     * @param timeout 만료 시간 (밀리초)
     * @return 마지막 요청 후 만료 시간이 지났으면 true
     */
    private static boolean isExpired(Session session, long now, long timeout) {
        return now - session.getLastAccessedAt() > timeout;
    }

    /**
     * 마지막 정리 후 {@link #SWEEP_INTERVAL_MS} 가 지났으면 만료된 세션을 모두 지운다.
     *
     * @param now 현재 시각 (밀리초)
     */
    private void sweepIfDue(long now) {
        if (now - lastSweep < SWEEP_INTERVAL_MS) {
            return;
        }
        lastSweep = now;
        long timeout = timeoutMillis();
        for (Iterator<Session> it = sessions.values().iterator(); it.hasNext();) {
            if (isExpired(it.next(), now, timeout)) {
                it.remove();
            }
        }
    }
}
