package org.duckdns.hjow.gitcafe.auth;

/**
 * 로그인한 사용자의 웹 세션 하나. {@link SessionManager} 가 만들고 서버 메모리에만 보관한다. (재시작하면 사라진다)
 *
 * <p>세션에는 사용자 일련번호만 두고, 닉네임이나 잠금 여부 같은 사용자 정보는 요청마다 DB 에서 다시 읽는다.
 * 그래야 정보 수정이나 잠금이 바로 반영된다.</p>
 *
 * <p>화면 이동 후 한 번만 보여줄 안내 문구(플래시 메시지)도 세션에 잠시 보관한다.</p>
 */
public final class Session {

    /** 세션 ID. 쿠키 값으로 쓰이는 64자 16진수 난수. */
    private final String id;

    /** 로그인한 사용자의 일련번호. */
    private final long userNo;

    /** 이 세션의 CSRF 토큰. 모든 POST 폼에 숨은 값으로 넣고 서버에서 비교한다. */
    private final String csrfToken;

    /** 세션을 만든 시각 (밀리초). */
    private final long createdAt;

    /** 마지막으로 요청이 온 시각 (밀리초). 만료 판정에 쓴다. */
    private volatile long lastAccessedAt;

    /** 다음 화면에 한 번 보여줄 안내 문구. 없으면 null. */
    private Flash flash;

    /**
     * 세션을 만든다. {@link SessionManager#create(long)} 만 호출한다.
     *
     * @param id        세션 ID
     * @param userNo    사용자 일련번호
     * @param csrfToken CSRF 토큰
     * @param now       현재 시각 (밀리초)
     */
    Session(String id, long userNo, String csrfToken, long now) {
        this.id = id;
        this.userNo = userNo;
        this.csrfToken = csrfToken;
        this.createdAt = now;
        this.lastAccessedAt = now;
    }

    /**
     * 세션 ID 를 반환한다.
     *
     * @return 세션 ID
     */
    public String getId() {
        return id;
    }

    /**
     * 로그인한 사용자의 일련번호를 반환한다.
     *
     * @return 사용자 일련번호
     */
    public long getUserNo() {
        return userNo;
    }

    /**
     * 이 세션의 CSRF 토큰을 반환한다.
     *
     * @return 64자 16진수 CSRF 토큰
     */
    public String getCsrfToken() {
        return csrfToken;
    }

    /**
     * 세션을 만든 시각을 반환한다.
     *
     * @return 생성 시각 (밀리초)
     */
    public long getCreatedAt() {
        return createdAt;
    }

    /**
     * 마지막 요청 시각을 반환한다.
     *
     * @return 마지막 요청 시각 (밀리초)
     */
    public long getLastAccessedAt() {
        return lastAccessedAt;
    }

    /**
     * 마지막 요청 시각을 갱신한다.
     *
     * @param now 현재 시각 (밀리초)
     */
    void touch(long now) {
        this.lastAccessedAt = now;
    }

    /**
     * 다음 화면에 한 번 보여줄 안내 문구를 저장한다. 이미 저장된 문구가 있으면 바꾼다.
     *
     * @param flash 안내 문구
     */
    public synchronized void setFlash(Flash flash) {
        this.flash = flash;
    }

    /**
     * 저장된 안내 문구를 꺼낸다. 꺼낸 문구는 세션에서 지워진다.
     *
     * @return 안내 문구. 없으면 null.
     */
    public synchronized Flash takeFlash() {
        Flash current = flash;
        flash = null;
        return current;
    }

    /**
     * 화면 이동 후 한 번 보여줄 안내 문구. 성공 안내와 오류 안내 두 종류가 있다.
     */
    public static final class Flash {

        /** true 이면 오류 안내, false 이면 성공 안내. */
        private final boolean error;

        /** 안내 문구. */
        private final String message;

        /**
         * 안내 문구를 만든다.
         *
         * @param error   오류 안내이면 true
         * @param message 안내 문구
         */
        public Flash(boolean error, String message) {
            this.error = error;
            this.message = message;
        }

        /**
         * 오류 안내인지 확인한다.
         *
         * @return 오류 안내이면 true
         */
        public boolean isError() {
            return error;
        }

        /**
         * 안내 문구를 반환한다.
         *
         * @return 안내 문구
         */
        public String getMessage() {
            return message;
        }
    }
}
