package org.duckdns.hjow.gitcafe.repo;

import org.duckdns.hjow.gitcafe.i18n.Msg;

/**
 * 저장소 생성이나 삭제를 사용자가 고칠 수 있는 이유로 할 수 없을 때 던지는 예외. (예: 고유ID 중복, 저장소 사용 중)
 *
 * <p>안내 문구는 {@link #getMsg()} 로 꺼내 화면 언어로 바꾼다. ({@code Web.t(request, e.getMsg())})
 * 예외 메시지({@link #getMessage()})는 기본 언어(한국어) 문구이며 로그에 쓴다. 내부 정보(경로, SQL 등)를 넣지 않는다.</p>
 */
public class RepoException extends Exception {

    /** 직렬화 버전. */
    private static final long serialVersionUID = 1L;

    /** 화면에 보여줄 안내 문구. */
    private final transient Msg msg;

    /**
     * 화면에 보여줄 안내 문구로 예외를 만든다.
     *
     * @param msg 안내 문구
     */
    public RepoException(Msg msg) {
        super(msg.toString());
        this.msg = msg;
    }

    /**
     * 화면에 보여줄 안내 문구를 반환한다.
     *
     * @return 안내 문구
     */
    public Msg getMsg() {
        return msg;
    }
}
