package org.duckdns.hjow.gitcafe.web.admin;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 관리 화면 핸들러들이 함께 쓰는 도우미 메소드 모음. (관리 화면 틀, 마스터 확인, ADMIN 로그, 번호 읽기)
 *
 * <p>관리 주소(/admin/...)는 {@link org.duckdns.hjow.gitcafe.web.AdminFilter} 가 마스터 관리자만 통과시키지만,
 * 핸들러에서도 {@link #requireMaster(HttpRequest)} 로 한 번 더 확인한다.</p>
 */
final class AdminPages {

    /** 관리 화면 틀 템플릿. */
    private static final String TEMPLATE = "admin.html";

    /** 주소의 번호 조각으로 받아들이는 형식. (0 으로 시작하지 않는 18자리 이하 숫자) */
    private static final String NUMBER_PATTERN = "[1-9][0-9]{0,17}";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private AdminPages() {
    }

    /**
     * 로그인 사용자가 마스터 관리자인지 확인한다.
     *
     * @param request 요청
     * @return 마스터 관리자
     * @throws HttpException 마스터 관리자가 아닌 경우 (403)
     */
    static User requireMaster(HttpRequest request) {
        return Web.requireMaster(request);
    }

    /**
     * 관리 화면 틀(제목, 옆 메뉴)에 본문을 넣어 보낸다.
     *
     * @param layout     공통 화면 틀
     * @param request    요청
     * @param response   응답
     * @param activePath 옆 메뉴에서 선택해 보여줄 주소 (예: /admin/users)
     * @param title      화면 제목 (브라우저 탭과 제목 옆에 표시). 화면 언어로 바꾼 문구를 넘긴다. (이스케이프 전)
     * @param alertHtml  안내 상자 HTML. 없으면 빈 문자열.
     * @param bodyHtml   본문 HTML
     * @throws Exception 처리 중 오류가 난 경우
     */
    static void render(Layout layout, HttpRequest request, HttpResponse response, String activePath, String title,
            String alertHtml, String bodyHtml) throws Exception {
        StringBuilder menu = new StringBuilder(512);
        for (String[] item : Layout.adminMenu()) {
            menu.append("<a href=\"").append(item[0]).append('"')
                    .append(item[0].equals(activePath) ? " class=\"gc-active\" aria-current=\"page\"" : "")
                    .append('>').append(Html.escape(Web.t(request, item[1]))).append("</a>");
        }
        String content = Template.load(TEMPLATE).render(Values.of(
                "section", title,
                "menu", menu.toString(),
                "alert", alertHtml == null ? "" : alertHtml,
                "body", bodyHtml), Web.lang(request));
        response.sendHtml(layout.page(request, Web.t(request, "admin.pageTitle", title), content));
    }

    /**
     * 관리 작업을 ADMIN 로그로 남긴다.
     *
     * @param context GitCafe 실행 환경
     * @param request 요청
     * @param message 로그 문구 (비밀번호, 토큰 값은 넣지 않는다)
     */
    static void log(GitCafeContext context, HttpRequest request, String message) {
        context.getDbLogger().info(LogType.ADMIN, Web.requireUser(request).getUserId(), request.getRemoteAddress(), message);
    }

    /**
     * 주소의 번호 조각을 읽는다.
     *
     * @param text     번호 조각
     * @param notFound 형식이 틀렸을 때 보여줄 안내 문구의 키
     * @return 번호
     * @throws HttpException 형식이 틀린 경우 (404)
     */
    static long parseNumber(String text, String notFound) {
        if (text == null || !text.matches(NUMBER_PATTERN)) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, notFound);
        }
        return Long.parseLong(text);
    }

    /**
     * 화면 문구를 이 요청의 언어로 찾아 HTML 이스케이프한다. StringBuilder 로 HTML 을 만들 때 쓴다.
     *
     * @param request 요청
     * @param key     문구 키 (예: "admin.users.title")
     * @param args    문구의 {0}, {1} ... 자리에 넣을 값 (글자로 넣은 뒤 문구 전체와 함께 이스케이프된다)
     * @return 이스케이프된 문구
     */
    static String t(HttpRequest request, String key, Object... args) {
        return Html.escape(Web.t(request, key, args));
    }

    /**
     * 화면 문구를 이 요청의 언어로 찾아 이스케이프한 뒤, {0}, {1} ... 자리에 HTML 조각을 그대로 넣는다.
     * 문구 중간에 &lt;strong&gt;, &lt;code&gt; 같은 태그로 감싼 값을 넣을 때 쓴다.
     *
     * @param request  요청
     * @param key      문구 키
     * @param htmlArgs 자리에 넣을 HTML 조각 (이미 이스케이프한 것)
     * @return 완성된 HTML
     */
    static String html(HttpRequest request, String key, String... htmlArgs) {
        String pattern = Html.escape(Web.t(request, key));
        StringBuilder sb = new StringBuilder(pattern.length() + 64);
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '{' && i + 2 < pattern.length() && pattern.charAt(i + 2) == '}') {
                int index = pattern.charAt(i + 1) - '0';
                if (index >= 0 && index < htmlArgs.length) {
                    sb.append(htmlArgs[index]);
                    i += 3;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /**
     * "마스터", "잠김" 같은 표시용 작은 꼬리표 HTML 을 만든다.
     *
     * @param text  꼬리표 글자. 화면 언어로 바꾼 문구를 넘긴다. (자동 이스케이프)
     * @param style 꼬리표 종류 (ok, warn, danger, muted 중 하나)
     * @return 꼬리표 HTML
     */
    static String badge(String text, String style) {
        return "<span class=\"gc-badge gc-badge-" + style + "\">" + Html.escape(text) + "</span>";
    }
}
