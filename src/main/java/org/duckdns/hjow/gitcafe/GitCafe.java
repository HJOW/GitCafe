package org.duckdns.hjow.gitcafe;

import java.net.BindException;
import java.sql.SQLException;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.config.ServerConfig;
import org.duckdns.hjow.gitcafe.config.ServerTls;
import org.duckdns.hjow.gitcafe.config.StartupOptions;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.git.GitEnvironment;
import org.duckdns.hjow.gitcafe.http.HttpServer;
import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
import org.duckdns.hjow.gitcafe.log.LogSetup;
import org.duckdns.hjow.gitcafe.web.WebApplication;

/**
 * GitCafe 의 메인 클래스. 프로그램의 기동과 종료를 맡는다.
 *
 * <p>실행 방법: {@code java -jar gitcafe.jar}</p>
 *
 * <p>기동 순서</p>
 * <ol>
 *   <li>데이터 디렉토리(~/.gitcafe)와 하위 디렉토리를 준비한다.</li>
 *   <li>로그 출력을 설정한다. (콘솔, ~/.gitcafe/logs)</li>
 *   <li>JGit 이 ~/.gitcafe 밖의 설정 파일과 시스템 git 을 쓰지 않게 한다. ({@link GitEnvironment})</li>
 *   <li>서버 기동 설정(~/.gitcafe/gitcafe.properties)을 읽고, 지정한 TLS 인증서를 준비한다.</li>
 *   <li>H2 데이터베이스(~/.gitcafe/db)를 연다. 지우다 남은 저장소 파일(~/.gitcafe/trash)을 정리한다.</li>
 *   <li>웹 화면을 조립하고 HTTP 또는 HTTPS 서버를 시작한다.</li>
 * </ol>
 *
 * <p>Ctrl+C 등으로 종료 신호를 받으면 HTTP 서버를 멈추고 데이터베이스를 정상적으로 닫는다.</p>
 */
public final class GitCafe {

    /** 프로그램 이름. */
    public static final String NAME = "GitCafe";

    /** 버전을 알 수 없을 때(IDE 에서 직접 실행한 경우 등) 쓰는 버전 문자열. */
    private static final String UNKNOWN_VERSION = "dev";

    /** H2 오류 코드: 다른 프로세스가 같은 DB 파일을 이미 열고 있음. */
    private static final int H2_ERROR_ALREADY_OPEN = 90020;

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(GitCafe.class.getName());

    /**
     * 인스턴스를 만들지 않는다. {@link #main(String[])} 으로만 실행한다.
     */
    private GitCafe() {
    }

