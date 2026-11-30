package org.duckdns.hjow.gitcafe.config;

/**
 * DB 의 설정 테이블(GC_SETTING)에 저장하는 실행 중 설정 항목의 목록.
 *
 * <p>각 항목은 DB 에 저장되는 키, 기본값, 허용 범위를 가진다.
 * 값은 {@link DbSettings} 로 읽고 쓰며, 화면에서 바꾸면 재시작 없이 바로 적용된다.</p>
 */
public enum SettingKey {

    /** 로그인 차단 기준이 되는 비밀번호 오입력 횟수. 판정 시간 범위 안에 이 횟수 이상 틀리면 차단한다. */
    LOGIN_FAIL_MAX_COUNT("login.fail.max.count", 5, 1, 1000, "로그인 차단 기준 횟수", "회"),

    /** 비밀번호 오입력 횟수를 세는 시간 범위이자 차단이 유지되는 시간. (분) */
    LOGIN_FAIL_WINDOW_MINUTES("login.fail.window.minutes", 5, 1, 1440, "로그인 차단 판정 시간 및 차단 시간", "분"),

    /** 웹 세션 만료 시간. 마지막 요청 이후 이 시간이 지나면 로그아웃된다. (분) */
    SESSION_TIMEOUT_MINUTES("session.timeout.minutes", 30, 1, 10080, "세션 만료 시간", "분"),

    /** DB 로그 보관 기간. 이 기간이 지난 로그는 하루 한 번 삭제한다. (일) */
    LOG_RETENTION_DAYS("log.retention.days", 90, 1, 3650, "DB 로그 보관 기간", "일");

    /** DB 에 저장되는 키 문자열. */
    private final String key;

    /** 값이 저장되어 있지 않거나 잘못되었을 때 쓰는 기본값. */
    private final int defaultValue;

    /** 허용되는 최솟값. */
    private final int minValue;

    /** 허용되는 최댓값. */
    private final int maxValue;

    /** 기본 설정 화면에 보여줄 이름. */
    private final String label;

    /** 기본 설정 화면에 보여줄 값의 단위. (예: 분, 회) */
    private final String unit;

    /**
     * 설정 항목을 정의한다.
     *
     * @param key          DB 에 저장되는 키 문자열
     * @param defaultValue 기본값
     * @param minValue     허용되는 최솟값
     * @param maxValue     허용되는 최댓값
     * @param label        기본 설정 화면에 보여줄 이름
     * @param unit         값의 단위
     */
    SettingKey(String key, int defaultValue, int minValue, int maxValue, String label, String unit) {
        this.key = key;
        this.defaultValue = defaultValue;
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.label = label;
        this.unit = unit;
    }

    /**
     * 기본 설정 화면에 보여줄 이름을 반환한다.
     *
     * @return 화면 표시 이름
     */
    public String getLabel() {
        return label;
    }

    /**
     * 값의 단위를 반환한다.
     *
     * @return 단위 (예: 분, 회, 일)
     */
    public String getUnit() {
        return unit;
    }

    /**
     * DB 에 저장되는 키 문자열을 반환한다.
     *
     * @return 키 문자열
     */
    public String getKey() {
        return key;
    }

    /**
     * 기본값을 반환한다.
     *
     * @return 기본값
     */
    public int getDefaultValue() {
        return defaultValue;
    }

    /**
     * 허용되는 최솟값을 반환한다.
     *
     * @return 최솟값
     */
    public int getMinValue() {
        return minValue;
    }

    /**
     * 허용되는 최댓값을 반환한다.
     *
     * @return 최댓값
     */
    public int getMaxValue() {
        return maxValue;
    }

    /**
     * 값이 이 항목의 허용 범위 안에 있는지 확인한다.
     *
     * @param value 확인할 값
     * @return 허용 범위 안이면 true
     */
    public boolean isValid(int value) {
        return value >= minValue && value <= maxValue;
    }
}
