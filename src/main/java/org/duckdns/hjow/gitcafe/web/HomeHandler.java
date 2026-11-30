package org.duckdns.hjow.gitcafe.web;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.web.view.PageRenderer;
import org.duckdns.hjow.gitcafe.web.view.Template;

/**
 * 첫 화면("/")을 보여주는 핸들러.
 *
 * <p>현재는 서버가 동작 중임을 알리는 임시 화면이다.
 * 단계 3 에서 초기설정 화면과 로그인 화면으로의 이동이, 단계 4 에서 로그인 직후 화면(공지사항 최상위 게시글)이 이 자리를 대신한다.</p>
 */
public final class HomeHandler implements HttpHandler {

    /** 첫 화면 템플릿 파일 이름. */
    private static final String HOME_TEMPLATE = "home.html";

    /** 초기설정 여부를 확인하는 데 쓰는 실행 환경. */
    private final GitCafeContext context;

    /** 공통 레이아웃 렌더러. */
    private final PageRenderer pageRenderer;

    /**
     * 핸들러를 만든다.
     *
     * @param context      GitCafe 실행 환경
     * @param pageRenderer 공통 레이아웃 렌더러
     */
    public HomeHandler(GitCafeContext context, PageRenderer pageRenderer) {
        this.context = context;
        this.pageRenderer = pageRenderer;
    }

    /**
     * 첫 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws IOException {
        Map<String, String> values = new HashMap<String, String>();
        values.put("setupStatus", context.getDatabase().isSchemaReady()
                ? "초기설정이 완료된 상태입니다."
                : "아직 초기설정 전입니다. 초기설정 화면은 다음 개발 단계에서 제공됩니다.");
        String content = Template.load(HOME_TEMPLATE).render(values);
        response.sendHtml(pageRenderer.render("시작", content));
    }
}
