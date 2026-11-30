package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.i18n.Lang;

/**
 * 요청마다 화면 언어를 정해 요청 속성({@link Web#ATTR_LANG})에 담는 필터. 모든 필터 가운데 가장 먼저 실행된다.
 *
 * <p>언어를 정하는 순서 (PROGRESS.md 2.13 절)</p>
 * <ol>
 *   <li>{@link #COOKIE_NAME} 쿠키. 화면의 스크립트가 localStorage 에 저장한 언어를 이 쿠키에 옮겨 둔다.</li>
 *   <li>Accept-Language 헤더(브라우저의 언어 설정). q 값이 큰 것부터 보고 처음 나오는 지원 언어를 쓴다.
 *       지원 언어가 하나도 없으면 영어.</li>
 *   <li>헤더도 없으면 기본 언어({@link Lang#DEFAULT}).</li>
 * </ol>
 *
 * <p>응답에는 Content-Language 헤더를 넣는다. 정적 리소스(/static/)는 언어와 상관없으므로 건너뛴다.</p>
 */
public final class LanguageFilter implements HttpFilter {

    /** 화면 언어를 담는 쿠키 이름. 화면의 스크립트가 쓰고 서버는 읽기만 한다. */
    public static final String COOKIE_NAME = "GCLANG";

    /** Accept-Language 헤더에서 살펴볼 최대 항목 수. */
    private static final int MAX_LANGUAGE_RANGES = 50;

    /**
     * 필터를 만든다.
     */
    public LanguageFilter() {
    }

    /**
     * 요청의 화면 언어를 정해 요청 속성에 담고 다음으로 넘긴다.
     *
     * @param request  요청
     * @param response 응답
     * @param next     다음 필터 또는 핸들러
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception {
        if (!request.getPath().startsWith("/static/")) {
            Lang lang = resolve(request.getCookie(COOKIE_NAME), request.getHeader("Accept-Language"));
            request.setAttribute(Web.ATTR_LANG, lang);
            response.setHeader("Content-Language", lang.getCode());
        }
        next.handle(request, response);
    }

    /**
     * 쿠키 값과 Accept-Language 헤더로 화면 언어를 정한다.
     *
     * @param cookie         언어 쿠키 값. 없으면 null.
     * @param acceptLanguage Accept-Language 헤더 값. 없으면 null.
     * @return 화면 언어
     */
    public static Lang resolve(String cookie, String acceptLanguage) {
        Lang fromCookie = Lang.fromCode(cookie);
        if (fromCookie != null) {
            return fromCookie;
        }
        if (acceptLanguage == null || acceptLanguage.trim().isEmpty()) {
            return Lang.DEFAULT;
        }
        Lang best = null;
        double bestQuality = 0;
        String[] ranges = acceptLanguage.split(",");
        for (int i = 0; i < ranges.length && i < MAX_LANGUAGE_RANGES; i++) {
            String[] parts = ranges[i].trim().split(";");
            String tag = parts[0].trim();
            int dash = tag.indexOf('-');
            Lang lang = Lang.fromCode(dash > 0 ? tag.substring(0, dash) : tag);
            if (lang == null) {
                continue;
            }
            double quality = qualityOf(parts);
            if (quality > bestQuality) {
                best = lang;
                bestQuality = quality;
            }
        }
        return best == null ? Lang.EN : best;
    }

    /**
     * Accept-Language 항목 하나의 q 값을 읽는다.
     *
     * @param parts 항목을 ; 로 나눈 조각들 (첫 조각은 언어 태그)
     * @return q 값 (0 ~ 1). 없으면 1, 잘못된 값이면 0.
     */
    private static double qualityOf(String[] parts) {
        for (int i = 1; i < parts.length; i++) {
            String param = parts[i].trim();
            if (param.startsWith("q=") || param.startsWith("Q=")) {
                try {
                    double q = Double.parseDouble(param.substring(2).trim());
                    return q >= 0 && q <= 1 ? q : 0;
                } catch (NumberFormatException e) {
                    return 0;
                }
            }
        }
        return 1;
    }
}
