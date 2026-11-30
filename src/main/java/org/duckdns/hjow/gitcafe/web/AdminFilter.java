package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;

/**
 * 관리 메뉴의 주소(/admin, /admin/...)를 마스터 관리자만 쓸 수 있게 막는 필터. {@link LoginRequiredFilter} 다음에 실행된다.
 *
 * <p>메뉴를 숨기는 것만으로는 주소를 직접 입력한 접근을 막을 수 없으므로, 서버에서도 한 번 더 확인한다.
 * 관리 화면을 새로 만들 때 각 핸들러에서 따로 확인하지 않아도 이 필터가 막는다.</p>
 */
public final class AdminFilter implements HttpFilter {

    /** 관리 메뉴 주소의 접두어. */
    public static final String ADMIN_PATH = "/admin";

    /**
     * 필터를 만든다.
     */
    public AdminFilter() {
    }

    /**
     * 관리 메뉴 주소에 마스터 관리자가 아닌 사용자가 접근하면 403 으로 거부한다.
     *
     * @param request  요청
     * @param response 응답
     * @param next     다음 필터 또는 핸들러
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception {
        String path = request.getPath();
        if (path.equals(ADMIN_PATH) || path.startsWith(ADMIN_PATH + "/")) {
            User user = Web.user(request);
            if (user == null || !user.isMaster()) {
                throw HttpException.localized(HttpStatus.FORBIDDEN, "common.error.adminMenuOnly");
            }
        }
        next.handle(request, response);
    }
}
