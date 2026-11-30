package org.duckdns.hjow.gitcafe.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * 추측할 수 없는 난수 문자열(세션 ID, CSRF 토큰, git 토큰, salt)을 만들고 비교하는 유틸리티 클래스.
 *
 * <p>모든 값은 {@link SecureRandom} 으로 만든 바이트를 16진수 소문자로 표현한다.
 * 셸 특수문자가 없으므로 명령어나 쿠키에 그대로 넣어도 안전하다.</p>
 */
public final class SecureTokens {

    /** 세션 ID, CSRF 토큰, git 토큰에 쓰는 바이트 수. 16진수로 64자가 된다. */
    public static final int TOKEN_BYTES = 32;

    /** {@link #TOKEN_BYTES} 바이트로 만든 토큰의 16진수 길이. */
    public static final int TOKEN_HEX_LENGTH = TOKEN_BYTES * 2;

    /** 16진수 소문자 숫자. */
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /** 난수 생성기. 여러 스레드가 함께 써도 안전하다. */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private SecureTokens() {
    }

    /**
     * 난수 바이트를 만든다.
     *
     * @param length 바이트 수
     * @return 난수 바이트 배열
     */
    public static byte[] randomBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return bytes;
    }

    /**
     * 지정한 바이트 수의 난수를 16진수 소문자 문자열로 만든다.
     *
     * @param length 바이트 수. 결과 문자열의 길이는 이 값의 두 배이다.
     * @return 16진수 소문자 문자열
     */
    public static String randomHex(int length) {
        return toHex(randomBytes(length));
    }

    /**
     * 세션 ID, CSRF 토큰, git 토큰으로 쓸 64자 16진수 문자열을 만든다.
     *
     * @return 64자 16진수 소문자 문자열
     */
    public static String newToken() {
        return randomHex(TOKEN_BYTES);
    }

    /**
     * 문자열이 {@link #newToken()} 이 만드는 형식(64자 16진수 소문자)인지 확인한다.
     * 쿠키나 요청으로 들어온 값을 쓰기 전에 형식을 걸러내는 데 쓴다.
     *
     * @param value 확인할 문자열. null 일 수 있다.
     * @return 형식이 맞으면 true
     */
    public static boolean isTokenFormat(String value) {
        if (value == null || value.length() != TOKEN_HEX_LENGTH) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (!((c >= '0' && c <= '9') || (c >= 'a' && c <= 'f'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * 바이트 배열을 16진수 소문자 문자열로 바꾼다.
     *
     * @param bytes 바이트 배열
     * @return 16진수 소문자 문자열
     */
    public static String toHex(byte[] bytes) {
        char[] chars = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int b = bytes[i] & 0xFF;
            chars[i * 2] = HEX[b >> 4];
            chars[i * 2 + 1] = HEX[b & 0x0F];
        }
        return new String(chars);
    }

    /**
     * 16진수 문자열을 바이트 배열로 바꾼다.
     *
     * @param hex 16진수 문자열 (대소문자 무관, 길이는 짝수)
     * @return 바이트 배열
     * @throws IllegalArgumentException 16진수 형식이 아닌 경우
     */
    public static byte[] fromHex(String hex) {
        if (hex == null || hex.length() % 2 != 0) {
            throw new IllegalArgumentException("16진수 문자열의 길이가 올바르지 않습니다.");
        }
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            int high = Character.digit(hex.charAt(i * 2), 16);
            int low = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (high < 0 || low < 0) {
                throw new IllegalArgumentException("16진수 문자열이 아닙니다.");
            }
            bytes[i] = (byte) ((high << 4) | low);
        }
        return bytes;
    }

    /**
     * 두 문자열을 실행 시간이 내용에 따라 달라지지 않는 방식으로 비교한다.
     * 토큰처럼 비밀 값을 비교할 때 쓴다. (비교 시간으로 값을 알아내는 공격 방지)
     *
     * @param a 비교할 문자열. null 일 수 있다.
     * @param b 비교할 문자열. null 일 수 있다.
     * @return 둘 다 null 이 아니고 내용이 같으면 true
     */
    public static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) {
            return false;
        }
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }
}
