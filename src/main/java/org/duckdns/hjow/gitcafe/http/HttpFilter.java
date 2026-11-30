package org.duckdns.hjow.gitcafe.http;

/**
 * 핸들러 앞뒤에서 공통 처리를 하는 필터. (예: 초기설정 여부 확인, 로그인 확인, CSRF 검증)
 *
 * <p>필터는 등록한 순서대로 실행된다. 요청을 계속 진행하려면 {@code next.handle(request, response)} 를 호출하고,
 * 여기서 끝내려면 호출하지 않고 직접 응답을 보내거나 {@link HttpException} 을 던진다.</p>
 */
public interface HttpFilter {

    /**
     * 요청을 검사하거나 가공한 뒤 다음 단계로 넘긴다.
     *
     * @param request  요청
     * @param response 응답
     * @param next     다음 필터 또는 최종 핸들러
     * @throws Exception 처리 중 오류가 난 경우
     */
    void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception;
}
