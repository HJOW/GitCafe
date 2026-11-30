package org.duckdns.hjow.gitcafe.log;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.logging.Formatter;
import java.util.logging.LogRecord;

/**
 * 로그 한 건을 한 줄 문자열로 바꾸는 포맷터.
 *
 * <p>출력 형식: {@code 2026-11-30 13:12:27.123 INFO    [로거이름] 메시지}</p>
 *
 * <p>날짜와 레벨 이름은 OS 언어 설정과 상관없이 숫자와 영문으로 출력한다.
 * JDK 기본 포맷터는 날짜와 레벨을 한글로 출력해서 콘솔 인코딩이 맞지 않으면 깨져 보이기 때문이다.
 * 예외가 함께 기록된 경우 다음 줄부터 스택 트레이스를 덧붙인다.</p>
 */
public final class LogFormatter extends Formatter {

    /** 날짜와 시각의 출력 형식. (스레드에 안전하다.) */
    private static final DateTimeFormatter TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

    /** 줄바꿈 문자. */
    private static final String LINE_SEPARATOR = System.lineSeparator();

    /**
     * 포맷터를 만든다.
     */
    public LogFormatter() {
        super();
    }

    /**
     * 로그 한 건을 출력용 문자열로 바꾼다.
     *
     * @param record 로그 레코드
     * @return 줄바꿈으로 끝나는 출력 문자열
     */
    @Override
    public String format(LogRecord record) {
        StringBuilder sb = new StringBuilder(160);
        sb.append(TIME_FORMAT.format(Instant.ofEpochMilli(record.getMillis())));
        sb.append(' ');
        String level = record.getLevel().getName();
        sb.append(level);
        for (int i = level.length(); i < 7; i++) {
            sb.append(' ');
        }
        sb.append(" [").append(shortName(record.getLoggerName())).append("] ");
        sb.append(formatMessage(record));
        sb.append(LINE_SEPARATOR);
        if (record.getThrown() != null) {
            StringWriter sw = new StringWriter();
            PrintWriter pw = new PrintWriter(sw);
            record.getThrown().printStackTrace(pw);
            pw.flush();
            sb.append(sw);
        }
        return sb.toString();
    }

    /**
     * 로거 이름에서 패키지 부분을 떼고 마지막 이름만 남긴다. (예: a.b.Database → Database)
     *
     * @param loggerName 로거 이름. null 일 수 있다.
     * @return 짧은 이름. 로거 이름이 없으면 "-"
     */
    private static String shortName(String loggerName) {
        if (loggerName == null || loggerName.isEmpty()) {
            return "-";
        }
        int dot = loggerName.lastIndexOf('.');
        return dot >= 0 && dot < loggerName.length() - 1 ? loggerName.substring(dot + 1) : loggerName;
    }
}
