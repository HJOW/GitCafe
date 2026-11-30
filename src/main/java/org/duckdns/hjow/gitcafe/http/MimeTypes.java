package org.duckdns.hjow.gitcafe.http;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 파일 확장자에 해당하는 Content-Type 을 알려주는 유틸리티 클래스.
 *
 * <p>정적 리소스(CSS, JS, 이미지 등)를 내려보낼 때 쓴다. 등록되지 않은 확장자는 제공하지 않는 것으로 취급한다.</p>
 */
public final class MimeTypes {

    /** 확장자(소문자, 점 제외) → Content-Type. */
    private static final Map<String, String> TYPES = new HashMap<String, String>();

    static {
        TYPES.put("css", "text/css; charset=UTF-8");
        TYPES.put("js", "text/javascript; charset=UTF-8");
        TYPES.put("html", "text/html; charset=UTF-8");
        TYPES.put("txt", "text/plain; charset=UTF-8");
        TYPES.put("json", "application/json; charset=UTF-8");
        TYPES.put("svg", "image/svg+xml");
        TYPES.put("png", "image/png");
        TYPES.put("jpg", "image/jpeg");
        TYPES.put("jpeg", "image/jpeg");
        TYPES.put("gif", "image/gif");
        TYPES.put("ico", "image/x-icon");
        TYPES.put("woff", "font/woff");
        TYPES.put("woff2", "font/woff2");
    }

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private MimeTypes() {
    }

    /**
     * 파일 이름의 확장자에 해당하는 Content-Type 을 반환한다.
     *
     * @param fileName 파일 이름 또는 경로
     * @return Content-Type. 확장자가 없거나 등록되지 않은 확장자이면 null.
     */
    public static String forFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        int slash = Math.max(fileName.lastIndexOf('/'), fileName.lastIndexOf('\\'));
        int dot = fileName.lastIndexOf('.');
        if (dot <= slash + 1 || dot == fileName.length() - 1) {
            return null;
        }
        return TYPES.get(fileName.substring(dot + 1).toLowerCase(Locale.ROOT));
    }
}
