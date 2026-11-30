package org.duckdns.hjow.gitcafe.http;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/**
 * Transfer-Encoding: chunked 로 들어오는 요청 본문을 풀어서 읽는 입력 스트림.
 *
 * <p>git 클라이언트는 큰 push 를 보낼 때 본문 길이를 미리 알리지 않고 chunked 로 보낸다.
 * 이 스트림은 조각 크기 줄과 조각 끝의 CRLF, 마지막의 트레일러 헤더를 걷어내고 본문 내용만 돌려준다.
 * {@link #close()} 는 소켓을 닫지 않는다.</p>
 */
final class ChunkedInputStream extends InputStream {

    /** 조각 크기 줄의 최대 길이(바이트). */
    private static final int MAX_SIZE_LINE_BYTES = 1024;

    /** 트레일러 헤더의 최대 줄 수. */
    private static final int MAX_TRAILER_LINES = 50;

    /** 소켓에서 읽는 원본 스트림. */
    private final InputStream in;

    /** 현재 조각에서 아직 읽지 않은 바이트 수. */
    private long remainingInChunk;

    /** 마지막 조각(크기 0)까지 읽었으면 true. */
    private boolean finished;

    /**
     * chunked 본문을 푸는 스트림을 만든다.
     *
     * @param in 소켓에서 읽는 원본 스트림
     */
    ChunkedInputStream(InputStream in) {
        this.in = in;
    }

    /**
     * 본문에서 한 바이트를 읽는다.
     *
     * @return 읽은 바이트(0~255). 본문을 다 읽었으면 -1.
     * @throws IOException 읽기에 실패했거나 연결이 끊긴 경우
     */
    @Override
    public int read() throws IOException {
        byte[] one = new byte[1];
        int n = read(one, 0, 1);
        return n < 0 ? -1 : one[0] & 0xFF;
    }

    /**
     * 본문에서 여러 바이트를 읽는다.
     *
     * @param buffer 읽은 내용을 담을 배열
     * @param offset 배열에서 담기 시작할 위치
     * @param length 읽을 최대 바이트 수
     * @return 실제로 읽은 바이트 수. 본문을 다 읽었으면 -1.
     * @throws HttpException        chunked 형식이 잘못된 경우 (400)
     * @throws ClientAbortException 본문을 다 받기 전에 연결이 끊긴 경우
     * @throws IOException          읽기에 실패한 경우
     */
    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
        if (length == 0) {
            return 0;
        }
        if (finished) {
            return -1;
        }
        if (remainingInChunk == 0) {
            readChunkHeader();
            if (finished) {
                return -1;
            }
        }
        int n = in.read(buffer, offset, (int) Math.min(length, remainingInChunk));
        if (n < 0) {
            throw new ClientAbortException(new EOFException("요청 본문을 다 받기 전에 연결이 끊겼습니다."));
        }
        remainingInChunk -= n;
        if (remainingInChunk == 0) {
            readChunkEnd();
        }
        return n;
    }

    /**
     * 다음 조각의 크기 줄을 읽는다. 크기가 0 이면 트레일러까지 읽고 본문 끝으로 표시한다.
     *
     * @throws IOException 읽기에 실패했거나 형식이 잘못된 경우
     */
    private void readChunkHeader() throws IOException {
        String line = LineReader.readLine(in, MAX_SIZE_LINE_BYTES, HttpStatus.BAD_REQUEST);
        if (line == null) {
            throw new ClientAbortException(new EOFException("요청 본문을 다 받기 전에 연결이 끊겼습니다."));
        }
        int semicolon = line.indexOf(';');
        String sizeText = (semicolon >= 0 ? line.substring(0, semicolon) : line).trim();
        if (sizeText.isEmpty() || sizeText.length() > 15) {
            throw new HttpException(HttpStatus.BAD_REQUEST, "chunked 본문의 형식이 올바르지 않습니다.");
        }
        long size;
        try {
            size = Long.parseLong(sizeText, 16);
        } catch (NumberFormatException e) {
            throw new HttpException(HttpStatus.BAD_REQUEST, "chunked 본문의 형식이 올바르지 않습니다.");
        }
        if (size < 0) {
            throw new HttpException(HttpStatus.BAD_REQUEST, "chunked 본문의 형식이 올바르지 않습니다.");
        }
        if (size == 0) {
            int lines = 0;
            while (true) {
                String trailer = LineReader.readLine(in, MAX_SIZE_LINE_BYTES, HttpStatus.BAD_REQUEST);
                if (trailer == null || trailer.isEmpty()) {
                    break;
                }
                if (++lines > MAX_TRAILER_LINES) {
                    throw new HttpException(HttpStatus.BAD_REQUEST, "chunked 본문의 형식이 올바르지 않습니다.");
                }
            }
            finished = true;
        } else {
            remainingInChunk = size;
        }
    }

    /**
     * 조각 내용 뒤에 붙는 줄 끝(CRLF)을 읽어 넘긴다.
     *
     * @throws IOException 읽기에 실패했거나 형식이 잘못된 경우
     */
    private void readChunkEnd() throws IOException {
        String line = LineReader.readLine(in, 2, HttpStatus.BAD_REQUEST);
        if (line == null) {
            throw new ClientAbortException(new EOFException("요청 본문을 다 받기 전에 연결이 끊겼습니다."));
        }
        if (!line.isEmpty()) {
            throw new HttpException(HttpStatus.BAD_REQUEST, "chunked 본문의 형식이 올바르지 않습니다.");
        }
    }

    /**
     * 아무 일도 하지 않는다. 소켓은 연결 처리기가 닫는다.
     */
    @Override
    public void close() {
        // 소켓 스트림은 닫지 않는다.
    }
}
