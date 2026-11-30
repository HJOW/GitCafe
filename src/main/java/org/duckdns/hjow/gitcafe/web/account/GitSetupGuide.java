package org.duckdns.hjow.gitcafe.web.account;

import org.duckdns.hjow.gitcafe.util.Validators;

/**
 * 정보수정 화면에 보여줄 git 설정 명령(PROGRESS.md 1.5 절)을 셸 종류별로 만드는 클래스.
 *
 * <p>명령 순서: user.name, user.email, 이전 helper 지우기, helper 목록 비우기, GitCafe 전용 helper 등록, clone.
 * helper 는 GitCafe 서버 주소에만 적용되며, git 이 물어보면 ID 와 토큰을 출력한다.</p>
 *
 * <p>셸별 차이 (실제 셸에서 확인함)</p>
 * <ul>
 *   <li>bash: 값은 작은따옴표로 감싼다. 빈 값은 {@code ""} 로 넘긴다.</li>
 *   <li>PowerShell: 값은 작은따옴표로 감싼다. 새 인자 전달 방식에서는 빈 문자열을 직접 넘기고,
 *       Windows PowerShell 5.1 등 기존 방식에서는 중지 구문 {@code --%} 를 쓴다.</li>
 *   <li>cmd: 값은 큰따옴표로 감싼다.</li>
 * </ul>
 *
 * <p>닉네임과 이메일은 {@link Validators#SHELL_UNSAFE} 기호를 쓸 수 없으므로 따옴표 안에 그대로 넣어도 안전하다.
 * 그래도 그런 기호가 들어 있으면(규칙이 생기기 전의 값 등) 그 값 대신 자리 표시를 넣는다.</p>
 */
public final class GitSetupGuide {

    /**
     * 명령을 실행할 셸의 종류.
     */
    public enum Shell {

        /** bash 셸. (Git Bash, Linux, macOS 의 터미널) */
        BASH("bash (Git Bash, Linux, macOS)"),

        /** Windows PowerShell 5.1 및 PowerShell 7. */
        POWERSHELL("PowerShell"),

        /** Windows 명령 프롬프트. */
        CMD("명령 프롬프트 (cmd)");

        /** 화면에 보여줄 이름. */
        private final String label;

        /**
         * 셸 종류를 정의한다.
         *
         * @param label 화면에 보여줄 이름
         */
        Shell(String label) {
            this.label = label;
        }

        /**
         * 화면에 보여줄 이름을 반환한다.
         *
         * @return 셸 이름
         */
        public String getLabel() {
            return label;
        }
    }

    /** 닉네임이 없거나 쓸 수 없을 때 넣는 자리 표시. */
    public static final String NICKNAME_PLACEHOLDER = "{닉네임}";

    /** 이메일이 없거나 쓸 수 없을 때 넣는 자리 표시. */
    public static final String EMAIL_PLACEHOLDER = "{이메일}";

    /** 토큰이 발급되지 않았을 때 넣는 자리 표시. */
    public static final String TOKEN_PLACEHOLDER = "{토큰}";

    /** 저장소 고유ID 자리 표시. */
    public static final String REPO_PLACEHOLDER = "{저장소고유ID}";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private GitSetupGuide() {
    }

    /**
     * 셸에서 그대로 실행할 수 있는 git 설정 명령을 만든다.
     *
     * @param shell    셸 종류
     * @param server   GitCafe 기본 주소 (예: http://192.168.0.10:8080, 끝에 / 없음)
     * @param nickname 닉네임. null 이면 자리 표시를 넣는다.
     * @param email    이메일. null 이거나 비어 있으면 자리 표시를 넣는다.
     * @param userId   로그인 ID
     * @param token    git 토큰. null 이면 자리 표시를 넣는다.
     * @param repoId   clone 할 저장소의 고유ID. null 이면 자리 표시를 넣는다.
     * @return 명령 목록 (줄바꿈으로 구분, 마지막 줄 뒤에도 줄바꿈)
     */
    public static String commands(Shell shell, String server, String nickname, String email, String userId,
            String token, String repoId) {
        String name = safeOrPlaceholder(nickname, NICKNAME_PLACEHOLDER);
        String mail = safeOrPlaceholder(email, EMAIL_PLACEHOLDER);
        String key = "credential." + server + ".helper";
        String helper = "!f() { echo username=" + userId + "; echo password="
                + (token == null ? TOKEN_PLACEHOLDER : token) + "; }; f";
        String cloneUrl = server + "/git/" + (repoId == null ? REPO_PLACEHOLDER : repoId) + ".git";
        StringBuilder sb = new StringBuilder(512);
        sb.append("git config --global user.name ").append(quote(shell, name)).append('\n');
        sb.append("git config --global user.email ").append(quote(shell, mail)).append('\n');
        sb.append("git config --global --unset-all ").append(quote(shell, key)).append('\n');
        if (shell == Shell.POWERSHELL) {
            sb.append("if ((Get-Variable PSNativeCommandArgumentPassing -ValueOnly -ErrorAction SilentlyContinue)"
                    + " -in 'Standard', 'Windows') {\n");
            sb.append("    git config --global --add ").append(quote(shell, key)).append(" ''\n");
            sb.append("} else {\n");
            sb.append("    git --% config --global --add ").append(key).append(" \"\"\n");
            sb.append("}\n");
        } else {
            sb.append("git config --global --add ").append(quote(shell, key)).append(" \"\"\n");
        }
        sb.append("git config --global --add ").append(quote(shell, key)).append(' ').append(quote(shell, helper))
                .append('\n');
        sb.append("git clone ").append(quote(shell, cloneUrl)).append('\n');
        return sb.toString();
    }

    /**
     * 셸에 맞는 따옴표로 값을 감싼다. 값에는 따옴표가 들어 있지 않아야 한다.
     *
     * @param shell 셸 종류
     * @param value 감쌀 값
     * @return 따옴표로 감싼 값
     */
    private static String quote(Shell shell, String value) {
        return shell == Shell.CMD ? "\"" + value + "\"" : "'" + value + "'";
    }

    /**
     * 값이 비어 있거나 셸에 넣기 위험한 기호가 있으면 자리 표시를 돌려준다.
     *
     * @param value       값
     * @param placeholder 자리 표시
     * @return 그대로 쓸 수 있는 값 또는 자리 표시
     */
    private static String safeOrPlaceholder(String value, String placeholder) {
        if (value == null || value.isEmpty()) {
            return placeholder;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Validators.SHELL_UNSAFE.indexOf(c) >= 0 || Character.isISOControl(c)) {
                return placeholder;
            }
        }
        return value;
    }
}
