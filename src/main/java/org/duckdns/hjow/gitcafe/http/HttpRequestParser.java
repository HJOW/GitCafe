package org.duckdns.hjow.gitcafe.http;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 소켓에서 읽은 바이트를 HTTP/1.x 요청으로 해석하는 클래스.
 *
 * <p>요청 줄과 헤더를 읽어 {@link HttpRequest} 를 만든다. 본문은 여기서 읽지 않고,
 * 전송 형식(Content-Length 또는 chunked)에 맞는 스트림만 준비해서 요청 객체에 넣는다.</p>
 *
 * <p>보안을 위해 다음을 검사하고, 어기면 {@link HttpException} 을 던진다.</p>
 * <ul>
 *   <li>요청 줄, 헤더 한 줄, 헤더 전체 크기, 헤더 개수의 상한</li>
 *   <li>경로의 퍼센트 인코딩과 UTF-8 유효성</li>
 *   <li>경로 조각에 "..", 역슬래시, 제어 문자, 인코딩된 슬래시가 없는지 (경로 조작 방지)</li>
 *   <li>Host 헤더의 형식</li>
 *   <li>Content-Length 와 Transfer-Encoding 이 함께 오거나 Content-Length 가 서로 다른 값으로 여러 번 오는 경우 (요청 밀수 방지)</li>
 * </ul>
 */
final class HttpRequestParser {

    /** 요청 줄과 헤더 한 줄의 최대 길이(바이트). */
    static final int MAX_LINE_BYTES = 8192;

    /** 헤더 전체의 최대 크기(바이트). */
    static final int MAX_HEADER_BYTES = 64 * 1024;

    /** 헤더의 최대 개수. */
    static final int MAX_HEADER_COUNT = 100;

    /** 경로 조각의 최대 개수. */
    static final int MAX_PATH_SEGMENTS = 200;

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private HttpRequestParser() {
    }

