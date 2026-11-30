package org.duckdns.hjow.gitcafe.i18n;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;

/**
 * 화면 문구를 언어별로 찾아 주는 클래스. 문구는 클래스패스의 문구 묶음 파일에서 읽는다.
 *
 * <p>문구 묶음 파일: {@code src/main/resources/org/duckdns/hjow/gitcafe/i18n/{영역}_{언어코드}.properties} (UTF-8)
 * 영역 목록은 {@link #AREAS} 이고, 키는 "영역.이름" 형식으로 쓴다. (예: board.notFound)
 * 같은 키가 두 파일에 있으면 시작할 때 오류가 난다.</p>
 *
 * <p>자리 값: 문구 안의 {0}, {1} ... 을 값의 문자열로 바꾼다. MessageFormat 을 쓰지 않으므로 작은따옴표를 그대로 쓸 수 있다.
 * 숫자는 천 단위 구분 없이 그대로 들어간다.</p>
 *
 * <p>없는 키: 그 언어에 없으면 기본 언어(한국어)의 문구를, 거기에도 없으면 키 자체를 돌려준다.
 * 없는 키는 {@link #missingKeys()} 에 모아 두므로 테스트에서 확인할 수 있다.</p>
 */
public final class Messages {

    /** 문구 묶음 파일이 있는 클래스패스 위치. */
    private static final String BASE_PATH = "/org/duckdns/hjow/gitcafe/i18n/";

    /** 문구 묶음의 영역 목록. 영역마다 언어별 파일이 하나씩 있어야 한다. */
    static final String[] AREAS = {"common", "auth", "account", "repo", "board", "admin", "git", "tool", "startup"};

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(Messages.class.getName());

    /** 언어별 문구. (언어 → 키 → 문구) */
    private static final Map<Lang, Map<String, String>> BUNDLES = load();

    /** 찾지 못한 키. ("언어코드:키" 형식) */
    private static final Set<String> MISSING = ConcurrentHashMap.newKeySet();

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Messages() {
    }

    /**
     * 문구를 찾아 자리 값을 채운다.
     *
     * @param lang 언어. null 이면 기본 언어.
     * @param key  문구 키
     * @param args 자리 값
     * @return 문구. 키를 찾지 못하면 기본 언어의 문구 또는 키 자체.
     */
    public static String get(Lang lang, String key, Object... args) {
        Lang target = lang == null ? Lang.DEFAULT : lang;
        String pattern = BUNDLES.get(target).get(key);
        if (pattern == null) {
            if (MISSING.add(target.getCode() + ":" + key)) {
                LOG.warning("화면 문구를 찾지 못했습니다: " + target.getCode() + " / " + key);
            }
            pattern = BUNDLES.get(Lang.DEFAULT).get(key);
            if (pattern == null) {
                pattern = key;
            }
        }
        return format(pattern, args);
    }

    /**
     * 문구 객체를 지정한 언어의 문구로 바꾼다.
     *
     * @param lang 언어. null 이면 기본 언어.
     * @param msg  문구 객체. null 일 수 있다.
     * @return 문구. msg 가 null 이면 null.
     */
    public static String get(Lang lang, Msg msg) {
        return msg == null ? null : get(lang, msg.getKey(), msg.getArgs());
    }

    /**
     * 언어의 모든 키를 반환한다. 두 언어의 키가 같은지 검사하는 데 쓴다.
     *
     * @param lang 언어
     * @return 키 목록 (정렬됨, 수정 불가)
     */
    public static Set<String> keys(Lang lang) {
        return Collections.unmodifiableSet(new TreeSet<String>(BUNDLES.get(lang).keySet()));
    }

    /**
     * 지금까지 찾지 못한 키를 반환한다. 테스트에서 번역이 빠진 곳을 찾는 데 쓴다.
     *
     * @return "언어코드:키" 목록 (정렬됨)
     */
    public static Set<String> missingKeys() {
        return new TreeSet<String>(MISSING);
    }

    /**
     * 문구 안의 {0}, {1} ... 자리를 값으로 바꾼다.
     *
     * @param pattern 문구
     * @param args    자리 값. 없으면 문구를 그대로 반환한다.
     * @return 완성된 문구
     */
    static String format(String pattern, Object[] args) {
        if (args == null || args.length == 0 || pattern.indexOf('{') < 0) {
            return pattern;
        }
        StringBuilder sb = new StringBuilder(pattern.length() + 32);
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '{') {
                int close = pattern.indexOf('}', i + 1);
                if (close > i + 1 && close - i <= 3) {
                    String number = pattern.substring(i + 1, close);
                    if (number.matches("[0-9]+")) {
                        int index = Integer.parseInt(number);
                        if (index < args.length) {
                            sb.append(String.valueOf(args[index]));
                            i = close + 1;
                            continue;
                        }
                    }
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /**
     * 모든 영역과 언어의 문구 묶음 파일을 읽는다.
     *
     * @return 언어 → 키 → 문구
     * @throws IllegalStateException 파일이 없거나 읽지 못했거나, 같은 키가 두 파일에 있는 경우
     */
    private static Map<Lang, Map<String, String>> load() {
        Map<Lang, Map<String, String>> bundles = new EnumMap<Lang, Map<String, String>>(Lang.class);
        for (Lang lang : Lang.values()) {
            Map<String, String> messages = new HashMap<String, String>();
            for (String area : AREAS) {
                String name = area + "_" + lang.getCode() + ".properties";
                Properties props = new Properties();
                try (InputStream in = Messages.class.getResourceAsStream(BASE_PATH + name)) {
                    if (in == null) {
                        throw new IllegalStateException("문구 묶음 파일이 없습니다: " + name);
                    }
                    try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                        props.load(reader);
                    }
                } catch (IOException e) {
                    throw new IllegalStateException("문구 묶음 파일을 읽지 못했습니다: " + name, e);
                }
                for (String key : props.stringPropertyNames()) {
                    if (messages.put(key, props.getProperty(key)) != null) {
                        throw new IllegalStateException("문구 키가 두 번 정의되어 있습니다: " + key + " (" + name + ")");
                    }
                }
            }
            bundles.put(lang, Collections.unmodifiableMap(messages));
        }
        return Collections.unmodifiableMap(bundles);
    }
}
