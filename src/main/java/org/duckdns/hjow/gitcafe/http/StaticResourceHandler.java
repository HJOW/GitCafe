package org.duckdns.hjow.gitcafe.http;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ConcurrentHashMap;

import org.duckdns.hjow.gitcafe.util.IoUtil;

/**
 * 클래스패스에 들어 있는 정적 리소스(CSS, JS, 이미지)를 내려보내는 핸들러.
 *
 * <p>사용법: 나머지 전체를 받는 경로 변수와 함께 라우터에 등록한다.</p>
 * <pre>
 * router.get("/static/{path*}", new StaticResourceHandler("/org/duckdns/hjow/gitcafe/web/static/", "path"));
 * </pre>
 *
 * <p>보안을 위해 경로의 각 조각은 영문, 숫자, 점, 하이픈, 언더바만 허용하고(점으로 시작하는 조각은 거부),
 * {@link MimeTypes} 에 등록된 확장자의 파일만 내려보낸다. 조건에 맞지 않으면 404 로 응답한다.
 * 한 번 읽은 리소스는 메모리에 보관한다.</p>
 */
public final class StaticResourceHandler implements HttpHandler {

    /** 리소스 하나의 최대 크기(바이트). 넘으면 제공하지 않는다. */
    private static final int MAX_RESOURCE_BYTES = 5 * 1024 * 1024;

    /** 브라우저가 리소스를 캐시해도 되는 시간(초). */
    private static final int CACHE_SECONDS = 3600;

    /** 리소스가 들어 있는 클래스패스 위치. "/" 로 시작하고 "/" 로 끝난다. */
    private final String basePath;

    /** 리소스 경로가 담긴 경로 변수의 이름. */
    private final String pathVariable;

    /** 읽어 둔 리소스. (리소스 경로 → 내용) */
    private final ConcurrentHashMap<String, byte[]> cache = new ConcurrentHashMap<String, byte[]>();

    /**
     * 핸들러를 만든다.
     *
     * @param basePath     리소스가 들어 있는 클래스패스 위치. "/" 로 시작해야 한다.
     * @param pathVariable 라우터 패턴에서 리소스 경로를 받는 변수의 이름
     */
    public StaticResourceHandler(String basePath, String pathVariable) {
        if (basePath == null || !basePath.startsWith("/")) {
            throw new IllegalArgumentException("basePath 는 / 로 시작해야 합니다.");
        }
        this.basePath = basePath.endsWith("/") ? basePath : basePath + "/";
        this.pathVariable = pathVariable;
    }

    /**
     * 요청된 리소스를 찾아 내려보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws HttpException 리소스가 없거나 허용되지 않는 경로인 경우 (404)
     * @throws IOException   리소스를 읽거나 보내지 못한 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws IOException {
        String path = request.getPathVariable(pathVariable);
        String contentType = MimeTypes.forFileName(path);
        if (path == null || path.isEmpty() || contentType == null || !isSafePath(path)) {
            throw new HttpException(HttpStatus.NOT_FOUND, "파일을 찾을 수 없습니다.");
        }
        byte[] content = cache.get(path);
        if (content == null) {
            content = load(path);
            if (content == null) {
                throw new HttpException(HttpStatus.NOT_FOUND, "파일을 찾을 수 없습니다.");
            }
            cache.put(path, content);
        }
        response.setHeader("Cache-Control", "public, max-age=" + CACHE_SECONDS);
        response.send(contentType, content);
    }

    /**
     * 리소스 경로가 안전한지 확인한다.
     *
     * @param path 슬래시로 구분된 리소스 경로
     * @return 모든 조각이 허용된 문자로만 이루어져 있고 점으로 시작하지 않으면 true
     */
    private static boolean isSafePath(String path) {
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.startsWith(".") || !segment.matches("[A-Za-z0-9._\\-]+")) {
                return false;
            }
        }
        return true;
    }

    /**
     * 클래스패스에서 리소스를 읽는다.
     *
     * @param path 리소스 경로
     * @return 리소스 내용. 없거나 너무 크면 null.
     * @throws IOException 읽기에 실패한 경우
     */
    private byte[] load(String path) throws IOException {
        try (InputStream in = StaticResourceHandler.class.getResourceAsStream(basePath + path)) {
            if (in == null) {
                return null;
            }
            return IoUtil.readAll(in, MAX_RESOURCE_BYTES);
        }
    }
}