    /**
     * 입력 스트림에서 요청 하나의 요청 줄과 헤더를 읽어 요청 객체를 만든다.
     *
     * @param in            소켓에서 읽는 버퍼링된 입력 스트림
     * @param remoteAddress 접속자 IP 주소
     * @param secure        서버 소켓에서 TLS 연결을 맺었는지 여부
     * @return 요청 객체. 요청이 시작되기 전에 클라이언트가 연결을 닫았으면 null.
     * @throws HttpException 요청 형식이 잘못되었거나 상한을 넘은 경우
     * @throws IOException   읽기에 실패했거나 요청 도중 연결이 끊긴 경우
     */
    static HttpRequest parse(InputStream in, String remoteAddress, boolean secure) throws IOException {
        // 요청 줄 앞의 빈 줄은 두 줄까지 무시한다.
        String requestLine = null;
        for (int i = 0; i < 3; i++) {
            requestLine = LineReader.readLine(in, MAX_LINE_BYTES, HttpStatus.URI_TOO_LONG);
            if (requestLine == null) {
                return null;
            }
            if (!requestLine.isEmpty()) {
                break;
            }
        }
        if (requestLine.isEmpty()) {
            throw badRequest("요청 줄이 없습니다.");
        }

        int firstSpace = requestLine.indexOf(' ');
        int lastSpace = requestLine.lastIndexOf(' ');
        if (firstSpace <= 0 || lastSpace <= firstSpace + 1 || lastSpace == requestLine.length() - 1) {
            throw badRequest("요청 줄의 형식이 올바르지 않습니다.");
        }
        String method = requestLine.substring(0, firstSpace);
        String target = requestLine.substring(firstSpace + 1, lastSpace);
        String protocol = requestLine.substring(lastSpace + 1);
        if (!method.matches("[A-Z]{1,16}") || target.indexOf(' ') >= 0) {
            throw badRequest("요청 줄의 형식이 올바르지 않습니다.");
        }
        boolean http11;
        if (protocol.equals("HTTP/1.1")) {
            http11 = true;
        } else if (protocol.equals("HTTP/1.0")) {
            http11 = false;
        } else if (protocol.startsWith("HTTP/")) {
            throw new HttpException(HttpStatus.HTTP_VERSION_NOT_SUPPORTED, "지원하지 않는 HTTP 버전입니다.");
        } else {
            throw badRequest("요청 줄의 형식이 올바르지 않습니다.");
        }

        HttpHeaders headers = readHeaders(in);

        String host = headers.getFirst("Host");
        if (host == null) {
            if (http11) {
                throw badRequest("Host 헤더가 없습니다.");
            }
        } else if (headers.getAll("Host").size() > 1 || !host.matches("[A-Za-z0-9.\\-_:\\[\\]]{1,255}")) {
            throw badRequest("Host 헤더가 올바르지 않습니다.");
        }

        // 요청 대상에서 경로와 쿼리를 분리한다. (절대 주소 형식이면 경로 부분만 쓴다.)
        String lowerTarget = target.toLowerCase(Locale.ROOT);
        if (lowerTarget.startsWith("http://") || lowerTarget.startsWith("https://")) {
            int slash = target.indexOf('/', target.indexOf("://") + 3);
            target = slash < 0 ? "/" : target.substring(slash);
        }
        if (!target.startsWith("/")) {
            throw badRequest("요청 경로가 올바르지 않습니다.");
        }
        int hash = target.indexOf('#');
        if (hash >= 0) {
            target = target.substring(0, hash);
        }
        int question = target.indexOf('?');
        String rawPath = question < 0 ? target : target.substring(0, question);
        String rawQuery = question < 0 ? null : target.substring(question + 1);
        List<String> segments = parsePath(rawPath);
        StringBuilder path = new StringBuilder(rawPath.length());
        if (segments.isEmpty()) {
            path.append('/');
        } else {
            for (String segment : segments) {
                path.append('/').append(segment);
            }
        }

        // 본문의 전송 형식을 결정한다.
        InputStream body;
        long contentLength;
        String transferEncoding = headers.getFirst("Transfer-Encoding");
        List<String> lengthValues = headers.getAll("Content-Length");
        if (transferEncoding != null) {
            if (headers.getAll("Transfer-Encoding").size() > 1
                    || !transferEncoding.trim().equalsIgnoreCase("chunked")) {
                throw new HttpException(HttpStatus.NOT_IMPLEMENTED, "지원하지 않는 Transfer-Encoding 입니다.");
            }
            if (!lengthValues.isEmpty()) {
                throw badRequest("Content-Length 와 Transfer-Encoding 을 함께 보낼 수 없습니다.");
            }
            body = new ChunkedInputStream(in);
            contentLength = -1;
        } else if (!lengthValues.isEmpty()) {
            contentLength = parseContentLength(lengthValues);
            body = contentLength == 0 ? emptyBody() : new FixedLengthInputStream(in, contentLength);
        } else {
            body = emptyBody();
            contentLength = 0;
        }

        boolean keepAlive = http11 && !headers.containsToken("Connection", "close");
        boolean expectContinue = http11 && headers.containsToken("Expect", "100-continue");

        return new HttpRequest(method, path.toString(), segments, rawQuery, protocol, headers, remoteAddress,
                body, contentLength, keepAlive, expectContinue, secure);
    }

