package org.duckdns.hjow.gitcafe.web;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.web.view.PageRenderer;
import org.duckdns.hjow.gitcafe.web.view.Template;

/**
 * 공통 오류 화면(400, 403, 404, 500 등)을 만들어 보내는 클래스.
 *
 * <p>브라우저용 화면은 error.html 템플릿을 공통 레이아웃으로 감싸서 보낸다.
 * git 클라이언트가 쓰는 주소(/git/ 로 시작)에는 HTML 대신 한 줄짜리 텍스트로 응답한다.</p>
 *
 * <p>화면에는 상태 코드와 안내 메시지만 보여주고, 스택 트레이스 같은 내부 정보는 절대 넣지 않는다.</p>
 */
public final class ErrorPages {

    /** 오류 화면 템플릿 파일 이름. */
    private static final String ERROR_TEMPLATE = "error.html";

    /** git 클라이언트용 주소의 접두어. 이 주소에는 텍스트로 응답한다. */
    private static final String GIT_PATH_PREFIX = "/git/";

    /** 오류 화면을 레이아웃으로 감싸는 렌더러. */
    private final PageRenderer pageRenderer;

    /**
     * 오류 화면 생성기를 만든다.
     *
     * @param pageRenderer 공통 레이아웃 렌더러
     */
    public ErrorPages(PageRenderer pageRenderer) {
        this.pageRenderer = pageRenderer;
    }

    /**
     * 오류 응답을 보낸다. 이미 응답을 보내기 시작한 뒤에는 호출하면 안 된다.
     *
     * @param request  요청
     * @param response 응답
     * @param status   상태 코드
     * @param message  사용자에게 보여줄 안내 메시지. null 이면 상태 코드에 맞는 기본 메시지를 쓴다.
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    public void send(HttpRequest request, HttpResponse response, int status, String message) throws IOException {
        String text = message == null || message.isEmpty() ? defaultMessage(status) : message;
        if (request.getPath().startsWith(GIT_PATH_PREFIX)) {
            response.sendText(status, text);
            return;
        }
        Map<String, String> values = new HashMap<String, String>();
        values.put("status", String.valueOf(status));
        values.put("title", titleOf(status));
        values.put("message", text);
        String content = Template.load(ERROR_TEMPLATE).render(values);
        response.sendHtml(status, pageRenderer.render(titleOf(status), content));
    }

    /**
     * 상태 코드에 해당하는 한글 제목을 반환한다.
     *
     * @param status 상태 코드
     * @return 오류 화면의 제목
     */
    public static String titleOf(int status) {
        switch (status) {
            case HttpStatus.BAD_REQUEST: return "잘못된 요청";
            case HttpStatus.UNAUTHORIZED: return "인증 필요";
            case HttpStatus.FORBIDDEN: return "접근 권한 없음";
            case HttpStatus.NOT_FOUND: return "페이지 없음";
            case HttpStatus.METHOD_NOT_ALLOWED: return "허용되지 않는 요청 방식";
            case HttpStatus.PAYLOAD_TOO_LARGE: return "요청이 너무 큼";
            case HttpStatus.SERVICE_UNAVAILABLE: return "일시적으로 사용할 수 없음";
            default: return status >= 500 ? "서버 오류" : "요청 오류";
        }
    }

    /**
     * 상태 코드에 해당하는 기본 안내 메시지를 반환한다.
     *
     * @param status 상태 코드
     * @return 기본 안내 메시지
     */
    private static String defaultMessage(int status) {
        switch (status) {
            case HttpStatus.FORBIDDEN: return "이 페이지에 접근할 권한이 없습니다.";
            case HttpStatus.NOT_FOUND: return "페이지를 찾을 수 없습니다.";
            default: return status >= 500
                    ? "요청을 처리하는 중 오류가 발생했습니다. 문제가 계속되면 관리자에게 알려 주세요."
                    : "요청을 처리할 수 없습니다.";
        }
    }
}
