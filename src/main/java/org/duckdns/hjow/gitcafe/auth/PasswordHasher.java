package org.duckdns.hjow.gitcafe.auth;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/**
 * 웹 로그인 비밀번호를 PBKDF2WithHmacSHA256 과 사용자별 salt 로 해시하고 검증하는 유틸리티 클래스.
 *
 * <p>사용법</p>
 * <ul>
 *   <li>저장: {@code PasswordHash h = PasswordHasher.hash(password);} 의 세 값을 GC_USER 에 저장한다.</li>
 *   <li>검증: {@code PasswordHasher.verify(password, user.getPwHash(), user.getPwSalt(), user.getPwIterations())}</li>
 *   <li>존재하지 않는 ID 로 로그인을 시도하면 {@link #verifyDummy(String)} 를 호출해
 *       응답 시간으로 ID 존재 여부를 알아낼 수 없게 한다.</li>
 * </ul>
 *
 * <p>반복 횟수는 사용자별로 저장하므로, 나중에 {@link #ITERATIONS} 를 올려도 기존 사용자의 비밀번호를 그대로 검증할 수 있다.</p>
 */
public final class PasswordHasher {

    /** 새로 해시할 때 쓰는 PBKDF2 반복 횟수. */
    public static final int ITERATIONS = 120_000;

    /** salt 의 바이트 수. 16진수로 32자가 된다. (PW_SALT 컬럼 64자 이내) */
    public static final int SALT_BYTES = 16;

    /** 해시 결과의 비트 수. 16진수로 64자가 된다. (PW_HASH 컬럼 128자 이내) */
    public static final int KEY_BITS = 256;

    /** 검증할 때 받아들이는 최대 반복 횟수. DB 값이 잘못되어 지나치게 오래 걸리는 것을 막는다. */
    private static final int MAX_ITERATIONS = 10_000_000;

    /** JCA 알고리즘 이름. Java 8 부터 기본 제공된다. */
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";

    /** 존재하지 않는 ID 로 로그인할 때 대신 검증하는 해시. 클래스를 처음 쓸 때 한 번 만든다. */
    private static final PasswordHash DUMMY = hash("gitcafe-dummy-password");

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private PasswordHasher() {
    }

    /**
     * 비밀번호를 새 salt 로 해시한다.
     *
     * @param password 평문 비밀번호
     * @return 해시 결과 (해시, salt, 반복 횟수)
     */
    public static PasswordHash hash(String password) {
        byte[] salt = SecureTokens.randomBytes(SALT_BYTES);
        byte[] derived = derive(password, salt, ITERATIONS);
        return new PasswordHash(SecureTokens.toHex(derived), SecureTokens.toHex(salt), ITERATIONS);
    }

    /**
     * 비밀번호가 저장된 해시와 맞는지 확인한다. 비교 시간은 내용과 상관없이 일정하다.
     *
     * @param password   입력된 평문 비밀번호. null 이면 false.
     * @param hashHex    저장된 해시 (16진수)
     * @param saltHex    저장된 salt (16진수)
     * @param iterations 저장된 반복 횟수
     * @return 비밀번호가 맞으면 true. 저장된 값의 형식이 잘못되었으면 false.
     */
    public static boolean verify(String password, String hashHex, String saltHex, int iterations) {
        if (password == null || hashHex == null || saltHex == null || iterations < 1 || iterations > MAX_ITERATIONS) {
            return false;
        }
        byte[] expected;
        byte[] salt;
        try {
            expected = SecureTokens.fromHex(hashHex);
            salt = SecureTokens.fromHex(saltHex);
        } catch (IllegalArgumentException e) {
            return false;
        }
        byte[] actual = derive(password, salt, iterations);
        return MessageDigest.isEqual(expected, actual);
    }

    /**
     * 존재하지 않는 계정으로 로그인을 시도했을 때, 실제 검증과 같은 시간이 걸리도록 의미 없는 검증을 한 번 수행한다.
     *
     * @param password 입력된 평문 비밀번호. null 이면 빈 문자열로 취급한다.
     */
    public static void verifyDummy(String password) {
        verify(password == null ? "" : password, DUMMY.getHash(), DUMMY.getSalt(), DUMMY.getIterations());
    }

    /**
     * PBKDF2 로 키를 만든다.
     *
     * @param password   평문 비밀번호
     * @param salt       salt
     * @param iterations 반복 횟수
     * @return 만들어진 키 바이트
     * @throws IllegalStateException JVM 이 PBKDF2WithHmacSHA256 을 지원하지 않는 경우 (Java 8 이상에서는 일어나지 않음)
     */
    private static byte[] derive(String password, byte[] salt, int iterations) {
        char[] chars = password.toCharArray();
        PBEKeySpec spec = new PBEKeySpec(chars, salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(ALGORITHM + " 을 사용할 수 없습니다.", e);
        } finally {
            spec.clearPassword();
            Arrays.fill(chars, '\0');
        }
    }
}
