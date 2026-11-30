package org.duckdns.hjow.gitcafe.http;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * URL 의 퍼센트 인코딩(%XX)을 풀거나 만드는 유틸리티 클래스. 문자셋은 항상 UTF-8 이다.
 *
 * <p>사용법</p>
 * <ul>
 *   <li>경로 조각이나 쿼리 값을 URL 에 넣을 때: {@link #encode(String)}</li>
 *   <li>요청 경로의 조각을 풀 때: {@code decode(text, false)}</li>
 *   <li>쿼리 문자열이나 폼 본문을 이름과 값으로 나눌 때: {@link #parseQuery(String)}</li>
 * </ul>
 */
public final class UrlCodec {

    /** 쿼리 문자열이나 폼 본문 하나에서 허용하는 최대 파라미터 개수. */
    public static final int MAX_PARAMS = 1000;

    /** 16진수 대문자 숫자. */
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private UrlCodec() {
    }

    /**
     * 퍼센트 인코딩된 문자열을 UTF-8 로 풀어낸다.
     *
     * @param text        인코딩된 문자열
     * @param plusAsSpace true 이면 + 를 공백으로 바꾼다. (쿼리 문자열과 폼 본문에서만 true)
     * @return 풀어낸 문자열
     * @throws IllegalArgumentException %XX 형식이 잘못되었거나 결과가 올바른 UTF-8 이 아닌 경우
     */
    public static String decode(String text, boolean plusAsSpace) {
        int length = text.length();
        boolean plain = true;
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            if (c == '%' || c >= 0x80 || (plusAsSpace && c == '+')) {
                plain = false;
                break;
            }
        }
        if (plain) {
            return text;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(length);
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            if (c == '%') {
                if (i + 2 >= length) {
                    throw new IllegalArgumentException("퍼센트 인코딩이 올바르지 않습니다.");
                }
                int high = Character.digit(text.charAt(i + 1), 16);
                int low = Character.digit(text.charAt(i + 2), 16);
                if (high < 0 || low < 0) {
                    throw new IllegalArgumentException("퍼센트 인코딩이 올바르지 않습니다.");
                }
                bytes.write((high << 4) | low);
                i += 2;
            } else if (c == '+' && plusAsSpace) {
                bytes.write(' ');
            } else if (c < 0x80) {
                bytes.write(c);
            } else if (c <= 0xFF) {
                // 요청 줄은 바이트를 그대로 문자로 읽으므로(ISO-8859-1), 인코딩되지 않은 원본 바이트로 되돌린다.
                bytes.write(c);
            } else {
                byte[] encoded = String.valueOf(c).getBytes(StandardCharsets.UTF_8);
                bytes.write(encoded, 0, encoded.length);
            }
        }
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes.toByteArray()))
                    .toString();
        } catch (CharacterCodingException e) {
            throw new IllegalArgumentException("UTF-8 로 해석할 수 없는 값입니다.");
        }
    }

    /**
     * 문자열을 URL 에 안전하게 넣을 수 있도록 퍼센트 인코딩한다.
     * 영문, 숫자, 그리고 - . _ ~ 를 제외한 모든 문자를 UTF-8 바이트의 %XX 로 바꾼다. (공백은 %20, 슬래시는 %2F)
     *
     * @param text 원본 문자열
     * @return 인코딩된 문자열
     */
    public static String encode(String text) {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder(bytes.length + 16);
        for (byte b : bytes) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '.' || c == '_' || c == '~') {
                sb.append((char) c);
            } else {
                sb.append('%').append(HEX[c >> 4]).append(HEX[c & 0x0F]);
            }
        }
        return sb.toString();
    }

    /**
     * 슬래시로 구분된 경로를 조각별로 인코딩한다. 슬래시는 그대로 두고 각 조각만 {@link #encode(String)} 한다.
     *
     * @param path 원본 경로 (예: "문서/사용법 안내.md")
     * @return 인코딩된 경로 (예: "%EB%AC%B8%EC%84%9C/%EC%82%AC...%20...md")
     */
    public static String encodePath(String path) {
        StringBuilder sb = new StringBuilder(path.length() + 16);
        int start = 0;
        while (true) {
            int slash = path.indexOf('/', start);
            String segment = slash < 0 ? path.substring(start) : path.substring(start, slash);
            sb.append(encode(segment));
            if (slash < 0) {
                break;
            }
            sb.append('/');
            start = slash + 1;
        }
        return sb.toString();
    }

    /**
     * 쿼리 문자열이나 URL 인코딩된 폼 본문(a=1&amp;b=2 형식)을 이름별 값 목록으로 나눈다.
     * 같은 이름이 여러 번 나오면 나온 순서대로 목록에 담는다. 이름이 비어 있는 항목은 버린다.
     *
     * @param raw 인코딩된 원본 문자열. null 이거나 비어 있으면 빈 맵을 반환한다.
     * @return 이름 → 값 목록 (나온 순서 유지)
     * @throws HttpException 인코딩이 잘못되었거나(400) 파라미터가 너무 많은 경우(400)
     */
    public static Map<String, List<String>> parseQuery(String raw) {
        Map<String, List<String>> result = new LinkedHashMap<String, List<String>>();
        if (raw == null || raw.isEmpty()) {
            return result;
        }
        int count = 0;
        int start = 0;
        int length = raw.length();
        while (start <= length) {
            int amp = raw.indexOf('&', start);
            if (amp < 0) {
                amp = length;
            }
            if (amp > start) {
                if (++count > MAX_PARAMS) {
                    throw new HttpException(HttpStatus.BAD_REQUEST, "요청 파라미터가 너무 많습니다.");
                }
                String pair = raw.substring(start, amp);
                int eq = pair.indexOf('=');
                String name;
                String value;
                try {
                    name = decode(eq < 0 ? pair : pair.substring(0, eq), true);
                    value = eq < 0 ? "" : decode(pair.substring(eq + 1), true);
                } catch (IllegalArgumentException e) {
                    throw new HttpException(HttpStatus.BAD_REQUEST, "요청 파라미터의 인코딩이 올바르지 않습니다.");
                }
                if (!name.isEmpty()) {
                    List<String> list = result.get(name);
                    if (list == null) {
                        list = new ArrayList<String>(1);
                        result.put(name, list);
                    }
                    list.add(value);
                }
            }
            start = amp + 1;
        }
        return result;
    }
}
