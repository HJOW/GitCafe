package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 메뉴에는 있지만 아직 만들지 않은 화면(게시판, 관리 화면)에 임시로 연결하는 핸들러. "준비 중" 안내를 보여준다.
 *
 * <p>해당 화면을 만들면 {@link WebApplication} 에서 이 핸들러 대신 실제 핸들러를 등록한다.
 * (게시판: 단계 7, 관리 화면: 단계 8)</p>
 */
public final class ComingSoonHandler implements HttpHandler {

    /** 공통 화면 틀. */
    private final Layout layout;

    /** 화면 이름. (예: "사용자 관리") */
    private final String title;

    /**
     * 핸들러를 만든다.
     *
     * @param layout 공통 화면 틀
     * @param title  화면 이름
     */
    public ComingSoonHandler(Layout layout, String title) {
        this.layout = layout;
        this.title = title;
    }

    /**
     * "준비 중" 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws Exception {
        String content = "<section class=\"gc-card\"><h1>" + Html.escape(title) + "</h1>"
                + "<p class=\"gc-muted\">이 화면은 아직 준비 중입니다.</p></section>";
        response.sendHtml(layout.page(request, title, content));
    }
}
