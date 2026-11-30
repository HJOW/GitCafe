package org.duckdns.hjow.gitcafe.config;

import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;

/**
 * 기동 매개변수를 해석한다. 도움말이나 사용법 오류는 홈 디렉토리를 만들기 전에 처리한다.
 */
public final class StartupOptions {

    /** 이 실행에서 요청한 포트. 지정하지 않았으면 null. */
    private Integer port;

    /** 사용법만 출력하도록 요청했는지 여부. */
    private boolean help;

    /**
     * 기본 매개변수로 시작한다. {@link #parse(String[], Lang)} 로 만든다.
     */
    private StartupOptions() {
    }

    /**
     * 기동 매개변수를 읽고 포트 형식과 범위를 확인한다.
     *
     * @param args 명령행 매개변수
     * @param lang 사용법 오류 문구의 언어
     * @return 해석한 매개변수
     * @throws IllegalArgumentException 매개변수가 잘못된 경우
     */
    public static StartupOptions parse(String[] args, Lang lang) {
        StartupOptions options = new StartupOptions();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("-h".equals(arg) || "--help".equals(arg)) {
                options.help = true;
                continue;
            }
            String value;
            if ("-p".equals(arg) || "--port".equals(arg)) {
                if (++i == args.length) {
                    throw new IllegalArgumentException(Messages.get(lang, "startup.portRequired"));
                }
                value = args[i];
            } else if (arg.startsWith("--port=")) {
                value = arg.substring("--port=".length());
            } else {
                throw new IllegalArgumentException(Messages.get(lang, "startup.unknownOption"));
            }
            if (options.port != null) {
                throw new IllegalArgumentException(Messages.get(lang, "startup.duplicatePort"));
            }
            try {
                if (value.isEmpty() || !value.matches("[0-9]+")) {
                    throw new NumberFormatException();
                }
                int parsed = Integer.parseInt(value);
                ServerConfig.requirePort(parsed);
                options.port = parsed;
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(Messages.get(lang, "startup.invalidPort"));
            }
        }
        return options;
    }

    /**
     * 명령행에 지정한 포트를 반환한다.
     *
     * @return 요청한 포트. 지정하지 않았으면 null.
     */
    public Integer getPort() {
        return port;
    }

    /**
     * 도움말만 출력할지 반환한다.
     *
     * @return 도움말이 요청되었으면 true
     */
    public boolean isHelp() {
        return help;
    }
}
