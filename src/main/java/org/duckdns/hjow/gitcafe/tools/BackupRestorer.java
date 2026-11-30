package org.duckdns.hjow.gitcafe.tools;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.Enumeration;
import java.util.List;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;

import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.Schema;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.log.DbLogger;
import org.duckdns.hjow.gitcafe.log.LogType;

/**
 * 백업 파일(zip)로 GitCafe 데이터 전체를 되돌리는 클래스. 구성은 {@link BackupFormat} 에 있다.
 *
 * <p>순서</p>
 * <ol>
 *   <li>{@link #inspect(File)}: 백업 파일의 형식과 모든 항목 이름을 검사하고 백업 정보를 읽는다. (아무것도 바꾸지 않음)</li>
 *   <li>{@link #restore(Inspection)}: GitCafe 가 실행 중이 아닌지 확인한 뒤, ~/.gitcafe/restore-tmp-{일시} 에 저장소 파일을 풀고
 *       새 DB 에 SQL 을 실행해 검사한다. 문제가 없으면 지금 데이터(db, repos, gitcafe.properties)를
 *       ~/.gitcafe/before-restore-{일시} 로 옮기고 준비한 데이터로 바꾼다. 바꾸는 도중 실패하면 원래대로 되돌린다.</li>
 * </ol>
 *
 * <p>로그(logs), 휴지통(trash), JGit 설정(jgit.config)은 건드리지 않는다.
 * 복원한 DB 에는 복원 사실을 ADMIN 로그로 남긴다.</p>
 */
final class BackupRestorer {

    /** 임시로 풀어 둔 DB 스크립트 파일 이름. */
    private static final String STAGED_SCRIPT = "restore.sql";

    /** 지금 데이터와 바꿀 항목 이름 (데이터 디렉토리 안의 이름). */
    private static final String[] SWAP_ITEMS = {"db", "repos", BackupFormat.PROPERTIES};

    /** GitCafe 데이터 디렉토리. */
    private final GitCafeHome home;

    /**
     * 복원기를 만든다.
     *
     * @param home 복원할 GitCafe 데이터 디렉토리
     */
    BackupRestorer(GitCafeHome home) {
        this.home = home;
    }

