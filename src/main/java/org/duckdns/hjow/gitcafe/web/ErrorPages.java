package org.duckdns.hjow.gitcafe.web;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
import org.duckdns.hjow.gitcafe.web.view.PageRenderer;
import org.duckdns.hjow.gitcafe.web.view.Template;

/**
 * 공통 오류 화면(400, 403, 404, 500 등)을 만들어 보내는 클래스.
 *
 * <p>브라우저용 화면은 error.html 템플릿을 공통 레이아웃으로 감싸서 보낸다.
 * git 클라이언트가 쓰는 주소(/git/ 로 시작)에는 HTML 대신 한 줄짜리 텍스트로 응답한다.
 * 제목과 안내 문구는 요청의 화면 언어({@link Web#lang(HttpRequest)})로 보여준다.</p>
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
     * 예외에 담긴 상태 코드와 문구로 오류 응답을 보낸다. 문구 키가 있으면 요청의 화면 언어로 바꾼다.
     *
     * @param request  요청
     * @param response 응답
     * @param e        응답할 상태 코드와 문구를 담은 예외
     * @throws IOException 응답을 보내지 못한 경우
     */
    public void send(HttpRequest request, HttpResponse response, HttpException e) throws IOException {
        String message = e.getMessageKey() == null ? e.getMessage()
                : Messages.get(Web.lang(request), e.getMessageKey(), e.getMessageArgs());
        send(request, response, e.getStatus(), message);
    }

    /**
     * 오류 응답을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param status   HTTP 상태 코드
     * @param message  사용자에게 보여줄 안내 문구 (이미 화면 언어로 바꾼 것). null 이면 상태 코드별 기본 문구.
     * @throws IOException 응답을 보내지 못한 경우
     */
    public void send(HttpRequest request, HttpResponse response, int status, String message) throws IOException {
        Lang lang = Web.lang(request);
        String text = message == null || message.isEmpty() ? defaultMessage(lang, status) : message;
        if (request.getPath().startsWith(GIT_PATH_PREFIX)) {
            response.sendText(status, text);
            return;
        }
        String title = titleOf(lang, status);
        Map<String, String> values = new HashMap<String, String>();
        values.put("status", String.valueOf(status));
        values.put("title", title);
        values.put("message", text);
        String content = Template.load(ERROR_TEMPLATE).render(values, lang);
        response.sendHtml(status, pageRenderer.render(lang, Web.theme(request), title, "", content, Web.reloadUrl(request)));
    }

    /**
     * 상태 코드에 맞는 오류 화면 제목을 반환한다.
     *
     * @param lang   화면 언어
     * @param status HTTP 상태 코드
     * @return 제목
     */
    public static String titleOf(Lang lang, int status) {
        switch (status) {
            case HttpStatus.BAD_REQUEST:
            case HttpStatus.UNAUTHORIZED:
            case HttpStatus.FORBIDDEN:
            case HttpStatus.NOT_FOUND:
            case HttpStatus.METHOD_NOT_ALLOWED:
            case HttpStatus.PAYLOAD_TOO_LARGE:
            case HttpStatus.SERVICE_UNAVAILABLE:
                return Messages.get(lang, "common.error.title." + status);
            default:
                return Messages.get(lang, status >= 500 ? "common.error.title.server" : "common.error.title.client");
        }
    }

    /**
     * 안내 문구가 없을 때 쓸 상태 코드별 기본 문구를 반환한다.
     *
     * @param lang   화면 언어
     * @param status HTTP 상태 코드
     * @return 기본 안내 문구
     */
    private static String defaultMessage(Lang lang, int status) {
        switch (status) {
            case HttpStatus.FORBIDDEN:
                return Messages.get(lang, "common.error.default.403");
            case HttpStatus.NOT_FOUND:
                return Messages.get(lang, "common.error.default.404");
            default:
                return Messages.get(lang, status >= 500 ? "common.error.default.server" : "common.error.default.client");
        }
    }
}
