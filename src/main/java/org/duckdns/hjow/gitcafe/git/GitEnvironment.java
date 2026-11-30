package org.duckdns.hjow.gitcafe.git;

import java.io.File;

import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.eclipse.jgit.lib.Config;
import org.eclipse.jgit.storage.file.FileBasedConfig;
import org.eclipse.jgit.util.FS;
import org.eclipse.jgit.util.SystemReader;

/**
 * JGit 이 GitCafe 의 규칙대로 동작하도록 실행 환경을 맞추는 클래스. 기동할 때 저장소를 다루기 전에 {@link #install(GitCafeHome)} 를 한 번 호출한다.
 *
 * <p>JGit 의 기본 동작 중 GitCafe 와 맞지 않는 것 (JGit 5.13 에서 확인함)</p>
 * <ul>
 *   <li>시스템 git 설정 파일의 위치를 알아내려고 외부 {@code git} 명령을 실행한다. → 서버는 시스템 git 을 쓰지 않는다. (PROGRESS.md 1.1 절)</li>
 *   <li>서버를 실행한 OS 사용자의 ~/.gitconfig 를 읽는다. → 서버 저장소의 동작이 그 사람의 개인 설정에 따라 달라지면 안 된다.</li>
 *   <li>~/.config/jgit/config 에 파일 시스템 측정값을 기록한다. → 모든 파일은 ~/.gitcafe 안에만 둔다.</li>
 * </ul>
 *
 * <p>그래서 시스템 설정과 사용자 설정은 비어 있는 설정으로 바꾸고, JGit 내부 설정은 ~/.gitcafe/jgit.config 를 쓰게 한다.
 * 저장소별 설정(저장소 디렉토리의 config 파일)은 그대로 쓴다.</p>
 */
public final class GitEnvironment {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private GitEnvironment() {
    }

    /**
     * JGit 이 GitCafe 전용 {@link SystemReader} 를 쓰게 한다. 여러 번 호출하면 마지막 호출의 경로가 쓰인다.
     *
     * @param home GitCafe 데이터 디렉토리
     */
    public static synchronized void install(GitCafeHome home) {
        SystemReader current = SystemReader.getInstance();
        SystemReader base = current instanceof GitCafeSystemReader ? ((GitCafeSystemReader) current).delegate : current;
        SystemReader.setInstance(new GitCafeSystemReader(base, home.getJGitConfigFile()));
    }

    /**
     * GitCafe 전용 SystemReader 가 설치되어 있는지 확인한다.
     *
     * @return 설치되어 있으면 true
     */
    public static boolean isInstalled() {
        return SystemReader.getInstance() instanceof GitCafeSystemReader;
    }

    /**
     * 설정 파일을 읽지도 쓰지도 않는 빈 설정. 시스템 설정과 사용자 설정 대신 쓴다.
     */
    static final class EmptyConfig extends FileBasedConfig {

        /**
         * 빈 설정을 만든다.
         *
         * @param parent 상위 설정. 없으면 null.
         * @param fs     파일 시스템 정보
         */
        EmptyConfig(Config parent, FS fs) {
            super(parent, null, fs);
        }

        /**
         * 아무것도 읽지 않는다.
         */
        @Override
        public void load() {
            // 빈 설정이므로 읽을 파일이 없다.
        }

        /**
         * 아무것도 쓰지 않는다.
         */
        @Override
        public void save() {
            // 빈 설정이므로 쓸 파일이 없다.
        }

        /**
         * 바뀐 적이 없다고 알린다. (다시 읽지 않게 한다)
         *
         * @return 항상 false
         */
        @Override
        public boolean isOutdated() {
            return false;
        }
    }

    /**
     * 설정 파일 위치만 GitCafe 규칙대로 바꾸고 나머지(환경 변수, 시스템 속성, 시각 등)는 JGit 기본 구현에 맡기는 SystemReader.
     */
    static final class GitCafeSystemReader extends SystemReader {

        /** 설정 파일 외의 모든 일을 맡기는 JGit 기본 SystemReader. */
        private final SystemReader delegate;

        /** JGit 내부 설정 파일 (~/.gitcafe/jgit.config). */
        private final File jgitConfigFile;

        /**
         * SystemReader 를 만든다.
         *
         * @param delegate       나머지 일을 맡길 기본 SystemReader
         * @param jgitConfigFile JGit 내부 설정 파일
         */
        GitCafeSystemReader(SystemReader delegate, File jgitConfigFile) {
            this.delegate = delegate;
            this.jgitConfigFile = jgitConfigFile;
            setPlatformChecker();
        }

        /**
         * 이 컴퓨터의 호스트 이름을 반환한다.
         *
         * @return 호스트 이름
         */
        @Override
        public String getHostname() {
            return delegate.getHostname();
        }

        /**
         * 환경 변수 값을 반환한다.
         *
         * @param variable 환경 변수 이름
         * @return 값. 없으면 null.
         */
        @Override
        public String getenv(String variable) {
            return delegate.getenv(variable);
        }

        /**
         * 시스템 속성 값을 반환한다.
         *
         * @param key 속성 이름
         * @return 값. 없으면 null.
         */
        @Override
        public String getProperty(String key) {
            return delegate.getProperty(key);
        }

        /**
         * 사용자 설정(~/.gitconfig) 대신 빈 설정을 반환한다.
         *
         * @param parent 상위 설정
         * @param fs     파일 시스템 정보
         * @return 빈 설정
         */
        @Override
        public FileBasedConfig openUserConfig(Config parent, FS fs) {
            return new EmptyConfig(parent, fs);
        }

        /**
         * 시스템 설정 대신 빈 설정을 반환한다. 외부 git 명령으로 시스템 설정 위치를 찾지 않는다.
         *
         * @param parent 상위 설정
         * @param fs     파일 시스템 정보
         * @return 빈 설정
         */
        @Override
        public FileBasedConfig openSystemConfig(Config parent, FS fs) {
            return new EmptyConfig(parent, fs);
        }

        /**
         * JGit 내부 설정으로 ~/.gitcafe/jgit.config 를 반환한다.
         *
         * @param parent 상위 설정
         * @param fs     파일 시스템 정보
         * @return ~/.gitcafe/jgit.config 설정
         */
        @Override
        public FileBasedConfig openJGitConfig(Config parent, FS fs) {
            return new FileBasedConfig(parent, jgitConfigFile, fs);
        }

        /**
         * 현재 시각을 반환한다.
         *
         * @return 현재 시각 (밀리초)
         */
        @Override
        public long getCurrentTime() {
            return delegate.getCurrentTime();
        }

        /**
         * 지정한 시각의 시간대 차이를 반환한다.
         *
         * @param when 시각 (밀리초)
         * @return UTC 와의 차이 (분)
         */
        @Override
        public int getTimezone(long when) {
            return delegate.getTimezone(when);
        }
    }
}
