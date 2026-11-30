package org.duckdns.hjow.gitcafe.web.auth;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.auth.SessionManager;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.Cookie;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.web.Web;

/**
 * 로그아웃(POST /logout)을 처리하는 핸들러. 세션을 없애고 세션 쿠키를 지운 뒤 로그인 화면으로 보낸다.
 *
 * <p>다른 사이트가 링크 하나로 사용자를 로그아웃시키지 못하도록 GET 이 아닌 POST(CSRF 토큰 포함)로만 받는다.</p>
 */
public final class LogoutHandler implements HttpHandler {

    /** GitCafe 실행 환경. */
    private final GitCafeContext context;

    /**
     * 핸들러를 만든다.
     *
     * @param context GitCafe 실행 환경
     */
    public LogoutHandler(GitCafeContext context) {
        this.context = context;
    }

    /**
     * 로그아웃한다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws Exception {
        Session session = Web.session(request);
        User user = Web.user(request);
        if (session != null) {
            context.getSessionManager().invalidate(session.getId());
            context.getDbLogger().info(LogType.AUTH, user == null ? null : user.getUserId(),
                    request.getRemoteAddress(), "로그아웃");
        }
        response.addCookie(Cookie.expired(SessionManager.COOKIE_NAME));
        response.redirect("/login?m=logout");
    }
}
