package org.duckdns.hjow.gitcafe.auth;

import org.duckdns.hjow.gitcafe.db.User;

/**
 * 웹 로그인 시도의 결과. {@link LoginService#login(String, String, String)} 가 만든다.
 */
public final class LoginResult {

    /**
     * 로그인 결과의 종류.
     */
    public enum Status {

        /** 로그인 성공. */
        SUCCESS,

        /** ID 또는 비밀번호를 입력하지 않음. */
        MISSING_INPUT,

        /** ID 가 없거나 비밀번호가 틀림. (어느 쪽인지 화면에 구분해서 알리지 않는다) */
        BAD_CREDENTIALS,

        /** 비밀번호 오입력이 많아 ID 또는 IP 가 차단됨. */
        BLOCKED,

        /** 비밀번호는 맞지만 잠긴 사용자. */
        LOCKED
    }

    /** 결과 종류. */
    private final Status status;

    /** 로그인에 성공한 사용자. 성공이 아니면 null. */
    private final User user;

    /** 차단된 경우 차단이 풀리기까지 남은 시간 (분, 올림). 차단이 아니면 0. */
    private final int blockedMinutes;

    /**
     * 결과를 만든다.
     *
     * @param status         결과 종류
     * @param user           로그인에 성공한 사용자. 성공이 아니면 null.
     * @param blockedMinutes 차단이 풀리기까지 남은 시간 (분). 차단이 아니면 0.
     */
    private LoginResult(Status status, User user, int blockedMinutes) {
        this.status = status;
        this.user = user;
        this.blockedMinutes = blockedMinutes;
    }

    /**
     * 성공 결과를 만든다.
     *
     * @param user 로그인한 사용자
     * @return 성공 결과
     */
    static LoginResult success(User user) {
        return new LoginResult(Status.SUCCESS, user, 0);
    }

    /**
     * 차단 결과를 만든다.
     *
     * @param minutes 차단이 풀리기까지 남은 시간 (분)
     * @return 차단 결과
     */
    static LoginResult blocked(int minutes) {
        return new LoginResult(Status.BLOCKED, null, minutes);
    }

    /**
     * 성공도 차단도 아닌 실패 결과를 만든다.
     *
     * @param status 결과 종류 ({@link Status#MISSING_INPUT}, {@link Status#BAD_CREDENTIALS}, {@link Status#LOCKED})
     * @return 실패 결과
     */
    static LoginResult failure(Status status) {
        return new LoginResult(status, null, 0);
    }

    /**
     * 결과 종류를 반환한다.
     *
     * @return 결과 종류
     */
    public Status getStatus() {
        return status;
    }

    /**
     * 로그인에 성공한 사용자를 반환한다.
     *
     * @return 사용자. 성공이 아니면 null.
     */
    public User getUser() {
        return user;
    }

    /**
     * 차단이 풀리기까지 남은 시간을 반환한다.
     *
     * @return 남은 시간 (분, 올림). 차단이 아니면 0.
     */
    public int getBlockedMinutes() {
        return blockedMinutes;
    }
}
