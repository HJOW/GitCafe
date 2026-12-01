package org.duckdns.hjow.gitcafe.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

import org.duckdns.hjow.gitcafe.i18n.Msg;

/**
 * 사용자 입력 값의 형식 규칙(AGENTS.md, PROGRESS.md 2.4 절)을 한곳에 모은 검증 유틸리티 클래스.
 *
 * <p>각 check 메소드는 값이 규칙에 맞으면 null 을, 맞지 않으면 안내 문구({@link Msg}: 문구 키와 자리 값)를 반환한다.
 * 화면 언어로 바꾸는 일은 호출한 쪽이 한다.
 * 중복 여부(고유값)는 DB 를 조회해야 하므로 여기서 검사하지 않는다.</p>
 *
 * <p>앞뒤 공백을 허용하지 않는 값(닉네임, 이메일, 저장소 이름)은 {@link #trim(String)} 으로 정리한 뒤 검사한다.
 * 길이는 Java 문자열 길이(String.length) 기준이다.</p>
 */
public final class Validators {

    /** 사용자 ID 와 저장소 고유ID 의 형식: 영문, 숫자, 언더바 4~40자. */
    private static final Pattern ID_PATTERN = Pattern.compile("[A-Za-z0-9_]{4,40}");

    /** 비밀번호 최소 길이. 마스터 관리자(초기설정)와 일반 사용자에 똑같이 쓴다. (2026-12-01 에 8 에서 6 으로 낮춤) */
    public static final int PASSWORD_MIN = 6;

    /** 비밀번호 최대 길이. 지나치게 긴 입력으로 해시 계산이 오래 걸리는 것을 막는다. */
    public static final int PASSWORD_MAX = 128;

    /** 닉네임 최소 길이. */
    public static final int NICKNAME_MIN = 2;

    /** 닉네임 최대 길이. (GC_USER.NICKNAME 컬럼 길이) */
    public static final int NICKNAME_MAX = 40;

    /** 마스터 관리자 전용 닉네임. 다른 사용자는 쓸 수 없다. (대소문자 구분 없음) */
    public static final String MASTER_NICKNAME = "MASTER";

    /** 이메일 최소 길이. */
    public static final int EMAIL_MIN = 4;

    /** 이메일 최대 길이. (GC_USER.EMAIL 컬럼 길이) */
    public static final int EMAIL_MAX = 40;

    /**
     * 닉네임과 이메일에 쓸 수 없는 기호. 정보수정 화면의 git 설정 명령(user.name, user.email)에 값을 그대로 넣어도
     * bash, PowerShell(작은따옴표), cmd(큰따옴표) 어디서나 안전하도록 따옴표, 역슬래시, % 를 막는다.
     */
    public static final String SHELL_UNSAFE = "'\"\\%";

    /** 저장소 이름 최소 길이. */
    public static final int REPO_NAME_MIN = 2;

    /** 저장소 이름 최대 길이. (GC_REPO.NAME 컬럼 길이) */
    public static final int REPO_NAME_MAX = 255;

    /** 저장소 이름에 쓸 수 없는 기호. */
    public static final String REPO_NAME_FORBIDDEN = "&!@%";

    /** 저장소 설명 최대 길이. (GC_REPO.DESCRIPTION 컬럼 길이) */
    public static final int REPO_DESCRIPTION_MAX = 3999;

    /** 게시글 제목 최대 길이. (GC_POST.TITLE 컬럼 길이) */
    public static final int POST_TITLE_MAX = 255;

    /** 게시글 본문 최대 길이. 한 화면에서 읽기 좋은 정도로 제한한다. */
    public static final int POST_CONTENT_MAX = 20000;

    /** 게시판 이름 최대 길이. (GC_BOARD.NAME 컬럼 길이) */
    public static final int BOARD_NAME_MAX = 100;

    /** 게시판 표시 순서의 최솟값. */
    public static final int BOARD_SORT_MIN = 0;

    /** 게시판 표시 순서의 최댓값. */
    public static final int BOARD_SORT_MAX = 9999;

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Validators() {
    }

