package org.duckdns.hjow.gitcafe.web;

import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.http.ClientAbortException;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.log.DbLogger;

/**
 * 모든 요청이 가장 먼저 거치는 최상위 핸들러. 공통 보안 헤더, 필터 실행, 오류 처리를 맡는다.
 *
 * <p>처리 순서</p>
 * <ol>
 *   <li>공통 응답 헤더를 지정한다. (캐시 금지, MIME 추측 금지, 프레임 삽입 금지 등)</li>
 *   <li>등록된 필터를 순서대로 실행한 뒤 최종 핸들러(라우터)를 호출한다.</li>
 *   <li>{@link HttpException} 이 올라오면 해당 상태 코드의 오류 화면을 보낸다. 500 이상(503 제외)이면 오류로도 기록한다.</li>
 *   <li>그 밖의 예외가 올라오면 파일 로그와 DB 로그(유형 ERROR)에 기록하고 500 오류 화면을 보낸다.</li>
 * </ol>
 *
 * <p>클라이언트가 연결을 끊어서 생긴 예외는 오류로 기록하지 않고 그대로 위로 넘겨 연결을 닫게 한다.</p>
 */
public final class WebDispatcher implements HttpHandler {

    /** 로그인한 사용자의 ID 를 요청에 담아 둘 때 쓰는 속성 이름. 오류 로그에 사용자 ID 를 남기는 데 쓴다. */
    public static final String ATTR_USER_ID = "gitcafe.userId";

    /**
     * 모든 응답에 넣는 Content-Security-Policy 값.
     * 스크립트와 폼 전송은 GitCafe 자신에게만 허용한다. 스타일과 글꼴은 GitCafe 자신과 Google Fonts CDN
     * (글꼴 CSS: fonts.googleapis.com, 글꼴 파일: fonts.gstatic.com)만 허용한다. (PROGRESS.md 2.18 절)
     * 이미지는 README 의 외부 이미지를 위해 http/https 를 허용한다.
     */
    static final String CONTENT_SECURITY_POLICY = "default-src 'self'; script-src 'self';"
            + " style-src 'self' https://fonts.googleapis.com; font-src 'self' https://fonts.gstatic.com;"
            + " img-src 'self' data: http: https:; object-src 'none'; base-uri 'none'; form-action 'self';"
            + " frame-ancestors 'none'";

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(WebDispatcher.class.getName());

    /** 필터들을 거쳐 최종 핸들러에 이르는 처리 사슬의 시작점. */
    private final HttpHandler chain;

    /** 오류 화면 생성기. */
    private final ErrorPages errorPages;

    /** 오류를 DB 에 기록하는 로거. */
    private final DbLogger dbLogger;

    /**
     * 최상위 핸들러를 만든다.
     *
     * @param filters    순서대로 실행할 필터 목록. 비어 있어도 된다.
     * @param target     필터를 모두 통과한 요청을 처리할 최종 핸들러 (보통 라우터)
     * @param errorPages 오류 화면 생성기
     * @param dbLogger   오류를 DB 에 기록하는 로거
     */
    public WebDispatcher(List<HttpFilter> filters, HttpHandler target, ErrorPages errorPages, DbLogger dbLogger) {
        HttpHandler current = target;
        for (int i = filters.size() - 1; i >= 0; i--) {
            final HttpFilter filter = filters.get(i);
            final HttpHandler next = current;
            current = (request, response) -> filter.filter(request, response, next);
        }
        this.chain = current;
        this.errorPages = errorPages;
        this.dbLogger = dbLogger;
    }

    /**
     * 요청을 처리한다. 필터와 핸들러에서 올라온 예외를 오류 응답으로 바꾼다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 클라이언트 연결이 끊겼거나, 오류 응답조차 보내지 못한 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws Exception {
        applyDefaultHeaders(response);
        try {
            chain.handle(request, response);
        } catch (HttpException e) {
            if (response.isCommitted()) {
                // 이미 일부를 보냈으므로 오류 화면으로 바꿀 수 없다. 응답을 중단해 연결을 닫게 한다.
                LOG.log(Level.WARNING, "응답을 보내는 도중 오류가 발생해 연결을 닫습니다: " + request, e);
                response.abort();
                return;
            }
            for (String name : e.getHeaders().names()) {
                response.setHeader(name, e.getHeaders().getFirst(name));
            }
            // 503 은 초기설정 전처럼 의도적으로 내보내는 응답이므로 오류로 기록하지 않는다.
            if (e.getStatus() >= HttpStatus.INTERNAL_SERVER_ERROR && e.getStatus() != HttpStatus.SERVICE_UNAVAILABLE) {
                logError(request, e);
            }
            errorPages.send(request, response, e);
        } catch (Exception e) {
            if (ClientAbortException.isCausedBy(e)) {
                throw e;
            }
            logError(request, e);
            if (response.isCommitted()) {
                // 이미 일부를 보냈으므로 오류 화면으로 바꿀 수 없다. 응답을 중단해 연결을 닫게 한다.
                response.abort();
                return;
            }
            response.closeAfterResponse();
            errorPages.send(request, response, HttpStatus.INTERNAL_SERVER_ERROR, null);
        }
    }

    /**
     * 모든 응답에 공통으로 넣는 헤더를 지정한다. 핸들러가 같은 헤더를 다시 지정하면 그 값이 쓰인다.
     *
     * @param response 응답
     */
    private static void applyDefaultHeaders(HttpResponse response) {
        // 로그인 상태에 따라 내용이 달라지는 화면이 브라우저나 중간 서버에 저장되지 않게 한다.
        response.setHeader("Cache-Control", "no-store");
        // 브라우저가 내용을 보고 형식을 추측하지 못하게 한다.
        response.setHeader("X-Content-Type-Options", "nosniff");
        // 다른 사이트가 GitCafe 화면을 프레임 안에 넣지 못하게 한다. (클릭 가로채기 방지)
        response.setHeader("X-Frame-Options", "DENY");
        // 다른 사이트로 이동할 때 GitCafe 의 주소가 넘어가지 않게 한다.
        response.setHeader("Referrer-Policy", "same-origin");
        // 스크립트와 스타일은 GitCafe 의 정적 파일만 쓰게 한다. 저장소 README 등에 섞여 들어온 코드가 실행되지 않게 하는
        // 이중 방어이다. 그래서 화면 HTML 에 인라인 스크립트(onclick 등)와 style 속성을 쓰면 안 된다.
        response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
    }

    /**
     * 처리 중 발생한 오류를 파일 로그와 DB 로그에 기록한다.
     *
     * @param request 오류가 난 요청
     * @param error   발생한 예외
     */
    private void logError(HttpRequest request, Exception error) {
        String summary = "요청 처리 중 오류: " + request;
        LOG.log(Level.SEVERE, summary, error);
        Object userId = request.getAttribute(ATTR_USER_ID);
        dbLogger.error(userId == null ? null : userId.toString(), request.getRemoteAddress(), summary, error);
    }
}
