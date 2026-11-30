package org.duckdns.hjow.gitcafe.i18n;

/**
 * 아직 언어를 정하지 않은 안내 문구. 문구 키와 자리 값을 담아 두었다가 화면을 그릴 때 {@link Messages#get(Lang, Msg)} 로 바꾼다.
 *
 * <p>입력 검증({@link org.duckdns.hjow.gitcafe.util.Validators})이나 저장소 규칙처럼 요청을 모르는 코드가 안내 문구를 돌려줄 때 쓴다.
 * 사용법: {@code return Msg.of("validate.userId");} → 화면에서 {@code Web.t(request, msg)}</p>
 */
public final class Msg {

    /** 빈 자리 값 목록. */
    private static final Object[] NO_ARGS = new Object[0];

    /** 문구 키. */
    private final String key;

    /** 문구의 {0}, {1} ... 자리에 넣을 값. */
    private final Object[] args;

    /**
     * 문구를 만든다. {@link #of(String, Object...)} 로 만든다.
     *
     * @param key  문구 키
     * @param args 자리 값
     */
    private Msg(String key, Object[] args) {
        this.key = key;
        this.args = args == null ? NO_ARGS : args.clone();
    }

    /**
     * 문구를 만든다.
     *
     * @param key  문구 키 (예: "validate.userId")
     * @param args 문구의 {0}, {1} ... 자리에 넣을 값. 없으면 생략한다.
     * @return 문구
     */
    public static Msg of(String key, Object... args) {
        if (key == null || key.isEmpty()) {
            throw new IllegalArgumentException("문구 키가 비어 있습니다.");
        }
        return new Msg(key, args);
    }

    /**
     * 문구 키를 반환한다.
     *
     * @return 문구 키
     */
    public String getKey() {
        return key;
    }

    /**
     * 자리 값을 반환한다.
     *
     * @return 자리 값의 복사본
     */
    public Object[] getArgs() {
        return args.clone();
    }

    /**
     * 기본 언어(한국어)로 바꾼 문구를 반환한다. 로그나 예외 메시지에 쓴다.
     *
     * @return 한국어 문구
     */
    @Override
    public String toString() {
        return Messages.get(Lang.DEFAULT, this);
    }
}
