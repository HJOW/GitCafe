package org.duckdns.hjow.gitcafe.http;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * 입력 스트림에서 HTTP 형식의 한 줄(CRLF 또는 LF 로 끝남)을 읽는 유틸리티 클래스.
 *
 * <p>요청 줄, 헤더 줄, chunked 본문의 크기 줄을 읽는 데 쓴다. 한 줄의 길이에 상한을 두어 메모리를 보호한다.
 * 바이트를 문자로 바꿀 때는 ISO-8859-1 을 써서 바이트 값이 그대로 보존되게 한다.</p>
 */
final class LineReader {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private LineReader() {
    }

    /**
     * 한 줄을 읽는다. 줄 끝의 CRLF 또는 LF 는 결과에 포함하지 않는다.
     *
     * @param in            입력 스트림. 버퍼링된 스트림이어야 성능이 나온다.
     * @param maxBytes      한 줄의 최대 길이(바이트)
     * @param tooLongStatus 최대 길이를 넘었을 때 던질 {@link HttpException} 의 상태 코드
     * @return 읽은 줄. 한 바이트도 읽기 전에 스트림이 끝났으면 null.
     * @throws ClientAbortException 줄 중간에 스트림이 끝난 경우
     * @throws HttpException        줄이 최대 길이를 넘은 경우
     * @throws IOException          읽기에 실패한 경우
     */
    static String readLine(InputStream in, int maxBytes, int tooLongStatus) throws IOException {
        ByteArrayOutputStream buffer = null;
        int count = 0;
        while (true) {
            int b = in.read();
            if (b < 0) {
                if (count == 0) {
                    return null;
                }
                throw new ClientAbortException(new EOFException("줄을 읽는 중에 연결이 끊겼습니다."));
            }
            count++;
            if (b == '\n') {
                break;
            }
            if (count > maxBytes) {
                throw new HttpException(tooLongStatus, "요청의 한 줄이 너무 깁니다.");
            }
            if (buffer == null) {
                buffer = new ByteArrayOutputStream(128);
            }
            buffer.write(b);
        }
        if (buffer == null) {
            return "";
        }
        byte[] bytes = buffer.toByteArray();
        int length = bytes.length;
        if (length > 0 && bytes[length - 1] == '\r') {
            length--;
        }
        return new String(bytes, 0, length, StandardCharsets.ISO_8859_1);
    }
}
