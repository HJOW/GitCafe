package org.duckdns.hjow.gitcafe.web;

import java.sql.SQLException;
import java.util.List;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.db.Board;
import org.duckdns.hjow.gitcafe.db.BoardDao;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.UrlCodec;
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

    /** 관리 메뉴의 2레벨 항목. {주소, 이름의 문구 키} 의 목록이다. 마스터 관리자에게만 보인다. */
    static final String[][] ADMIN_MENU = {
        {"/admin/users", "common.nav.admin.users"},
        {"/admin/repos", "common.nav.admin.repos"},
        {"/admin/boards", "common.nav.admin.boards"},
        {"/admin/settings", "common.nav.admin.settings"},
        {"/admin/logs", "common.nav.admin.logs"},
    };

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
     * 관리 메뉴의 2레벨 항목을 반환한다. 관리 화면의 옆 메뉴를 만드는 데 쓴다.
     *
     * @return {주소, 이름의 문구 키} 의 목록 (복사본이므로 고쳐도 된다)
     */
    public static String[][] adminMenu() {
        String[][] copy = new String[ADMIN_MENU.length][];
        for (int i = 0; i < ADMIN_MENU.length; i++) {
            copy[i] = ADMIN_MENU[i].clone();
        }
        return copy;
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
        return renderer.render(Web.lang(request), Web.theme(request), title, nav,
                flashHtml(Web.session(request)) + contentHtml, Web.reloadUrl(request));
    }

    /**
     * 로그인 사용자용 네비게이션 바 HTML 을 만든다.
     *
     * @param request 요청
     * @param user    로그인 사용자
     * @return 네비게이션 바 HTML
     * @throws SQLException 메뉴를 만들기 위한 조회에 실패한 경우
     */
    private String navigation(HttpRequest request, final User user) throws SQLException {
        List<RepoInfo> repos = context.getDatabase().execute(conn -> user.isMaster()
                ? RepoDao.listAll(conn) : RepoDao.listAccessible(conn, user.getUserNo()));
        List<Board> boards = context.getDatabase().execute(BoardDao::listAll);
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<nav class=\"gc-nav\" aria-label=\"").append(t(request, "common.nav.mainMenu")).append("\">");

        sb.append("<details class=\"gc-menu\"><summary>").append(t(request, "common.nav.repos"))
                .append("</summary><ul class=\"gc-submenu\">");
        if (repos.isEmpty()) {
            sb.append("<li class=\"gc-submenu-empty\">").append(t(request, "common.nav.noRepos")).append("</li>");
        }
        for (RepoInfo repo : repos) {
            sb.append("<li><a href=\"/repo/").append(UrlCodec.encode(repo.getRepoId())).append("\">")
                    .append(Html.escape(repo.getDisplayName())).append("</a></li>");
        }
        sb.append("</ul></details>");

        sb.append("<a class=\"gc-nav-link\" href=\"/repo/new\">").append(t(request, "common.nav.newRepo")).append("</a>");

        sb.append("<details class=\"gc-menu\"><summary>").append(t(request, "common.nav.community"))
                .append("</summary><ul class=\"gc-submenu\">");
        if (boards.isEmpty()) {
            sb.append("<li class=\"gc-submenu-empty\">").append(t(request, "common.nav.noBoards")).append("</li>");
        }
        for (Board board : boards) {
            sb.append("<li><a href=\"/board/").append(board.getBoardNo()).append("\">")
                    .append(Html.escape(board.getName())).append("</a></li>");
        }
        sb.append("</ul></details>");

        sb.append("<a class=\"gc-nav-link\" href=\"/me\">").append(t(request, "common.nav.profile")).append("</a>");

        if (user.isMaster()) {
            sb.append("<details class=\"gc-menu\"><summary>").append(t(request, "common.nav.admin"))
                    .append("</summary><ul class=\"gc-submenu\">");
            for (String[] item : ADMIN_MENU) {
                sb.append("<li><a href=\"").append(item[0]).append("\">").append(t(request, item[1])).append("</a></li>");
            }
            sb.append("</ul></details>");
        }
        sb.append("</nav>");

        sb.append("<div class=\"gc-userbox\"><span class=\"gc-nickname\">").append(Html.escape(user.getNickname()))
                .append("</span><form method=\"post\" action=\"/logout\" class=\"gc-inline-form\">")
                .append(csrfInput(request))
                .append("<button type=\"submit\" class=\"gc-button gc-button-small gc-button-ghost\">")
                .append(t(request, "common.nav.logout")).append("</button>")
                .append("</form></div>");
        return sb.toString();
    }

    /**
     * 화면 문구를 이 요청의 언어로 찾아 HTML 이스케이프한다.
     *
     * @param request 요청
     * @param key     문구 키
     * @return 이스케이프된 문구
     */
    private static String t(HttpRequest request, String key) {
        return Html.escape(Web.t(request, key));
    }

    /**
     * 세션에 저장된 안내 문구(플래시)를 지금 꺼내 HTML 로 만든다. 꺼낸 문구는 {@link #page} 가 다시 보여주지 않는다.
     * 관리 화면처럼 자동으로 열리는 레이어 팝업 안에 안내 문구를 넣을 때, {@link #page} 를 부르기 전에 쓴다.
     *
     * @param request 요청
     * @return 안내 문구 HTML. 문구가 없으면 빈 문자열.
     */
    public static String takeFlash(HttpRequest request) {
        return flashHtml(Web.session(request));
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
