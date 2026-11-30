package org.duckdns.hjow.gitcafe.http;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.logging.Level;
import java.util.logging.Logger;

import javax.net.ssl.SSLSocket;

/**
 * 클라이언트 연결(소켓) 하나를 맡아 요청을 차례로 처리하는 작업. 스레드 풀의 스레드에서 실행된다.
 *
 * <p>동작 순서: 요청 파싱 → 핸들러 호출 → 응답 마무리 → (연결 유지 요청이면) 남은 본문을 버리고 다음 요청 대기.
 * 연결 유지(keep-alive) 상태에서는 같은 소켓으로 요청이 여러 번 들어온다.</p>
 *
 * <p>클라이언트 쪽 문제(연결 끊김, 시간 초과)는 오류로 기록하지 않고 연결만 닫는다.
 * 핸들러에서 올라온 예외는 보통 상위 처리기가 이미 처리하므로, 여기까지 올라온 것은 마지막 안전망으로 기록하고 500 으로 응답한다.</p>
 */
final class HttpConnection implements Runnable {

    /** 핸들러가 읽지 않은 요청 본문을 다음 요청을 위해 읽어서 버리는 최대 크기(바이트). 넘으면 연결을 닫는다. */
    private static final long MAX_DRAIN_BYTES = 1024 * 1024;

    /** 소켓 입출력에 쓰는 버퍼 크기(바이트). */
    private static final int BUFFER_SIZE = 8192;

    /** 100 Continue 중간 응답의 바이트. */
    private static final byte[] CONTINUE_RESPONSE =
            "HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1);

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(HttpConnection.class.getName());

    /** 이 연결을 받은 서버. 종료 여부를 확인하고 연결 종료를 알리는 데 쓴다. */
    private final HttpServer server;

    /** 클라이언트와 연결된 소켓. */
    private final Socket socket;

    /** 요청을 처리할 최상위 핸들러. */
    private final HttpHandler handler;

    /**
     * 연결 처리 작업을 만든다.
     *
     * @param server  이 연결을 받은 서버
     * @param socket  클라이언트와 연결된 소켓
     * @param handler 요청을 처리할 최상위 핸들러
     */
    HttpConnection(HttpServer server, Socket socket, HttpHandler handler) {
        this.server = server;
        this.socket = socket;
        this.handler = handler;
    }

    /**
     * 연결이 닫히거나 유지 조건이 깨질 때까지 요청을 차례로 처리한다. 끝나면 소켓을 닫는다.
     */
    @Override
    public void run() {
        try {
            serve();
        } catch (ClientAbortException e) {
            LOG.log(Level.FINE, "클라이언트 연결이 끊겼습니다.", e);
        } catch (HttpException e) {
            LOG.log(Level.FINE, "잘못된 요청으로 연결을 닫습니다.", e);
        } catch (IOException e) {
            LOG.log(Level.FINE, "연결 처리 중 입출력 오류가 발생했습니다.", e);
        } catch (Throwable e) {
            LOG.log(Level.SEVERE, "연결 처리 중 예상하지 못한 오류가 발생했습니다.", e);
        } finally {
            try {
                socket.close();
            } catch (IOException e) {
                LOG.log(Level.FINEST, "소켓을 닫지 못했습니다.", e);
            }
            server.connectionClosed(socket);
        }
    }

