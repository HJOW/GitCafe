package org.duckdns.hjow.gitcafe;

import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.config.ServerConfig;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.log.DbLogger;

/**
 * GitCafe 가 실행되는 동안 공유하는 객체들을 한데 묶은 실행 환경.
 *
 * <p>기동할 때 {@link GitCafe} 가 하나 만들어 화면 핸들러 등에 넘겨준다.
 * 전역 변수나 싱글턴 대신 이 객체를 통해 데이터 경로, 설정, DB, 로그 기록기를 얻는다.</p>
 */
public final class GitCafeContext {

    /** GitCafe 데이터 디렉토리 (~/.gitcafe). */
    private final GitCafeHome home;

    /** 서버 기동 설정 (포트, 바인딩 주소). */
    private final ServerConfig serverConfig;

    /** H2 데이터베이스. */
    private final Database database;

    /** DB 에 저장되는 실행 중 설정. */
    private final DbSettings dbSettings;

    /** DB 로그 기록기. */
    private final DbLogger dbLogger;

    /** GitCafe 버전 문자열. */
    private final String version;

    /**
     * 실행 환경을 만든다. DB 설정 객체와 DB 로그 기록기는 넘겨받은 데이터베이스로 직접 만든다.
     *
     * @param home         GitCafe 데이터 디렉토리
     * @param serverConfig 서버 기동 설정
     * @param database     열려 있는 데이터베이스
     * @param version      GitCafe 버전 문자열
     */
    public GitCafeContext(GitCafeHome home, ServerConfig serverConfig, Database database, String version) {
        this.home = home;
        this.serverConfig = serverConfig;
        this.database = database;
        this.dbSettings = new DbSettings(database);
        this.dbLogger = new DbLogger(database);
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
     * GitCafe 버전 문자열을 반환한다.
     *
     * @return 버전 문자열
     */
    public String getVersion() {
        return version;
    }
}
