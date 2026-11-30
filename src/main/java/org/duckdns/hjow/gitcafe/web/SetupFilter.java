package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.config.InitialSetup;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;

/**
 * 초기설정 전에는 모든 화면 요청을 초기설정 화면(/setup)으로 보내는 필터. 필터 중 가장 먼저 실행된다.
 *
 * <p>초기설정 전에도 허용하는 주소: /setup, /static/ (CSS, JS).
 * git 클라이언트 주소(/git/)는 503 텍스트로 응답한다. 초기설정이 끝나면 아무 일도 하지 않고 다음으로 넘긴다.</p>
 */
public final class SetupFilter implements HttpFilter {

    /** 초기설정 화면 주소. */
    public static final String SETUP_PATH = "/setup";

    /** 초기설정 완료 여부를 알려주는 처리기. */
    private final InitialSetup setup;

    /**
     * 필터를 만든다.
     *
     * @param setup 초기설정 처리기
     */
    public SetupFilter(InitialSetup setup) {
        this.setup = setup;
    }

    /**
     * 초기설정 전이면 요청을 초기설정 화면으로 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param next     다음 필터 또는 핸들러
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception {
        if (setup.isComplete()) {
            next.handle(request, response);
            return;
        }
        String path = request.getPath();
        if (path.equals(SETUP_PATH) || path.startsWith("/static/")) {
            next.handle(request, response);
            return;
        }
        if (path.startsWith("/git/")) {
            throw HttpException.localized(HttpStatus.SERVICE_UNAVAILABLE, "common.error.setupPending");
        }
        response.redirect(SETUP_PATH);
    }
}