    /**
     * 빈 줄이 나올 때까지 헤더 줄들을 읽는다.
     *
     * @param in 입력 스트림
     * @return 읽은 헤더 모음
     * @throws IOException 읽기에 실패했거나 형식이 잘못된 경우
     */
    private static HttpHeaders readHeaders(InputStream in) throws IOException {
        HttpHeaders headers = new HttpHeaders();
        int totalBytes = 0;
        int count = 0;
        while (true) {
            String line = LineReader.readLine(in, MAX_LINE_BYTES, HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE);
            if (line == null) {
                throw new ClientAbortException(new java.io.EOFException("헤더를 읽는 중에 연결이 끊겼습니다."));
            }
            if (line.isEmpty()) {
                return headers;
            }
            totalBytes += line.length() + 2;
            if (totalBytes > MAX_HEADER_BYTES || ++count > MAX_HEADER_COUNT) {
                throw new HttpException(HttpStatus.REQUEST_HEADER_FIELDS_TOO_LARGE, "요청 헤더가 너무 큽니다.");
            }
            char first = line.charAt(0);
            if (first == ' ' || first == '\t') {
                throw badRequest("여러 줄로 나뉜 헤더는 지원하지 않습니다.");
            }
            int colon = line.indexOf(':');
            if (colon <= 0) {
                throw badRequest("헤더의 형식이 올바르지 않습니다.");
            }
            String name = line.substring(0, colon);
            if (!name.matches("[A-Za-z0-9!#$%&'*+.^_`|~\\-]+")) {
                throw badRequest("헤더 이름이 올바르지 않습니다.");
            }
            String value = line.substring(colon + 1).trim();
            for (int i = 0; i < value.length(); i++) {
                char c = value.charAt(i);
                if ((c < 0x20 && c != '\t') || c == 0x7F) {
                    throw badRequest("헤더 값에 쓸 수 없는 문자가 있습니다.");
                }
            }
            headers.add(name, value);
        }
    }

    /**
     * 인코딩된 경로를 조각으로 나누고 각 조각의 인코딩을 푼다. 빈 조각과 "." 조각은 버린다.
     *
     * @param rawPath "/" 로 시작하는 인코딩된 경로
     * @return 인코딩을 푼 조각 목록
     * @throws HttpException 인코딩이 잘못되었거나 허용하지 않는 조각이 있는 경우 (400)
     */
    private static List<String> parsePath(String rawPath) {
        List<String> segments = new ArrayList<String>();
        for (String rawSegment : rawPath.split("/")) {
            if (rawSegment.isEmpty()) {
                continue;
            }
            String segment;
            try {
                segment = UrlCodec.decode(rawSegment, false);
            } catch (IllegalArgumentException e) {
                throw badRequest("요청 경로의 인코딩이 올바르지 않습니다.");
            }
            if (segment.equals(".")) {
                continue;
            }
            if (segment.equals("..")) {
                throw badRequest("요청 경로에 상위 디렉토리 표기(..)를 쓸 수 없습니다.");
            }
            for (int i = 0; i < segment.length(); i++) {
                char c = segment.charAt(i);
                if (c < 0x20 || c == 0x7F || c == '/' || c == '\\') {
                    throw badRequest("요청 경로에 쓸 수 없는 문자가 있습니다.");
                }
            }
            segments.add(segment);
            if (segments.size() > MAX_PATH_SEGMENTS) {
                throw badRequest("요청 경로가 너무 깊습니다.");
            }
        }
        return segments;
    }

    /**
     * Content-Length 헤더 값을 해석한다. 헤더가 여러 번 왔다면 값이 모두 같아야 한다.
     *
     * @param values Content-Length 헤더 값들
     * @return 본문 길이
     * @throws HttpException 숫자가 아니거나, 음수이거나, 값이 서로 다른 경우 (400)
     */
    private static long parseContentLength(List<String> values) {
        long result = -1;
        for (String value : values) {
            String text = value.trim();
            if (!text.matches("[0-9]{1,18}")) {
                throw badRequest("Content-Length 가 올바르지 않습니다.");
            }
            long parsed = Long.parseLong(text);
            if (result >= 0 && result != parsed) {
                throw badRequest("Content-Length 가 올바르지 않습니다.");
            }
            result = parsed;
        }
        return result;
    }

    /**
     * 본문이 없는 요청에 쓰는 빈 스트림을 만든다.
     *
     * @return 바로 끝나는 입력 스트림
     */
    private static InputStream emptyBody() {
        return new ByteArrayInputStream(new byte[0]);
    }

    /**
     * 400 Bad Request 예외를 만든다.
     *
     * @param message 사용자에게 보여줄 메시지
     * @return 400 상태의 예외
     */
    private static HttpException badRequest(String message) {
        return new HttpException(HttpStatus.BAD_REQUEST, message);
    }
}
