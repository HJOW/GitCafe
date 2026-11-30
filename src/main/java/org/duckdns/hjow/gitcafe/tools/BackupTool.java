package org.duckdns.hjow.gitcafe.tools;

import java.io.BufferedReader;
import java.io.Console;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.nio.charset.Charset;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import org.duckdns.hjow.gitcafe.GitCafe;
import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
import org.duckdns.hjow.gitcafe.i18n.Msg;
import org.duckdns.hjow.gitcafe.util.Sizes;

/**
 * GitCafe 데이터 전체를 백업하고 복원하는 명령줄 도구. 웹 화면이 아니라 스크립트(gitcafe-backup, gitcafe-restore)로 실행한다.
 *
 * <p>사용법</p>
 * <pre>
 * java -cp gitcafe.jar org.duckdns.hjow.gitcafe.tools.BackupTool backup  [백업 파일 경로] [--yes]
 * java -cp gitcafe.jar org.duckdns.hjow.gitcafe.tools.BackupTool restore [백업 파일 경로] [--yes]
 * </pre>
 * <ul>
 *   <li>경로를 주지 않으면 물어본다. 백업할 때 빈 값을 입력하면 지금 폴더에 gitcafe-backup-{일시}.zip 을 만들고,
 *       폴더를 입력하면 그 폴더 안에 만든다.</li>
 *   <li>--yes : 백업 파일 덮어쓰기와 복원을 확인 없이 진행한다. (자동 실행용)</li>
 *   <li>데이터 경로는 GitCafe 와 같다. (사용자 홈 폴더의 .gitcafe, JVM 옵션 -Duser.home 으로 바꿀 수 있음)</li>
 *   <li>GitCafe 를 종료한 상태에서만 동작한다. 실행 중이면 안내하고 끝낸다.</li>
 * </ul>
 *
 * <p>안내 문구의 언어는 OS 언어를 따른다. (한국어이면 한국어, 그 밖에는 영어. JVM 옵션 -Dgitcafe.lang=ko|en 으로 바꿀 수 있다)
 * 종료 코드: 0 성공, 1 실패, 2 사용법 오류, 3 사용자가 취소함.</p>
 */
public final class BackupTool {

    /** H2 DB 파일 이름의 끝부분. (gitcafe.mv.db) */
    static final String H2_FILE_SUFFIX = ".mv.db";

    /** 종료 코드: 성공. */
    static final int EXIT_OK = 0;

    /** 종료 코드: 실패. */
    static final int EXIT_ERROR = 1;

    /** 종료 코드: 사용법 오류. */
    static final int EXIT_USAGE = 2;

    /** 종료 코드: 사용자가 취소함. */
    static final int EXIT_CANCELLED = 3;

    /** 안내 문구의 언어. */
    private final Lang lang;

    /** 콘솔. 입력이 파일이나 파이프로 바뀌었으면 null. */
    private final Console console;

    /** 콘솔이 없을 때 표준 입력을 읽는 객체. 처음 읽을 때 만든다. */
    private BufferedReader stdin;

    /**
     * 도구를 만든다.
     *
     * @param lang 안내 문구의 언어
     */
    private BackupTool(Lang lang) {
        this.lang = lang;
        this.console = interactiveConsole();
    }

    /**
     * 도구를 실행하고 종료 코드로 끝낸다.
     *
     * @param args 명령(backup 또는 restore), 경로, 옵션
     */
    public static void main(String[] args) {
        System.exit(new BackupTool(toolLang()).run(args));
    }

    /**
     * 명령을 실행한다.
     *
     * @param args 명령(backup 또는 restore), 경로, 옵션
     * @return 종료 코드
     */
    int run(String[] args) {
        String command = null;
        String path = null;
        boolean yes = false;
        for (String arg : args) {
            if (arg.equals("--yes") || arg.equals("-y")) {
                yes = true;
            } else if (command == null) {
                command = arg.toLowerCase(Locale.ROOT);
            } else if (path == null) {
                path = arg;
            } else {
                return usage();
            }
        }
        if (!"backup".equals(command) && !"restore".equals(command)) {
            return usage();
        }
        GitCafeHome home = GitCafeHome.resolve();
        say("tool.dataDir", home.getRoot());
        try {
            return "backup".equals(command) ? backup(home, path, yes) : restore(home, path, yes);
        } catch (ToolException e) {
            System.err.println(text(e.getMsg()));
            return EXIT_ERROR;
        } catch (RuntimeException e) {
            System.err.println(text(Msg.of("tool.error.unexpected", e.toString())));
            e.printStackTrace();
            return EXIT_ERROR;
        }
    }

