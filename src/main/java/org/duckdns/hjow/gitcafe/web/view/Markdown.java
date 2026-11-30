package org.duckdns.hjow.gitcafe.web.view;

import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.AttributeProviderFactory;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * Markdown 을 안전한 HTML 로 바꾸는 유틸리티 클래스. (commonmark-java 사용)
 *
 * <p>안전 장치</p>
 * <ul>
 *   <li>Markdown 안의 HTML 원문은 실행되지 않도록 글자 그대로 이스케이프한다. (escapeHtml)</li>
 *   <li>링크와 이미지 주소 중 javascript: 같은 위험한 형식은 지운다. (sanitizeUrls: http, https, mailto, data 이미지만 허용)</li>
 * </ul>
 *
 * <p>사용법: 게시글은 {@link #renderPost(String)}, 저장소 README 는 {@link #render(String, AttributeProviderFactory)}.
 * 결과는 이미 안전한 HTML 이므로 템플릿의 <code>{{{이름}}}</code> 자리에 넣는다.</p>
 */
public final class Markdown {

    /** Markdown 파서. 여러 스레드가 함께 써도 안전하다. */
    private static final Parser PARSER = Parser.builder().build();

    /** 게시글용 렌더러. 줄바꿈 한 번도 화면에서 줄을 바꾼다. */
    private static final HtmlRenderer POST_RENDERER = HtmlRenderer.builder()
            .escapeHtml(true).sanitizeUrls(true).softbreak("<br>\n").build();

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Markdown() {
    }

    /**
     * 게시글 본문을 HTML 로 바꾼다. 일반 텍스트처럼 줄바꿈 한 번도 줄을 바꾼다.
     *
     * @param markdown Markdown 원문. null 이면 빈 문자열로 취급한다.
     * @return 안전한 HTML
     */
    public static String renderPost(String markdown) {
        return POST_RENDERER.render(PARSER.parse(markdown == null ? "" : markdown));
    }

    /**
     * Markdown 문서(README 등)를 표준 규칙대로 HTML 로 바꾼다. (줄바꿈 한 번은 공백으로 취급)
     *
     * @param markdown   Markdown 원문. null 이면 빈 문자열로 취급한다.
     * @param attributes 링크 주소 등 HTML 속성을 고치는 처리기. 필요 없으면 null.
     * @return 안전한 HTML
     */
    public static String render(String markdown, AttributeProviderFactory attributes) {
        HtmlRenderer.Builder builder = HtmlRenderer.builder().escapeHtml(true).sanitizeUrls(true);
        if (attributes != null) {
            builder.attributeProviderFactory(attributes);
        }
        return builder.build().render(PARSER.parse(markdown == null ? "" : markdown));
    }
}