    /**
     * GitCafe 를 시작한다. 기동에 실패하면 원인을 출력하고 종료 코드 1 로 끝낸다.
     *
     * @param args 포트와 도움말을 지정하는 명령행 인자
     */
    public static void main(String[] args) {
        Lang lang = Lang.forConsole();
        StartupOptions options;
        try {
            options = StartupOptions.parse(args, lang);
        } catch (IllegalArgumentException e) {
            System.err.println(e.getMessage());
            System.err.println(Messages.get(lang, "startup.usage"));
            System.exit(2);
            return;
        }
        if (options.isHelp()) {
            System.out.println(Messages.get(lang, "startup.usage"));
            return;
        }

        Database database = null;
        boolean shutdownHookRegistered = false;
        try {
            GitCafeHome home = GitCafeHome.resolve();
            home.ensureDirectories();
            LogSetup.init(home);
            LOG.info(NAME + " " + getVersion() + " 시작 중. 데이터 경로: " + home.getRoot());
            GitEnvironment.install(home);

            ServerConfig config = ServerConfig.load(home);
            ServerTls tls = ServerTls.load(config);
            database = new Database(home);
            try {
                database.open();
            } catch (SQLException e) {
                if (e.getErrorCode() == H2_ERROR_ALREADY_OPEN) {
                    throw new IllegalStateException("데이터베이스 파일이 이미 사용 중입니다. 같은 데이터 경로("
                            + home.getRoot() + ")로 실행 중인 다른 " + NAME + " 가 있는지 확인해 주세요.", e);
                }
                throw e;
            }
            int savedPort = config.getPort();
            if (options.getPort() != null) {
                config.setPort(options.getPort());
            }
            GitCafeContext context = new GitCafeContext(home, config, database, getVersion(), tls);
            boolean setupComplete = context.getInitialSetup().isComplete();
            context.getRepoStorage().purgeTrash();

            WebApplication application = new WebApplication(context);
            HttpServer server = new HttpServer(config.getBindAddress(), config.getPort(), application.getHandler(),
                    tls == null ? null : tls.getContext());

            Runtime.getRuntime().addShutdownHook(
                    new Thread(() -> shutdown(server, context), "gitcafe-shutdown"));
            shutdownHookRegistered = true;

            try {
                boolean persistPort = options.getPort() != null && !setupComplete;
                server.start(persistPort ? config::savePort : null);
            } catch (BindException e) {
                throw new IllegalStateException("포트 " + config.getPort() + " (주소 " + config.getBindAddress()
                        + ") 을 열 수 없습니다. 이미 사용 중인지 확인하거나 " + config.getFile()
                        + " 의 " + ServerConfig.KEY_PORT + " 값을 바꿔 주세요.", e);
            }
            if (options.getPort() != null && setupComplete) {
                LOG.info("이번 실행에만 포트 " + config.getPort() + " 을 씁니다. 저장된 포트는 " + savedPort + " 입니다.");
            }
            context.getDbLogger().startCleanup(context.getDbSettings());

            String host = config.getBindAddress().equals("0.0.0.0") || config.getBindAddress().equals("::")
                    ? "localhost" : config.getBindAddress();
            if (host.indexOf(':') >= 0) {
                host = "[" + host + "]";
            }
            String scheme = tls == null ? "http" : "https";
            LOG.info(NAME + " 시작 완료. 브라우저에서 " + scheme + "://" + host + ":" + server.getPort()
                    + "/ 로 접속하세요. (종료: Ctrl+C)");
            if (!setupComplete) {
                LOG.info("아직 초기설정 전입니다. 브라우저로 접속해 마스터 관리자 계정을 만들어 주세요.");
            }
        } catch (Throwable e) {
            LOG.log(Level.SEVERE, NAME + " 시작 실패: " + e.getMessage(), e);
            System.err.println(NAME + " 시작 실패: " + e.getMessage());
            // System.exit 가 종료 훅을 실행하므로, 훅이 등록된 뒤라면 정리는 훅이 맡는다.
            if (!shutdownHookRegistered) {
                if (database != null) {
                    database.close();
                }
                LogSetup.shutdown();
            }
            System.exit(1);
        }
    }

    /**
     * 종료 처리를 한다. JVM 종료 훅에서 호출된다. HTTP 서버를 멈춘 뒤 데이터베이스를 닫는다.
     *
     * @param server  HTTP 서버
     * @param context GitCafe 실행 환경
     */
    private static void shutdown(HttpServer server, GitCafeContext context) {
        try {
            LOG.info(NAME + " 종료 중.");
            server.stop();
            context.getDbLogger().stopCleanup();
            context.getDatabase().close();
        } catch (RuntimeException e) {
            System.err.println(NAME + " 종료 처리 중 오류가 발생했습니다: " + e);
        } finally {
            LogSetup.shutdown();
        }
    }

    /**
     * GitCafe 버전을 반환한다. 실행 jar 의 manifest(Implementation-Version)에서 읽는다.
     *
     * @return 버전 문자열. jar 로 실행하지 않아 알 수 없으면 "dev".
     */
    public static String getVersion() {
        Package pkg = GitCafe.class.getPackage();
        String version = pkg == null ? null : pkg.getImplementationVersion();
        return version == null || version.isEmpty() ? UNKNOWN_VERSION : version;
    }
}
