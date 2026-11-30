package org.duckdns.hjow.gitcafe.log;

import java.io.File;
import java.io.IOException;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.config.GitCafeHome;

/**
 * java.util.logging 의 출력 대상을 GitCafe 용으로 설정하는 클래스.
 *
 * <p>기동 직후 {@link #init(GitCafeHome)} 을 한 번 호출하면 모든 로그가 다음 두 곳으로 나간다.</p>
 * <ul>
 *   <li>콘솔: {@link ConsoleLogHandler}</li>
 *   <li>파일: ~/.gitcafe/logs/gitcafe.0.log (UTF-8). 파일 하나가 {@link #FILE_LIMIT_BYTES} 를 넘으면
 *       gitcafe.1.log, gitcafe.2.log ... 로 밀려나며 최대 {@link #FILE_COUNT} 개를 유지한다.</li>
 * </ul>
 *
 * <p>JGit 등 라이브러리가 slf4j 로 남기는 로그도 slf4j-jdk14 를 거쳐 같은 곳으로 나간다.
 * 화면에서 조회하는 DB 로그는 이 클래스가 아니라 {@link DbLogger} 가 담당한다.</p>
 */
public final class LogSetup {

    /** 로그 파일 하나의 최대 크기. (바이트) */
    public static final int FILE_LIMIT_BYTES = 5 * 1024 * 1024;

    /** 유지하는 로그 파일의 최대 개수. */
    public static final int FILE_COUNT = 5;

    /** 로그 파일 이름의 형식. %g 자리에 순번(0 이 가장 최근)이 들어간다. */
    private static final String FILE_PATTERN = "gitcafe.%g.log";

    /** 이 클래스가 등록한 파일 핸들러. 종료할 때 닫기 위해 보관한다. */
    private static FileHandler fileHandler;

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private LogSetup() {
    }

    /**
     * 루트 로거의 기존 핸들러를 모두 제거하고 콘솔 핸들러와 파일 핸들러를 등록한다.
     *
     * @param home GitCafe 데이터 디렉토리. 그 아래 logs 디렉토리에 로그 파일을 만든다.
     * @throws IOException 로그 파일을 만들 수 없는 경우
     */
    public static synchronized void init(GitCafeHome home) throws IOException {
        Logger root = Logger.getLogger("");
        for (Handler handler : root.getHandlers()) {
            root.removeHandler(handler);
        }
        root.setLevel(Level.INFO);

        ConsoleLogHandler console = new ConsoleLogHandler();
        console.setFormatter(new LogFormatter());
        console.setLevel(Level.INFO);
        root.addHandler(console);

        File logsDir = home.getLogsDir();
        // FileHandler 는 경로의 % 를 특수 문자로 해석하므로, 디렉토리 경로에 들어 있는 % 는 %% 로 바꿔 준다.
        String pattern = logsDir.getAbsolutePath().replace("%", "%%") + File.separator + FILE_PATTERN;
        FileHandler file = new FileHandler(pattern, FILE_LIMIT_BYTES, FILE_COUNT, true);
        file.setEncoding("UTF-8");
        file.setFormatter(new LogFormatter());
        file.setLevel(Level.INFO);
        root.addHandler(file);
        fileHandler = file;

        // 라이브러리의 상세 로그는 경고 이상만 남긴다.
        Logger.getLogger("org.eclipse.jgit").setLevel(Level.WARNING);
    }

    /**
     * 파일 핸들러를 닫아 남은 로그를 파일에 기록한다. 프로그램 종료 시 호출한다.
     */
    public static synchronized void shutdown() {
        if (fileHandler != null) {
            fileHandler.flush();
            fileHandler.close();
            Logger.getLogger("").removeHandler(fileHandler);
            fileHandler = null;
        }
    }
}
