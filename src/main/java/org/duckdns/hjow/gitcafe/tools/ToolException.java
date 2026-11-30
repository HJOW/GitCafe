package org.duckdns.hjow.gitcafe.tools;

import org.duckdns.hjow.gitcafe.i18n.Msg;

/**
 * 백업/복원 도구가 사용자에게 알리고 끝내야 하는 상황(파일 없음, GitCafe 실행 중, 잘못된 백업 파일 등)을 나타내는 예외.
 *
 * <p>안내 문구는 {@link #getMsg()} 로 꺼내 콘솔 언어로 바꿔 출력한다. ({@link BackupTool})</p>
 */
public final class ToolException extends Exception {

    /** 직렬화 버전. */
    private static final long serialVersionUID = 1L;

    /** 사용자에게 보여줄 안내 문구. */
    private final transient Msg msg;

    /**
     * 안내 문구로 예외를 만든다.
     *
     * @param key  문구 키 (tool_*.properties)
     * @param args 문구의 {0}, {1} ... 자리에 넣을 값
     */
    public ToolException(String key, Object... args) {
        this(null, key, args);
    }

    /**
     * 원인 예외와 안내 문구로 예외를 만든다.
     *
     * @param cause 원인 예외. 없으면 null.
     * @param key   문구 키 (tool_*.properties)
     * @param args  문구의 {0}, {1} ... 자리에 넣을 값
     */
    public ToolException(Throwable cause, String key, Object... args) {
        super(Msg.of(key, args).toString(), cause);
        this.msg = Msg.of(key, args);
    }

    /**
     * 사용자에게 보여줄 안내 문구를 반환한다.
     *
     * @return 안내 문구
     */
    public Msg getMsg() {
        return msg;
    }
}
