package org.duckdns.hjow.gitcafe.web;

import java.util.ArrayList;
import java.util.List;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.Router;
import org.duckdns.hjow.gitcafe.http.StaticResourceHandler;
import org.duckdns.hjow.gitcafe.web.account.ProfileHandler;
import org.duckdns.hjow.gitcafe.web.admin.AdminBoardHandler;
import org.duckdns.hjow.gitcafe.web.admin.AdminLogHandler;
import org.duckdns.hjow.gitcafe.web.admin.AdminRepoHandler;
import org.duckdns.hjow.gitcafe.web.admin.AdminSettingsHandler;
import org.duckdns.hjow.gitcafe.web.admin.AdminUserHandler;
import org.duckdns.hjow.gitcafe.web.board.BoardHandler;
import org.duckdns.hjow.gitcafe.web.repo.RepoCreateHandler;
import org.duckdns.hjow.gitcafe.web.repo.RepoSettingsHandler;
import org.duckdns.hjow.gitcafe.web.repo.RepoViewHandler;
import org.duckdns.hjow.gitcafe.web.auth.LoginHandler;
import org.duckdns.hjow.gitcafe.web.auth.LogoutHandler;
import org.duckdns.hjow.gitcafe.web.auth.SetupHandler;
import org.duckdns.hjow.gitcafe.web.git.GitAuthFilter;
import org.duckdns.hjow.gitcafe.web.git.GitHttpHandler;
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

    /** 로그인 사용자용 메뉴와 안내 문구를 붙이는 공통 화면 틀. */
    private final Layout layout;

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
        this.layout = new Layout(context, pageRenderer);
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
        router.get("/static/{path*}", new StaticResourceHandler(STATIC_BASE_PATH, "path"));
        router.get("/static/licenses/{name}", new LicenseHandler());

        SetupHandler setup = new SetupHandler(context, layout);
        router.get(SetupFilter.SETUP_PATH, setup::show);
        router.post(SetupFilter.SETUP_PATH, setup::submit);

        LoginHandler login = new LoginHandler(context, layout);
        router.get(LoginRequiredFilter.LOGIN_PATH, login::show);
        router.post(LoginRequiredFilter.LOGIN_PATH, login::submit);
        router.post("/logout", new LogoutHandler(context));

        router.get("/", new HomeHandler(context, layout));

        ProfileHandler profile = new ProfileHandler(context, layout);
        router.get("/me", profile::show);
        router.post("/me/profile", profile::updateProfile);
        router.post("/me/password", profile::changePassword);
        router.post("/me/token", profile::issueToken);

        RepoCreateHandler repoCreate = new RepoCreateHandler(context, layout);
        router.get("/repo/new", repoCreate::show);
        router.post("/repo/new", repoCreate::submit);
        RepoViewHandler repoView = new RepoViewHandler(context, layout);
        router.get("/repo/{id}", repoView::root);
        router.get("/repo/{id}/tree/{path*}", repoView::tree);
        router.get("/repo/{id}/blob/{path*}", repoView::blob);
        router.get("/repo/{id}/raw/{path*}", repoView::raw);
        RepoSettingsHandler repoSettings = new RepoSettingsHandler(context, layout);
        router.get("/repo/{id}/settings", repoSettings::index);
        router.get("/repo/{id}/settings/users", repoSettings::users);
        router.post("/repo/{id}/settings/users/add", repoSettings::addUser);
        router.post("/repo/{id}/settings/users/update", repoSettings::updateUser);
        router.post("/repo/{id}/settings/users/remove", repoSettings::removeUser);
        router.get("/repo/{id}/settings/delete", repoSettings::confirmDelete);
        router.post("/repo/{id}/settings/delete", repoSettings::delete);

        GitHttpHandler git = new GitHttpHandler(context);
        router.get("/git/{repo}/info/refs", git);
        router.post("/git/{repo}/" + GitHttpHandler.UPLOAD, git);
        router.post("/git/{repo}/" + GitHttpHandler.RECEIVE, git);

        BoardHandler board = new BoardHandler(context, layout);
        router.get("/board/{boardNo}", board::list);
        router.get("/board/{boardNo}/new", board::writeForm);
        router.post("/board/{boardNo}/new", board::create);
        router.get("/board/{boardNo}/{postNo}", board::view);
        router.get("/board/{boardNo}/{postNo}/edit", board::editForm);
        router.post("/board/{boardNo}/{postNo}/edit", board::update);
        router.post("/board/{boardNo}/{postNo}/delete", board::delete);

        registerAdminRoutes(router);
    }

    /**
     * 관리 메뉴(/admin/...)의 주소와 핸들러를 연결한다. 모든 주소는 {@link AdminFilter} 가 마스터 관리자만 통과시킨다.
     *
     * @param router 등록할 라우터
     */
    private void registerAdminRoutes(Router router) {
        router.get(AdminFilter.ADMIN_PATH, (request, response) -> response.redirect("/admin/users"));

        AdminUserHandler users = new AdminUserHandler(context, layout);
        router.get("/admin/users", users::list);
        router.post("/admin/users/new", users::create);
        router.get("/admin/users/{userNo}", users::detail);
        router.post("/admin/users/{userNo}/profile", users::updateProfile);
        router.post("/admin/users/{userNo}/password", users::changePassword);
        router.post("/admin/users/{userNo}/token/revoke", users::revokeToken);
        router.post("/admin/users/{userNo}/lock", users::lock);
        router.post("/admin/users/{userNo}/unlock", users::unlock);
        router.post("/admin/users/{userNo}/delete", users::delete);

        AdminRepoHandler repos = new AdminRepoHandler(context, layout);
        router.get("/admin/repos", repos::list);
        router.get("/admin/repos/{id}", repos::detail);
        router.post("/admin/repos/{id}/owner", repos::changeOwner);
        router.post("/admin/repos/{id}/users/add", repos::addUser);
        router.post("/admin/repos/{id}/users/update", repos::updateUser);
        router.post("/admin/repos/{id}/users/remove", repos::removeUser);
        router.post("/admin/repos/{id}/delete", repos::delete);

        AdminBoardHandler boards = new AdminBoardHandler(context, layout);
        router.get("/admin/boards", boards::list);
        router.post("/admin/boards/new", boards::create);
        router.get("/admin/boards/{boardNo}", boards::detail);
        router.post("/admin/boards/{boardNo}/edit", boards::update);
        router.post("/admin/boards/{boardNo}/delete", boards::delete);

        AdminSettingsHandler settings = new AdminSettingsHandler(context, layout);
        router.get("/admin/settings", settings::show);
        router.post("/admin/settings", settings::saveRuntime);
        router.post("/admin/settings/server", settings::saveServer);

        AdminLogHandler logs = new AdminLogHandler(context, layout);
        router.get("/admin/logs", logs::list);
        router.get("/admin/logs/{logNo}", logs::detail);
    }

    /**
     * 모든 요청에 공통으로 적용할 필터를 실행 순서대로 등록한다.
     *
     * <ol>
     *   <li>{@link LanguageFilter}: 화면 언어를 정한다. (쿠키, 브라우저 언어 설정)</li>
     *   <li>{@link SetupFilter}: 초기설정 전이면 초기설정 화면으로 보낸다.</li>
     *   <li>{@link GitAuthFilter}: Git 경로에서 Basic 인증에 쓰는 사용자 ID 와 토큰을 확인한다.</li>
     *   <li>{@link SessionFilter}: 세션 쿠키로 로그인 사용자를 찾는다.</li>
     *   <li>{@link LoginRequiredFilter}: 로그인이 필요한 주소에서 로그인하지 않았으면 로그인 화면으로 보낸다.</li>
     *   <li>{@link AdminFilter}: 관리 메뉴 주소(/admin/...)는 마스터 관리자만 쓰게 한다.</li>
     *   <li>{@link CsrfFilter}: POST 요청의 CSRF 토큰을 검증한다.</li>
     * </ol>
     *
     * @param filters 필터를 추가할 목록
     */
    private void registerFilters(List<HttpFilter> filters) {
        filters.add(new LanguageFilter());
        filters.add(new SetupFilter(context.getInitialSetup()));
        filters.add(new GitAuthFilter(context));
        filters.add(new SessionFilter(context));
        filters.add(new LoginRequiredFilter());
        filters.add(new AdminFilter());
        filters.add(new CsrfFilter());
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
