package org.duckdns.hjow.gitcafe.i18n;

import java.util.Locale;

/**
 * 웹 화면이 지원하는 언어. 화면 언어는 {@link org.duckdns.hjow.gitcafe.web.LanguageFilter} 가 요청마다 정한다.
 *
 * <p>코드 값(ko, en)은 HTML 의 lang 속성, 언어 쿠키, 문구 묶음 파일 이름({영역}_{코드}.properties)에 그대로 쓰인다.</p>
 */
public enum Lang {

    /** 한국어. 브라우저가 언어를 알려 주지 않을 때의 기본 언어이다. */
    KO("ko", "한국어"),

    /** 영어. */
    EN("en", "English");

    /** 브라우저가 언어를 알려 주지 않을 때 쓰는 기본 언어. */
    public static final Lang DEFAULT = KO;

    /** 언어 코드. (ko, en) */
    private final String code;

    /** 언어 선택 상자에 보여줄, 그 언어로 쓴 언어 이름. */
    private final String nativeName;

    /**
     * 언어를 정의한다.
     *
     * @param code       언어 코드
     * @param nativeName 그 언어로 쓴 언어 이름
     */
    Lang(String code, String nativeName) {
        this.code = code;
        this.nativeName = nativeName;
    }

    /**
     * 언어 코드를 반환한다.
     *
     * @return 언어 코드 (ko, en)
     */
    public String getCode() {
        return code;
    }

    /**
     * 그 언어로 쓴 언어 이름을 반환한다. 언어 선택 상자에 쓴다.
     *
     * @return 언어 이름 (한국어, English)
     */
    public String getNativeName() {
        return nativeName;
    }

    /**
     * 언어 코드로 언어를 찾는다. 대소문자는 구분하지 않는다.
     *
     * @param code 언어 코드. null 일 수 있다.
     * @return 언어. 지원하지 않는 코드이면 null.
     */
    public static Lang fromCode(String code) {
        if (code == null) {
            return null;
        }
        for (Lang lang : values()) {
            if (lang.code.equalsIgnoreCase(code.trim())) {
                return lang;
            }
        }
        return null;
    }

    /**
     * 명령줄 안내의 언어를 정한다. 시스템 속성 gitcafe.lang 이 있으면 그 값을, 없으면 OS 언어를 따른다.
     *
     * @return 한국어 OS 이면 한국어, 그 밖에는 영어. 지원되는 시스템 속성 값이 있으면 해당 언어.
     */
    public static Lang forConsole() {
        Lang chosen = fromCode(System.getProperty("gitcafe.lang"));
        if (chosen != null) {
            return chosen;
        }
        return "ko".equals(Locale.getDefault().getLanguage()) ? KO : EN;
    }
}
