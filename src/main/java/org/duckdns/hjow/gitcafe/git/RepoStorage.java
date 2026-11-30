package org.duckdns.hjow.gitcafe.git;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.concurrent.locks.ReadWriteLock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.auth.SecureTokens;
import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;

/**
 * bare git 저장소 디렉토리(~/.gitcafe/repos/{고유ID}.git)를 만들고, 열고, 지우는 클래스.
 *
 * <p>고유ID 는 반드시 DB 에 저장된 값({@link org.duckdns.hjow.gitcafe.db.RepoInfo#getRepoId()})을 넘긴다.
 * 형식이 맞지 않는 고유ID 는 경로 조작을 막기 위해 거부한다.</p>
 *
 * <p>삭제는 두 단계로 한다. 먼저 {@link #moveToTrash(String)} 로 디렉토리를 ~/.gitcafe/trash 로 옮기고(이름 바꾸기 한 번),
 * DB 에서 지운 뒤 {@link #deleteTree(File)} 로 지운다. 사용 중이라 옮기지 못하면 아무것도 지우지 않은 상태로 실패하고,
 * 다 지우지 못한 파일은 휴지통에 남았다가 다음 기동 때 {@link #purgeTrash()} 가 지운다.</p>
 */
public final class RepoStorage {

    /** 새 저장소의 기본 브랜치 이름. */
    public static final String DEFAULT_BRANCH = "main";

    /** 저장소 디렉토리 이름의 접미어. */
    private static final String SUFFIX = ".git";

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(RepoStorage.class.getName());

    /** GitCafe 데이터 디렉토리. */
    private final GitCafeHome home;

    /** 고유ID 해시로 선택하는 잠금 목록. 들어온 요청 수와 무관하게 크기를 유지한다. */
    private final ReadWriteLock[] accessLocks = new ReadWriteLock[64];

    /**
     * 저장소 디렉토리 관리자를 만든다.
     *
     * @param home GitCafe 데이터 디렉토리
     */
    public RepoStorage(GitCafeHome home) {
        this.home = home;
        for (int i = 0; i < accessLocks.length; i++) {
            accessLocks[i] = new ReentrantReadWriteLock(true);
        }
    }

    /**
     * Git 전송과 저장소 삭제를 조율하는 잠금을 반환한다. ID 대소문자가 달라도 같은 잠금을 쓴다.
     * 읽기 전송은 읽기 잠금을, push 와 삭제는 쓰기 잠금을 쓰고 DB 조회 전에 획득한다.
     *
     * @param repoId 형식을 검증한 고유ID
     * @return 저장소에 대응하는 잠금
     */
    public ReadWriteLock lockFor(String repoId) {
        int hash = repoId.toLowerCase(Locale.ROOT).hashCode();
        return accessLocks[Math.floorMod(hash, accessLocks.length)];
    }

    /**
     * 저장소의 디렉토리를 반환한다. 디렉토리가 실제로 있는지는 확인하지 않는다.
     *
     * @param repoId 고유ID (DB 에 저장된 값)
     * @return ~/.gitcafe/repos/{고유ID}.git
     * @throws IllegalArgumentException 고유ID 형식이 맞지 않는 경우
     */
    public File directoryOf(String repoId) {
        if (!Validators.isValidRepoId(repoId)) {
            throw new IllegalArgumentException("저장소 고유ID 형식이 올바르지 않습니다.");
        }
        return new File(home.getReposDir(), repoId + SUFFIX);
    }

    /**
     * 저장소 디렉토리가 있는지 확인한다.
     *
     * @param repoId 고유ID
     * @return 디렉토리가 있으면 true
     */
    public boolean exists(String repoId) {
        return directoryOf(repoId).exists();
    }

    /**
     * 빈 bare 저장소를 만든다. 기본 브랜치는 {@link #DEFAULT_BRANCH} 이다.
     *
     * @param repoId 고유ID
     * @throws IOException 같은 이름의 디렉토리가 이미 있거나 만들지 못한 경우. 실패하면 만들던 디렉토리를 지운다.
     */
    public void create(String repoId) throws IOException {
        File dir = directoryOf(repoId);
        if (dir.exists()) {
            throw new IOException("저장소 디렉토리가 이미 있습니다: " + dir);
        }
        try (Git git = Git.init().setBare(true).setDirectory(dir).setInitialBranch(DEFAULT_BRANCH).call()) {
            git.getRepository().getConfig().save();
        } catch (GitAPIException | RuntimeException e) {
            deleteTree(dir);
            throw new IOException("저장소를 만들지 못했습니다: " + repoId, e);
        }
    }

    /**
     * 저장소를 연다. 다 쓴 뒤 반드시 {@link Repository#close()} 로 닫아야 한다. (try-with-resources 권장)
     *
     * @param repoId 고유ID
     * @return 열린 저장소
     * @throws IOException 디렉토리가 없거나 저장소가 아닌 경우
     */
    public Repository open(String repoId) throws IOException {
        File dir = directoryOf(repoId);
        if (!dir.isDirectory()) {
            throw new IOException("저장소 디렉토리가 없습니다: " + dir);
        }
        return new FileRepositoryBuilder().setGitDir(dir).setMustExist(true).build();
    }

