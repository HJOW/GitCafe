package org.duckdns.hjow.gitcafe.web;

import java.sql.SQLException;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.web.view.Html;
import org.duckdns.hjow.gitcafe.web.view.PageRenderer;

/**
 * 화면 핸들러가 쓰는 공통 화면 틀. 로그인 사용자에게는 상단 네비게이션 바(닉네임, 로그아웃 버튼, 메뉴)를 붙이고,
 * 세션에 저장된 안내 문구(플래시)를 본문 맨 위에 한 번 보여준다.
 *
 * <p>사용법: {@code response.sendHtml(layout.page(request, "제목", 본문HTML));}
 * 본문 HTML 은 이미 이스케이프가 끝난 완성된 HTML 이어야 한다.</p>
 */
public final class Layout {

    /** 메뉴를 만들 때 DB 를 조회하는 데 쓰는 실행 환경. */
    private final GitCafeContext context;

    /** 레이아웃 템플릿을 채우는 렌더러. */
    private final PageRenderer renderer;

    /**
     * 화면 틀을 만든다.
     *
     * @param context  GitCafe 실행 환경
     * @param renderer 레이아웃 렌더러
     */
    public Layout(GitCafeContext context, PageRenderer renderer) {
        this.context = context;
        this.renderer = renderer;
    }

    /**
     * 완성된 화면 HTML 을 만든다. 로그인한 요청이면 네비게이션 바와 플래시 안내 문구가 들어간다.
     *
     * @param request     요청
     * @param title       브라우저 탭 제목 (자동 이스케이프)
     * @param contentHtml 본문 HTML
     * @return 완성된 HTML 문서
     * @throws SQLException 메뉴를 만들기 위한 조회에 실패한 경우
     */
    public String page(HttpRequest request, String title, String contentHtml) throws SQLException {
        User user = Web.user(request);
        String nav = user == null ? "" : navigation(request, user);
        return renderer.render(title, nav, flashHtml(Web.session(request)) + contentHtml);
    }

    /**
     * 로그인 사용자용 네비게이션 바 HTML 을 만든다.
     *
     * @param request 요청
     * @param user    로그인 사용자
     * @return 네비게이션 바 HTML
     * @throws SQLException 메뉴를 만들기 위한 조회에 실패한 경우
     */
    private String navigation(HttpRequest request, User user) throws SQLException {
        StringBuilder sb = new StringBuilder(512);
        sb.append("<div class=\"gc-userbox\"><span class=\"gc-nickname\">").append(Html.escape(user.getNickname()))
                .append("</span><form method=\"post\" action=\"/logout\" class=\"gc-inline-form\">")
                .append(csrfInput(request))
                .append("<button type=\"submit\" class=\"gc-button gc-button-small gc-button-ghost\">로그아웃</button>")
                .append("</form></div>");
        return sb.toString();
    }

    /**
     * 세션에 저장된 안내 문구를 꺼내 HTML 로 만든다.
     *
     * @param session 세션. null 일 수 있다.
     * @return 안내 문구 HTML. 문구가 없으면 빈 문자열.
     */
    private static String flashHtml(Session session) {
        if (session == null) {
            return "";
        }
        Session.Flash flash = session.takeFlash();
        return flash == null ? "" : alert(flash.isError(), flash.getMessage());
    }

    /**
     * 안내 상자 HTML 을 만든다.
     *
     * @param error   오류 안내이면 true, 성공 안내이면 false
     * @param message 안내 문구 (자동 이스케이프). null 이거나 비어 있으면 빈 문자열을 반환한다.
     * @return 안내 상자 HTML
     */
    public static String alert(boolean error, String message) {
        if (message == null || message.isEmpty()) {
            return "";
        }
        return "<div class=\"gc-alert " + (error ? "gc-alert-error" : "gc-alert-success") + "\" role=\""
                + (error ? "alert" : "status") + "\">" + Html.escape(message) + "</div>";
    }

    /**
     * POST 폼에 넣을 CSRF 숨은 입력칸 HTML 을 만든다.
     *
     * @param request 요청
     * @return 숨은 입력칸 HTML
     */
    public static String csrfInput(HttpRequest request) {
        return "<input type=\"hidden\" name=\"" + Web.CSRF_FIELD + "\" value=\""
                + Html.escape(Web.csrfToken(request)) + "\">";
    }
}
