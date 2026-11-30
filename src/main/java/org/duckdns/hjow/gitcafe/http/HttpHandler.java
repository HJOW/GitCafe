package org.duckdns.hjow.gitcafe.http;

/**
 * HTTP 요청 하나를 처리하는 핸들러.
 *
 * <p>화면이나 기능마다 이 인터페이스를 구현하고 {@link Router} 에 경로와 함께 등록한다.
 * 메소드가 하나뿐이므로 람다로 써도 된다.</p>
 *
 * <p>구현 시 주의사항</p>
 * <ul>
 *   <li>여러 요청이 동시에 같은 핸들러 객체를 호출하므로, 요청별 상태를 필드에 두지 않는다.</li>
 *   <li>응답은 {@link HttpResponse} 의 send 계열 메소드나 출력 스트림으로 보낸다.
 *       아무것도 보내지 않고 끝내면 본문이 없는 응답이 나간다.</li>
 *   <li>특정 상태 코드로 끝내려면 {@link HttpException} 을 던진다.</li>
 * </ul>
 */
public interface HttpHandler {

    /**
     * 요청을 처리하고 응답을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우. 상위 처리기가 오류 응답과 로그 기록을 맡는다.
     */
    void handle(HttpRequest request, HttpResponse response) throws Exception;
}
