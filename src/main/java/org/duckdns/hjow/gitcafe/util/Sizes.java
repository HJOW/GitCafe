package org.duckdns.hjow.gitcafe.util;

import java.util.Locale;

/**
 * 파일 크기를 사람이 읽기 쉬운 형식으로 바꾸는 유틸리티 클래스.
 */
public final class Sizes {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private Sizes() {
    }

    /**
     * 바이트 수를 B, KB, MB, GB 단위 문자열로 바꾼다. (1KB = 1024B, KB 이상은 소수점 한 자리)
     *
     * @param bytes 바이트 수
     * @return 형식에 맞춘 문자열 (예: "512 B", "1.5 KB")
     */
    public static String format(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        String[] units = {"KB", "MB", "GB", "TB"};
        double value = bytes;
        int unit = -1;
        while (value >= 1024 && unit < units.length - 1) {
            value /= 1024;
            unit++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, units[unit]);
    }
}
