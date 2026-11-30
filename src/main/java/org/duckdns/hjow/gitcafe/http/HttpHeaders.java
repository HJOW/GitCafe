package org.duckdns.hjow.gitcafe.http;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * HTTP 헤더 모음. 헤더 이름은 대소문자를 구분하지 않으며, 같은 이름의 헤더를 여러 개 가질 수 있다.
 *
 * <p>요청 헤더와 응답 헤더 양쪽에 쓴다. 추가한 순서가 유지된다.
 * 이 클래스는 스레드에 안전하지 않으므로 요청 하나를 처리하는 스레드 안에서만 쓴다.</p>
 */
public final class HttpHeaders {

    /** 소문자 헤더 이름 → 값 목록. */
    private final Map<String, List<String>> values = new LinkedHashMap<String, List<String>>();

    /** 소문자 헤더 이름 → 처음 등록된 원래 표기. 출력할 때 쓴다. */
    private final Map<String, String> originalNames = new LinkedHashMap<String, String>();

    /**
     * 빈 헤더 모음을 만든다.
     */
    public HttpHeaders() {
    }

    /**
     * 헤더를 추가한다. 같은 이름의 헤더가 이미 있어도 지우지 않고 값을 하나 더 붙인다. (예: Set-Cookie)
     *
     * @param name  헤더 이름
     * @param value 헤더 값
     */
    public void add(String name, String value) {
        String key = key(name);
        List<String> list = values.get(key);
        if (list == null) {
            list = new ArrayList<String>(1);
            values.put(key, list);
            originalNames.put(key, name);
        }
        list.add(value);
    }

    /**
     * 헤더를 지정한다. 같은 이름의 기존 값은 모두 지우고 이 값 하나만 남긴다.
     *
     * @param name  헤더 이름
     * @param value 헤더 값
     */
    public void set(String name, String value) {
        remove(name);
        add(name, value);
    }

    /**
     * 헤더를 지운다.
     *
     * @param name 헤더 이름
     */
    public void remove(String name) {
        String key = key(name);
        values.remove(key);
        originalNames.remove(key);
    }

    /**
     * 헤더의 첫 번째 값을 반환한다.
     *
     * @param name 헤더 이름
     * @return 첫 번째 값. 헤더가 없으면 null.
     */
    public String getFirst(String name) {
        List<String> list = values.get(key(name));
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    /**
     * 헤더의 모든 값을 반환한다.
     *
     * @param name 헤더 이름
     * @return 값 목록(수정 불가). 헤더가 없으면 빈 목록.
     */
    public List<String> getAll(String name) {
        List<String> list = values.get(key(name));
        return list == null ? Collections.<String>emptyList() : Collections.unmodifiableList(list);
    }

    /**
     * 헤더가 있는지 확인한다.
     *
     * @param name 헤더 이름
     * @return 헤더가 있으면 true
     */
    public boolean contains(String name) {
        return values.containsKey(key(name));
    }

    /**
     * 쉼표로 구분된 헤더 값들 가운데 지정한 토큰이 있는지 대소문자 구분 없이 확인한다.
     * (예: {@code Connection: keep-alive, Upgrade} 에서 "upgrade" 찾기)
     *
     * @param name  헤더 이름
     * @param token 찾을 토큰
     * @return 토큰이 있으면 true
     */
    public boolean containsToken(String name, String token) {
        for (String value : getAll(name)) {
            for (String part : value.split(",")) {
                if (part.trim().equalsIgnoreCase(token)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 등록된 헤더 이름들을 원래 표기대로 반환한다.
     *
     * @return 헤더 이름 목록 (추가한 순서)
     */
    public List<String> names() {
        return new ArrayList<String>(originalNames.values());
    }

    /**
     * 등록된 헤더의 종류 수를 반환한다.
     *
     * @return 서로 다른 헤더 이름의 개수
     */
    public int size() {
        return values.size();
    }

    /**
     * 헤더 이름을 내부 키(소문자)로 바꾼다.
     *
     * @param name 헤더 이름
     * @return 소문자 키
     */
    private static String key(String name) {
        if (name == null) {
            throw new IllegalArgumentException("헤더 이름은 null 일 수 없습니다.");
        }
        return name.toLowerCase(Locale.ROOT);
    }
}
