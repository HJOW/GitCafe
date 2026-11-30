package org.duckdns.hjow.gitcafe.web.account;

import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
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
 *
 * <p>자리 표시({닉네임}, {토큰} 등)는 화면 언어에 따라 달라진다. 화면에서는 {@link #commands(Lang, Shell, String, String, String, String, String, String)}
 * 와 {@link #tokenPlaceholder(Lang)} 같은 언어별 메소드를 쓴다. 언어를 받지 않는 메소드와 상수는 한국어 자리 표시를 쓴다.
 * 언어별 자리 표시 글자는 account 문구 묶음의 {@code account.guide.placeholder.*} 키에 있다.</p>
 */
public final class GitSetupGuide {

    /**
     * 명령을 실행할 셸의 종류.
     * 화면에 보여줄 이름은 {@code Web.label(request, shell)} 로 화면 언어에 맞게 찾는다. (문구 키 label.Shell.{값 이름})
     */
    public enum Shell {

        /** bash 셸. (Git Bash, Linux, macOS 의 터미널) */
        BASH("bash (Git Bash, Linux, macOS)"),

        /** Windows PowerShell 5.1 및 PowerShell 7. */
        POWERSHELL("PowerShell"),

        /** Windows 명령 프롬프트. */
        CMD("명령 프롬프트 (cmd)");

        /** 한국어 이름. (common_ko.properties 의 label.Shell.* 값과 같다) */
        private final String label;

        /**
         * 셸 종류를 정의한다.
         *
         * @param label 한국어 이름
         */
        Shell(String label) {
            this.label = label;
        }

        /**
         * 한국어 이름을 반환한다. 화면에는 화면 언어를 따르는 {@code Web.label(request, shell)} 을 쓴다.
         *
         * @return 셸 이름 (한국어)
         */
        public String getLabel() {
            return label;
        }
    }

    /** 닉네임이 없거나 쓸 수 없을 때 넣는 자리 표시. (한국어. account_ko.properties 의 값과 같다) */
    public static final String NICKNAME_PLACEHOLDER = "{닉네임}";

    /** 이메일이 없거나 쓸 수 없을 때 넣는 자리 표시. (한국어. account_ko.properties 의 값과 같다) */
    public static final String EMAIL_PLACEHOLDER = "{이메일}";

    /** 토큰이 발급되지 않았을 때 넣는 자리 표시. (한국어. account_ko.properties 의 값과 같다) */
    public static final String TOKEN_PLACEHOLDER = "{토큰}";

    /** 저장소 고유ID 자리 표시. (한국어. account_ko.properties 의 값과 같다) */
    public static final String REPO_PLACEHOLDER = "{저장소고유ID}";

    /** 언어별 자리 표시 문구 키의 앞부분. 뒤에 nickname, email, token, repo 를 붙인다. */
    private static final String PLACEHOLDER_KEY = "account.guide.placeholder.";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private GitSetupGuide() {
    }

    /**
     * 닉네임 자리 표시를 화면 언어로 반환한다.
     *
     * @param lang 화면 언어. null 이면 기본 언어.
     * @return 자리 표시 (예: 한국어 {닉네임}, 영어 {nickname})
     */
    public static String nicknamePlaceholder(Lang lang) {
        return placeholder(lang, "nickname", NICKNAME_PLACEHOLDER);
    }

    /**
     * 이메일 자리 표시를 화면 언어로 반환한다.
     *
     * @param lang 화면 언어. null 이면 기본 언어.
     * @return 자리 표시 (예: 한국어 {이메일}, 영어 {email})
     */
    public static String emailPlaceholder(Lang lang) {
        return placeholder(lang, "email", EMAIL_PLACEHOLDER);
    }

    /**
     * 토큰 자리 표시를 화면 언어로 반환한다.
     *
     * @param lang 화면 언어. null 이면 기본 언어.
     * @return 자리 표시 (예: 한국어 {토큰}, 영어 {token})
     */
    public static String tokenPlaceholder(Lang lang) {
        return placeholder(lang, "token", TOKEN_PLACEHOLDER);
    }

    /**
     * 저장소 고유ID 자리 표시를 화면 언어로 반환한다.
     *
     * @param lang 화면 언어. null 이면 기본 언어.
     * @return 자리 표시 (예: 한국어 {저장소고유ID}, 영어 {repositoryId})
     */
    public static String repoPlaceholder(Lang lang) {
        return placeholder(lang, "repo", REPO_PLACEHOLDER);
    }

    /**
     * 셸에서 그대로 실행할 수 있는 git 설정 명령을 만든다. 자리 표시는 한국어(상수 값)로 넣는다.
     * 화면에 보여줄 때는 화면 언어를 받는 {@link #commands(Lang, Shell, String, String, String, String, String, String)} 를 쓴다.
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
        return commands(Lang.KO, shell, server, nickname, email, userId, token, repoId);
    }

    /**
     * 셸에서 그대로 실행할 수 있는 git 설정 명령을 만든다. 값이 없을 때 넣는 자리 표시는 화면 언어로 쓴다.
     * 사용법: {@code GitSetupGuide.commands(Web.lang(request), Shell.BASH, server, nickname, email, userId, token, null)}
     *
     * @param lang     자리 표시에 쓸 화면 언어. null 이면 기본 언어.
     * @param shell    셸 종류
     * @param server   GitCafe 기본 주소 (예: http://192.168.0.10:8080, 끝에 / 없음)
     * @param nickname 닉네임. null 이면 자리 표시를 넣는다.
     * @param email    이메일. null 이거나 비어 있으면 자리 표시를 넣는다.
     * @param userId   로그인 ID
     * @param token    git 토큰. null 이면 자리 표시를 넣는다.
     * @param repoId   clone 할 저장소의 고유ID. null 이면 자리 표시를 넣는다.
     * @return 명령 목록 (줄바꿈으로 구분, 마지막 줄 뒤에도 줄바꿈)
     */
    public static String commands(Lang lang, Shell shell, String server, String nickname, String email, String userId,
            String token, String repoId) {
        String name = safeOrPlaceholder(nickname, nicknamePlaceholder(lang));
        String mail = safeOrPlaceholder(email, emailPlaceholder(lang));
        String key = "credential." + server + ".helper";
        String helper = "!f() { echo username=" + userId + "; echo password="
                + (token == null ? tokenPlaceholder(lang) : token) + "; }; f";
        String cloneUrl = server + "/git/" + (repoId == null ? repoPlaceholder(lang) : repoId) + ".git";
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
     * 자리 표시를 화면 언어로 찾는다. 한국어이면 상수 값을 그대로 쓰고, 그 밖의 언어는 account 문구 묶음에서 찾는다.
     *
     * @param lang   화면 언어. null 이면 기본 언어.
     * @param name   문구 키의 마지막 부분 (nickname, email, token, repo)
     * @param korean 한국어 자리 표시 (상수)
     * @return 자리 표시
     */
    private static String placeholder(Lang lang, String name, String korean) {
        Lang target = lang == null ? Lang.DEFAULT : lang;
        if (target == Lang.KO) {
            return korean;
        }
        return Messages.get(target, PLACEHOLDER_KEY + name);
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
