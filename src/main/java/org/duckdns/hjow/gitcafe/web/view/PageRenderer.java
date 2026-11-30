package org.duckdns.hjow.gitcafe.web.view;

import java.util.HashMap;
import java.util.Map;

/**
 * 화면 내용을 공통 레이아웃(layout.html)으로 감싸 완성된 HTML 문서를 만드는 클래스.
 *
 * <p>모든 화면은 이 클래스를 거쳐 같은 머리말, 스타일, 꼬리말을 가진다.
 * 상단 네비게이션 바의 메뉴(저장소, 커뮤니티, 관리 등)는 단계 4 에서 이 클래스에 추가한다.</p>
 *
 * <p>사용법: {@code response.sendHtml(pageRenderer.render("제목", contentHtml));}</p>
 */
public final class PageRenderer {

    /** 레이아웃 템플릿 파일 이름. */
    private static final String LAYOUT_TEMPLATE = "layout.html";

    /** 화면 꼬리말과 정적 리소스 주소에 붙이는 GitCafe 버전. */
    private final String version;

    /**
     * 렌더러를 만든다.
     *
     * @param version GitCafe 버전 문자열
     */
    public PageRenderer(String version) {
        this.version = version == null ? "" : version;
    }

    /**
     * 내용을 레이아웃으로 감싼 HTML 문서를 만든다. 상단 바에는 서비스 이름만 표시한다.
     *
     * @param title       브라우저 탭에 표시할 제목. 자동으로 이스케이프된다.
     * @param contentHtml 본문 영역에 넣을 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @return 완성된 HTML 문서
     */
    public String render(String title, String contentHtml) {
        return render(title, "", contentHtml);
    }

    /**
     * 내용과 네비게이션 메뉴를 레이아웃으로 감싼 HTML 문서를 만든다.
     *
     * @param title       브라우저 탭에 표시할 제목. 자동으로 이스케이프된다.
     * @param navHtml     상단 바의 서비스 이름 옆에 넣을 메뉴 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @param contentHtml 본문 영역에 넣을 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @return 완성된 HTML 문서
     */
    public String render(String title, String navHtml, String contentHtml) {
        Map<String, String> values = new HashMap<String, String>();
        values.put("title", title);
        values.put("nav", navHtml);
        values.put("content", contentHtml);
        values.put("version", version);
        return Template.load(LAYOUT_TEMPLATE).render(values);
    }
}