    /**
     * 앞뒤 공백을 지운다.
     *
     * @param value 원본 값. null 일 수 있다.
     * @return 앞뒤 공백을 지운 값. 원본이 null 이면 빈 문자열.
     */
    public static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    /**
     * 줄바꿈을 LF(\n) 하나로 통일한다. 브라우저는 여러 줄 입력칸의 줄바꿈을 CRLF 로 보낸다.
     *
     * @param value 원본 값. null 일 수 있다.
     * @return 줄바꿈을 통일한 값. 원본이 null 이면 빈 문자열.
     */
    public static String normalizeNewlines(String value) {
        return value == null ? "" : value.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * 사용자 ID 형식을 검사한다. (영문, 숫자, 언더바 4~40자)
     *
     * @param userId 검사할 값
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkUserId(String userId) {
        if (userId == null || !ID_PATTERN.matcher(userId).matches()) {
            return Msg.of("common.validate.userId");
        }
        return null;
    }

    /**
     * 비밀번호 형식을 검사한다. (6~128자, 조합 규칙 없음)
     *
     * @param password 검사할 값
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkPassword(String password) {
        if (password == null || password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX) {
            return Msg.of("common.validate.passwordLength", PASSWORD_MIN, PASSWORD_MAX);
        }
        if (hasControlChar(password, false)) {
            return Msg.of("common.validate.passwordChars");
        }
        return null;
    }

    /**
     * 닉네임 형식을 검사한다. (2~40자, / 와 제어 문자, 보이지 않는 문자 불가, MASTER 와 그렇게 보이는 값(전각 등)은 마스터 관리자 전용)
     *
     * @param nickname 검사할 값 (앞뒤 공백을 지운 값)
     * @param master   검사 대상이 마스터 관리자이면 true
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkNickname(String nickname, boolean master) {
        if (nickname == null || nickname.length() < NICKNAME_MIN || nickname.length() > NICKNAME_MAX) {
            return Msg.of("common.validate.nicknameLength", NICKNAME_MIN, NICKNAME_MAX);
        }
        if (nickname.indexOf('/') >= 0 || hasControlChar(nickname, false)) {
            return Msg.of("common.validate.nicknameSlash");
        }
        if (hasShellUnsafe(nickname)) {
            return Msg.of("common.validate.nicknameShell");
        }
        if (hasInvisibleChar(nickname)) {
            return Msg.of("common.validate.nicknameInvisible");
        }
        String folded = Normalizer.normalize(nickname, Normalizer.Form.NFKC).toUpperCase(Locale.ROOT);
        if (!master && (nickname.toUpperCase(Locale.ROOT).equals(MASTER_NICKNAME) || folded.equals(MASTER_NICKNAME))) {
            return Msg.of("common.validate.nicknameMaster");
        }
        return null;
    }

    /**
     * 이메일 형식을 검사한다. (4~40자, @ 기호가 정확히 하나, @ 앞뒤가 비어 있지 않음, 공백과 제어 문자 불가)
     *
     * @param email 검사할 값 (앞뒤 공백을 지운 값)
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkEmail(String email) {
        if (email == null || email.length() < EMAIL_MIN || email.length() > EMAIL_MAX) {
            return Msg.of("common.validate.emailLength", EMAIL_MIN, EMAIL_MAX);
        }
        int at = email.indexOf('@');
        if (at <= 0 || at != email.lastIndexOf('@') || at == email.length() - 1) {
            return Msg.of("common.validate.emailAt");
        }
        for (int i = 0; i < email.length(); i++) {
            if (Character.isWhitespace(email.charAt(i))) {
                return Msg.of("common.validate.emailSpace");
            }
        }
        if (hasControlChar(email, false)) {
            return Msg.of("common.validate.emailChars");
        }
        if (hasShellUnsafe(email)) {
            return Msg.of("common.validate.emailShell");
        }
        return null;
    }

    /**
     * 저장소 고유ID 형식을 검사한다. (영문, 숫자, 언더바 4~40자)
     *
     * @param repoId 검사할 값
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkRepoId(String repoId) {
        if (repoId == null || !ID_PATTERN.matcher(repoId).matches()) {
            return Msg.of("common.validate.repoId");
        }
        return null;
    }

    /**
     * 저장소 고유ID 가 형식에 맞는지 확인한다. 주소에서 받은 값으로 DB 나 디렉토리를 찾기 전에 쓴다.
     *
     * @param repoId 확인할 값
     * @return 형식에 맞으면 true
     */
    public static boolean isValidRepoId(String repoId) {
        return checkRepoId(repoId) == null;
    }

    /**
     * 저장소 이름 형식을 검사한다. (2~255자, &amp; ! @ % 기호와 제어 문자 불가, 중복 허용)
     *
     * @param name 검사할 값 (앞뒤 공백을 지운 값)
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkRepoName(String name) {
        if (name == null || name.length() < REPO_NAME_MIN || name.length() > REPO_NAME_MAX) {
            return Msg.of("common.validate.repoNameLength", REPO_NAME_MIN, REPO_NAME_MAX);
        }
        for (int i = 0; i < name.length(); i++) {
            if (REPO_NAME_FORBIDDEN.indexOf(name.charAt(i)) >= 0) {
                return Msg.of("common.validate.repoNameChars");
            }
        }
        if (hasControlChar(name, false)) {
            return Msg.of("common.validate.repoNameControl");
        }
        return null;
    }

    /**
     * 저장소 설명 형식을 검사한다. (0~3999자, 줄바꿈과 탭 외의 제어 문자 불가)
     *
     * @param description 검사할 값 ({@link #normalizeNewlines(String)} 로 줄바꿈을 정리한 값)
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkRepoDescription(String description) {
        if (description != null && description.length() > REPO_DESCRIPTION_MAX) {
            return Msg.of("common.validate.repoDescriptionLength", REPO_DESCRIPTION_MAX, description.length());
        }
        if (description != null && hasControlChar(description, true)) {
            return Msg.of("common.validate.repoDescriptionChars");
        }
        return null;
    }

    /**
     * 게시글 제목 형식을 검사한다. (1~255자, 제어 문자 불가)
     *
     * @param title 검사할 값 (앞뒤 공백을 지운 값)
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkPostTitle(String title) {
        if (title == null || title.isEmpty() || title.length() > POST_TITLE_MAX) {
            return Msg.of("common.validate.postTitleLength", POST_TITLE_MAX);
        }
        if (hasControlChar(title, false)) {
            return Msg.of("common.validate.postTitleControl");
        }
        return null;
    }

    /**
     * 게시글 본문 형식을 검사한다. (공백만으로 이루어지지 않은 1~20000자, 줄바꿈과 탭 외의 제어 문자 불가)
     *
     * @param content 검사할 값 ({@link #normalizeNewlines(String)} 로 줄바꿈을 정리한 값)
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkPostContent(String content) {
        if (content == null || content.trim().isEmpty()) {
            return Msg.of("common.validate.postContentEmpty");
        }
        if (content.length() > POST_CONTENT_MAX) {
            return Msg.of("common.validate.postContentLength", POST_CONTENT_MAX, content.length());
        }
        if (hasControlChar(content, true)) {
            return Msg.of("common.validate.postContentChars");
        }
        return null;
    }

    /**
     * 게시판 이름 형식을 검사한다. (1~100자, 제어 문자 불가, 중복 허용)
     *
     * @param name 검사할 값 (앞뒤 공백을 지운 값)
     * @return 규칙에 맞으면 null, 아니면 안내 문구 (화면에서는 {@code Web.t(request, 결과)} 로 바꾼다)
     */
    public static Msg checkBoardName(String name) {
        if (name == null || name.isEmpty() || name.length() > BOARD_NAME_MAX) {
            return Msg.of("common.validate.boardNameLength", BOARD_NAME_MAX);
        }
        if (hasControlChar(name, false)) {
            return Msg.of("common.validate.boardNameControl");
        }
        return null;
    }

    /**
     * 게시판 표시 순서를 읽고 범위(0~9999)를 검사한다.
     *
     * @param text 입력 값
     * @return 표시 순서. 숫자가 아니거나 범위를 벗어나면 null.
     */
    public static Integer parseBoardSortOrder(String text) {
        Integer value = parseInt(text);
        if (value == null || value.intValue() < BOARD_SORT_MIN || value.intValue() > BOARD_SORT_MAX) {
            return null;
        }
        return value;
    }

    /**
     * 10진수 정수 입력 값을 읽는다. 앞뒤 공백은 무시한다.
     *
     * @param text 입력 값. null 일 수 있다.
     * @return 정수. 비어 있거나, 숫자가 아니거나, int 범위를 벗어나면 null.
     */
    public static Integer parseInt(String text) {
        String value = trim(text);
        if (value.isEmpty() || value.length() > 11 || !value.matches("[+-]?[0-9]+")) {
            return null;
        }
        try {
            return Integer.valueOf(Integer.parseInt(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 문자열에 셸 명령에 넣기 위험한 기호({@link #SHELL_UNSAFE})가 있는지 확인한다.
     *
     * @param value 확인할 문자열
     * @return 위험한 기호가 있으면 true
     */
    private static boolean hasShellUnsafe(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (SHELL_UNSAFE.indexOf(value.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * 문자열에 보이지 않거나 다른 글자처럼 보이게 하는 문자가 있는지 확인한다.
     * 일반 공백(U+0020)이 아닌 공백(줄바꿈 없는 공백, 전각 공백 등)과 서식 문자(폭 없는 공백, 글자 방향 제어 등)를 찾는다.
     * 다른 사용자인 척하는 닉네임(예: "MASTER" 뒤에 폭 없는 공백)을 막는 데 쓴다.
     *
     * @param value 확인할 문자열
     * @return 그런 문자가 있으면 true
     */
    private static boolean hasInvisibleChar(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if ((c != ' ' && Character.isSpaceChar(c)) || Character.getType(c) == Character.FORMAT) {
                return true;
            }
        }
        return false;
    }

    /**
     * 문자열에 제어 문자가 있는지 확인한다.
     *
     * @param value          확인할 문자열
     * @param allowLineBreak true 이면 줄바꿈(\n)과 탭(\t)은 허용한다.
     * @return 허용되지 않는 제어 문자가 있으면 true
     */
    private static boolean hasControlChar(String value, boolean allowLineBreak) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (allowLineBreak && (c == '\n' || c == '\t')) {
                continue;
            }
            if (Character.isISOControl(c)) {
                return true;
            }
        }
        return false;
    }
}
