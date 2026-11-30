package org.duckdns.hjow.gitcafe.http;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/**
 * 응답 본문을 Transfer-Encoding: chunked 형식으로 내보내는 출력 스트림.
 *
 * <p>본문 길이를 미리 알 수 없는 응답(git pack 전송 등)을 스트리밍할 때 쓴다.
 * 쓴 내용을 내부 버퍼에 모았다가 조각 단위로 내보내고, {@link #close()} 에서 마지막 조각(크기 0)을 보낸다.
 * {@link #close()} 는 소켓을 닫지 않으므로 같은 연결로 다음 요청을 계속 받을 수 있다.</p>
 */
final class ChunkedOutputStream extends OutputStream {

    /** 내부 버퍼 크기이자 조각 하나의 최대 크기. */
    private static final int BUFFER_SIZE = 8192;

    /** 줄 끝 바이트. */
    private static final byte[] CRLF = {'\r', '\n'};

    /** 본문 끝을 알리는 마지막 조각. */
    private static final byte[] LAST_CHUNK = {'0', '\r', '\n', '\r', '\n'};

    /** 소켓으로 나가는 원본 스트림. */
    private final OutputStream out;

    /** 아직 내보내지 않은 내용을 모아 두는 버퍼. */
    private final byte[] buffer = new byte[BUFFER_SIZE];

    /** 버퍼에 들어 있는 바이트 수. */
    private int count;

    /** 마지막 조각을 보냈으면 true. */
    private boolean closed;

    /**
     * chunked 형식으로 내보내는 스트림을 만든다.
     *
     * @param out 소켓으로 나가는 원본 스트림
     */
    ChunkedOutputStream(OutputStream out) {
        this.out = out;
    }

    /**
     * 한 바이트를 쓴다.
     *
     * @param b 쓸 바이트
     * @throws IOException 이미 닫혔거나 쓰기에 실패한 경우
     */
    @Override
    public void write(int b) throws IOException {
        ensureOpen();
        if (count == buffer.length) {
            flushBuffer();
        }
        buffer[count++] = (byte) b;
    }

    /**
     * 여러 바이트를 쓴다.
     *
     * @param data   쓸 내용이 담긴 배열
     * @param offset 배열에서 쓰기 시작할 위치
     * @param length 쓸 바이트 수
     * @throws IOException 이미 닫혔거나 쓰기에 실패한 경우
     */
    @Override
    public void write(byte[] data, int offset, int length) throws IOException {
        ensureOpen();
        int position = offset;
        int left = length;
        while (left > 0) {
            if (count == buffer.length) {
                flushBuffer();
            }
            int n = Math.min(left, buffer.length - count);
            System.arraycopy(data, position, buffer, count, n);
            count += n;
            position += n;
            left -= n;
        }
    }

    /**
     * 버퍼에 모인 내용을 조각으로 만들어 즉시 클라이언트로 내보낸다.
     *
     * @throws IOException 쓰기에 실패한 경우
     */
    @Override
    public void flush() throws IOException {
        if (closed) {
            return;
        }
        flushBuffer();
        out.flush();
    }

    /**
     * 남은 내용과 마지막 조각을 내보내 본문을 끝낸다. 소켓은 닫지 않는다. 여러 번 호출해도 된다.
     *
     * @throws IOException 쓰기에 실패한 경우
     */
    @Override
    public void close() throws IOException {
        if (closed) {
            return;
        }
        flushBuffer();
        closed = true;
        out.write(LAST_CHUNK);
        out.flush();
    }

    /**
     * 버퍼의 내용을 조각 하나로 내보낸다. 버퍼가 비어 있으면 아무것도 보내지 않는다.
     * (크기 0 인 조각은 본문 끝을 뜻하므로 보내면 안 된다.)
     *
     * @throws IOException 쓰기에 실패한 경우
     */
    private void flushBuffer() throws IOException {
        if (count == 0) {
            return;
        }
        out.write(Integer.toHexString(count).getBytes(StandardCharsets.US_ASCII));
        out.write(CRLF);
        out.write(buffer, 0, count);
        out.write(CRLF);
        count = 0;
    }

    /**
     * 스트림이 아직 열려 있는지 확인한다.
     *
     * @throws IOException 이미 닫힌 경우
     */
    private void ensureOpen() throws IOException {
        if (closed) {
            throw new IOException("이미 끝난 응답에 쓸 수 없습니다.");
        }
    }
}
