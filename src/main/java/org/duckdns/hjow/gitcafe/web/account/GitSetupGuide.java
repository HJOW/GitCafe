package org.duckdns.hjow.gitcafe.web.account;

import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
import org.duckdns.hjow.gitcafe.util.Validators;

/**
 * 정보수정 화면에 보여줄 git 설정 명령(PROGRESS.md 1.5 절, 1.12 절)을 셸 종류별로 만드는 클래스.
 *
 * <p>등록 범위에 따라 세 가지 명령을 만든다.</p>
 * <ul>
 *   <li>{@link #commands(Lang, Shell, String, String, String, String, String, String)}: 사용자 전역 설정(--global)에 등록하고 clone 한다.
 *       명령 순서: user.name, user.email, 이전 helper 지우기, helper 목록 비우기, GitCafe 전용 helper 등록, clone.</li>
 *   <li>{@link #cloneCommand(Lang, Shell, String, String, String, String, String, String)}: 전역 설정은 그대로 두고,
 *       clone 하면서 새 저장소의 설정(.git/config)에만 등록한다. ({@code git clone -c ...})</li>
 *   <li>{@link #localCommands(Lang, Shell, String, String, String, String, String)}: 이미 clone 한 저장소의 설정에만 등록한다.
 *       저장소 폴더 안에서 실행하며, 전역 명령에서 --global 과 clone 줄을 뺀 것과 같다.</li>
 * </ul>
 * <p>helper 는 GitCafe 서버 주소에만 적용되며, git 이 물어보면 ID 와 토큰을 출력한다.</p>
 *
 * <p>셸별 차이 (실제 셸에서 확인함)</p>
 * <ul>
 *   <li>bash: 값은 작은따옴표로 감싼다. 빈 값은 {@code ""} 로 넘긴다. 줄 이음 기호는 {@code \}.</li>
 *   <li>PowerShell: 값은 작은따옴표로 감싼다. 새 인자 전달 방식에서는 빈 문자열을 직접 넘기고,
 *       Windows PowerShell 5.1 등 기존 방식에서는 중지 구문 {@code --%} 를 쓴다. 줄 이음 기호는 {@code `}.</li>
 *   <li>cmd: 값은 큰따옴표로 감싼다. 줄 이음 기호는 {@code ^}.</li>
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

    /** 전역 설정에 쓰는 git config 옵션. (뒤에 공백 포함) */
    private static final String GLOBAL_OPTION = "--global ";

    /** 저장소 설정에 쓰는 git config 옵션. 저장소 폴더 안에서 옵션 없이 실행하면 그 저장소의 설정에 기록된다. */
    private static final String LOCAL_OPTION = "";

    /** 여러 줄로 나눈 clone 명령에서 둘째 줄부터 앞에 붙이는 들여쓰기. */
    private static final String CONTINUED_INDENT = "  ";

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
     * @param server   GitCafe 기본 주소 (예: http://192.168.0.10:9905, 끝에 / 없음)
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
     * @param server   GitCafe 기본 주소 (예: http://192.168.0.10:9905, 끝에 / 없음)
     * @param nickname 닉네임. null 이면 자리 표시를 넣는다.
     * @param email    이메일. null 이거나 비어 있으면 자리 표시를 넣는다.
     * @param userId   로그인 ID
     * @param token    git 토큰. null 이면 자리 표시를 넣는다.
     * @param repoId   clone 할 저장소의 고유ID. null 이면 자리 표시를 넣는다.
     * @return 명령 목록 (줄바꿈으로 구분, 마지막 줄 뒤에도 줄바꿈)
     */
    public static String commands(Lang lang, Shell shell, String server, String nickname, String email, String userId,
            String token, String repoId) {
        StringBuilder sb = new StringBuilder(512);
        appendConfigCommands(sb, lang, shell, GLOBAL_OPTION, server, nickname, email, userId, token);
        sb.append("git clone ").append(quote(shell, cloneUrl(lang, server, repoId))).append('\n');
        return sb.toString();
    }

    /**
     * 전역 설정은 바꾸지 않고, clone 으로 만들어지는 저장소의 설정(.git/config)에만 이름, 이메일, helper 를 넣는 clone 명령을 만든다.
     *
     * <p>{@code git clone -c 키=값} 은 저장소를 만든 직후, 원격 내용을 받기 전에 값을 기록하므로 clone 할 때부터 helper 가 쓰인다.
     * 같은 키를 여러 번 주면 순서대로 추가되므로, 빈 helper 로 앞의 helper 목록(시스템 설정의 manager 등)을 비운 뒤 GitCafe helper 를 넣는다.
     * 빈 helper 는 {@code 키=} 형태의 인자 하나로 넘기므로 PowerShell 의 빈 문자열 인자 문제가 생기지 않는다.</p>
     *
     * <p>읽기 쉽도록 옵션마다 줄을 나누고, 셸의 줄 이음 기호(bash {@code \}, PowerShell {@code `}, cmd {@code ^})로 한 명령으로 잇는다.
     * 사용법: {@code GitSetupGuide.cloneCommand(Web.lang(request), Shell.BASH, server, nickname, email, userId, token, null)}</p>
     *
     * @param lang     자리 표시에 쓸 화면 언어. null 이면 기본 언어.
     * @param shell    셸 종류
     * @param server   GitCafe 기본 주소 (예: http://192.168.0.10:9905, 끝에 / 없음)
     * @param nickname 닉네임. null 이면 자리 표시를 넣는다.
     * @param email    이메일. null 이거나 비어 있으면 자리 표시를 넣는다.
     * @param userId   로그인 ID
     * @param token    git 토큰. null 이면 자리 표시를 넣는다.
     * @param repoId   clone 할 저장소의 고유ID. null 이면 자리 표시를 넣는다.
     * @return clone 명령 (여러 줄이지만 줄 이음 기호로 이어진 명령 하나, 마지막 줄 뒤에도 줄바꿈)
     */
    public static String cloneCommand(Lang lang, Shell shell, String server, String nickname, String email, String userId,
            String token, String repoId) {
        String key = helperKey(server);
        String next = continuation(shell) + "\n" + CONTINUED_INDENT;
        StringBuilder sb = new StringBuilder(512);
        sb.append("git clone").append(next);
        sb.append("-c ").append(quote(shell, "user.name=" + safeOrPlaceholder(nickname, nicknamePlaceholder(lang))))
                .append(next);
        sb.append("-c ").append(quote(shell, "user.email=" + safeOrPlaceholder(email, emailPlaceholder(lang))))
                .append(next);
        sb.append("-c ").append(quote(shell, key + "=")).append(next);
        sb.append("-c ").append(quote(shell, key + "=" + helper(lang, userId, token))).append(next);
        sb.append(quote(shell, cloneUrl(lang, server, repoId))).append('\n');
        return sb.toString();
    }

    /**
     * 이미 clone 한 저장소의 설정(.git/config)에만 이름, 이메일, helper 를 등록하는 명령을 만든다. 저장소 폴더 안에서 실행한다.
     * 전역 명령({@link #commands(Lang, Shell, String, String, String, String, String, String)})에서 --global 과 clone 줄을 뺀 것과 같다.
     * 토큰을 재발급한 뒤 다시 실행해도 helper 가 쌓이지 않는다.
     * 사용법: {@code GitSetupGuide.localCommands(Web.lang(request), Shell.BASH, server, nickname, email, userId, token)}
     *
     * @param lang     자리 표시에 쓸 화면 언어. null 이면 기본 언어.
     * @param shell    셸 종류
     * @param server   GitCafe 기본 주소 (예: http://192.168.0.10:9905, 끝에 / 없음)
     * @param nickname 닉네임. null 이면 자리 표시를 넣는다.
     * @param email    이메일. null 이거나 비어 있으면 자리 표시를 넣는다.
     * @param userId   로그인 ID
     * @param token    git 토큰. null 이면 자리 표시를 넣는다.
     * @return 명령 목록 (줄바꿈으로 구분, 마지막 줄 뒤에도 줄바꿈)
     */
    public static String localCommands(Lang lang, Shell shell, String server, String nickname, String email, String userId,
            String token) {
        StringBuilder sb = new StringBuilder(512);
        appendConfigCommands(sb, lang, shell, LOCAL_OPTION, server, nickname, email, userId, token);
        return sb.toString();
    }

    /**
     * git config 명령 다섯 단계(user.name, user.email, 이전 helper 지우기, helper 목록 비우기, GitCafe helper 등록)를 덧붙인다.
     * PowerShell 은 인자 전달 방식에 따라 빈 helper 를 넘기는 방법이 달라 if 문으로 나눈다.
     *
     * @param sb       명령을 덧붙일 곳
     * @param lang     자리 표시에 쓸 화면 언어. null 이면 기본 언어.
     * @param shell    셸 종류
     * @param option   설정 범위 옵션. {@link #GLOBAL_OPTION} 또는 {@link #LOCAL_OPTION}
     * @param server   GitCafe 기본 주소
     * @param nickname 닉네임. null 이면 자리 표시를 넣는다.
     * @param email    이메일. null 이거나 비어 있으면 자리 표시를 넣는다.
     * @param userId   로그인 ID
     * @param token    git 토큰. null 이면 자리 표시를 넣는다.
     */
    private static void appendConfigCommands(StringBuilder sb, Lang lang, Shell shell, String option, String server,
            String nickname, String email, String userId, String token) {
        String config = "git config " + option;
        String key = helperKey(server);
        sb.append(config).append("user.name ").append(quote(shell, safeOrPlaceholder(nickname, nicknamePlaceholder(lang))))
                .append('\n');
        sb.append(config).append("user.email ").append(quote(shell, safeOrPlaceholder(email, emailPlaceholder(lang))))
                .append('\n');
        sb.append(config).append("--unset-all ").append(quote(shell, key)).append('\n');
        if (shell == Shell.POWERSHELL) {
            sb.append("if ((Get-Variable PSNativeCommandArgumentPassing -ValueOnly -ErrorAction SilentlyContinue)"
                    + " -in 'Standard', 'Windows') {\n");
            sb.append("    ").append(config).append("--add ").append(quote(shell, key)).append(" ''\n");
            sb.append("} else {\n");
            sb.append("    git --% config ").append(option).append("--add ").append(key).append(" \"\"\n");
            sb.append("}\n");
        } else {
            sb.append(config).append("--add ").append(quote(shell, key)).append(" \"\"\n");
        }
        sb.append(config).append("--add ").append(quote(shell, key)).append(' ')
                .append(quote(shell, helper(lang, userId, token))).append('\n');
    }

    /**
     * GitCafe 서버 주소에만 적용되는 helper 설정 키를 만든다.
     *
     * @param server GitCafe 기본 주소
     * @return 설정 키 (예: credential.http://h:9905.helper)
     */
    private static String helperKey(String server) {
        return "credential." + server + ".helper";
    }

    /**
     * git 이 물어보면 ID 와 토큰을 출력하는 helper 값을 만든다.
     *
     * @param lang   자리 표시에 쓸 화면 언어. null 이면 기본 언어.
     * @param userId 로그인 ID
     * @param token  git 토큰. null 이면 자리 표시를 넣는다.
     * @return helper 값 ({@code !f() { echo username=ID; echo password=토큰; }; f})
     */
    private static String helper(Lang lang, String userId, String token) {
        return "!f() { echo username=" + userId + "; echo password="
                + (token == null ? tokenPlaceholder(lang) : token) + "; }; f";
    }

    /**
     * 저장소의 clone 주소를 만든다.
     *
     * @param lang   자리 표시에 쓸 화면 언어. null 이면 기본 언어.
     * @param server GitCafe 기본 주소
     * @param repoId 저장소 고유ID. null 이면 자리 표시를 넣는다.
     * @return clone 주소
     */
    private static String cloneUrl(Lang lang, String server, String repoId) {
        return server + "/git/" + (repoId == null ? repoPlaceholder(lang) : repoId) + ".git";
    }

    /**
     * 명령을 다음 줄로 잇는 기호를 앞 공백과 함께 반환한다. 이 기호는 줄의 마지막 글자여야 한다.
     *
     * @param shell 셸 종류
     * @return bash 는 " \", PowerShell 은 " `", cmd 는 " ^"
     */
    private static String continuation(Shell shell) {
        switch (shell) {
            case POWERSHELL:
                return " `";
            case CMD:
                return " ^";
            default:
                return " \\";
        }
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
