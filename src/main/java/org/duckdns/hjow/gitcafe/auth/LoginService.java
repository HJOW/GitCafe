package org.duckdns.hjow.gitcafe.auth;

import java.sql.SQLException;
import java.util.function.LongSupplier;

import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.log.DbLogger;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.util.Validators;

/**
 * 웹 로그인(ID + 비밀번호)을 판정하는 클래스. 차단 확인, 비밀번호 검증, 잠금 확인, AUTH 로그 기록을 한곳에서 한다.
 *
 * <p>판정 순서</p>
 * <ol>
 *   <li>ID 또는 IP 가 차단 중이면 비밀번호를 확인하지 않고 {@link LoginResult.Status#BLOCKED} 를 돌려준다.</li>
 *   <li>ID 가 없으면 응답 시간을 맞추기 위해 가짜 검증을 한 번 하고 {@link LoginResult.Status#BAD_CREDENTIALS} 를 돌려준다.
 *       (오입력으로 기록하지 않는다)</li>
 *   <li>비밀번호가 틀리면 오입력으로 기록한다. 이번 실패로 차단 기준에 닿으면 BLOCKED, 아니면 BAD_CREDENTIALS 이다.</li>
 *   <li>비밀번호가 맞지만 잠긴 사용자이면 {@link LoginResult.Status#LOCKED} 이다.
 *       (잠금 여부는 비밀번호를 아는 사람에게만 알린다)</li>
 *   <li>그 밖에는 {@link LoginResult.Status#SUCCESS} 이다. 세션을 만드는 일은 호출한 쪽이 맡는다.</li>
 * </ol>
 */
public final class LoginService {

    /** 사용자 정보가 있는 데이터베이스. */
    private final Database database;

    /** 로그인 차단기. */
    private final LoginGuard guard;

    /** AUTH 로그 기록기. */
    private final DbLogger dbLogger;

    /** 남은 차단 시간을 계산할 때 쓰는 시계. */
    private final LongSupplier clock;

    /**
     * 로그인 판정기를 만든다.
     *
     * @param database 사용자 정보가 있는 데이터베이스
     * @param guard    로그인 차단기
     * @param dbLogger AUTH 로그 기록기
     */
    public LoginService(Database database, LoginGuard guard, DbLogger dbLogger) {
        this.database = database;
        this.guard = guard;
        this.dbLogger = dbLogger;
        this.clock = System::currentTimeMillis;
    }

    /**
     * 로그인을 시도한다.
     *
     * @param userId   입력된 ID
     * @param password 입력된 비밀번호
     * @param clientIp 접속자 IP
     * @return 판정 결과
     * @throws SQLException DB 조회나 기록에 실패한 경우
     */
    public LoginResult login(final String userId, String password, String clientIp) throws SQLException {
        if (userId == null || userId.isEmpty() || password == null || password.isEmpty()) {
            return LoginResult.failure(LoginResult.Status.MISSING_INPUT);
        }
        long until = guard.blockedUntil(userId, clientIp);
        if (until > 0) {
            dbLogger.warn(LogType.AUTH, loggableId(userId), clientIp, "로그인 차단: 차단 중에 로그인을 시도했습니다.");
            return LoginResult.blocked(remainingMinutes(until));
        }
        User user = database.execute(conn -> UserDao.findByUserId(conn, userId));
        if (user == null) {
            PasswordHasher.verifyDummy(password);
            dbLogger.warn(LogType.AUTH, loggableId(userId), clientIp, "로그인 실패: 존재하지 않는 ID 입니다.");
            return LoginResult.failure(LoginResult.Status.BAD_CREDENTIALS);
        }
        if (!PasswordHasher.verify(password, user.getPwHash(), user.getPwSalt(), user.getPwIterations())) {
            guard.recordFailure(user.getUserId(), clientIp);
            dbLogger.warn(LogType.AUTH, user.getUserId(), clientIp, "로그인 실패: 비밀번호가 틀렸습니다.");
            long nowUntil = guard.blockedUntil(user.getUserId(), clientIp);
            if (nowUntil > 0) {
                dbLogger.warn(LogType.AUTH, user.getUserId(), clientIp,
                        "로그인 차단 시작: 비밀번호 오입력이 기준 횟수에 닿았습니다. (" + guard.windowMinutes() + "분)");
                return LoginResult.blocked(remainingMinutes(nowUntil));
            }
            return LoginResult.failure(LoginResult.Status.BAD_CREDENTIALS);
        }
        if (user.isLocked()) {
            dbLogger.warn(LogType.AUTH, user.getUserId(), clientIp, "로그인 거부: 잠긴 사용자입니다.");
            return LoginResult.failure(LoginResult.Status.LOCKED);
        }
        dbLogger.info(LogType.AUTH, user.getUserId(), clientIp, "로그인 성공");
        return LoginResult.success(user);
    }

    /**
     * 확인되지 않은 입력 ID 를 로그에 남길 형태로 바꾼다. ID 칸에 비밀번호를 잘못 붙여 넣은 경우 비밀번호가 로그에 남지 않도록,
     * ID 형식(영문, 숫자, 언더바 4~40자)에 맞는 값만 그대로 남기고 그 밖에는 길이만 남긴다.
     *
     * @param userId 입력된 ID
     * @return 로그에 남길 값
     */
    static String loggableId(String userId) {
        if (Validators.checkUserId(userId) == null) {
            return userId;
        }
        return "(형식에 맞지 않는 ID, " + (userId == null ? 0 : userId.length()) + "자)";
    }

    /**
     * 차단이 풀리기까지 남은 시간을 분 단위(올림)로 계산한다.
     *
     * @param until 차단이 풀리는 시각 (밀리초)
     * @return 남은 시간 (분). 최소 1.
     */
    private int remainingMinutes(long until) {
        long remaining = until - clock.getAsLong();
        return (int) Math.max(1L, (remaining + 59_999L) / 60_000L);
    }
}
