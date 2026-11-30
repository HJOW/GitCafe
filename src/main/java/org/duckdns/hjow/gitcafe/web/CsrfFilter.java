package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.auth.SecureTokens;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.http.Cookie;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;

/**
 * 모든 POST 요청의 CSRF 토큰을 검증하는 필터. 다른 사이트가 사용자 몰래 GitCafe 에 요청을 보내는 것을 막는다.
 *
 * <p>토큰을 정하는 방법</p>
 * <ul>
 *   <li>로그인한 요청: 세션의 토큰({@link Session#getCsrfToken()})을 쓴다.</li>
 *   <li>로그인 전 요청(로그인, 초기설정 화면): {@link #COOKIE_NAME} 쿠키에 담긴 난수를 쓴다.
 *       쿠키가 없으면 새로 만들어 내려보낸다. (서버 메모리를 쓰지 않는 이중 제출 방식)</li>
 * </ul>
 *
 * <p>토큰은 {@link Web#ATTR_CSRF} 속성으로 요청에 담기며, 화면은 모든 POST 폼에
 * {@code <input type="hidden" name="_csrf" value="토큰">} 을 넣어야 한다.
 * POST 요청의 폼 값 {@link Web#CSRF_FIELD} 가 토큰과 다르면 403 으로 거부한다.
 * git 주소(/git/)와 정적 리소스는 검사하지 않는다.</p>
 */
public final class CsrfFilter implements HttpFilter {

    /** 로그인 전 요청의 CSRF 토큰을 담는 쿠키 이름. */
    public static final String COOKIE_NAME = "GCCSRF";

    /**
     * 필터를 만든다.
     */
    public CsrfFilter() {
    }

    /**
     * 요청의 CSRF 토큰을 정해 요청에 담고, POST 요청이면 폼의 토큰과 비교한다.
     *
     * @param request  요청
     * @param response 응답
     * @param next     다음 필터 또는 핸들러
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception {
        String path = request.getPath();
        if (path.startsWith("/git/") || path.startsWith("/static/")) {
            next.handle(request, response);
            return;
        }
        String token;
        Session session = Web.session(request);
        if (session != null) {
            token = session.getCsrfToken();
        } else {
            token = request.getCookie(COOKIE_NAME);
            if (!SecureTokens.isTokenFormat(token)) {
                token = SecureTokens.newToken();
                response.addCookie(new Cookie(COOKIE_NAME, token));
            }
        }
        request.setAttribute(Web.ATTR_CSRF, token);
        if (request.getMethod().equals("POST")) {
            String sent = request.getFormParam(Web.CSRF_FIELD);
            if (!SecureTokens.constantTimeEquals(sent, token)) {
                throw new HttpException(HttpStatus.FORBIDDEN,
                        "보안 확인 값이 맞지 않아 요청을 처리하지 않았습니다. 페이지를 새로 고친 뒤 다시 시도해 주세요.");
            }
        }
        next.handle(request, response);
    }
}