    /**
     * 이 연결로 들어오는 요청들을 처리하는 반복문.
     *
     * @throws IOException 소켓 입출력에 실패한 경우
     */
    private void serve() throws IOException {
        String remoteAddress = socket.getInetAddress() == null ? "unknown" : socket.getInetAddress().getHostAddress();
        socket.setTcpNoDelay(true);
        boolean secure = socket instanceof SSLSocket;
        if (secure) {
            socket.setSoTimeout(HttpServer.REQUEST_TIMEOUT_MS);
            ((SSLSocket) socket).startHandshake();
        }
        InputStream in = new BufferedInputStream(new ClientInputStream(socket.getInputStream()), BUFFER_SIZE);
        final OutputStream out = new BufferedOutputStream(new ClientOutputStream(socket.getOutputStream()), BUFFER_SIZE);
        boolean first = true;
        while (!server.isStopping()) {
            socket.setSoTimeout(first ? HttpServer.REQUEST_TIMEOUT_MS : HttpServer.KEEP_ALIVE_TIMEOUT_MS);
            HttpRequest request;
            try {
                request = HttpRequestParser.parse(in, remoteAddress, secure);
            } catch (HttpException e) {
                writeSimpleError(out, e.getStatus(), e.getMessage());
                return;
            }
            if (request == null) {
                return;
            }
            socket.setSoTimeout(HttpServer.BODY_TIMEOUT_MS);

            final HttpResponse response = new HttpResponse(out, request);
            request.setContinueAction(() -> {
                if (!response.isCommitted()) {
                    out.write(CONTINUE_RESPONSE);
                    out.flush();
                }
            });

            try {
                handler.handle(request, response);
            } catch (Exception e) {
                if (ClientAbortException.isCausedBy(e)) {
                    return;
                }
                LOG.log(Level.SEVERE, "요청 처리 중 처리되지 않은 오류가 발생했습니다: " + request, e);
                if (response.isCommitted()) {
                    // 이미 일부를 보냈으므로 오류 응답으로 바꿀 수 없다. 연결을 닫아 응답이 비정상 종료되었음을 알린다.
                    return;
                }
                response.closeAfterResponse();
                response.sendText(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다.");
            }
            if (response.isAborted()) {
                // 응답 도중 중단되었다. 본문 끝 표시를 보내지 않고 연결을 닫아 비정상 종료임을 알린다.
                return;
            }
            response.complete();

            if (!response.isKeepAlive() || request.isContinuePending()) {
                return;
            }
            if (!request.drainBody(MAX_DRAIN_BYTES)) {
                return;
            }
            first = false;
        }
    }

    /**
     * 요청을 해석하지 못했을 때 간단한 텍스트 오류 응답을 보낸다. 이 응답 뒤에는 연결을 닫는다.
     *
     * @param out     소켓으로 나가는 출력 스트림
     * @param status  상태 코드
     * @param message 본문에 넣을 메시지
     * @throws IOException 보내지 못한 경우
     */
    private static void writeSimpleError(OutputStream out, int status, String message) throws IOException {
        HttpResponse response = new HttpResponse(out, null);
        response.sendText(status, message == null ? HttpStatus.reason(status) : message);
        response.complete();
    }

    /**
     * 소켓 입력에서 발생한 입출력 예외를 {@link ClientAbortException} 으로 바꿔 주는 입력 스트림.
     * 서버 내부의 입출력 오류와 클라이언트 통신 오류를 구분하기 위한 것이다.
     */
    private static final class ClientInputStream extends InputStream {

        /** 소켓의 입력 스트림. */
        private final InputStream in;

        /**
         * 소켓 입력을 감싸는 스트림을 만든다.
         *
         * @param in 소켓의 입력 스트림
         */
        ClientInputStream(InputStream in) {
            this.in = in;
        }

        /**
         * 한 바이트를 읽는다.
         *
         * @return 읽은 바이트. 스트림이 끝났으면 -1.
         * @throws ClientAbortException 소켓 읽기에 실패한 경우 (시간 초과 포함)
         */
        @Override
        public int read() throws IOException {
            try {
                return in.read();
            } catch (IOException e) {
                throw new ClientAbortException(e);
            }
        }

        /**
         * 여러 바이트를 읽는다.
         *
         * @param buffer 읽은 내용을 담을 배열
         * @param offset 배열에서 담기 시작할 위치
         * @param length 읽을 최대 바이트 수
         * @return 실제로 읽은 바이트 수. 스트림이 끝났으면 -1.
         * @throws ClientAbortException 소켓 읽기에 실패한 경우 (시간 초과 포함)
         */
        @Override
        public int read(byte[] buffer, int offset, int length) throws IOException {
            try {
                return in.read(buffer, offset, length);
            } catch (IOException e) {
                throw new ClientAbortException(e);
            }
        }

        /**
         * 기다리지 않고 읽을 수 있는 바이트 수를 반환한다.
         *
         * @return 읽을 수 있는 바이트 수
         * @throws ClientAbortException 확인에 실패한 경우
         */
        @Override
        public int available() throws IOException {
            try {
                return in.available();
            } catch (IOException e) {
                throw new ClientAbortException(e);
            }
        }
    }

    /**
     * 소켓 출력에서 발생한 입출력 예외를 {@link ClientAbortException} 으로 바꿔 주는 출력 스트림.
     */
    private static final class ClientOutputStream extends OutputStream {

        /** 소켓의 출력 스트림. */
        private final OutputStream out;

        /**
         * 소켓 출력을 감싸는 스트림을 만든다.
         *
         * @param out 소켓의 출력 스트림
         */
        ClientOutputStream(OutputStream out) {
            this.out = out;
        }

        /**
         * 한 바이트를 쓴다.
         *
         * @param b 쓸 바이트
         * @throws ClientAbortException 소켓 쓰기에 실패한 경우
         */
        @Override
        public void write(int b) throws IOException {
            try {
                out.write(b);
            } catch (IOException e) {
                throw new ClientAbortException(e);
            }
        }

        /**
         * 여러 바이트를 쓴다.
         *
         * @param data   쓸 내용이 담긴 배열
         * @param offset 배열에서 쓰기 시작할 위치
         * @param length 쓸 바이트 수
         * @throws ClientAbortException 소켓 쓰기에 실패한 경우
         */
        @Override
        public void write(byte[] data, int offset, int length) throws IOException {
            try {
                out.write(data, offset, length);
            } catch (IOException e) {
                throw new ClientAbortException(e);
            }
        }

        /**
         * 버퍼에 남은 내용을 소켓으로 내보낸다.
         *
         * @throws ClientAbortException 소켓 쓰기에 실패한 경우
         */
        @Override
        public void flush() throws IOException {
            try {
                out.flush();
            } catch (IOException e) {
                throw new ClientAbortException(e);
            }
        }
    }
}