    /**
     * 백업 파일을 만든다.
     *
     * @param home 데이터 디렉토리
     * @param path 백업 파일 경로. null 이면 물어본다.
     * @param yes  덮어쓰기를 확인 없이 진행하면 true
     * @return 종료 코드
     * @throws ToolException 백업하지 못한 경우
     */
    private int backup(GitCafeHome home, String path, boolean yes) throws ToolException {
        String defaultName = "gitcafe-backup-" + new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date()) + ".zip";
        String input = path != null ? path : ask("tool.backup.askPath", defaultName);
        if (input == null) {
            say("tool.cancelled");
            return EXIT_CANCELLED;
        }
        input = cleanPath(input);
        File target = input.isEmpty() ? new File(defaultName) : new File(input);
        if (target.isDirectory()) {
            target = new File(target, defaultName);
        }
        target = target.getAbsoluteFile();
        if (target.exists() && !yes && !confirm("tool.backup.overwrite", target)) {
            say("tool.cancelled");
            return EXIT_CANCELLED;
        }
        say("tool.backup.start", target);
        BackupWriter.Result result = new BackupWriter(home, GitCafe.getVersion()).write(target);
        say("tool.backup.done", target, result.getRepos(), result.getUsers(), Sizes.format(result.getSize()));
        return EXIT_OK;
    }

    /**
     * 백업 파일로 데이터를 되돌린다.
     *
     * @param home 데이터 디렉토리
     * @param path 백업 파일 경로. null 이면 물어본다.
     * @param yes  확인 없이 진행하면 true
     * @return 종료 코드
     * @throws ToolException 복원하지 못한 경우
     */
    private int restore(GitCafeHome home, String path, boolean yes) throws ToolException {
        String input = path != null ? path : ask("tool.restore.askPath");
        if (input == null || cleanPath(input).isEmpty()) {
            say("tool.cancelled");
            return EXIT_CANCELLED;
        }
        File source = new File(cleanPath(input)).getAbsoluteFile();
        BackupRestorer restorer = new BackupRestorer(home);
        BackupRestorer.Inspection inspection = restorer.inspect(source);
        say("tool.restore.info", source, inspection.getCreatedAt(), inspection.getVersion(), inspection.getRepoCount(),
                inspection.getUserCount());
        if (!yes && !confirm("tool.restore.confirm", home.getRoot())) {
            say("tool.cancelled");
            return EXIT_CANCELLED;
        }
        File before = restorer.restore(inspection);
        say("tool.restore.done");
        if (before != null) {
            say("tool.restore.before", before);
        }
        return EXIT_OK;
    }

    /**
     * 사용법을 출력한다.
     *
     * @return 사용법 오류 종료 코드
     */
    private int usage() {
        System.err.println(text(Msg.of("tool.usage")));
        return EXIT_USAGE;
    }

    /**
     * GitCafe 데이터 디렉토리의 DB 를 연다. 실행 중인 GitCafe 가 쓰고 있으면 안내 문구와 함께 거부한다.
     *
     * @param home 데이터 디렉토리
     * @return 열린 데이터베이스 (다 쓴 뒤 닫아야 한다)
     * @throws ToolException GitCafe 가 실행 중이거나 DB 를 열지 못한 경우
     */
    static Database openDatabase(GitCafeHome home) throws ToolException {
        Database database = new Database(home);
        try {
            database.open();
            return database;
        } catch (SQLException e) {
            if (Database.isInUse(e)) {
                throw new ToolException(e, "tool.error.running", home.getRoot());
            }
            throw new ToolException(e, "tool.error.dbOpen", e.getMessage());
        }
    }

    /**
     * 입력한 경로의 앞뒤 공백과 감싼 따옴표를 지운다. (탐색기에서 끌어다 놓거나 복사한 경로에 따옴표가 붙는 경우)
     *
     * @param input 입력한 경로
     * @return 정리한 경로
     */
    static String cleanPath(String input) {
        String value = input.trim();
        if (value.length() >= 2 && (value.startsWith("\"") && value.endsWith("\"")
                || value.startsWith("'") && value.endsWith("'"))) {
            value = value.substring(1, value.length() - 1).trim();
        }
        return value;
    }

    /**
     * 확인 질문을 하고 답을 받는다. yes, y, 예 를 입력하면 진행한다.
     *
     * @param key  질문 문구 키
     * @param args 자리 값
     * @return 진행하면 true
     */
    private boolean confirm(String key, Object... args) {
        String answer = ask(key, args);
        if (answer == null) {
            return false;
        }
        String value = answer.trim().toLowerCase(Locale.ROOT);
        return value.equals("yes") || value.equals("y") || value.equals("예");
    }

    /**
     * 질문을 출력하고 한 줄을 입력받는다.
     *
     * @param key  질문 문구 키
     * @param args 자리 값
     * @return 입력한 줄. 입력이 끝났으면(EOF) null.
     */
    private String ask(String key, Object... args) {
        String prompt = Messages.get(lang, key, args) + " ";
        if (console != null) {
            return console.readLine("%s", prompt);
        }
        System.out.print(prompt);
        System.out.flush();
        try {
            if (stdin == null) {
                stdin = new BufferedReader(new InputStreamReader(System.in, stdinCharset()));
            }
            return stdin.readLine();
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * 안내 문구를 출력한다.
     *
     * @param key  문구 키
     * @param args 자리 값
     */
    private void say(String key, Object... args) {
        System.out.println(Messages.get(lang, key, args));
    }

    /**
     * 문구 객체를 도구의 언어로 바꾼다.
     *
     * @param msg 문구
     * @return 문구
     */
    private String text(Msg msg) {
        return Messages.get(lang, msg);
    }

    /**
     * 안내 문구의 언어를 정한다. 시스템 속성 gitcafe.lang 이 있으면 그것을, 없으면 OS 언어를 따른다.
     *
     * @return 한국어 OS 이면 한국어, 그 밖에는 영어
     */
    static Lang toolLang() {
        Lang chosen = Lang.fromCode(System.getProperty("gitcafe.lang"));
        if (chosen != null) {
            return chosen;
        }
        return "ko".equals(Locale.getDefault().getLanguage()) ? Lang.KO : Lang.EN;
    }

    /**
     * 사람이 입력하는 콘솔을 찾는다. 입력이 파이프나 파일로 바뀌었으면 null 을 돌려 표준 입력을 읽게 한다.
     * Java 22 이상은 입력이 바뀌어도 콘솔 객체를 주므로 isTerminal() 로 한 번 더 확인한다.
     *
     * @return 콘솔. 없으면 null.
     */
    private static Console interactiveConsole() {
        Console found = System.console();
        if (found == null) {
            return null;
        }
        try {
            Method isTerminal = Console.class.getMethod("isTerminal");
            return Boolean.TRUE.equals(isTerminal.invoke(found)) ? found : null;
        } catch (ReflectiveOperationException e) {
            return found;
        }
    }

    /**
     * 표준 입력의 문자셋을 정한다. JVM 이 알려 주는 값(stdin.encoding, sun.stdin.encoding)이 있으면 그것을 쓴다.
     *
     * @return 문자셋
     */
    private static Charset stdinCharset() {
        List<String> candidates = new ArrayList<String>();
        candidates.add(System.getProperty("stdin.encoding"));
        candidates.add(System.getProperty("sun.stdin.encoding"));
        for (String name : candidates) {
            if (name != null && Charset.isSupported(name)) {
                return Charset.forName(name);
            }
        }
        return Charset.defaultCharset();
    }
}
