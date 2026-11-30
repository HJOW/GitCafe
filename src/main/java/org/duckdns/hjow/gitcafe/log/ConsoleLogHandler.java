package org.duckdns.hjow.gitcafe.log;

import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.LogRecord;

/**
 * 로그를 표준 출력(System.out)으로 내보내는 핸들러.
 *
 * <p>JDK 기본 ConsoleHandler 대신 이 클래스를 쓰는 이유는 한글 깨짐 때문이다.
 * 기본 ConsoleHandler 는 JVM 기본 문자셋으로 바이트를 만들어 출력하는데, Java 18 이상에서는 기본 문자셋이 UTF-8 이라
 * Windows 콘솔(CP949)에서 한글 메시지가 깨진다.
 * 이 클래스는 System.out 에 문자열 그대로 넘기므로, JVM 이 콘솔에 맞춰 둔 인코딩으로 출력된다.</p>
 */
public final class ConsoleLogHandler extends Handler {

    /**
     * 핸들러를 만든다. 사용 전에 {@link #setFormatter(Formatter)} 로 포맷터를 지정한다.
     */
    public ConsoleLogHandler() {
        super();
    }

    /**
     * 로그 한 건을 표준 출력에 쓴다. 이 핸들러의 레벨과 필터 조건에 맞지 않는 로그는 무시한다.
     *
     * @param record 로그 레코드
     */
    @Override
    public void publish(LogRecord record) {
        if (record == null || !isLoggable(record)) {
            return;
        }
        Formatter formatter = getFormatter();
        String text;
        try {
            text = formatter == null ? record.getMessage() + System.lineSeparator() : formatter.format(record);
        } catch (RuntimeException e) {
            return;
        }
        synchronized (System.out) {
            System.out.print(text);
            System.out.flush();
        }
    }

    /**
     * 표준 출력에 남아 있는 내용을 내보낸다.
     */
    @Override
    public void flush() {
        System.out.flush();
    }

    /**
     * 핸들러를 닫는다. 표준 출력 자체는 닫지 않고 남은 내용만 내보낸다.
     */
    @Override
    public void close() {
        System.out.flush();
    }
}
