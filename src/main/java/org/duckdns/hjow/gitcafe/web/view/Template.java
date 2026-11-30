package org.duckdns.hjow.gitcafe.web.view;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
import org.duckdns.hjow.gitcafe.util.IoUtil;

/**
 * 클래스패스의 HTML 조각 파일에 값을 채워 넣는 단순한 템플릿.
 *
 * <p>템플릿 파일은 {@code src/main/resources/org/duckdns/hjow/gitcafe/web/templates/} 아래에 UTF-8 로 둔다.
 * 파일 안에서 값이 들어갈 자리는 두 가지 방식으로 표시한다.</p>
 * <ul>
 *   <li><code>{{이름}}</code> : 값을 HTML 이스케이프해서 넣는다. 사용자 입력 등 일반 값은 모두 이 방식을 쓴다.</li>
 *   <li><code>{{{이름}}}</code> : 값을 그대로 넣는다. 이미 완성된 HTML(다른 템플릿의 결과 등)을 넣을 때만 쓴다.</li>
 *   <li><code>{{#문구키}}</code> : 화면 언어의 문구({@link Messages})를 HTML 이스케이프해서 넣는다. 화면에 보이는 고정 글자는 모두 이 방식으로 쓴다.</li>
 * </ul>
 * <p>이름과 문구 키에는 영문, 숫자, 언더바, 점을 쓸 수 있다. 값이 없는 자리는 빈 문자열로 채워진다.</p>
 *
 * <p>사용법</p>
 * <pre>
 * Map&lt;String, String&gt; values = new HashMap&lt;String, String&gt;();
 * values.put("title", "제목");
 * String html = Template.load("error.html").render(values, Web.lang(request));
 * </pre>
 *
 * <p>한 번 읽은 템플릿은 메모리에 보관하므로, 파일을 고치면 프로그램을 다시 시작해야 반영된다.</p>
 */
public final class Template {

    /** 템플릿 파일이 들어 있는 클래스패스 위치. */
    private static final String BASE_PATH = "/org/duckdns/hjow/gitcafe/web/templates/";

    /** 템플릿 파일 하나의 최대 크기(바이트). */
    private static final int MAX_TEMPLATE_BYTES = 1024 * 1024;

    /** 읽어서 해석해 둔 템플릿. (파일 이름 → 템플릿) */
    private static final ConcurrentHashMap<String, Template> CACHE = new ConcurrentHashMap<String, Template>();

    /** 조각 종류: 그대로 출력하는 글자. */
    private static final int LITERAL = 0;

    /** 조각 종류: 이스케이프해서 넣는 값. */
    private static final int ESCAPED = 1;

    /** 조각 종류: 그대로 넣는 값. */
    private static final int RAW = 2;

    /** 조각 종류: 화면 언어의 문구 (이스케이프해서 넣음). */
    private static final int MESSAGE = 3;

    /** 템플릿을 해석한 결과. 고정 글자와 값 자리가 순서대로 들어 있다. */
    private final List<Part> parts;

    /** 고정 글자 부분의 전체 길이. 결과 문자열의 크기를 미리 잡는 데 쓴다. */
    private final int literalLength;

    /**
     * 템플릿 원문을 해석해 객체를 만든다.
     *
     * @param name   템플릿 파일 이름 (오류 메시지에 쓴다)
     * @param source 템플릿 원문
     * @throws IllegalStateException 값 자리의 표기가 잘못된 경우
     */
    private Template(String name, String source) {
        List<Part> parsed = new ArrayList<Part>();
        int total = 0;
        int position = 0;
        int length = source.length();
        while (position < length) {
            int open = source.indexOf("{{", position);
            if (open < 0) {
                parsed.add(new Part(LITERAL, source.substring(position)));
                total += length - position;
                break;
            }
            if (open > position) {
                parsed.add(new Part(LITERAL, source.substring(position, open)));
                total += open - position;
            }
            boolean raw = source.startsWith("{{{", open);
            String closer = raw ? "}}}" : "}}";
            int start = open + (raw ? 3 : 2);
            int close = source.indexOf(closer, start);
            if (close < 0) {
                throw new IllegalStateException("템플릿 " + name + " 에 닫히지 않은 값 자리가 있습니다.");
            }
            String key = source.substring(start, close).trim();
            boolean message = !raw && key.startsWith("#");
            if (message) {
                key = key.substring(1);
            }
            if (!key.matches("[A-Za-z0-9_.]+")) {
                throw new IllegalStateException("템플릿 " + name + " 의 값 이름이 올바르지 않습니다: " + key);
            }
            parsed.add(new Part(message ? MESSAGE : raw ? RAW : ESCAPED, key));
            position = close + closer.length();
        }
        this.parts = parsed;
        this.literalLength = total;
    }

