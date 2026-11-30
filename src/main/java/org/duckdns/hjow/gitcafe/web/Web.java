package org.duckdns.hjow.gitcafe.web;

import java.io.IOException;

import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.http.UrlCodec;
import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
import org.duckdns.hjow.gitcafe.i18n.Msg;

/**
 * 화면 핸들러가 공통으로 쓰는 요청 관련 도우미 메소드 모음.
 *
 * <p>필터가 요청에 담아 둔 값(로그인 사용자, 세션, CSRF 토큰)을 꺼내고,
 * 폼 값 읽기, 안내 문구(플래시) 저장, 안전한 이동 주소 검사 같은 일을 한다.</p>
 *
 * <ul>
 *   <li>{@link #user(HttpRequest)}: 로그인 사용자 ({@link SessionFilter} 가 담는다)</li>
 *   <li>{@link #csrfToken(HttpRequest)}: 폼에 넣을 CSRF 토큰 ({@link CsrfFilter} 가 담는다)</li>
 * </ul>
 */
public final class Web {

    /** 로그인 사용자({@link User})를 담는 요청 속성 이름. */
    public static final String ATTR_USER = "gitcafe.user";

    /** 로그인 세션({@link Session})을 담는 요청 속성 이름. */
    public static final String ATTR_SESSION = "gitcafe.session";

    /** 이 요청에서 쓰는 CSRF 토큰(문자열)을 담는 요청 속성 이름. */
    public static final String ATTR_CSRF = "gitcafe.csrf";

    /** 이 요청의 화면 언어({@link Lang})를 담는 요청 속성 이름. {@link LanguageFilter} 가 담는다. */
    public static final String ATTR_LANG = "gitcafe.lang";

    /** 폼에서 CSRF 토큰을 보내는 숨은 입력칸의 이름. */
    public static final String CSRF_FIELD = "_csrf";

    /** 이동 주소로 받아들이는 최대 길이. */
    private static final int MAX_REDIRECT_LENGTH = 2000;

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Web() {
    }

    /**
     * 로그인한 사용자를 반환한다.
     *
     * @param request 요청
     * @return 로그인 사용자. 로그인하지 않았으면 null.
     */
    public static User user(HttpRequest request) {
        return (User) request.getAttribute(ATTR_USER);
    }

    /**
     * 로그인한 사용자를 반환한다. 로그인이 필요한 화면에서 쓴다.
     *
     * @param request 요청
     * @return 로그인 사용자
     * @throws HttpException 로그인하지 않은 경우 (403). 보통은 {@link LoginRequiredFilter} 가 먼저 막는다.
     */
    public static User requireUser(HttpRequest request) {
        User user = user(request);
        if (user == null) {
            throw HttpException.localized(HttpStatus.FORBIDDEN, "common.error.loginRequired");
        }
        return user;
    }

    /**
     * 마스터 관리자만 쓸 수 있는 기능에서 로그인 사용자를 확인한다.
     *
     * @param request 요청
     * @return 마스터 관리자인 로그인 사용자
     * @throws HttpException 로그인하지 않았거나 마스터 관리자가 아닌 경우 (403)
     */
    public static User requireMaster(HttpRequest request) {
        User user = requireUser(request);
        if (!user.isMaster()) {
            throw HttpException.localized(HttpStatus.FORBIDDEN, "common.error.masterOnly");
        }
        return user;
    }

    /**
     * 이 요청의 화면 언어를 반환한다.
     *
     * @param request 요청
     * @return 화면 언어. 필터를 거치지 않은 요청이면 기본 언어.
     */
    public static Lang lang(HttpRequest request) {
        Object lang = request.getAttribute(ATTR_LANG);
        return lang instanceof Lang ? (Lang) lang : Lang.DEFAULT;
    }

    /**
     * 화면 문구를 이 요청의 언어로 찾는다. 사용법: {@code Web.t(request, "board.notFound")}
     *
     * @param request 요청
     * @param key     문구 키
     * @param args    문구의 {0}, {1} ... 자리에 넣을 값
     * @return 문구 (HTML 이스케이프 전)
     */
    public static String t(HttpRequest request, String key, Object... args) {
        return Messages.get(lang(request), key, args);
    }

    /**
     * 안내 문구 객체를 이 요청의 언어로 바꾼다. 입력 검증 결과처럼 null 일 수 있는 값에 쓴다.
     *
     * @param request 요청
     * @param msg     안내 문구. null 일 수 있다.
     * @return 문구. msg 가 null 이면 null.
     */
    public static String t(HttpRequest request, Msg msg) {
        return Messages.get(lang(request), msg);
    }

    /**
     * 열거형 값(권한 종류, 역할, 로그 유형 등)의 화면 이름을 이 요청의 언어로 찾는다.
     * 문구 키는 "label.{열거형 이름}.{값 이름}" 이다. (예: label.PermType.READ)
     *
     * @param request 요청
     * @param value   열거형 값
     * @return 화면 이름
     */
    public static String label(HttpRequest request, Enum<?> value) {
        return t(request, "label." + value.getDeclaringClass().getSimpleName() + "." + value.name());
    }

