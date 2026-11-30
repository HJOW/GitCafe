package org.duckdns.hjow.gitcafe.web.view;

import java.util.HashMap;
import java.util.Map;

/**
 * {@link Template#render(Map)} 에 넘길 값 맵을 짧게 만드는 도우미 클래스.
 *
 * <p>사용법: {@code Template.load("login.html").render(Values.of("userId", id, "alert", alertHtml))}</p>
 */
public final class Values {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Values() {
    }

    /**
     * 이름과 값을 번갈아 받아 맵을 만든다.
     *
     * @param pairs 이름1, 값1, 이름2, 값2, ... 형식. 값은 null 이어도 된다. (빈 자리로 채워진다)
     * @return 이름 → 값 맵 (나중에 값을 더 넣을 수 있다)
     * @throws IllegalArgumentException 인자 개수가 홀수인 경우
     */
    public static Map<String, String> of(String... pairs) {
        if (pairs.length % 2 != 0) {
            throw new IllegalArgumentException("이름과 값을 짝지어 넘겨야 합니다.");
        }
        Map<String, String> values = new HashMap<String, String>();
        for (int i = 0; i < pairs.length; i += 2) {
            values.put(pairs[i], pairs[i + 1]);
        }
        return values;
    }
}
