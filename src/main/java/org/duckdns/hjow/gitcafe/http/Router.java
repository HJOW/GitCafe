package org.duckdns.hjow.gitcafe.http;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 요청의 메소드와 경로를 보고 알맞은 핸들러를 골라 호출하는 라우터.
 *
 * <p>경로 패턴 규칙</p>
 * <ul>
 *   <li>고정 조각: {@code /login}, {@code /admin/users}</li>
 *   <li>변수 조각: {@code /repo/{id}} → "/repo/abcd" 에서 id = "abcd". 조각 하나 전체가 변수여야 한다.</li>
 *   <li>나머지 전체: 마지막 조각을 <code>{이름*}</code> 로 쓰면 그 뒤의 경로 전체(슬래시 포함, 비어 있을 수 있음)를 받는다.
 *       예: <code>/repo/{id}/tree/{path*}</code> → "/repo/abcd/tree/src/main" 에서 path = "src/main"</li>
 * </ul>
 *
 * <p>여러 패턴이 맞으면 고정 조각이 가장 많은 패턴을 고른다. (예: "/repo/new" 는 "/repo/{id}" 보다 우선)
 * 변수 값은 {@link HttpRequest#getPathVariable(String)} 로 읽는다.</p>
 *
 * <p>맞는 경로가 없으면 404, 경로는 맞는데 메소드가 다르면 405 의 {@link HttpException} 을 던진다.
 * HEAD 요청은 GET 으로 등록된 핸들러가 처리한다. (본문은 서버가 알아서 뺀다.)</p>
 *
 * <p>사용법: 기동할 때 {@link #get(String, HttpHandler)}, {@link #post(String, HttpHandler)} 로 모두 등록한 뒤 서버에 넘긴다.
 * 요청을 받기 시작한 뒤에는 등록하지 않는다.</p>
 */
public final class Router implements HttpHandler {

    /** 등록된 경로 목록. */
    private final List<Route> routes = new ArrayList<Route>();

    /**
     * 빈 라우터를 만든다.
     */
    public Router() {
    }

    /**
     * GET 요청을 처리할 핸들러를 등록한다. HEAD 요청도 이 핸들러가 처리한다.
     *
     * @param pattern 경로 패턴
     * @param handler 핸들러
     * @return 이어서 등록할 수 있도록 이 라우터 자신
     */
    public Router get(String pattern, HttpHandler handler) {
        return add("GET", pattern, handler);
    }

    /**
     * POST 요청을 처리할 핸들러를 등록한다.
     *
     * @param pattern 경로 패턴
     * @param handler 핸들러
     * @return 이어서 등록할 수 있도록 이 라우터 자신
     */
    public Router post(String pattern, HttpHandler handler) {
        return add("POST", pattern, handler);
    }

    /**
     * 지정한 메소드의 요청을 처리할 핸들러를 등록한다.
     *
     * @param method  요청 메소드 (대문자)
     * @param pattern 경로 패턴. "/" 로 시작해야 한다.
     * @param handler 핸들러
     * @return 이어서 등록할 수 있도록 이 라우터 자신
     * @throws IllegalArgumentException 패턴 형식이 잘못된 경우
     */
    public Router add(String method, String pattern, HttpHandler handler) {
        if (method == null || pattern == null || handler == null) {
            throw new IllegalArgumentException("method, pattern, handler 는 null 일 수 없습니다.");
        }
        routes.add(new Route(method, pattern, handler));
        return this;
    }

    /**
     * 요청에 맞는 핸들러를 찾아 호출한다.
     *
     * @param request  요청
     * @param response 응답
     * @throws HttpException 맞는 경로가 없거나(404) 메소드가 맞지 않는 경우(405)
     * @throws Exception     핸들러에서 오류가 난 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws Exception {
        String method = request.getMethod().equals("HEAD") ? "GET" : request.getMethod();
        List<String> segments = request.getPathSegments();
        Route best = null;
        Map<String, String> bestVariables = null;
        Set<String> allowed = null;
        for (Route route : routes) {
            Map<String, String> variables = route.match(segments);
            if (variables == null) {
                continue;
            }
            if (!route.method.equals(method)) {
                if (allowed == null) {
                    allowed = new LinkedHashSet<String>();
                }
                allowed.add(route.method);
                continue;
            }
            if (best == null || route.literalCount > best.literalCount) {
                best = route;
                bestVariables = variables;
            }
        }
        if (best == null) {
            if (allowed != null) {
                StringBuilder allow = new StringBuilder();
                for (String name : allowed) {
                    if (allow.length() > 0) {
                        allow.append(", ");
                    }
                    allow.append(name);
                }
                throw HttpException.localized(HttpStatus.METHOD_NOT_ALLOWED, "common.error.methodNotAllowed")
                        .header("Allow", allow.toString());
            }
            throw HttpException.localized(HttpStatus.NOT_FOUND, "common.error.pageNotFound");
        }
        request.setPathVariables(bestVariables);
        best.handler.handle(request, response);
    }

    /**
     * 등록된 경로 하나. 메소드, 해석된 패턴, 핸들러를 가진다.
     */
    private static final class Route {

        /** 요청 메소드. */
        private final String method;

        /** 패턴의 조각들. 변수 조각은 변수 이름이 들어 있다. (나머지 전체 변수는 제외) */
        private final String[] segments;

        /** 각 조각이 변수인지 여부. */
        private final boolean[] variable;

        /** 나머지 전체를 받는 변수의 이름. 없으면 null. */
        private final String restName;

        /** 고정 조각의 개수. 여러 패턴이 맞을 때 우선순위를 정하는 데 쓴다. */
        private final int literalCount;

        /** 이 경로의 핸들러. */
        private final HttpHandler handler;

        /**
         * 패턴 문자열을 해석해 경로를 만든다.
         *
         * @param method  요청 메소드
         * @param pattern 경로 패턴
         * @param handler 핸들러
         * @throws IllegalArgumentException 패턴 형식이 잘못된 경우
         */
        Route(String method, String pattern, HttpHandler handler) {
            if (!pattern.startsWith("/")) {
                throw new IllegalArgumentException("경로 패턴은 / 로 시작해야 합니다: " + pattern);
            }
            List<String> names = new ArrayList<String>();
            List<Boolean> flags = new ArrayList<Boolean>();
            String rest = null;
            int literals = 0;
            String[] parts = pattern.split("/");
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i];
                if (part.isEmpty()) {
                    continue;
                }
                if (rest != null) {
                    throw new IllegalArgumentException("{이름*} 은 패턴의 마지막에만 쓸 수 있습니다: " + pattern);
                }
                if (part.startsWith("{") && part.endsWith("}")) {
                    String name = part.substring(1, part.length() - 1);
                    if (name.endsWith("*")) {
                        rest = name.substring(0, name.length() - 1);
                        if (rest.isEmpty()) {
                            throw new IllegalArgumentException("변수 이름이 비어 있습니다: " + pattern);
                        }
                    } else {
                        if (name.isEmpty()) {
                            throw new IllegalArgumentException("변수 이름이 비어 있습니다: " + pattern);
                        }
                        names.add(name);
                        flags.add(Boolean.TRUE);
                    }
                } else {
                    if (part.indexOf('{') >= 0 || part.indexOf('}') >= 0) {
                        throw new IllegalArgumentException("변수는 조각 하나 전체여야 합니다: " + pattern);
                    }
                    names.add(part);
                    flags.add(Boolean.FALSE);
                    literals++;
                }
            }
            this.method = method;
            this.segments = names.toArray(new String[0]);
            this.variable = new boolean[flags.size()];
            for (int i = 0; i < variable.length; i++) {
                this.variable[i] = flags.get(i).booleanValue();
            }
            this.restName = rest;
            this.literalCount = literals;
            this.handler = handler;
        }

        /**
         * 요청 경로가 이 패턴에 맞는지 확인하고, 맞으면 변수 값을 뽑아낸다.
         *
         * @param pathSegments 요청 경로의 조각 목록
         * @return 변수 이름 → 값. 패턴에 맞지 않으면 null.
         */
        Map<String, String> match(List<String> pathSegments) {
            int fixed = segments.length;
            if (restName == null ? pathSegments.size() != fixed : pathSegments.size() < fixed) {
                return null;
            }
            Map<String, String> variables = new HashMap<String, String>();
            for (int i = 0; i < fixed; i++) {
                String actual = pathSegments.get(i);
                if (variable[i]) {
                    variables.put(segments[i], actual);
                } else if (!segments[i].equals(actual)) {
                    return null;
                }
            }
            if (restName != null) {
                StringBuilder rest = new StringBuilder();
                for (int i = fixed; i < pathSegments.size(); i++) {
                    if (rest.length() > 0) {
                        rest.append('/');
                    }
                    rest.append(pathSegments.get(i));
                }
                variables.put(restName, rest.toString());
            }
            return variables;
        }
    }
}
