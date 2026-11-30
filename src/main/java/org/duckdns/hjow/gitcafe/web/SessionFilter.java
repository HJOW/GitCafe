package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.auth.SessionManager;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.http.Cookie;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;

/**
 * 세션 쿠키로 로그인 사용자를 찾아 요청에 담는 필터. 로그인이 필요한지는 판단하지 않는다. ({@link LoginRequiredFilter} 가 맡는다)
 *
 * <p>사용자 정보는 요청마다 DB 에서 다시 읽는다. 사용자가 삭제되었거나 잠겼으면 세션을 끊고 쿠키를 지운다.
 * 정적 리소스(/static/)와 git 주소(/git/)는 세션을 쓰지 않으므로 건너뛴다.</p>
 *
 * <p>요청에 담는 값: {@link Web#ATTR_USER}, {@link Web#ATTR_SESSION}, 오류 로그용 {@link WebDispatcher#ATTR_USER_ID}</p>
 */
public final class SessionFilter implements HttpFilter {

    /** 세션 관리자와 DB 를 얻는 실행 환경. */
    private final GitCafeContext context;

    /**
     * 필터를 만든다.
     *
     * @param context GitCafe 실행 환경
     */
    public SessionFilter(GitCafeContext context) {
        this.context = context;
    }

    /**
     * 세션 쿠키가 있으면 로그인 사용자를 찾아 요청에 담고 다음으로 넘긴다.
     *
     * @param request  요청
     * @param response 응답
     * @param next     다음 필터 또는 핸들러
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception {
        String path = request.getPath();
        if (path.startsWith("/static/") || path.startsWith("/git/")) {
            next.handle(request, response);
            return;
        }
        String sessionId = request.getCookie(SessionManager.COOKIE_NAME);
        if (sessionId != null && !sessionId.isEmpty()) {
            SessionManager sessions = context.getSessionManager();
            final Session session = sessions.find(sessionId);
            User user = session == null ? null
                    : context.getDatabase().execute(conn -> UserDao.findByNo(conn, session.getUserNo()));
            if (user == null || user.isLocked()) {
                // 만료되었거나, 사용자가 삭제되었거나 잠겼다. 세션을 끊고 브라우저의 쿠키도 지운다.
                sessions.invalidate(sessionId);
                response.addCookie(Cookie.expired(SessionManager.COOKIE_NAME));
            } else {
                request.setAttribute(Web.ATTR_SESSION, session);
                request.setAttribute(Web.ATTR_USER, user);
                request.setAttribute(WebDispatcher.ATTR_USER_ID, user.getUserId());
            }
        }
        next.handle(request, response);
    }
}
