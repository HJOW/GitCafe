package org.duckdns.hjow.gitcafe.web.auth;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.LoginResult;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.auth.SessionManager;
import org.duckdns.hjow.gitcafe.http.Cookie;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 로그인 화면(/login)을 처리하는 핸들러.
 *
 * <p>등록: {@code router.get("/login", h::show); router.post("/login", h::submit);}</p>
 *
 * <p>로그인에 성공하면 새 세션을 만들어 {@link SessionManager#COOKIE_NAME} 쿠키로 내려보내고,
 * 폼의 next 값(로그인 전에 열려던 주소)이 이 서버 안의 주소이면 그곳으로, 아니면 "/" 로 보낸다.
 * ID 가 없는 경우와 비밀번호가 틀린 경우는 같은 문구로 안내한다.</p>
 */
public final class LoginHandler {

    /** 로그인 화면 템플릿. */
    private static final String TEMPLATE = "login.html";

    /** GitCafe 실행 환경. */
    private final GitCafeContext context;

    /** 공통 화면 틀. */
    private final Layout layout;

    /**
     * 핸들러를 만든다.
     *
     * @param context GitCafe 실행 환경
     * @param layout  공통 화면 틀
     */
    public LoginHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 로그인 화면을 보여준다. (GET /login) 이미 로그인했으면 "/" 로 보낸다.
     * 쿼리 m=setup 이면 초기설정 완료 안내를, m=logout 이면 로그아웃 안내를 보여준다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void show(HttpRequest request, HttpResponse response) throws Exception {
        if (Web.user(request) != null) {
            response.redirect("/");
            return;
        }
        String notice;
        switch (Web.query(request, "m")) {
            case "setup":
                notice = Web.t(request, "auth.login.setupDone");
                break;
            case "logout":
                notice = Web.t(request, "auth.login.loggedOut");
                break;
            default:
                notice = null;
                break;
        }
        render(request, response, Layout.alert(false, notice), "", Web.query(request, "next"));
    }

    /**
     * 로그인을 시도한다. (POST /login)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void submit(HttpRequest request, HttpResponse response) throws Exception {
        if (Web.user(request) != null) {
            response.redirect("/");
            return;
        }
        String userId = Validators.trim(Web.form(request, "userId"));
        String password = Web.form(request, "password");
        String next = Web.form(request, "next");
        LoginResult result = context.getLoginService().login(userId, password, request.getRemoteAddress());
        String error;
        switch (result.getStatus()) {
            case SUCCESS:
                Session session = context.getSessionManager().create(result.getUser().getUserNo());
                response.addCookie(new Cookie(SessionManager.COOKIE_NAME, session.getId()));
                response.redirect(Web.isSafeLocalPath(next) ? next : "/");
                return;
            case MISSING_INPUT:
                error = Web.t(request, "auth.login.missingInput");
                break;
            case BLOCKED:
                int minutes = result.getBlockedMinutes();
                error = Web.t(request, minutes == 1 ? "auth.login.blockedOneMinute" : "auth.login.blocked", minutes);
                break;
            case LOCKED:
                error = Web.t(request, "auth.login.locked");
                break;
            default:
                error = Web.t(request, "auth.login.failed");
                break;
        }
        render(request, response, Layout.alert(true, error), userId, next);
    }

    /**
     * 로그인 화면을 보낸다.
     *
     * @param request   요청
     * @param response  응답
     * @param alertHtml 위쪽에 보여줄 안내 상자 HTML. 없으면 빈 문자열.
     * @param userId    ID 입력칸에 다시 채울 값
     * @param next      로그인 후 돌아갈 주소 (숨은 값으로 다시 넣는다)
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void render(HttpRequest request, HttpResponse response, String alertHtml, String userId, String next)
            throws Exception {
        String content = Template.load(TEMPLATE).render(Values.of(
                "csrf", Web.csrfToken(request),
                "alert", alertHtml,
                "userId", userId,
                "next", Web.isSafeLocalPath(next) ? next : ""), Web.lang(request));
        response.sendHtml(layout.page(request, Web.t(request, "auth.login.title"), content));
    }
}
