package org.duckdns.hjow.gitcafe.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.util.IoUtil;

/**
 * 배포물에 포함된 라이선스 원문만 바닥글의 라이선스 창에 제공한다.
 */
final class LicenseHandler implements HttpHandler {

    /** 라이선스 원문 하나를 읽을 수 있는 최대 크기. */
    private static final int MAX_LICENSE_BYTES = 256 * 1024;

    /**
     * 라이선스 문서 요청 처리기를 만든다.
     */
    LicenseHandler() {
    }

    /**
     * 고정된 문서 목록에서 원문을 찾아 UTF-8 일반 텍스트로 보낸다.
     *
     * @param request 라이선스 이름을 담은 요청
     * @param response 원문을 보낼 응답
     * @throws IOException 원문을 읽거나 전송하지 못한 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws IOException {
        String path;
        Charset charset = StandardCharsets.UTF_8;
        switch (request.getPathVariable("name")) {
            case "gitcafe":
                path = "/META-INF/LICENSE";
                break;
            case "h2":
                path = "/META-INF/licenses/H2-LICENSE.txt";
                break;
            case "jgit":
                path = "/META-INF/licenses/JGit-about.html";
                charset = StandardCharsets.ISO_8859_1;
                break;
            case "javaewah":
                path = "/META-INF/licenses/JavaEWAH-LICENSE.txt";
                break;
            case "slf4j":
                path = "/META-INF/licenses/SLF4J-LICENSE.txt";
                break;
            case "commonmark":
                path = "/META-INF/licenses/commonmark-java-LICENSE.txt";
                break;
            default:
                throw new HttpException(HttpStatus.NOT_FOUND, null);
        }
        try (InputStream in = LicenseHandler.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IOException("배포물에 라이선스 문서가 없습니다. " + path);
            }
            byte[] content = IoUtil.readAll(in, MAX_LICENSE_BYTES);
            if (content == null) {
                throw new IOException("라이선스 문서 크기 제한을 넘었습니다. " + path);
            }
            response.setHeader("Cache-Control", "public, max-age=3600");
            response.sendText(HttpStatus.OK, new String(content, charset));
        }
    }
}