    /**
     * 언어를 바꾼 뒤 다시 열 주소를 만든다. GET 요청이면 지금 주소, 그 밖(POST 결과 화면)이면
     * 같은 서버의 직전 화면(Referer) 주소, 그것도 없으면 처음 화면이다.
     *
     * @param request 요청
     * @return 이 서버 안의 주소 ("/" 로 시작)
     */
    public static String reloadUrl(HttpRequest request) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method)) {
            return currentLocation(request);
        }
        String referer = request.getHeader("Referer");
        String host = request.getHost();
        if (referer != null && host != null && !host.isEmpty()) {
            String prefix = "http://" + host;
            if (referer.startsWith(prefix + "/")) {
                String path = referer.substring(prefix.length());
                int hash = path.indexOf('#');
                if (hash >= 0) {
                    path = path.substring(0, hash);
                }
                if (isSafeLocalPath(path)) {
                    return path;
                }
            }
        }
        return "/";
    }

    /**
     * 로그인 세션을 반환한다.
     *
     * @param request 요청
     * @return 세션. 로그인하지 않았으면 null.
     */
    public static Session session(HttpRequest request) {
        return (Session) request.getAttribute(ATTR_SESSION);
    }

    /**
     * 폼에 넣을 CSRF 토큰을 반환한다.
     *
     * @param request 요청
     * @return CSRF 토큰. 필터를 거치지 않은 요청이면 빈 문자열.
     */
    public static String csrfToken(HttpRequest request) {
        Object token = request.getAttribute(ATTR_CSRF);
        return token == null ? "" : token.toString();
    }

    /**
     * 다음 화면에 한 번 보여줄 안내 문구를 저장한다. 로그인하지 않은 요청이면 아무 일도 하지 않는다.
     * POST 처리 후 다른 화면으로 이동(redirect)하기 직전에 호출한다.
     *
     * @param request 요청
     * @param error   오류 안내이면 true, 성공 안내이면 false
     * @param message 안내 문구
     */
    public static void flash(HttpRequest request, boolean error, String message) {
        Session session = session(request);
        if (session != null) {
            session.setFlash(new Session.Flash(error, message));
        }
    }

    /**
     * 폼 값을 읽는다. 값이 없으면 빈 문자열을 반환한다.
     *
     * @param request 요청
     * @param name    입력칸 이름
     * @return 입력 값. 없으면 빈 문자열.
     * @throws IOException 요청 본문을 읽지 못한 경우
     */
    public static String form(HttpRequest request, String name) throws IOException {
        String value = request.getFormParam(name);
        return value == null ? "" : value;
    }

    /**
     * 쿼리 값을 읽는다. 값이 없으면 빈 문자열을 반환한다.
     *
     * @param request 요청
     * @param name    파라미터 이름
     * @return 값. 없으면 빈 문자열.
     */
    public static String query(HttpRequest request, String name) {
        String value = request.getQueryParam(name);
        return value == null ? "" : value;
    }

    /**
     * 로그인 후 돌아갈 주소로 쓸 수 있는, 이 서버 안의 주소인지 확인한다.
     * 다른 사이트로 보내는 주소("//다른서버", 절대 URL)와 헤더에 쓸 수 없는 문자를 걸러낸다.
     *
     * @param location 확인할 주소
     * @return "/" 로 시작하는 이 서버 안의 주소이고 출력 가능한 ASCII 문자만 있으면 true
     */
    public static boolean isSafeLocalPath(String location) {
        if (location == null || location.isEmpty() || location.length() > MAX_REDIRECT_LENGTH
                || location.charAt(0) != '/' || location.startsWith("//")) {
            return false;
        }
        for (int i = 0; i < location.length(); i++) {
            char c = location.charAt(i);
            if (c <= 0x20 || c >= 0x7F || c == '\\') {
                return false;
            }
        }
        return true;
    }

    /**
     * 요청 주소를 로그인 후 돌아올 주소 형태(인코딩된 경로 + 쿼리)로 만든다.
     *
     * @param request 요청
     * @return 이 요청의 주소. 쿼리에 ASCII 가 아닌 문자가 있으면 쿼리는 뺀다.
     */
    public static String currentLocation(HttpRequest request) {
        String location = UrlCodec.encodePath(request.getPath());
        String query = request.getRawQuery();
        if (query != null && !query.isEmpty() && isSafeLocalPath("/?" + query)) {
            location += "?" + query;
        }
        return location;
    }

    /**
     * 이 서버의 기본 주소를 만든다. 실제 연결 방식과 요청의 Host 헤더를 쓴다.
     * clone 주소와 git 설정 안내 명령을 만드는 데 쓴다.
     *
     * @param request     요청
     * @param defaultPort Host 헤더가 없을 때 쓸 포트
     * @return http 또는 https 기본 주소 (끝에 / 없음)
     */
    public static String baseUrl(HttpRequest request, int defaultPort) {
        String host = request.getHost();
        if (host == null || host.isEmpty()) {
            host = "localhost:" + defaultPort;
        }
        return (request.isSecure() ? "https://" : "http://") + host;
    }
}
