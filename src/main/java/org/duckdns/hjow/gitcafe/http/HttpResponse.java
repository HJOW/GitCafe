package org.duckdns.hjow.gitcafe.http;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * HTTP 응답 하나를 만드는 클래스. 연결 처리기가 만들어 핸들러에 넘긴다.
 *
 * <p>응답을 보내는 방법은 세 가지이다.</p>
 * <ul>
 *   <li>내용을 한 번에 보내기: {@link #sendHtml(String)}, {@link #sendText(int, String)},
 *       {@link #send(String, byte[])}</li>
 *   <li>다른 주소로 보내기: {@link #redirect(String)}</li>
 *   <li>길이를 모르는 내용을 조금씩 보내기: {@link #getOutputStream()} (HTTP/1.1 에서는 chunked 로 전송)</li>
 * </ul>
 *
 * <p>상태 코드와 헤더는 내용을 보내기 전에 지정해야 한다. 한 번 보내기 시작하면({@link #isCommitted()})
 * 상태 코드와 헤더를 바꿀 수 없다. 핸들러가 아무것도 보내지 않으면 본문 없는 응답이 나간다.</p>
 */
public final class HttpResponse {

    /** Date 헤더의 날짜 형식. (예: Mon, 30 Nov 2026 04:12:27 GMT) */
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US);

    /** Server 헤더 값. */
    private static final String SERVER_NAME = "GitCafe";

    /** 소켓으로 나가는 출력 스트림. */
    private final OutputStream rawOut;

    /** HEAD 요청에 대한 응답이면 true. 헤더만 보내고 본문은 보내지 않는다. */
    private final boolean headRequest;

    /** 요청이 HTTP/1.1 이면 true. chunked 전송을 쓸 수 있는지 결정한다. */
    private final boolean http11;

    /** 이 응답이 답하는 요청. 요청을 해석하지 못해 만든 오류 응답이면 null. */
    private final HttpRequest request;

    /** 응답 헤더. */
    private final HttpHeaders headers = new HttpHeaders();

    /** 응답 상태 코드. */
    private int status = HttpStatus.OK;

    /** 응답 후 연결을 유지할지 여부. */
    private boolean keepAlive;

    /** 상태 줄과 헤더를 이미 보냈으면 true. */
    private boolean committed;

    /** 응답을 보내는 도중에 중단되었으면 true. 이 경우 응답을 마무리하지 않고 연결을 닫는다. */
    private boolean aborted;

    /** 스트리밍 응답에 쓰는 본문 스트림. 쓰지 않았으면 null. */
    private OutputStream bodyStream;

    /** 길이를 지정한 스트리밍 응답에서 실제로 쓴 바이트 수를 세는 스트림. 해당하지 않으면 null. */
    private CountingOutputStream countingStream;

    /** 길이를 지정한 스트리밍 응답에서 약속한 본문 길이. 해당하지 않으면 -1. */
    private long declaredLength = -1;

    /**
     * 응답 객체를 만든다. 연결 처리기만 호출한다.
     *
     * @param rawOut  소켓으로 나가는 출력 스트림
     * @param request 이 응답이 답하는 요청. 요청을 해석하지 못해 만드는 오류 응답이면 null (이 경우 응답 후 연결을 닫는다).
     */
    HttpResponse(OutputStream rawOut, HttpRequest request) {
        this.rawOut = rawOut;
        this.request = request;
        this.headRequest = request != null && request.getMethod().equals("HEAD");
        this.http11 = request == null || request.getProtocol().equals("HTTP/1.1");
        this.keepAlive = request != null && request.isKeepAlive();
    }

    /**
     * 응답 상태 코드를 지정한다.
     *
     * @param status 상태 코드 ({@link HttpStatus} 의 상수)
     * @throws IllegalStateException 이미 응답을 보내기 시작한 경우
     */
    public void setStatus(int status) {
        ensureNotCommitted();
        if (status < 100 || status > 599) {
            throw new IllegalArgumentException("상태 코드가 올바르지 않습니다: " + status);
        }
        this.status = status;
    }

    /**
     * 현재 지정된 상태 코드를 반환한다.
     *
     * @return 상태 코드
     */
    public int getStatus() {
        return status;
    }

    /**
     * 응답 헤더를 지정한다. 같은 이름의 기존 값은 지워진다.
     *
     * @param name  헤더 이름
     * @param value 헤더 값. ASCII 문자만 쓸 수 있고 줄바꿈은 쓸 수 없다.
     * @throws IllegalStateException    이미 응답을 보내기 시작한 경우
     * @throws IllegalArgumentException 이름이나 값에 쓸 수 없는 문자가 있는 경우
     */
    public void setHeader(String name, String value) {
        ensureNotCommitted();
        validateHeader(name, value);
        headers.set(name, value);
    }

    /**
     * 응답 헤더를 추가한다. 같은 이름의 기존 값은 그대로 두고 하나 더 붙인다.
     *
     * @param name  헤더 이름
     * @param value 헤더 값. ASCII 문자만 쓸 수 있고 줄바꿈은 쓸 수 없다.
     * @throws IllegalStateException    이미 응답을 보내기 시작한 경우
     * @throws IllegalArgumentException 이름이나 값에 쓸 수 없는 문자가 있는 경우
     */
    public void addHeader(String name, String value) {
        ensureNotCommitted();
        validateHeader(name, value);
        headers.add(name, value);
    }

    /**
     * 지정된 응답 헤더 값을 반환한다.
     *
     * @param name 헤더 이름
     * @return 첫 번째 값. 없으면 null.
     */
    public String getHeader(String name) {
        return headers.getFirst(name);
    }

    /**
     * 응답에 쿠키를 추가한다. HTTPS 연결이면 Secure 속성을 붙인다.
     *
     * @param cookie 내려보낼 쿠키
     * @throws IllegalStateException 이미 응답을 보내기 시작한 경우
     */
    public void addCookie(Cookie cookie) {
        addHeader("Set-Cookie", cookie.toHeaderValue(request != null && request.isSecure()));
    }

    /**
     * 응답 후 연결을 닫도록 지정한다. 오류 상황처럼 연결을 계속 쓰기 어려울 때 호출한다.
     */
    public void closeAfterResponse() {
        this.keepAlive = false;
    }

    /**
     * 응답을 중단한다. 본문을 보내는 도중 오류가 나서 정상적으로 끝낼 수 없을 때 호출한다.
     * 중단된 응답은 본문 끝 표시를 보내지 않고 연결을 닫으므로, 클라이언트가 잘린 내용을 정상 응답으로 오해하지 않는다.
     */
    public void abort() {
        this.aborted = true;
        this.keepAlive = false;
    }

    /**
     * 응답이 중단되었는지 확인한다.
     *
     * @return {@link #abort()} 가 호출되었으면 true
     */
    public boolean isAborted() {
        return aborted;
    }

    /**
     * 응답 후 연결을 유지할지 여부를 반환한다.
     *
     * @return 연결을 유지하면 true
     */
    public boolean isKeepAlive() {
        return keepAlive;
    }

    /**
     * 상태 줄과 헤더를 이미 보냈는지 확인한다. 보낸 뒤에는 상태 코드와 헤더를 바꿀 수 없고 오류 화면으로 대체할 수도 없다.
     *
     * @return 응답을 보내기 시작했으면 true
     */
    public boolean isCommitted() {
        return committed;
    }

    /**
     * 현재 상태 코드로 본문을 한 번에 보낸다.
     *
     * @param contentType Content-Type 헤더 값. null 이면 지정하지 않는다.
     * @param body        본문 바이트. null 이면 빈 본문.
     * @throws IllegalStateException 이미 응답을 보내기 시작한 경우
     * @throws IOException           클라이언트로 보내지 못한 경우
     */
    public void send(String contentType, byte[] body) throws IOException {
        ensureNotCommitted();
        byte[] bytes = body == null ? new byte[0] : body;
        if (contentType != null) {
            setHeader("Content-Type", contentType);
        }
        headers.remove("Transfer-Encoding");
        if (HttpStatus.isBodyless(status)) {
            headers.remove("Content-Length");
            headers.remove("Content-Type");
        } else {
            headers.set("Content-Length", String.valueOf(bytes.length));
        }
        writeHead();
        if (!headRequest && !HttpStatus.isBodyless(status)) {
            rawOut.write(bytes);
        }
        rawOut.flush();
    }

    /**
     * 상태 코드를 지정하고 HTML 본문을 UTF-8 로 보낸다.
     *
     * @param status 상태 코드
     * @param html   HTML 문서
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    public void sendHtml(int status, String html) throws IOException {
        setStatus(status);
        send("text/html; charset=UTF-8", html.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 현재 상태 코드(기본 200)로 HTML 본문을 UTF-8 로 보낸다.
     *
     * @param html HTML 문서
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    public void sendHtml(String html) throws IOException {
        send("text/html; charset=UTF-8", html.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 상태 코드를 지정하고 일반 텍스트 본문을 UTF-8 로 보낸다.
     *
     * @param status 상태 코드
     * @param text   텍스트
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    public void sendText(int status, String text) throws IOException {
        setStatus(status);
        send("text/plain; charset=UTF-8", text.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 브라우저를 다른 주소로 보낸다. 303 See Other 를 쓰므로 POST 처리 뒤에 호출하면 브라우저가 GET 으로 다시 요청한다.
     *
     * @param location 이동할 주소. ASCII 문자만 쓸 수 있으므로 한글 등은 {@link UrlCodec#encodePath(String)} 로 인코딩해서 넘긴다.
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    public void redirect(String location) throws IOException {
        setStatus(HttpStatus.SEE_OTHER);
        setHeader("Location", location);
        send(null, null);
    }

    /**
     * 본문을 조금씩 써서 보내는 출력 스트림을 반환한다. 처음 호출할 때 상태 줄과 헤더가 나간다.
     *
     * <p>호출 전에 Content-Length 헤더를 지정했으면 그 길이만큼 그대로 보내고,
     * 지정하지 않았으면 HTTP/1.1 에서는 chunked 로, HTTP/1.0 에서는 연결을 닫는 것으로 본문 끝을 알린다.
     * 반환된 스트림을 닫아도 연결은 닫히지 않는다.</p>
     *
     * @return 본문 출력 스트림. HEAD 요청이면 쓴 내용을 버리는 스트림.
     * @throws IOException 헤더를 보내지 못한 경우
     */
    public OutputStream getOutputStream() throws IOException {
        if (bodyStream != null) {
            return bodyStream;
        }
        ensureNotCommitted();
        if (HttpStatus.isBodyless(status)) {
            throw new IllegalStateException("본문을 가질 수 없는 상태 코드입니다: " + status);
        }
        String lengthHeader = headers.getFirst("Content-Length");
        if (lengthHeader != null) {
            headers.remove("Transfer-Encoding");
            declaredLength = Long.parseLong(lengthHeader.trim());
            writeHead();
            if (headRequest) {
                bodyStream = new NullOutputStream();
            } else {
                countingStream = new CountingOutputStream(rawOut);
                bodyStream = countingStream;
            }
        } else if (http11) {
            headers.set("Transfer-Encoding", "chunked");
            writeHead();
            bodyStream = headRequest ? new NullOutputStream() : new ChunkedOutputStream(rawOut);
        } else {
            keepAlive = false;
            writeHead();
            bodyStream = headRequest ? new NullOutputStream() : new CountingOutputStream(rawOut);
        }
        return bodyStream;
    }

    /**
     * 응답을 마무리한다. 연결 처리기가 핸들러 실행 뒤에 호출한다.
     * 핸들러가 아무것도 보내지 않았으면 본문 없는 응답을 보내고, 스트리밍 중이었으면 본문 끝을 알린다.
     *
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    void complete() throws IOException {
        if (!committed) {
            send(null, null);
            return;
        }
        if (bodyStream != null) {
            bodyStream.close();
            if (countingStream != null && declaredLength >= 0 && countingStream.getCount() != declaredLength) {
                // 약속한 길이와 실제로 쓴 길이가 다르면 같은 연결에서 다음 응답을 구분할 수 없으므로 연결을 닫는다.
                keepAlive = false;
            }
        }
        rawOut.flush();
    }

    /**
     * 상태 줄과 헤더를 소켓으로 내보낸다. Date, Server, Connection 헤더를 자동으로 붙인다.
     *
     * @throws IOException 클라이언트로 보내지 못한 경우
     */
    private void writeHead() throws IOException {
        committed = true;
        if (request != null && request.isContinuePending()) {
            // 클라이언트가 100 Continue 를 기다리는데 본문을 읽지 않고 응답하는 경우이다.
            // 클라이언트가 본문을 보낼지 알 수 없으므로 이 응답 뒤에는 연결을 닫는다.
            keepAlive = false;
        }
        headers.set("Date", DATE_FORMAT.format(ZonedDateTime.now(ZoneOffset.UTC)));
        headers.set("Server", SERVER_NAME);
        headers.set("Connection", keepAlive ? "keep-alive" : "close");
        StringBuilder sb = new StringBuilder(256);
        sb.append("HTTP/1.1 ").append(status).append(' ').append(HttpStatus.reason(status)).append("\r\n");
        for (String name : headers.names()) {
            for (String value : headers.getAll(name)) {
                sb.append(name).append(": ").append(value).append("\r\n");
            }
        }
        sb.append("\r\n");
        rawOut.write(sb.toString().getBytes(StandardCharsets.ISO_8859_1));
    }

    /**
     * 아직 응답을 보내기 시작하지 않았는지 확인한다.
     *
     * @throws IllegalStateException 이미 보내기 시작한 경우
     */
    private void ensureNotCommitted() {
        if (committed) {
            throw new IllegalStateException("이미 응답을 보내기 시작해서 상태 코드와 헤더를 바꿀 수 없습니다.");
        }
    }

    /**
     * 헤더 이름과 값에 쓸 수 없는 문자가 없는지 확인한다. 값에 줄바꿈이 들어가 헤더가 끼워 넣어지는 것을 막는다.
     *
     * @param name  헤더 이름
     * @param value 헤더 값
     * @throws IllegalArgumentException 쓸 수 없는 문자가 있는 경우
     */
    private static void validateHeader(String name, String value) {
        if (name == null || !name.matches("[A-Za-z0-9!#$%&'*+.^_`|~\\-]+")) {
            throw new IllegalArgumentException("헤더 이름이 올바르지 않습니다.");
        }
        if (value == null) {
            throw new IllegalArgumentException("헤더 값은 null 일 수 없습니다: " + name);
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c >= 0x7F) {
                throw new IllegalArgumentException("헤더 값에 쓸 수 없는 문자가 있습니다: " + name);
            }
        }
    }

    /**
     * 쓴 바이트 수를 세면서 그대로 전달하는 출력 스트림. 닫아도 소켓은 닫지 않는다.
     */
    private static final class CountingOutputStream extends OutputStream {

        /** 소켓으로 나가는 원본 스트림. */
        private final OutputStream out;

        /** 지금까지 쓴 바이트 수. */
        private long count;

        /**
         * 바이트 수를 세는 스트림을 만든다.
         *
         * @param out 소켓으로 나가는 원본 스트림
         */
        CountingOutputStream(OutputStream out) {
            this.out = out;
        }

        /**
         * 한 바이트를 쓴다.
         *
         * @param b 쓸 바이트
         * @throws IOException 쓰기에 실패한 경우
         */
        @Override
        public void write(int b) throws IOException {
            out.write(b);
            count++;
        }

        /**
         * 여러 바이트를 쓴다.
         *
         * @param data   쓸 내용이 담긴 배열
         * @param offset 배열에서 쓰기 시작할 위치
         * @param length 쓸 바이트 수
         * @throws IOException 쓰기에 실패한 경우
         */
        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            out.write(data, offset, length);
            count += length;
        }

        /**
         * 지금까지 쓴 내용을 클라이언트로 내보낸다.
         *
         * @throws IOException 쓰기에 실패한 경우
         */
        @Override
        public void flush() throws IOException {
            out.flush();
        }

        /**
         * 남은 내용을 내보낸다. 소켓은 닫지 않는다.
         *
         * @throws IOException 쓰기에 실패한 경우
         */
        @Override
        public void close() throws IOException {
            out.flush();
        }

        /**
         * 지금까지 쓴 바이트 수를 반환한다.
         *
         * @return 쓴 바이트 수
         */
        long getCount() {
            return count;
        }
    }

    /**
     * 쓴 내용을 모두 버리는 출력 스트림. HEAD 요청의 본문에 쓴다.
     */
    private static final class NullOutputStream extends OutputStream {

        /**
         * 내용을 버리는 스트림을 만든다.
         */
        NullOutputStream() {
        }

        /**
         * 한 바이트를 버린다.
         *
         * @param b 버릴 바이트
         */
        @Override
        public void write(int b) {
            // 버린다.
        }

        /**
         * 여러 바이트를 버린다.
         *
         * @param data   버릴 내용이 담긴 배열
         * @param offset 배열에서의 시작 위치
         * @param length 버릴 바이트 수
         */
        @Override
        public void write(byte[] data, int offset, int length) {
            // 버린다.
        }
    }
}
