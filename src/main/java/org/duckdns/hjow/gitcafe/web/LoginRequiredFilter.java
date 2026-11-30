package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.UrlCodec;

/**
 * 로그인하지 않은 사용자를 로그인 화면으로 보내는 필터. {@link SessionFilter} 다음에 실행된다.
 *
 * <p>로그인 없이 쓸 수 있는 주소: /login, /setup, /static/ (CSS, JS), /git/ (git 클라이언트는 따로 Basic 인증을 한다)</p>
 *
 * <p>GET 요청이면 로그인 후 원래 주소로 돌아올 수 있게 /login?next=원래주소 로 보낸다.</p>
 */
public final class LoginRequiredFilter implements HttpFilter {

    /** 로그인 화면 주소. */
    public static final String LOGIN_PATH = "/login";

    /**
     * 필터를 만든다.
     */
    public LoginRequiredFilter() {
    }

    /**
     * 로그인이 필요한 주소에 로그인하지 않고 접근하면 로그인 화면으로 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param next     다음 필터 또는 핸들러
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception {
        if (Web.user(request) != null || isPublic(request.getPath())) {
            next.handle(request, response);
            return;
        }
        String method = request.getMethod();
        if ((method.equals("GET") || method.equals("HEAD")) && !request.getPath().equals("/")) {
            response.redirect(LOGIN_PATH + "?next=" + UrlCodec.encode(Web.currentLocation(request)));
        } else {
            response.redirect(LOGIN_PATH);
        }
    }

    /**
     * 로그인 없이 쓸 수 있는 주소인지 확인한다.
     *
     * @param path 요청 경로
     * @return 로그인 없이 쓸 수 있으면 true
     */
    static boolean isPublic(String path) {
        return path.equals(LOGIN_PATH) || path.equals(SetupFilter.SETUP_PATH)
                || path.startsWith("/static/") || path.startsWith("/git/");
    }
}
