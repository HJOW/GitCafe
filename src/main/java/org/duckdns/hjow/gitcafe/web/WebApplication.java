package org.duckdns.hjow.gitcafe.web;

import java.util.ArrayList;
import java.util.List;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.Router;
import org.duckdns.hjow.gitcafe.http.StaticResourceHandler;
import org.duckdns.hjow.gitcafe.web.view.PageRenderer;

/**
 * GitCafe 웹 화면 전체를 조립하는 클래스. 주소와 핸들러의 연결(라우팅), 필터, 오류 처리를 한곳에서 구성한다.
 *
 * <p>새 화면을 추가할 때는 핸들러 클래스를 만들고 {@link #registerRoutes(Router)} 에 주소를 등록한다.
 * 모든 요청에 공통으로 적용할 처리(로그인 확인 등)는 {@link #registerFilters(List)} 에 필터로 추가한다.</p>
 *
 * <p>사용법: {@code new HttpServer(주소, 포트, new WebApplication(context).getHandler())}</p>
 */
public final class WebApplication {

    /** 정적 리소스(CSS, JS, 이미지)가 들어 있는 클래스패스 위치. */
    private static final String STATIC_BASE_PATH = "/org/duckdns/hjow/gitcafe/web/static/";

    /** GitCafe 실행 환경. */
    private final GitCafeContext context;

    /** 공통 레이아웃 렌더러. */
    private final PageRenderer pageRenderer;

    /** 오류 화면 생성기. */
    private final ErrorPages errorPages;

    /** 서버에 넘길 최상위 핸들러. */
    private final HttpHandler handler;

    /**
     * 웹 화면을 조립한다.
     *
     * @param context GitCafe 실행 환경
     */
    public WebApplication(GitCafeContext context) {
        this.context = context;
        this.pageRenderer = new PageRenderer(context.getVersion());
        this.errorPages = new ErrorPages(pageRenderer);
        Router router = new Router();
        registerRoutes(router);
        List<HttpFilter> filters = new ArrayList<HttpFilter>();
        registerFilters(filters);
        this.handler = new WebDispatcher(filters, router, errorPages, context.getDbLogger());
    }

    /**
     * 주소와 핸들러를 연결한다.
     *
     * @param router 등록할 라우터
     */
    private void registerRoutes(Router router) {
        router.get("/", new HomeHandler(context, pageRenderer));
        router.get("/static/{path*}", new StaticResourceHandler(STATIC_BASE_PATH, "path"));
    }

    /**
     * 모든 요청에 공통으로 적용할 필터를 실행 순서대로 등록한다.
     * 현재는 등록된 필터가 없다. 단계 3 에서 초기설정 확인, 세션, CSRF 필터를 추가한다.
     *
     * @param filters 필터를 추가할 목록
     */
    private void registerFilters(List<HttpFilter> filters) {
        // 단계 3 에서 필터를 추가한다.
    }

    /**
     * HTTP 서버에 넘길 최상위 핸들러를 반환한다.
     *
     * @return 최상위 핸들러
     */
    public HttpHandler getHandler() {
        return handler;
    }

    /**
     * 공통 레이아웃 렌더러를 반환한다.
     *
     * @return 레이아웃 렌더러
     */
    public PageRenderer getPageRenderer() {
        return pageRenderer;
    }

    /**
     * 오류 화면 생성기를 반환한다.
     *
     * @return 오류 화면 생성기
     */
    public ErrorPages getErrorPages() {
        return errorPages;
    }
}
