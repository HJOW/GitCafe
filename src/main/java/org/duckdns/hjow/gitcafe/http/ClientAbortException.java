package org.duckdns.hjow.gitcafe.http;

import java.io.IOException;

/**
 * 클라이언트와의 소켓 통신 자체가 실패했음을 알리는 예외. (연결 끊김, 읽기 시간 초과 등)
 *
 * <p>서버 내부의 파일이나 DB 입출력 오류와 구분하기 위한 것이다.
 * 이 예외는 서버 잘못이 아니므로 오류 로그로 남기지 않고, 해당 연결만 조용히 닫는다.</p>
 */
public class ClientAbortException extends IOException {

    /** 직렬화 버전. */
    private static final long serialVersionUID = 1L;

    /**
     * 원인이 된 입출력 예외를 감싸서 예외를 만든다.
     *
     * @param cause 소켓에서 발생한 원래 예외
     */
    public ClientAbortException(IOException cause) {
        super(cause == null ? "client aborted" : String.valueOf(cause.getMessage()), cause);
    }

    /**
     * 주어진 예외 또는 그 원인들 가운데 클라이언트 통신 실패가 있는지 확인한다.
     * 라이브러리가 입출력 예외를 다른 예외로 감싸서 던지는 경우에도 판별할 수 있다.
     *
     * @param error 확인할 예외. null 일 수 있다.
     * @return 원인 사슬에 {@link ClientAbortException} 이 있으면 true
     */
    public static boolean isCausedBy(Throwable error) {
        Throwable current = error;
        int depth = 0;
        while (current != null && depth < 20) {
            if (current instanceof ClientAbortException) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }
}
