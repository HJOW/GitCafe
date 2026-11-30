package org.duckdns.hjow.gitcafe.repo;

/**
 * 저장소 생성이나 삭제를 사용자가 고칠 수 있는 이유로 할 수 없을 때 던지는 예외. (예: 고유ID 중복, 저장소 사용 중)
 *
 * <p>메시지는 화면에 그대로 보여주므로 내부 정보(경로, SQL 등)를 넣지 않는다.</p>
 */
public class RepoException extends Exception {

    /** 직렬화 버전. */
    private static final long serialVersionUID = 1L;

    /**
     * 화면에 보여줄 메시지로 예외를 만든다.
     *
     * @param message 화면에 보여줄 안내 문구
     */
    public RepoException(String message) {
        super(message);
    }
}
