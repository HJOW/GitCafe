package org.duckdns.hjow.gitcafe.util;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * 입출력 관련 공통 유틸리티 클래스.
 */
public final class IoUtil {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private IoUtil() {
    }

    /**
     * 입력 스트림을 끝까지 읽어 바이트 배열로 반환한다. 스트림은 닫지 않는다.
     *
     * @param in       읽을 스트림
     * @param maxBytes 읽을 최대 크기(바이트)
     * @return 읽은 내용. 내용이 최대 크기를 넘으면 null.
     * @throws IOException 읽기에 실패한 경우
     */
    public static byte[] readAll(InputStream in, int maxBytes) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(4096);
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) >= 0) {
            if (bytes.size() + n > maxBytes) {
                return null;
            }
            bytes.write(buffer, 0, n);
        }
        return bytes.toByteArray();
    }
}
