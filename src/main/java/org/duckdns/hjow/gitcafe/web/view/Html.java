package org.duckdns.hjow.gitcafe.web.view;

/**
 * HTML 출력에 쓰는 이스케이프 유틸리티 클래스.
 *
 * <p>사용자가 입력했거나 외부에서 온 값(이름, 설명, 파일 내용, 경로 등)을 HTML 에 넣을 때는
 * 반드시 {@link #escape(String)} 를 거쳐야 한다. 그러지 않으면 스크립트 삽입(XSS)이 가능해진다.
 * {@link Template} 의 <code>{{이름}}</code> 자리는 자동으로 이스케이프되므로, 직접 문자열을 이어 붙일 때 이 클래스를 쓴다.</p>
 */
public final class Html {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Html() {
    }

    /**
     * HTML 에서 특별한 의미를 가지는 문자(&amp;, &lt;, &gt;, 큰따옴표, 작은따옴표)를 엔티티로 바꾼다.
     * 결과는 태그 안의 내용과 따옴표로 감싼 속성 값 양쪽에 쓸 수 있다.
     *
     * @param text 원본 문자열. null 이면 빈 문자열로 취급한다.
     * @return 이스케이프된 문자열
     */
    public static String escape(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        StringBuilder sb = null;
        int length = text.length();
        for (int i = 0; i < length; i++) {
            char c = text.charAt(i);
            String replacement;
            switch (c) {
                case '&': replacement = "&amp;"; break;
                case '<': replacement = "&lt;"; break;
                case '>': replacement = "&gt;"; break;
                case '"': replacement = "&quot;"; break;
                case '\'': replacement = "&#39;"; break;
                default: replacement = null; break;
            }
            if (replacement != null) {
                if (sb == null) {
                    sb = new StringBuilder(length + 16);
                    sb.append(text, 0, i);
                }
                sb.append(replacement);
            } else if (sb != null) {
                sb.append(c);
            }
        }
        return sb == null ? text : sb.toString();
    }
}
