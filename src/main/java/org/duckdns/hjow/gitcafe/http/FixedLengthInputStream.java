package org.duckdns.hjow.gitcafe.http;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Content-Length 로 길이가 정해진 요청 본문을 읽는 입력 스트림.
 *
 * <p>정해진 길이만큼만 읽고 끝(-1)을 알린다. 같은 연결로 들어오는 다음 요청의 바이트를 건드리지 않기 위한 것이다.
 * {@link #close()} 는 소켓을 닫지 않는다.</p>
 */
final class FixedLengthInputStream extends InputStream {

    /** 소켓에서 읽는 원본 스트림. */
    private final InputStream in;

    /** 아직 읽지 않은 본문 바이트 수. */
    private long remaining;

    /**
     * 지정한 길이만큼만 읽는 스트림을 만든다.
     *
     * @param in     소켓에서 읽는 원본 스트림
     * @param length 본문 길이(바이트). 0 이상이어야 한다.
     */
    FixedLengthInputStream(InputStream in, long length) {
        this.in = in;
        this.remaining = length;
    }

    /**
     * 본문에서 한 바이트를 읽는다.
     *
     * @return 읽은 바이트(0~255). 본문을 다 읽었으면 -1.
     * @throws ClientAbortException 본문을 다 받기 전에 연결이 끊긴 경우
     * @throws IOException          읽기에 실패한 경우
     */
    @Override
    public int read() throws IOException {
        if (remaining <= 0) {
            return -1;
        }
        int b = in.read();
        if (b < 0) {
            throw new ClientAbortException(new EOFException("요청 본문을 다 받기 전에 연결이 끊겼습니다."));
        }
        remaining--;
        return b;
    }

    /**
     * 본문에서 여러 바이트를 읽는다.
     *
     * @param buffer 읽은 내용을 담을 배열
     * @param offset 배열에서 담기 시작할 위치
     * @param length 읽을 최대 바이트 수
     * @return 실제로 읽은 바이트 수. 본문을 다 읽었으면 -1.
     * @throws ClientAbortException 본문을 다 받기 전에 연결이 끊긴 경우
     * @throws IOException          읽기에 실패한 경우
     */
    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        if (remaining <= 0) {
            return -1;
        }
        int n = in.read(buffer, offset, (int) Math.min(length, remaining));
        if (n < 0) {
            throw new ClientAbortException(new EOFException("요청 본문을 다 받기 전에 연결이 끊겼습니다."));
        }
        remaining -= n;
        return n;
    }

    /**
     * 기다리지 않고 읽을 수 있는 바이트 수를 반환한다.
     *
     * @return 읽을 수 있는 바이트 수 (남은 본문 길이를 넘지 않는다)
     * @throws IOException 확인에 실패한 경우
     */
    @Override
    public int available() throws IOException {
        return (int) Math.min(in.available(), remaining);
    }

    /**
     * 아무 일도 하지 않는다. 소켓은 연결 처리기가 닫는다.
     */
    @Override
    public void close() {
        // 소켓 스트림은 닫지 않는다.
    }
}
