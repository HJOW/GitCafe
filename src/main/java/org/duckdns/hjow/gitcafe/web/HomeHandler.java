package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 로그인 직후 화면("/")을 보여주는 핸들러. 로그인하지 않은 요청은 {@link LoginRequiredFilter} 가 먼저 로그인 화면으로 보낸다.
 */
public final class HomeHandler implements HttpHandler {

    /** 로그인 직후 화면 템플릿 파일 이름. */
    private static final String HOME_TEMPLATE = "home.html";

    /** 공통 화면 틀. */
    private final Layout layout;

    /**
     * 핸들러를 만든다.
     *
     * @param layout 공통 화면 틀
     */
    public HomeHandler(Layout layout) {
        this.layout = layout;
    }

    /**
     * 로그인 직후 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        String content = Template.load(HOME_TEMPLATE).render(Values.of("nickname", user.getNickname()));
        response.sendHtml(layout.page(request, "홈", content));
    }
}
