package org.duckdns.hjow.gitcafe.http;

/**
 * 응답으로 내려보내는 쿠키 하나를 나타내는 클래스. Set-Cookie 헤더 값을 만든다.
 *
 * <p>기본값은 보안에 유리한 쪽으로 잡혀 있다: 경로 "/", 브라우저 종료 시 삭제(세션 쿠키), HttpOnly, SameSite=Lax.</p>
 *
 * <p>사용법: {@code response.addCookie(new Cookie("GCSESSION", sessionId));}
 * 쿠키를 지우려면 {@link #expired(String)} 로 만든 쿠키를 내려보낸다.</p>
 */
public final class Cookie {

    /** 쿠키 이름. */
    private final String name;

    /** 쿠키 값. */
    private final String value;

    /** 쿠키가 적용되는 경로. */
    private String path = "/";

    /** 유효 시간(초). 음수이면 브라우저를 닫을 때 지워지는 세션 쿠키. 0 이면 즉시 삭제. */
    private int maxAgeSeconds = -1;

    /** true 이면 자바스크립트에서 쿠키를 읽을 수 없다. */
    private boolean httpOnly = true;

    /** SameSite 속성 값 (Lax, Strict, None). null 이면 속성을 붙이지 않는다. */
    private String sameSite = "Lax";

    /**
     * 이름과 값으로 쿠키를 만든다.
     *
     * @param name  쿠키 이름. 영문, 숫자, 일부 기호만 쓸 수 있다.
     * @param value 쿠키 값. 공백, 큰따옴표, 쉼표, 세미콜론, 역슬래시, 제어 문자, 비 ASCII 문자는 쓸 수 없다.
     * @throws IllegalArgumentException 이름이나 값에 쓸 수 없는 문자가 있는 경우
     */
    public Cookie(String name, String value) {
        if (name == null || name.isEmpty() || !name.matches("[A-Za-z0-9_.\\-]+")) {
            throw new IllegalArgumentException("쿠키 이름이 올바르지 않습니다.");
        }
        if (value == null) {
            throw new IllegalArgumentException("쿠키 값은 null 일 수 없습니다.");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c <= 0x20 || c >= 0x7F || c == '"' || c == ',' || c == ';' || c == '\\') {
                throw new IllegalArgumentException("쿠키 값에 쓸 수 없는 문자가 있습니다.");
            }
        }
        this.name = name;
        this.value = value;
    }

    /**
     * 브라우저에 저장된 쿠키를 지우게 하는 쿠키를 만든다. (값이 비어 있고 유효 시간이 0)
     *
     * @param name 지울 쿠키의 이름
     * @return 삭제용 쿠키
     */
    public static Cookie expired(String name) {
        Cookie cookie = new Cookie(name, "");
        cookie.maxAgeSeconds = 0;
        return cookie;
    }

    /**
     * 쿠키 이름을 반환한다.
     *
     * @return 쿠키 이름
     */
    public String getName() {
        return name;
    }

    /**
     * 쿠키 값을 반환한다.
     *
     * @return 쿠키 값
     */
    public String getValue() {
        return value;
    }

    /**
     * 쿠키가 적용되는 경로를 바꾼다.
     *
     * @param path 경로. "/" 로 시작해야 하며 세미콜론과 제어 문자는 쓸 수 없다.
     * @return 이어서 호출할 수 있도록 이 쿠키 자신
     */
    public Cookie path(String path) {
        if (path == null || !path.startsWith("/") || !path.matches("[\\x21-\\x3A\\x3C-\\x7E]+")) {
            throw new IllegalArgumentException("쿠키 경로가 올바르지 않습니다.");
        }
        this.path = path;
        return this;
    }

    /**
     * 쿠키의 유효 시간을 바꾼다.
     *
     * @param seconds 유효 시간(초). 음수이면 세션 쿠키, 0 이면 즉시 삭제.
     * @return 이어서 호출할 수 있도록 이 쿠키 자신
     */
    public Cookie maxAge(int seconds) {
        this.maxAgeSeconds = seconds;
        return this;
    }

    /**
     * HttpOnly 속성을 켜거나 끈다.
     *
     * @param enabled true 이면 자바스크립트에서 읽을 수 없게 한다.
     * @return 이어서 호출할 수 있도록 이 쿠키 자신
     */
    public Cookie httpOnly(boolean enabled) {
        this.httpOnly = enabled;
        return this;
    }

    /**
     * SameSite 속성을 바꾼다.
     *
     * @param mode Lax, Strict, None 중 하나. null 이면 속성을 붙이지 않는다.
     * @return 이어서 호출할 수 있도록 이 쿠키 자신
     */
    public Cookie sameSite(String mode) {
        if (mode != null && !mode.equals("Lax") && !mode.equals("Strict") && !mode.equals("None")) {
            throw new IllegalArgumentException("SameSite 값은 Lax, Strict, None 중 하나여야 합니다.");
        }
        this.sameSite = mode;
        return this;
    }

    /**
     * Set-Cookie 헤더에 넣을 값을 만든다.
     *
     * @return Set-Cookie 헤더 값
     */
    public String toHeaderValue() {
        return toHeaderValue(false);
    }

    /**
     * 연결이 HTTPS 이면 Secure 를 붙인 쿠키 헤더 값을 만든다.
     *
     * @param secure HTTPS 연결 여부
     * @return Set-Cookie 헤더 값
     */
    String toHeaderValue(boolean secure) {
        StringBuilder sb = new StringBuilder(64);
        sb.append(name).append('=').append(value);
        sb.append("; Path=").append(path);
        if (maxAgeSeconds >= 0) {
            sb.append("; Max-Age=").append(maxAgeSeconds);
        }
        if (httpOnly) {
            sb.append("; HttpOnly");
        }
        if (sameSite != null) {
            sb.append("; SameSite=").append(sameSite);
        }
        if (secure) {
            sb.append("; Secure");
        }
        return sb.toString();
    }
}
