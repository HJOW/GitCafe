package org.duckdns.hjow.gitcafe.web.view;

import java.util.HashMap;
import java.util.Map;

import org.duckdns.hjow.gitcafe.i18n.Lang;

/**
 * 화면 내용을 공통 레이아웃(layout.html)으로 감싸 완성된 HTML 문서를 만드는 클래스.
 *
 * <p>모든 화면은 이 클래스를 거쳐 같은 머리말, 스타일, 꼬리말을 가진다. 상단 바의 오른쪽에는 언어 선택 상자와
 * 밝은/어두운 화면 토글 버튼(스크립트가 켜질 때만 보임)이 들어간다.
 * 상단 바의 메뉴(저장소, 커뮤니티, 관리 등)는 {@link org.duckdns.hjow.gitcafe.web.Layout} 이 만들어 넘긴다.</p>
 *
 * <p>사용법: 보통은 {@code layout.page(request, 제목, 본문)} 을 쓴다.
 * 직접 쓸 때는 {@code pageRenderer.render(Web.lang(request), 제목, "", 본문, Web.reloadUrl(request))}</p>
 */
public final class PageRenderer {

    /** 레이아웃 템플릿 파일 이름. */
    private static final String LAYOUT_TEMPLATE = "layout.html";

    /** 밝은 화면을 고른 값. ({@code Web.THEME_LIGHT} 와 같다. view 패키지가 web 패키지에 기대지 않도록 따로 둔다) */
    private static final String THEME_LIGHT = "light";

    /** 어두운 화면을 고른 값. ({@code Web.THEME_DARK} 와 같다) */
    private static final String THEME_DARK = "dark";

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
     * 내용을 기본 언어의 레이아웃으로 감싼 HTML 문서를 만든다. 상단 바에는 서비스 이름과 언어 선택 상자만 표시한다.
     *
     * @param title       브라우저 탭에 표시할 제목. 자동으로 이스케이프된다.
     * @param contentHtml 본문 영역에 넣을 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @return 완성된 HTML 문서
     */
    public String render(String title, String contentHtml) {
        return render(Lang.DEFAULT, title, "", contentHtml, "/");
    }

    /**
     * 내용과 네비게이션 메뉴를 레이아웃으로 감싼 HTML 문서를 만든다.
     *
     * @param lang        화면 언어 (html 의 lang 속성, 언어 선택 상자, 레이아웃의 문구에 쓴다)
     * @param title       브라우저 탭에 표시할 제목. 자동으로 이스케이프된다.
     * @param navHtml     상단 바의 서비스 이름 옆에 넣을 메뉴 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @param contentHtml 본문 영역에 넣을 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @param reloadUrl   언어를 바꾼 뒤 다시 열 이 서버 안의 주소 ("/" 로 시작)
     * @return 완성된 HTML 문서
     */
    public String render(Lang lang, String title, String navHtml, String contentHtml, String reloadUrl) {
        return render(lang, null, title, navHtml, contentHtml, reloadUrl);
    }

    /**
     * 내용과 네비게이션 메뉴를 레이아웃으로 감싼 HTML 문서를 만들고, 사용자가 고른 화면 밝기를 html 요소의 data-theme 속성으로 넣는다.
     * 밝기를 고르지 않았으면(null) 속성을 넣지 않으며, 화면은 운영체제의 밝은/어두운 설정을 따른다. (gitcafe.css 의 :root 토큰)
     * 사용법: {@code pageRenderer.render(Web.lang(request), Web.theme(request), 제목, 메뉴, 본문, Web.reloadUrl(request))}
     *
     * @param lang        화면 언어 (html 의 lang 속성, 언어 선택 상자, 레이아웃의 문구에 쓴다)
     * @param theme       고른 화면 밝기 ("light" 또는 "dark"). 그 밖의 값이나 null 이면 운영체제 설정을 따른다.
     * @param title       브라우저 탭에 표시할 제목. 자동으로 이스케이프된다.
     * @param navHtml     상단 바의 서비스 이름 옆에 넣을 메뉴 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @param contentHtml 본문 영역에 넣을 HTML. 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.
     * @param reloadUrl   언어를 바꾼 뒤 다시 열 이 서버 안의 주소 ("/" 로 시작)
     * @return 완성된 HTML 문서
     */
    public String render(Lang lang, String theme, String title, String navHtml, String contentHtml, String reloadUrl) {
        StringBuilder options = new StringBuilder(128);
        for (Lang candidate : Lang.values()) {
            options.append("<option value=\"").append(candidate.getCode()).append('"')
                    .append(candidate == lang ? " selected" : "").append('>')
                    .append(Html.escape(candidate.getNativeName())).append("</option>");
        }
        Map<String, String> values = new HashMap<String, String>();
        values.put("lang", lang.getCode());
        values.put("reloadUrl", reloadUrl == null ? "/" : reloadUrl);
        // 정해진 두 값만 속성으로 넣는다. (쿠키 값이 그대로 HTML 에 들어가지 않게)
        values.put("themeAttr", THEME_LIGHT.equals(theme) || THEME_DARK.equals(theme) ? " data-theme=\"" + theme + "\"" : "");
        values.put("langOptions", options.toString());
        values.put("title", title);
        values.put("nav", navHtml);
        values.put("content", contentHtml);
        values.put("version", version);
        return Template.load(LAYOUT_TEMPLATE).render(values, lang);
    }
}
