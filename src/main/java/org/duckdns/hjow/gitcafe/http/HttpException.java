package org.duckdns.hjow.gitcafe.http;

/**
 * 특정 HTTP 상태 코드로 응답해야 하는 상황을 알리는 예외.
 *
 * <p>요청 파싱 단계나 핸들러에서 던지면 상위 처리기가 해당 상태 코드의 오류 응답을 만든다.
 * 예: {@code throw new HttpException(HttpStatus.NOT_FOUND, "저장소를 찾을 수 없습니다.");}</p>
 *
 * <p>화면 언어에 맞춰 바꿔 보여줄 문구는 {@link #localized(int, String, Object...)} 로 문구 키를 넘긴다.
 * 예: {@code throw HttpException.localized(HttpStatus.NOT_FOUND, "repo.notFound");} 오류 화면이 요청의 언어로 바꾼다.</p>
 *
 * <p>메시지는 사용자 화면에 그대로 보일 수 있으므로 내부 정보(경로, SQL, 토큰 등)를 넣지 않는다.
 * 응답에 함께 넣을 헤더가 있으면 {@link #header(String, String)} 로 추가한다. (예: 405 의 Allow)</p>
 */
public class HttpException extends RuntimeException {

    /** 직렬화 버전. */
    private static final long serialVersionUID = 1L;

    /** 응답할 HTTP 상태 코드. */
    private final int status;

    /** 오류 응답에 함께 넣을 헤더. */
    private final transient HttpHeaders headers = new HttpHeaders();

    /** 화면 언어로 바꿀 문구 키. 메시지를 그대로 보여줄 예외이면 null. */
    private String messageKey;

    /** 문구 키의 {0}, {1} ... 자리에 넣을 값. */
    private transient Object[] messageArgs = new Object[0];

    /**
     * 상태 코드와 사용자에게 보여줄 메시지로 예외를 만든다.
     *
     * @param status  응답할 HTTP 상태 코드
     * @param message 사용자에게 보여줄 메시지
     */
    public HttpException(int status, String message) {
        super(message);
        this.status = status;
    }

    /**
     * 상태 코드, 메시지, 원인 예외로 예외를 만든다.
     *
     * @param status  응답할 HTTP 상태 코드
     * @param message 사용자에게 보여줄 메시지
     * @param cause   원인 예외
     */
    public HttpException(int status, String message, Throwable cause) {
        super(message, cause);
        this.status = status;
    }

    /**
     * 화면 언어에 맞춰 바꿔 보여줄 문구 키로 예외를 만든다. 예외 메시지(로그용)는 문구 키이다.
     *
     * @param status 응답할 HTTP 상태 코드
     * @param key    문구 키 (예: "repo.notFound")
     * @param args   문구의 {0}, {1} ... 자리에 넣을 값
     * @return 예외
     */
    public static HttpException localized(int status, String key, Object... args) {
        HttpException e = new HttpException(status, key);
        e.messageKey = key;
        e.messageArgs = args == null ? new Object[0] : args.clone();
        return e;
    }

    /**
     * 화면 언어로 바꿀 문구 키를 반환한다.
     *
     * @return 문구 키. 메시지를 그대로 보여줄 예외이면 null.
     */
    public String getMessageKey() {
        return messageKey;
    }

    /**
     * 문구 키의 자리 값을 반환한다.
     *
     * @return 자리 값의 복사본
     */
    public Object[] getMessageArgs() {
        return messageArgs == null ? new Object[0] : messageArgs.clone();
    }

    /**
     * 응답할 HTTP 상태 코드를 반환한다.
     *
     * @return 상태 코드
     */
    public int getStatus() {
        return status;
    }

    /**
     * 오류 응답에 함께 넣을 헤더를 추가한다.
     *
     * @param name  헤더 이름
     * @param value 헤더 값
     * @return 이어서 호출할 수 있도록 이 예외 자신
     */
    public HttpException header(String name, String value) {
        headers.set(name, value);
        return this;
    }

    /**
     * 오류 응답에 함께 넣을 헤더들을 반환한다.
     *
     * @return 헤더 모음. 없으면 빈 모음.
     */
    public HttpHeaders getHeaders() {
        return headers;
    }
}
