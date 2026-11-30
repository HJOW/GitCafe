package org.duckdns.hjow.gitcafe.config;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/**
 * GitCafe 가 만드는 모든 파일의 저장 위치(OS 사용자 홈 폴더 내 .gitcafe 디렉토리)를 관리하는 클래스.
 *
 * <p>DB 데이터, 설정 값, 로그 파일, git 저장소는 모두 이 클래스가 알려주는 경로 아래에만 저장해야 한다.
 * 프로그램 종료 후 이 디렉토리를 통째로 지우면 GitCafe 의 모든 설정과 데이터가 초기화된다.</p>
 *
 * <p>사용법: {@link #resolve()} 로 객체를 얻고, 기동 시 {@link #ensureDirectories()} 를 한 번 호출한다.</p>
 */
public final class GitCafeHome {

    /** 사용자 홈 폴더 아래에 만드는 GitCafe 데이터 디렉토리의 이름. */
    public static final String DIR_NAME = ".gitcafe";

    /** 서버 기동 설정 파일의 이름. */
    public static final String PROPERTIES_FILE_NAME = "gitcafe.properties";

    /** H2 데이터베이스 파일의 기본 이름. (실제 파일은 이 이름 뒤에 .mv.db 가 붙는다.) */
    public static final String DB_NAME = "gitcafe";

    /** GitCafe 데이터 디렉토리 (~/.gitcafe). */
    private final File root;

    /**
     * 지정한 디렉토리를 GitCafe 데이터 디렉토리로 사용하는 객체를 만든다.
     *
     * @param root GitCafe 데이터 디렉토리
     */
    public GitCafeHome(File root) {
        if (root == null) {
            throw new IllegalArgumentException("root 는 null 일 수 없습니다.");
        }
        this.root = root.getAbsoluteFile();
    }

    /**
     * OS 사용자 홈 폴더(시스템 속성 user.home) 아래의 .gitcafe 디렉토리를 가리키는 객체를 만든다.
     *
     * @return GitCafe 데이터 디렉토리 객체
     * @throws IllegalStateException 사용자 홈 폴더를 알 수 없는 경우
     */
    public static GitCafeHome resolve() {
        String userHome = System.getProperty("user.home");
        if (userHome == null || userHome.trim().isEmpty()) {
            throw new IllegalStateException("사용자 홈 폴더(user.home)를 알 수 없습니다.");
        }
        return new GitCafeHome(new File(userHome, DIR_NAME));
    }

    /**
     * GitCafe 데이터 디렉토리를 반환한다.
     *
     * @return ~/.gitcafe 디렉토리
     */
    public File getRoot() {
        return root;
    }

    /**
     * H2 데이터 파일이 들어가는 디렉토리를 반환한다.
     *
     * @return ~/.gitcafe/db 디렉토리
     */
    public File getDbDir() {
        return new File(root, "db");
    }

    /**
     * H2 데이터베이스의 기본 경로(확장자 제외)를 반환한다. JDBC URL 을 만들 때 사용한다.
     *
     * @return ~/.gitcafe/db/gitcafe
     */
    public File getDbFile() {
        return new File(getDbDir(), DB_NAME);
    }

    /**
     * bare git 저장소들이 들어가는 디렉토리를 반환한다.
     *
     * @return ~/.gitcafe/repos 디렉토리
     */
    public File getReposDir() {
        return new File(root, "repos");
    }

    /**
     * 삭제 중인 저장소를 잠시 옮겨 두는 디렉토리를 반환한다. 필요할 때 만들고, 기동할 때 남은 내용을 지운다.
     *
     * @return ~/.gitcafe/trash 디렉토리
     */
    public File getTrashDir() {
        return new File(root, "trash");
    }

    /**
     * JGit 라이브러리가 쓰는 내부 설정 파일을 반환한다. (파일 시스템의 시각 정밀도 측정값 등)
     * JGit 의 기본 위치(~/.config/jgit/config) 대신 이 파일을 쓰게 해서 모든 파일이 ~/.gitcafe 안에 있게 한다.
     *
     * @return ~/.gitcafe/jgit.config 파일
     */
    public File getJGitConfigFile() {
        return new File(root, "jgit.config");
    }

    /**
     * 파일 로그가 들어가는 디렉토리를 반환한다.
     *
     * @return ~/.gitcafe/logs 디렉토리
     */
    public File getLogsDir() {
        return new File(root, "logs");
    }

    /**
     * 서버 기동 설정 파일을 반환한다.
     *
     * @return ~/.gitcafe/gitcafe.properties 파일
     */
    public File getPropertiesFile() {
        return new File(root, PROPERTIES_FILE_NAME);
    }

    /**
     * 데이터 디렉토리와 하위 디렉토리(db, repos, logs)가 없으면 만든다. 이미 있으면 아무 일도 하지 않는다.
     *
     * @throws IOException 디렉토리를 만들 수 없는 경우
     */
    public void ensureDirectories() throws IOException {
        Files.createDirectories(root.toPath());
        Files.createDirectories(getDbDir().toPath());
        Files.createDirectories(getReposDir().toPath());
        Files.createDirectories(getLogsDir().toPath());
    }

    /**
     * 데이터 디렉토리 경로를 문자열로 반환한다.
     *
     * @return 데이터 디렉토리의 절대 경로
     */
    @Override
    public String toString() {
        return root.getPath();
    }
}