    /**
     * 템플릿 파일을 읽어 온다. 이미 읽은 적이 있으면 보관해 둔 것을 반환한다.
     *
     * @param name 템플릿 파일 이름 (예: "layout.html"). 코드에 고정된 이름만 넘기고, 사용자 입력을 넘기지 않는다.
     * @return 템플릿
     * @throws IllegalStateException 파일이 없거나 읽지 못한 경우
     */
    public static Template load(String name) {
        Template cached = CACHE.get(name);
        if (cached != null) {
            return cached;
        }
        if (name == null || !name.matches("[A-Za-z0-9_\\-]+(/[A-Za-z0-9_\\-]+)*\\.html")) {
            throw new IllegalStateException("템플릿 이름이 올바르지 않습니다: " + name);
        }
        String source;
        try (InputStream in = Template.class.getResourceAsStream(BASE_PATH + name)) {
            if (in == null) {
                throw new IllegalStateException("템플릿 파일이 없습니다: " + name);
            }
            byte[] bytes = IoUtil.readAll(in, MAX_TEMPLATE_BYTES);
            if (bytes == null) {
                throw new IllegalStateException("템플릿 파일이 너무 큽니다: " + name);
            }
            source = new String(bytes, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("템플릿 파일을 읽지 못했습니다: " + name, e);
        }
        Template template = new Template(name, source);
        CACHE.put(name, template);
        return template;
    }

    /**
     * 값 자리에 값을 채워 완성된 문자열을 만든다. 문구 자리는 기본 언어(한국어)로 채운다.
     *
     * @param values 값 이름 → 값. null 이면 모든 자리를 빈 문자열로 채운다.
     * @return 완성된 HTML 문자열
     */
    public String render(Map<String, String> values) {
        return render(values, Lang.DEFAULT);
    }

    /**
     * 값 자리에 값을, 문구 자리에 지정한 언어의 문구를 채워 완성된 문자열을 만든다.
     *
     * @param values 값 이름 → 값. null 이면 모든 자리를 빈 문자열로 채운다.
     * @param lang   문구 자리({{#키}})에 쓸 언어
     * @return 완성된 HTML 문자열
     */
    public String render(Map<String, String> values, Lang lang) {
        StringBuilder sb = new StringBuilder(literalLength + 256);
        for (Part part : parts) {
            if (part.type == LITERAL) {
                sb.append(part.text);
                continue;
            }
            if (part.type == MESSAGE) {
                sb.append(Html.escape(Messages.get(lang, part.text)));
                continue;
            }
            String value = values == null ? null : values.get(part.text);
            if (value == null) {
                continue;
            }
            sb.append(part.type == RAW ? value : Html.escape(value));
        }
        return sb.toString();
    }

    /**
     * 템플릿을 이루는 조각 하나. 고정 글자이거나 값이 들어갈 자리이다.
     */
    private static final class Part {

        /** 조각 종류. ({@link #LITERAL}, {@link #ESCAPED}, {@link #RAW}, {@link #MESSAGE}) */
        private final int type;

        /** 고정 글자이면 그 내용, 값 자리이면 값의 이름, 문구 자리이면 문구 키. */
        private final String text;

        /**
         * 조각을 만든다.
         *
         * @param type 조각 종류
         * @param text 고정 글자 내용 또는 값의 이름
         */
        Part(int type, String text) {
            this.type = type;
            this.text = text;
        }
    }
}
