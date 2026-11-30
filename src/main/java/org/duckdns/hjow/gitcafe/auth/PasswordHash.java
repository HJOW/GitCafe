package org.duckdns.hjow.gitcafe.auth;

/**
 * 비밀번호를 해시한 결과. GC_USER 테이블의 PW_HASH, PW_SALT, PW_ITERATIONS 컬럼에 그대로 저장한다.
 *
 * <p>{@link PasswordHasher#hash(String)} 로 만들고, 검증은 {@link PasswordHasher#verify(String, String, String, int)} 로 한다.</p>
 */
public final class PasswordHash {

    /** 해시 값 (16진수 소문자). */
    private final String hash;

    /** 사용자별 salt (16진수 소문자). */
    private final String salt;

    /** PBKDF2 반복 횟수. */
    private final int iterations;

    /**
     * 해시 결과를 만든다.
     *
     * @param hash       해시 값 (16진수 소문자)
     * @param salt       salt (16진수 소문자)
     * @param iterations PBKDF2 반복 횟수
     */
    public PasswordHash(String hash, String salt, int iterations) {
        this.hash = hash;
        this.salt = salt;
        this.iterations = iterations;
    }

    /**
     * 해시 값을 반환한다.
     *
     * @return 16진수 소문자 해시 값
     */
    public String getHash() {
        return hash;
    }

    /**
     * salt 를 반환한다.
     *
     * @return 16진수 소문자 salt
     */
    public String getSalt() {
        return salt;
    }

    /**
     * PBKDF2 반복 횟수를 반환한다.
     *
     * @return 반복 횟수
     */
    public int getIterations() {
        return iterations;
    }
}