    /**
     * 백업 파일을 검사하고 백업 정보를 읽는다. 데이터는 바꾸지 않는다.
     *
     * @param source 백업 파일
     * @return 검사 결과 (백업 정보)
     * @throws ToolException 파일이 없거나, 백업 파일이 아니거나, 허용되지 않는 항목이 있는 경우
     */
    Inspection inspect(File source) throws ToolException {
        if (!source.isFile()) {
            throw new ToolException("tool.restore.noFile", source.getAbsolutePath());
        }
        try (ZipFile zip = new ZipFile(source)) {
            boolean hasScript = false;
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                String name = e.nextElement().getName();
                if (!BackupFormat.isAllowedEntry(name)) {
                    throw new ToolException("tool.restore.badEntry", name);
                }
                hasScript |= name.equals(BackupFormat.DB_SCRIPT);
            }
            ZipEntry manifestEntry = zip.getEntry(BackupFormat.MANIFEST);
            if (manifestEntry == null || !hasScript) {
                throw new ToolException("tool.restore.notBackup", source.getAbsolutePath());
            }
            Properties manifest = new Properties();
            try (Reader reader = new InputStreamReader(zip.getInputStream(manifestEntry), StandardCharsets.UTF_8)) {
                manifest.load(reader);
            }
            String format = manifest.getProperty(BackupFormat.KEY_FORMAT, "");
            if (!String.valueOf(BackupFormat.FORMAT_VERSION).equals(format.trim())) {
                throw new ToolException("tool.restore.badFormat", format);
            }
            return new Inspection(source, manifest);
        } catch (ZipException e) {
            throw new ToolException(e, "tool.restore.notBackup", source.getAbsolutePath());
        } catch (IOException e) {
            throw new ToolException(e, "tool.restore.readFailed", source.getAbsolutePath(), e.toString());
        }
    }

    /**
     * 검사한 백업 파일로 데이터를 바꾼다.
     *
     * @param inspection {@link #inspect(File)} 의 결과
     * @return 이전 데이터를 옮겨 둔 디렉토리. 옮길 데이터가 없었으면 null.
     * @throws ToolException GitCafe 가 실행 중이거나, 백업 내용이 올바르지 않거나, 파일 작업에 실패한 경우
     */
    File restore(Inspection inspection) throws ToolException {
        ensureNotRunning();
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date());
        File stage = new File(home.getRoot(), "restore-tmp-" + stamp);
        File before = new File(home.getRoot(), "before-restore-" + stamp);
        try {
            Files.createDirectories(stage.toPath());
            extract(inspection.getSource(), stage);
            buildDatabase(stage, inspection);
            return swap(stage, before);
        } catch (IOException e) {
            throw new ToolException(e, "tool.restore.failed", e.toString());
        } finally {
            if (stage.exists()) {
                deleteTree(stage.toPath());
            }
        }
    }

    /**
     * 지금 데이터의 DB 를 열어 보고, 다른 프로세스(실행 중인 GitCafe)가 쓰고 있으면 거부한다.
     *
     * @throws ToolException GitCafe 가 실행 중인 경우
     */
    private void ensureNotRunning() throws ToolException {
        File dbFile = new File(home.getDbDir(), GitCafeHome.DB_NAME + BackupTool.H2_FILE_SUFFIX);
        if (dbFile.isFile()) {
            BackupTool.openDatabase(home).close();
        }
    }

    /**
     * 백업 파일의 저장소, 설정 파일, DB 스크립트를 준비 디렉토리에 푼다.
     *
     * @param source 백업 파일
     * @param stage  준비 디렉토리
     * @throws IOException  풀지 못한 경우
     * @throws ToolException 항목 경로가 준비 디렉토리 밖을 가리키는 경우
     */
    private static void extract(File source, File stage) throws IOException, ToolException {
        Path root = stage.getCanonicalFile().toPath();
        Files.createDirectories(root.resolve("repos"));
        try (ZipFile zip = new ZipFile(source)) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements();) {
                ZipEntry entry = e.nextElement();
                String name = entry.getName();
                if (name.equals(BackupFormat.MANIFEST)) {
                    continue;
                }
                String targetName = name.equals(BackupFormat.DB_SCRIPT) ? STAGED_SCRIPT : name;
                Path target = root.resolve(targetName).normalize();
                if (!target.startsWith(root) || !BackupFormat.isAllowedEntry(name)) {
                    throw new ToolException("tool.restore.badEntry", name);
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(target);
                    continue;
                }
                Files.createDirectories(target.getParent());
                try (InputStream in = zip.getInputStream(entry)) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }
                if (entry.getTime() > 0) {
                    target.toFile().setLastModified(entry.getTime());
                }
            }
        }
    }

    /**
     * 준비 디렉토리에 새 DB 를 만들어 백업의 SQL 을 실행하고 내용을 검사한다. 복원 사실을 ADMIN 로그로 남긴다.
     *
     * @param stage      준비 디렉토리 (저장소와 DB 스크립트를 풀어 둔 곳)
     * @param inspection 백업 정보
     * @throws ToolException SQL 실행에 실패했거나 마스터 관리자가 없거나 저장소 파일이 빠진 경우
     */
    private static void buildDatabase(File stage, Inspection inspection) throws ToolException {
        GitCafeHome stageHome = new GitCafeHome(stage);
        File script = new File(stage, STAGED_SCRIPT);
        Database database = new Database(stageHome);
        try {
            database.open();
            try (Connection conn = database.getConnection(); Statement st = conn.createStatement()) {
                st.execute("RUNSCRIPT FROM '" + script.getAbsolutePath().replace("'", "''") + "' CHARSET 'UTF-8'");
                if (!Schema.exists(conn) || !UserDao.existsMaster(conn)) {
                    throw new ToolException("tool.restore.noMaster");
                }
                List<String> missing = new ArrayList<String>();
                for (RepoInfo repo : RepoDao.listAll(conn)) {
                    if (!new File(new File(stage, "repos"), repo.getRepoId() + ".git").isDirectory()) {
                        missing.add(repo.getRepoId());
                    }
                }
                if (!missing.isEmpty()) {
                    throw new ToolException("tool.restore.missingRepos", String.join(", ", missing));
                }
            }
            new DbLogger(database).info(LogType.ADMIN, null, null, "백업 파일로 복원했습니다: "
                    + inspection.getSource().getAbsolutePath() + " (백업 일시 " + inspection.getCreatedAt() + ")");
        } catch (SQLException e) {
            throw new ToolException(e, "tool.restore.dbFailed", e.getMessage());
        } finally {
            database.close();
        }
        if (!script.delete()) {
            script.deleteOnExit();
        }
    }

    /**
     * 지금 데이터를 이전 데이터 디렉토리로 옮기고 준비한 데이터로 바꾼다. 실패하면 옮긴 것을 되돌린다.
     *
     * @param stage  준비 디렉토리
     * @param before 이전 데이터를 옮겨 둘 디렉토리
     * @return 이전 데이터 디렉토리. 옮긴 것이 없으면 null.
     * @throws IOException 옮기지 못한 경우 (되돌리기를 시도한 뒤 던진다)
     */
    private File swap(File stage, File before) throws IOException {
        List<String> movedAway = new ArrayList<String>();
        List<String> movedIn = new ArrayList<String>();
        try {
            for (String item : SWAP_ITEMS) {
                File staged = new File(stage, item);
                File current = new File(home.getRoot(), item);
                if (!staged.exists()) {
                    continue;
                }
                if (current.exists()) {
                    Files.createDirectories(before.toPath());
                    Files.move(current.toPath(), new File(before, item).toPath());
                    movedAway.add(item);
                }
                Files.move(staged.toPath(), current.toPath());
                movedIn.add(item);
            }
        } catch (IOException e) {
            for (String item : movedIn) {
                Files.move(new File(home.getRoot(), item).toPath(), new File(stage, item).toPath());
            }
            for (String item : movedAway) {
                Files.move(new File(before, item).toPath(), new File(home.getRoot(), item).toPath());
            }
            throw e;
        }
        return movedAway.isEmpty() ? null : before;
    }

    /**
     * 디렉토리를 통째로 지운다. 지우지 못한 파일은 그대로 둔다.
     *
     * @param dir 지울 디렉토리
     */
    private static void deleteTree(Path dir) {
        try {
            Files.walk(dir).sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException e) {
            // 남은 준비 파일은 다음 복원 때 다른 이름을 쓰므로 그대로 둔다.
        }
    }

    /**
     * 백업 파일 검사 결과. 복원을 확인받을 때 보여줄 백업 정보를 담는다.
     */
    static final class Inspection {

        /** 백업 파일. */
        private final File source;

        /** 백업 정보. */
        private final Properties manifest;

        /**
         * 검사 결과를 만든다.
         *
         * @param source   백업 파일
         * @param manifest 백업 정보
         */
        Inspection(File source, Properties manifest) {
            this.source = source;
            this.manifest = manifest;
        }

        /**
         * 백업 파일을 반환한다.
         *
         * @return 백업 파일
         */
        File getSource() {
            return source;
        }

        /**
         * 백업을 만든 일시를 반환한다.
         *
         * @return 만든 일시 (yyyy-MM-dd HH:mm:ss)
         */
        String getCreatedAt() {
            return manifest.getProperty(BackupFormat.KEY_CREATED, "?");
        }

        /**
         * 백업을 만든 GitCafe 버전을 반환한다.
         *
         * @return 버전
         */
        String getVersion() {
            return manifest.getProperty(BackupFormat.KEY_VERSION, "?");
        }

        /**
         * 백업에 든 저장소 수를 반환한다.
         *
         * @return 저장소 수 (문자열)
         */
        String getRepoCount() {
            return manifest.getProperty(BackupFormat.KEY_REPOS, "?");
        }

        /**
         * 백업에 든 사용자 수를 반환한다.
         *
         * @return 사용자 수 (문자열)
         */
        String getUserCount() {
            return manifest.getProperty(BackupFormat.KEY_USERS, "?");
        }
    }
}
