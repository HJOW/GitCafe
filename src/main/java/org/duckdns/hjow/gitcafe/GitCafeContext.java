package org.duckdns.hjow.gitcafe;

import org.duckdns.hjow.gitcafe.auth.LoginGuard;
import org.duckdns.hjow.gitcafe.auth.LoginService;
import org.duckdns.hjow.gitcafe.auth.SessionManager;
import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.config.InitialSetup;
import org.duckdns.hjow.gitcafe.config.ServerConfig;
import org.duckdns.hjow.gitcafe.config.ServerTls;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.git.RepoStorage;
import org.duckdns.hjow.gitcafe.log.DbLogger;
import org.duckdns.hjow.gitcafe.repo.RepoService;

/**
 * GitCafe 가 실행되는 동안 공유하는 객체들을 한데 묶은 실행 환경.
 *
 * <p>기동할 때 {@link GitCafe} 가 하나 만들어 화면 핸들러 등에 넘겨준다.
 * 전역 변수나 싱글턴 대신 이 객체를 통해 데이터 경로, 설정, DB, 로그 기록기, 세션 관리자 등을 얻는다.</p>
 */
public final class GitCafeContext {

    /** GitCafe 데이터 디렉토리 (~/.gitcafe). */
    private final GitCafeHome home;

    /** 서버 기동 설정 (포트, 바인딩 주소). */
    private final ServerConfig serverConfig;

    /** 현재 연결에 사용 중인 TLS 인증서와 실행 환경. HTTP 이면 null. */
    private final ServerTls serverTls;

    /** H2 데이터베이스. */
    private final Database database;

    /** DB 에 저장되는 실행 중 설정. */
    private final DbSettings dbSettings;

    /** DB 로그 기록기. */
    private final DbLogger dbLogger;

    /** 초기설정 처리기. */
    private final InitialSetup initialSetup;

    /** 웹 세션 관리자. */
    private final SessionManager sessionManager;

    /** 로그인 차단기. */
    private final LoginGuard loginGuard;

    /** 웹 로그인 판정기. */
    private final LoginService loginService;

    /** bare 저장소 디렉토리 관리자. */
    private final RepoStorage repoStorage;

    /** 저장소 생성/삭제 서비스. */
    private final RepoService repoService;

    /** GitCafe 버전 문자열. */
    private final String version;

    /**
     * 실행 환경을 만든다. 나머지 공유 객체(설정, 로그, 초기설정, 세션, 로그인, 저장소)는 넘겨받은 데이터베이스로 직접 만든다.
     *
     * @param home         GitCafe 데이터 디렉토리
     * @param serverConfig 서버 기동 설정
     * @param database     열려 있는 데이터베이스
     * @param version      GitCafe 버전 문자열
     */
    public GitCafeContext(GitCafeHome home, ServerConfig serverConfig, Database database, String version) {
        this(home, serverConfig, database, version, null);
    }

    /**
     * HTTP 또는 HTTPS 실행 환경을 만들고 나머지 공유 객체를 데이터베이스로 초기화한다.
     *
     * @param home GitCafe 데이터 디렉토리
     * @param serverConfig 서버 기동 설정
     * @param database 열려 있는 데이터베이스
     * @param version GitCafe 버전 문자열
     * @param serverTls 기동 때 불러온 TLS 실행 환경. HTTP 이면 null.
     */
    public GitCafeContext(GitCafeHome home, ServerConfig serverConfig, Database database, String version, ServerTls serverTls) {
        this.home = home;
        this.serverConfig = serverConfig;
        this.serverTls = serverTls;
        this.database = database;
        this.dbSettings = new DbSettings(database);
        this.dbLogger = new DbLogger(database);
        this.initialSetup = new InitialSetup(database, dbSettings);
        this.sessionManager = new SessionManager(dbSettings);
        this.loginGuard = new LoginGuard(database, dbSettings);
        this.loginService = new LoginService(database, loginGuard, dbLogger);
        this.repoStorage = new RepoStorage(home);
        this.repoService = new RepoService(database, repoStorage);
        this.version = version;
    }

    /**
     * GitCafe 데이터 디렉토리를 반환한다.
     *
     * @return 데이터 디렉토리
     */
    public GitCafeHome getHome() {
        return home;
    }

    /**
     * 서버 기동 설정을 반환한다.
     *
     * @return 서버 기동 설정
     */
    public ServerConfig getServerConfig() {
        return serverConfig;
    }

    /**
     * 실행 중인 서버의 TLS 설정과 인증서 정보를 반환한다.
     *
     * @return TLS 실행 환경. HTTP 이면 null.
     */
    public ServerTls getServerTls() {
        return serverTls;
    }

    /**
     * 데이터베이스를 반환한다.
     *
     * @return 데이터베이스
     */
    public Database getDatabase() {
        return database;
    }

    /**
     * DB 에 저장되는 실행 중 설정을 반환한다.
     *
     * @return 실행 중 설정
     */
    public DbSettings getDbSettings() {
        return dbSettings;
    }

    /**
     * DB 로그 기록기를 반환한다.
     *
     * @return DB 로그 기록기
     */
    public DbLogger getDbLogger() {
        return dbLogger;
    }

    /**
     * 초기설정 처리기를 반환한다.
     *
     * @return 초기설정 처리기
     */
    public InitialSetup getInitialSetup() {
        return initialSetup;
    }

    /**
     * 웹 세션 관리자를 반환한다. 사용자를 잠그거나 삭제할 때 그 사용자의 세션을 끊는 데도 쓴다.
     *
     * @return 세션 관리자
     */
    public SessionManager getSessionManager() {
        return sessionManager;
    }

    /**
     * 로그인 차단기를 반환한다.
     *
     * @return 로그인 차단기
     */
    public LoginGuard getLoginGuard() {
        return loginGuard;
    }

    /**
     * 웹 로그인 판정기를 반환한다.
     *
     * @return 로그인 판정기
     */
    public LoginService getLoginService() {
        return loginService;
    }

    /**
     * bare 저장소 디렉토리 관리자를 반환한다.
     *
     * @return 저장소 디렉토리 관리자
     */
    public RepoStorage getRepoStorage() {
        return repoStorage;
    }

    /**
     * 저장소 생성/삭제 서비스를 반환한다.
     *
     * @return 저장소 서비스
     */
    public RepoService getRepoService() {
        return repoService;
    }

    /**
     * GitCafe 버전 문자열을 반환한다.
     *
     * @return 버전 문자열
     */
    public String getVersion() {
        return version;
    }
}