    /**
     * 저장소 디렉토리를 휴지통(~/.gitcafe/trash)으로 옮긴다. 이름 바꾸기 한 번으로 옮기므로 중간 상태가 남지 않는다.
     *
     * @param repoId 고유ID
     * @return 옮겨진 위치. 디렉토리가 원래 없었으면 null.
     * @throws IOException 옮기지 못한 경우 (Windows 에서 다른 요청이 파일을 쓰고 있으면 실패할 수 있다)
     */
    public File moveToTrash(String repoId) throws IOException {
        File dir = directoryOf(repoId);
        if (!dir.exists()) {
            return null;
        }
        File trash = home.getTrashDir();
        Files.createDirectories(trash.toPath());
        File target = new File(trash, repoId + "-" + System.currentTimeMillis() + "-" + SecureTokens.randomHex(4));
        Files.move(dir.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
        return target;
    }

    /**
     * 휴지통으로 옮긴 저장소 디렉토리를 원래 자리로 되돌린다. DB 삭제에 실패했을 때 쓴다.
     *
     * @param trashed {@link #moveToTrash(String)} 가 돌려준 위치
     * @param repoId  고유ID
     * @throws IOException 되돌리지 못한 경우
     */
    public void restoreFromTrash(File trashed, String repoId) throws IOException {
        Files.move(trashed.toPath(), directoryOf(repoId).toPath(), StandardCopyOption.ATOMIC_MOVE);
    }

    /**
     * 디렉토리와 그 안의 모든 파일을 지운다. 지우지 못한 파일이 있어도 나머지는 계속 지운다.
     *
     * @param dir 지울 디렉토리. 없으면 아무 일도 하지 않는다.
     * @return 모두 지웠으면 true
     */
    public boolean deleteTree(File dir) {
        if (dir == null || !dir.exists()) {
            return true;
        }
        DeletingVisitor visitor = new DeletingVisitor();
        try {
            Files.walkFileTree(dir.toPath(), visitor);
        } catch (IOException e) {
            LOG.log(Level.WARNING, "디렉토리를 지우지 못했습니다: " + dir, e);
            return false;
        }
        return visitor.ok && !dir.exists();
    }

    /**
     * 휴지통에 남은 디렉토리를 모두 지운다. 기동할 때 호출한다.
     */
    public void purgeTrash() {
        File trash = home.getTrashDir();
        File[] items = trash.listFiles();
        if (items == null) {
            return;
        }
        for (File item : items) {
            if (!deleteTree(item)) {
                LOG.warning("휴지통의 저장소를 지우지 못했습니다: " + item);
            }
        }
    }

    /**
     * 디렉토리 트리를 돌며 파일을 지우고, 하위 항목을 다 지운 디렉토리를 지우는 방문자.
     * 지우지 못한 항목이 있어도 멈추지 않고 {@link #ok} 만 false 로 바꾼다.
     */
    private static final class DeletingVisitor extends SimpleFileVisitor<Path> {

        /** 지금까지 모든 항목을 지웠으면 true. */
        private boolean ok = true;

        /**
         * 방문자를 만든다.
         */
        DeletingVisitor() {
        }

        /**
         * 파일을 지운다.
         *
         * @param file  파일
         * @param attrs 파일 속성
         * @return 계속 진행
         */
        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
            delete(file);
            return FileVisitResult.CONTINUE;
        }

        /**
         * 읽을 수 없는 항목은 실패로 기록하고 계속 진행한다.
         *
         * @param file 항목
         * @param exc  발생한 예외
         * @return 계속 진행
         */
        @Override
        public FileVisitResult visitFileFailed(Path file, IOException exc) {
            ok = false;
            return FileVisitResult.CONTINUE;
        }

        /**
         * 하위 항목을 다 처리한 디렉토리를 지운다.
         *
         * @param dir 디렉토리
         * @param exc 하위 항목 처리 중 발생한 예외. 없으면 null.
         * @return 계속 진행
         */
        @Override
        public FileVisitResult postVisitDirectory(Path dir, IOException exc) {
            delete(dir);
            return FileVisitResult.CONTINUE;
        }

        /**
         * 파일 하나를 지운다. 읽기 전용 속성 때문에 실패하면 속성을 풀고 다시 시도한다. (git 의 pack 파일은 읽기 전용이다)
         *
         * @param path 지울 파일 또는 빈 디렉토리
         */
        private void delete(Path path) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException first) {
                File file = path.toFile();
                if (!file.setWritable(true) || !file.delete()) {
                    LOG.log(Level.FINE, "파일을 지우지 못했습니다: " + path, first);
                    ok = false;
                }
            }
        }
    }
}
