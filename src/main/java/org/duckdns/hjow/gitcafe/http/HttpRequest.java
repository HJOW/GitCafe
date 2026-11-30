package org.duckdns.hjow.gitcafe.http;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * HTTP 요청 하나를 나타내는 클래스. {@link HttpRequestParser} 가 만들어 핸들러에 넘긴다.
 *
 * <p>주요 사용법</p>
 * <ul>
 *   <li>경로: {@link #getPath()} (퍼센트 인코딩이 풀린 상태), 경로 변수: {@link #getPathVariable(String)}</li>
 *   <li>쿼리 값: {@link #getQueryParam(String)}, 폼 값: {@link #getFormParam(String)}</li>
 *   <li>쿠키: {@link #getCookie(String)}, 헤더: {@link #getHeader(String)}</li>
 *   <li>본문을 스트림으로 직접 읽기(git 등): {@link #getBodyStream()}</li>
 *   <li>필터가 핸들러에 값을 넘길 때(로그인 사용자 등): {@link #setAttribute(String, Object)}</li>
 * </ul>
 *
 * <p>이 객체는 요청 하나를 처리하는 스레드 안에서만 쓴다.</p>
 */
public final class HttpRequest {

    /** URL 인코딩된 폼 본문의 최대 크기(바이트). 넘으면 413 으로 거부한다. */
    public static final int MAX_FORM_BYTES = 2 * 1024 * 1024;

    /**
     * 클라이언트가 본문을 보내기 전에 허락(100 Continue)을 기다릴 때, 그 중간 응답을 보내는 동작.
     * 연결 처리기가 구현해서 넘겨준다.
     */
    interface ContinueAction {

        /**
         * 100 Continue 중간 응답을 클라이언트로 보낸다.
         *
         * @throws IOException 보내지 못한 경우
         */
        void send() throws IOException;
    }

    /** 요청 메소드. (GET, POST 등 대문자) */
    private final String method;

    /** 퍼센트 인코딩을 푼 요청 경로. 항상 "/" 로 시작한다. */
    private final String path;

    /** 경로를 "/" 로 나눈 조각들. (인코딩을 푼 상태) */
    private final List<String> pathSegments;

    /** 인코딩이 풀리지 않은 쿼리 문자열. 없으면 null. */
    private final String rawQuery;

    /** HTTP 버전 문자열. (HTTP/1.1 또는 HTTP/1.0) */
    private final String protocol;

    /** 요청 헤더. */
    private final HttpHeaders headers;

    /** 접속자 IP 주소. */
    private final String remoteAddress;

    /** 서버 소켓에 연결할 때 TLS 핸드셰이크가 끝났으면 true. */
    private final boolean secure;

    /** 전송 형식(길이 고정 또는 chunked)만 풀린 본문 스트림. 압축은 풀리지 않은 상태이다. */
    private final InputStream rawBody;

    /** 본문 길이. 본문이 없으면 0, chunked 라서 모르면 -1. */
    private final long contentLength;

    /** 응답 후에도 연결을 유지해 달라는 요청이면 true. */
    private final boolean keepAlive;

    /** 클라이언트가 Expect: 100-continue 를 보냈으면 true. */
    private final boolean expectContinue;

    /** 100 Continue 를 보내는 동작. 필요 없으면 null. */
    private ContinueAction continueAction;

    /** 본문 읽기를 시작해서 100 Continue 처리가 끝났으면 true. */
    private boolean continueHandled;

    /** 핸들러에 제공하는 본문 스트림. (gzip 압축까지 풀린 상태) 처음 요청될 때 만든다. */
    private InputStream bodyStream;

    /** 쿼리 파라미터. 처음 요청될 때 만든다. */
    private Map<String, List<String>> queryParams;

    /** 폼 파라미터. 처음 요청될 때 본문을 읽어 만든다. */
    private Map<String, List<String>> formParams;

    /** 요청 쿠키. 처음 요청될 때 만든다. */
    private Map<String, String> cookies;

    /** 라우터가 경로 패턴에서 뽑아낸 변수. */
    private Map<String, String> pathVariables = Collections.emptyMap();

    /** 필터와 핸들러가 주고받는 임의의 값. */
    private final Map<String, Object> attributes = new HashMap<String, Object>();

    /**
     * 파싱된 값들로 요청 객체를 만든다. {@link HttpRequestParser} 만 호출한다.
     *
     * @param method         요청 메소드
     * @param path           인코딩을 푼 경로
     * @param pathSegments   경로 조각 목록
     * @param rawQuery       인코딩이 풀리지 않은 쿼리 문자열. 없으면 null.
     * @param protocol       HTTP 버전 문자열
     * @param headers        요청 헤더
     * @param remoteAddress  접속자 IP 주소
     * @param rawBody        전송 형식만 풀린 본문 스트림
     * @param contentLength  본문 길이. 없으면 0, 모르면 -1.
     * @param keepAlive      연결 유지 요청 여부
     * @param expectContinue Expect: 100-continue 여부
     * @param secure         TLS 연결 여부
     */
    HttpRequest(String method, String path, List<String> pathSegments, String rawQuery, String protocol,
            HttpHeaders headers, String remoteAddress, InputStream rawBody, long contentLength,
            boolean keepAlive, boolean expectContinue, boolean secure) {
        this.method = method;
        this.path = path;
        this.pathSegments = Collections.unmodifiableList(pathSegments);
        this.rawQuery = rawQuery;
        this.protocol = protocol;
        this.headers = headers;
        this.remoteAddress = remoteAddress;
        this.rawBody = rawBody;
        this.contentLength = contentLength;
        this.keepAlive = keepAlive;
        this.expectContinue = expectContinue;
        this.secure = secure;
    }

    /**
     * 요청이 TLS 소켓으로 도착했는지 반환한다. 클라이언트가 보낸 프록시 헤더는 사용하지 않는다.
     *
     * @return TLS 연결이면 true
     */
    public boolean isSecure() {
        return secure;
    }

    /**
     * 요청 메소드를 반환한다.
     *
     * @return GET, POST 등 대문자 메소드 이름
     */
    public String getMethod() {
        return method;
    }

    /**
     * 요청 경로를 반환한다. 퍼센트 인코딩이 풀려 있고, 빈 조각(//)은 제거되어 있으며, ".." 조각은 들어 있지 않다.
     *
     * @return "/" 로 시작하는 경로 (쿼리 문자열 제외)
     */
    public String getPath() {
        return path;
    }

    /**
     * 경로를 "/" 로 나눈 조각 목록을 반환한다.
     *
     * @return 경로 조각 목록(수정 불가). 루트 경로이면 빈 목록.
     */
    public List<String> getPathSegments() {
        return pathSegments;
    }

    /**
     * 인코딩이 풀리지 않은 쿼리 문자열을 반환한다.
     *
     * @return "?" 뒤의 문자열. 없으면 null.
     */
    public String getRawQuery() {
        return rawQuery;
    }

    /**
     * HTTP 버전 문자열을 반환한다.
     *
     * @return HTTP/1.1 또는 HTTP/1.0
     */
    public String getProtocol() {
        return protocol;
    }

    /**
     * 요청 헤더 전체를 반환한다.
     *
     * @return 요청 헤더
     */
    public HttpHeaders getHeaders() {
        return headers;
    }

    /**
     * 요청 헤더의 첫 번째 값을 반환한다.
     *
     * @param name 헤더 이름 (대소문자 구분 없음)
     * @return 헤더 값. 없으면 null.
     */
    public String getHeader(String name) {
        return headers.getFirst(name);
    }

    /**
     * Host 헤더 값을 반환한다. 파서가 형식을 검증한 값이므로 clone 주소 등을 만드는 데 써도 된다.
     *
     * @return "호스트" 또는 "호스트:포트". HTTP/1.0 요청에서 헤더가 없으면 null.
     */
    public String getHost() {
        return headers.getFirst("Host");
    }

    /**
     * 접속자 IP 주소를 반환한다. 소켓의 상대 주소이며, 프록시 헤더(X-Forwarded-For)는 신뢰하지 않는다.
     *
     * @return IP 주소 문자열
     */
    public String getRemoteAddress() {
        return remoteAddress;
    }

    /**
     * Content-Type 헤더 값을 반환한다.
     *
     * @return Content-Type 값. 없으면 null.
     */
    public String getContentType() {
        return headers.getFirst("Content-Type");
    }

    /**
     * 요청 본문의 길이를 반환한다. (압축된 본문이면 압축된 상태의 길이)
     *
     * @return 본문 길이. 본문이 없으면 0, chunked 전송이라 알 수 없으면 -1.
     */
    public long getContentLength() {
        return contentLength;
    }

    /**
     * 응답 후에도 연결을 유지해 달라는 요청인지 확인한다.
     *
     * @return 연결 유지 요청이면 true
     */
    public boolean isKeepAlive() {
        return keepAlive;
    }

    /**
     * 쿼리 파라미터 전체를 반환한다.
     *
     * @return 이름 → 값 목록
     * @throws HttpException 쿼리 문자열의 인코딩이 잘못된 경우 (400)
     */
    public Map<String, List<String>> getQueryParams() {
        if (queryParams == null) {
            queryParams = Collections.unmodifiableMap(UrlCodec.parseQuery(rawQuery));
        }
        return queryParams;
    }

    /**
     * 쿼리 파라미터의 첫 번째 값을 반환한다.
     *
     * @param name 파라미터 이름
     * @return 값. 없으면 null.
     */
    public String getQueryParam(String name) {
        List<String> list = getQueryParams().get(name);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    /**
     * 폼 파라미터 전체를 반환한다. Content-Type 이 application/x-www-form-urlencoded 인 요청의 본문을 읽어서 만든다.
     * 다른 형식의 요청이면 빈 맵을 반환한다. 처음 호출할 때 본문을 읽으므로, 그 뒤에는 {@link #getBodyStream()} 으로 본문을 읽을 수 없다.
     *
     * @return 이름 → 값 목록
     * @throws HttpException 본문이 {@link #MAX_FORM_BYTES} 를 넘거나(413) 인코딩이 잘못된 경우(400)
     * @throws IOException   본문을 읽지 못한 경우
     */
    public Map<String, List<String>> getFormParams() throws IOException {
        if (formParams != null) {
            return formParams;
        }
        String contentType = getContentType();
        if (contentType == null
                || !contentType.toLowerCase(Locale.ROOT).startsWith("application/x-www-form-urlencoded")) {
            formParams = Collections.emptyMap();
            return formParams;
        }
        if (contentLength > MAX_FORM_BYTES) {
            throw new HttpException(HttpStatus.PAYLOAD_TOO_LARGE, "보낸 내용이 너무 큽니다.");
        }
        InputStream in = getBodyStream();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1024);
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) >= 0) {
            if (bytes.size() + n > MAX_FORM_BYTES) {
                throw new HttpException(HttpStatus.PAYLOAD_TOO_LARGE, "보낸 내용이 너무 큽니다.");
            }
            bytes.write(buffer, 0, n);
        }
        String raw = new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1);
        formParams = Collections.unmodifiableMap(UrlCodec.parseQuery(raw));
        return formParams;
    }

    /**
     * 폼 파라미터의 첫 번째 값을 반환한다.
     *
     * @param name 파라미터 이름
     * @return 값. 없으면 null.
     * @throws IOException 본문을 읽지 못한 경우
     */
    public String getFormParam(String name) throws IOException {
        List<String> list = getFormParams().get(name);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    /**
     * 요청 쿠키 전체를 반환한다. 같은 이름이 여러 번 오면 처음 것만 쓴다.
     *
     * @return 쿠키 이름 → 값
     */
    public Map<String, String> getCookies() {
        if (cookies == null) {
            Map<String, String> parsed = new LinkedHashMap<String, String>();
            for (String header : headers.getAll("Cookie")) {
                for (String pair : header.split(";")) {
                    int eq = pair.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    String name = pair.substring(0, eq).trim();
                    String value = pair.substring(eq + 1).trim();
                    if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                        value = value.substring(1, value.length() - 1);
                    }
                    if (!name.isEmpty() && !parsed.containsKey(name)) {
                        parsed.put(name, value);
                    }
                }
            }
            cookies = Collections.unmodifiableMap(parsed);
        }
        return cookies;
    }

    /**
     * 요청 쿠키의 값을 반환한다.
     *
     * @param name 쿠키 이름
     * @return 쿠키 값. 없으면 null.
     */
    public String getCookie(String name) {
        return getCookies().get(name);
    }

    /**
     * 요청 본문을 읽는 스트림을 반환한다. 전송 형식(chunked)과 gzip 압축(Content-Encoding: gzip)은 이미 풀린 상태로 읽힌다.
     * 클라이언트가 Expect: 100-continue 를 보냈다면 처음 호출할 때 100 Continue 를 보낸다.
     * 이 스트림을 닫아도 연결은 닫히지 않는다.
     *
     * @return 본문 스트림. 본문이 없으면 바로 끝나는 스트림.
     * @throws HttpException 지원하지 않는 Content-Encoding 인 경우 (415)
     * @throws IOException   본문을 읽기 시작하지 못한 경우
     */
    public InputStream getBodyStream() throws IOException {
        if (bodyStream == null) {
            if (expectContinue && !continueHandled) {
                continueHandled = true;
                if (continueAction != null) {
                    continueAction.send();
                }
            }
            InputStream stream = rawBody;
            String encoding = headers.getFirst("Content-Encoding");
            if (encoding != null && contentLength != 0) {
                String value = encoding.trim().toLowerCase(Locale.ROOT);
                if (value.equals("gzip") || value.equals("x-gzip")) {
                    stream = new GZIPInputStream(rawBody);
                } else if (!value.isEmpty() && !value.equals("identity")) {
                    throw new HttpException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 본문 압축 형식입니다.");
                }
            }
            bodyStream = stream;
        }
        return bodyStream;
    }

    /**
     * 라우터가 경로 패턴에서 뽑아낸 변수 값을 반환한다.
     * (예: 패턴 "/repo/{id}" 로 "/repo/abcd" 가 들어오면 "id" → "abcd")
     *
     * @param name 변수 이름
     * @return 변수 값. 없으면 null.
     */
    public String getPathVariable(String name) {
        return pathVariables.get(name);
    }

    /**
     * 경로 변수를 지정한다. {@link Router} 가 호출한다.
     *
     * @param variables 변수 이름 → 값
     */
    void setPathVariables(Map<String, String> variables) {
        this.pathVariables = variables == null ? Collections.<String, String>emptyMap() : variables;
    }

    /**
     * 필터나 핸들러가 저장해 둔 값을 반환한다.
     *
     * @param name 값의 이름
     * @return 저장된 값. 없으면 null.
     */
    public Object getAttribute(String name) {
        return attributes.get(name);
    }

    /**
     * 뒤에 실행될 필터나 핸들러가 쓸 수 있도록 값을 저장한다. (예: 로그인한 사용자 정보)
     *
     * @param name  값의 이름
     * @param value 저장할 값. null 이면 지운다.
     */
    public void setAttribute(String name, Object value) {
        if (value == null) {
            attributes.remove(name);
        } else {
            attributes.put(name, value);
        }
    }

    /**
     * 100 Continue 를 보내는 동작을 지정한다. 연결 처리기가 호출한다.
     *
     * @param action 중간 응답을 보내는 동작
     */
    void setContinueAction(ContinueAction action) {
        this.continueAction = action;
    }

    /**
     * 클라이언트가 100 Continue 를 기다리고 있는데 아직 보내지 않았는지 확인한다.
     * 이 상태로 응답이 끝나면 클라이언트가 본문을 보낼지 알 수 없으므로 연결을 닫아야 한다.
     *
     * @return 100 Continue 를 기다리는 본문이 남아 있으면 true
     */
    boolean isContinuePending() {
        return expectContinue && !continueHandled && contentLength != 0;
    }

    /**
     * 핸들러가 읽지 않고 남긴 요청 본문을 읽어서 버린다. 같은 연결에서 다음 요청을 올바르게 읽기 위한 것이다.
     *
     * @param maxBytes 읽어서 버릴 최대 바이트 수
     * @return 본문을 끝까지 버렸으면 true. 최대 바이트 수를 넘겨서 포기했으면 false (이 경우 연결을 닫아야 한다).
     * @throws IOException 읽기에 실패한 경우
     */
    boolean drainBody(long maxBytes) throws IOException {
        if (contentLength == 0) {
            return true;
        }
        byte[] buffer = new byte[8192];
        long total = 0;
        int n;
        while ((n = rawBody.read(buffer)) >= 0) {
            total += n;
            if (total > maxBytes) {
                return false;
            }
        }
        return true;
    }

    /**
     * 로그에 쓰기 좋은 요약 문자열을 반환한다. 쿼리 문자열은 민감한 값이 있을 수 있어 포함하지 않는다.
     *
     * @return "메소드 경로" 형식의 문자열
     */
    @Override
    public String toString() {
        return method + " " + path;
    }
}
