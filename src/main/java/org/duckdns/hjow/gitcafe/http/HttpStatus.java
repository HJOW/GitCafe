package org.duckdns.hjow.gitcafe.http;

/**
 * GitCafe 가 사용하는 HTTP 상태 코드 상수와 상태 문구를 모아 둔 클래스.
 *
 * <p>사용법: {@code response.setStatus(HttpStatus.NOT_FOUND)} 처럼 상수를 쓰고,
 * 상태 줄에 들어갈 영문 문구는 {@link #reason(int)} 으로 얻는다.</p>
 */
public final class HttpStatus {

    /** 100 Continue. 요청 본문을 보내도 된다는 중간 응답. */
    public static final int CONTINUE = 100;

    /** 200 OK. 정상 처리. */
    public static final int OK = 200;

    /** 204 No Content. 정상 처리했고 본문이 없음. */
    public static final int NO_CONTENT = 204;

    /** 302 Found. 임시 이동. */
    public static final int FOUND = 302;

    /** 303 See Other. POST 처리 후 다른 주소를 GET 으로 열게 할 때 쓴다. */
    public static final int SEE_OTHER = 303;

    /** 304 Not Modified. 캐시된 내용을 그대로 써도 됨. */
    public static final int NOT_MODIFIED = 304;

    /** 400 Bad Request. 요청 형식이 잘못됨. */
    public static final int BAD_REQUEST = 400;

    /** 401 Unauthorized. 인증이 필요함. */
    public static final int UNAUTHORIZED = 401;

    /** 403 Forbidden. 권한이 없음. */
    public static final int FORBIDDEN = 403;

    /** 404 Not Found. 대상이 없음. */
    public static final int NOT_FOUND = 404;

    /** 405 Method Not Allowed. 해당 경로에서 지원하지 않는 메소드. */
    public static final int METHOD_NOT_ALLOWED = 405;

    /** 413 Payload Too Large. 요청 본문이 허용 크기를 넘음. */
    public static final int PAYLOAD_TOO_LARGE = 413;

    /** 414 URI Too Long. 요청 줄이 허용 길이를 넘음. */
    public static final int URI_TOO_LONG = 414;

    /** 415 Unsupported Media Type. 지원하지 않는 본문 형식 또는 인코딩. */
    public static final int UNSUPPORTED_MEDIA_TYPE = 415;

    /** 431 Request Header Fields Too Large. 요청 헤더가 허용 크기를 넘음. */
    public static final int REQUEST_HEADER_FIELDS_TOO_LARGE = 431;

    /** 500 Internal Server Error. 서버 처리 중 오류. */
    public static final int INTERNAL_SERVER_ERROR = 500;

    /** 501 Not Implemented. 지원하지 않는 기능. */
    public static final int NOT_IMPLEMENTED = 501;

    /** 503 Service Unavailable. 일시적으로 처리할 수 없음. */
    public static final int SERVICE_UNAVAILABLE = 503;

    /** 505 HTTP Version Not Supported. 지원하지 않는 HTTP 버전. */
    public static final int HTTP_VERSION_NOT_SUPPORTED = 505;

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private HttpStatus() {
    }

    /**
     * 상태 코드에 해당하는 영문 상태 문구를 반환한다. 응답의 상태 줄을 만들 때 쓴다.
     *
     * @param status 상태 코드
     * @return 상태 문구. 모르는 코드이면 "Unknown".
     */
    public static String reason(int status) {
        switch (status) {
            case CONTINUE: return "Continue";
            case OK: return "OK";
            case NO_CONTENT: return "No Content";
            case FOUND: return "Found";
            case SEE_OTHER: return "See Other";
            case NOT_MODIFIED: return "Not Modified";
            case BAD_REQUEST: return "Bad Request";
            case UNAUTHORIZED: return "Unauthorized";
            case FORBIDDEN: return "Forbidden";
            case NOT_FOUND: return "Not Found";
            case METHOD_NOT_ALLOWED: return "Method Not Allowed";
            case PAYLOAD_TOO_LARGE: return "Payload Too Large";
            case URI_TOO_LONG: return "URI Too Long";
            case UNSUPPORTED_MEDIA_TYPE: return "Unsupported Media Type";
            case REQUEST_HEADER_FIELDS_TOO_LARGE: return "Request Header Fields Too Large";
            case INTERNAL_SERVER_ERROR: return "Internal Server Error";
            case NOT_IMPLEMENTED: return "Not Implemented";
            case SERVICE_UNAVAILABLE: return "Service Unavailable";
            case HTTP_VERSION_NOT_SUPPORTED: return "HTTP Version Not Supported";
            default: return "Unknown";
        }
    }

    /**
     * 본문을 가질 수 없는 상태 코드인지 확인한다. (1xx, 204, 304)
     *
     * @param status 상태 코드
     * @return 본문을 보내면 안 되는 상태 코드이면 true
     */
    public static boolean isBodyless(int status) {
        return (status >= 100 && status < 200) || status == NO_CONTENT || status == NOT_MODIFIED;
    }
}
