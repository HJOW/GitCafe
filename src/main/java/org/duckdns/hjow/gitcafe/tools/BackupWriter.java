package org.duckdns.hjow.gitcafe.tools;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Properties;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.config.ServerTls;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.log.DbLogger;
import org.duckdns.hjow.gitcafe.log.LogType;

/**
 * GitCafe 데이터 전체를 백업 파일(zip) 하나로 만드는 클래스. 구성은 {@link BackupFormat} 에 있다.
 *
 * <p>GitCafe 를 종료한 상태에서만 동작한다. 실행 중이면 DB 파일을 열 수 없으므로 {@link ToolException} 으로 알린다.
 * 백업 파일은 같은 폴더의 임시 파일(.part)에 먼저 쓴 뒤 이름을 바꾸므로, 도중에 실패해도 반쯤 쓴 백업 파일이 남지 않는다.</p>
 *
 * <p>사용법: {@code BackupWriter.Result r = new BackupWriter(home, version).write(new File("backup.zip"));}</p>
 */
final class BackupWriter {

    /** 파일을 zip 에 옮겨 담을 때 쓰는 버퍼 크기. */
    private static final int BUFFER_SIZE = 64 * 1024;

    /** GitCafe 데이터 디렉토리. */
    private final GitCafeHome home;

    /** 백업 정보에 적을 GitCafe 버전. */
    private final String version;

    /**
     * 백업 작성기를 만든다.
     *
     * @param home    백업할 GitCafe 데이터 디렉토리
     * @param version 백업 정보에 적을 GitCafe 버전
     */
    BackupWriter(GitCafeHome home, String version) {
        this.home = home;
        this.version = version == null ? "" : version;
    }

    /**
     * 백업 파일을 만든다. 이미 있는 파일은 덮어쓴다. (덮어쓸지는 호출한 쪽에서 미리 확인한다)
     *
     * @param target 만들 백업 파일
     * @return 백업 결과 (저장소 수, 사용자 수, 파일 크기)
     * @throws ToolException 백업할 데이터가 없거나, GitCafe 가 실행 중이거나, 파일을 쓰지 못한 경우
     */
    Result write(File target) throws ToolException {
        File dbFile = new File(home.getDbDir(), GitCafeHome.DB_NAME + BackupTool.H2_FILE_SUFFIX);
        if (!dbFile.isFile()) {
            throw new ToolException("tool.backup.noData", home.getRoot());
        }
        Database database = BackupTool.openDatabase(home);
        try {
            if (!database.isSchemaReady()) {
                throw new ToolException("tool.backup.notSetUp");
            }
            File parent = target.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new ToolException("tool.backup.cannotWrite", target.getAbsolutePath());
            }
            File temp = new File(parent, target.getName() + ".part");
            int repos;
            int users;
            try (Connection conn = database.getConnection()) {
                repos = count(conn, "SELECT COUNT(*) FROM GC_REPO");
                users = count(conn, "SELECT COUNT(*) FROM GC_USER");
                String schema = settingValue(conn, "schema.version");
                try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(temp)))) {
                    writeManifest(zip, schema, repos, users);
                    writeDbScript(zip, conn);
                    File props = home.getPropertiesFile();
                    if (props.isFile()) {
                        addFile(zip, props.toPath(), BackupFormat.PROPERTIES);
                    }
                    addRepos(zip, home.getReposDir().toPath(), ServerTls.backupExclusions(home));
                }
                Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | SQLException e) {
                if (temp.exists() && !temp.delete()) {
                    temp.deleteOnExit();
                }
                throw new ToolException(e, "tool.backup.failed", target.getAbsolutePath(), e.toString());
            }
            new DbLogger(database).info(LogType.ADMIN, null, null,
                    "백업 파일을 만들었습니다: " + target.getAbsolutePath() + " (저장소 " + repos + "개, 사용자 " + users + "명)");
            return new Result(repos, users, target.length());
        } finally {
            database.close();
        }
    }

    /**
     * 백업 정보 항목을 쓴다.
     *
     * @param zip    zip 출력
     * @param schema DB 스키마 버전
     * @param repos  저장소 수
     * @param users  사용자 수
     * @throws IOException 쓰지 못한 경우
     */
    private void writeManifest(ZipOutputStream zip, String schema, int repos, int users) throws IOException {
        Properties props = new Properties();
        props.setProperty(BackupFormat.KEY_FORMAT, String.valueOf(BackupFormat.FORMAT_VERSION));
        props.setProperty(BackupFormat.KEY_VERSION, version);
        props.setProperty(BackupFormat.KEY_SCHEMA, schema == null ? "" : schema);
        props.setProperty(BackupFormat.KEY_CREATED, new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date()));
        props.setProperty(BackupFormat.KEY_REPOS, String.valueOf(repos));
        props.setProperty(BackupFormat.KEY_USERS, String.valueOf(users));
        zip.putNextEntry(new ZipEntry(BackupFormat.MANIFEST));
        Writer writer = new OutputStreamWriter(new NonClosingOutputStream(zip), StandardCharsets.UTF_8);
        props.store(writer, "GitCafe backup");
        writer.flush();
        zip.closeEntry();
    }

    /**
     * DB 전체를 H2 SCRIPT 문으로 뽑아 UTF-8 SQL 항목으로 쓴다.
     *
     * @param zip  zip 출력
     * @param conn DB 연결
     * @throws IOException  쓰지 못한 경우
     * @throws SQLException SCRIPT 실행에 실패한 경우
     */
    private static void writeDbScript(ZipOutputStream zip, Connection conn) throws IOException, SQLException {
        zip.putNextEntry(new ZipEntry(BackupFormat.DB_SCRIPT));
        Writer writer = new OutputStreamWriter(new NonClosingOutputStream(zip), StandardCharsets.UTF_8);
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("SCRIPT")) {
            while (rs.next()) {
                writer.write(rs.getString(1));
                writer.write('\n');
            }
        }
        writer.flush();
        zip.closeEntry();
    }

    /**
     * 저장소 디렉토리 아래에서 인증서 파일을 제외한 디렉토리와 파일을 "repos/" 아래 항목으로 담는다.
     *
     * @param zip   zip 출력
     * @param repos 저장소 디렉토리 (~/.gitcafe/repos)
     * @param excluded 인증서 및 키 파일의 실제 경로
     * @throws IOException 읽거나 쓰지 못한 경우
     */
    private static void addRepos(final ZipOutputStream zip, final Path repos, Set<Path> excluded) throws IOException {
        zip.putNextEntry(new ZipEntry(BackupFormat.REPOS_PREFIX));
        zip.closeEntry();
        if (!Files.isDirectory(repos)) {
            return;
        }
        Files.walkFileTree(repos, new RepoVisitor(zip, repos, excluded));
    }

    /**
     * 파일 하나를 zip 항목으로 담는다.
     *
     * @param zip  zip 출력
     * @param file 담을 파일
     * @param name 항목 이름
     * @throws IOException 읽거나 쓰지 못한 경우
     */
    static void addFile(ZipOutputStream zip, Path file, String name) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(Files.getLastModifiedTime(file).toMillis());
        zip.putNextEntry(entry);
        byte[] buffer = new byte[BUFFER_SIZE];
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(buffer)) != -1) {
                zip.write(buffer, 0, read);
            }
        }
        zip.closeEntry();
    }

    /**
     * COUNT 조회 결과를 읽는다.
     *
     * @param conn DB 연결
     * @param sql  COUNT 조회문 (고정 문자열)
     * @return 개수
     * @throws SQLException 조회에 실패한 경우
     */
    private static int count(Connection conn, String sql) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    /**
     * 설정 테이블의 값 하나를 읽는다.
     *
     * @param conn DB 연결
     * @param key  설정 키
     * @return 값. 없으면 null.
     * @throws SQLException 조회에 실패한 경우
     */
    static String settingValue(Connection conn, String key) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    /**
     * 저장소 디렉토리를 돌며 디렉토리와 파일을 zip 에 담는 방문자.
     */
    private static final class RepoVisitor extends SimpleFileVisitor<Path> {

        /** zip 출력. */
        private final ZipOutputStream zip;

        /** 저장소 디렉토리 (항목 이름의 기준). */
        private final Path root;

        /** 저장소 디렉토리의 실제 경로. 제외할 항목이 없으면 null. */
        private final Path realRoot;

        /** 백업에 넣지 않을 실제 파일 경로. */
        private final Set<Path> excluded;

        /**
         * 방문자를 만든다.
         *
         * @param zip  zip 출력
         * @param root 저장소 디렉토리
         * @param excluded 인증서 및 키 파일의 실제 경로
         * @throws IOException 실제 저장소 디렉토리를 확인할 수 없는 경우
         */
        RepoVisitor(ZipOutputStream zip, Path root, Set<Path> excluded) throws IOException {
            this.zip = zip;
            this.root = root;
            this.excluded = excluded;
            this.realRoot = excluded.isEmpty() ? null : root.toRealPath();
        }

        /**
         * 디렉토리 항목을 담는다. (빈 디렉토리도 복원되도록)
         *
         * @param dir   디렉토리
         * @param attrs 속성
         * @return 계속 진행
         * @throws IOException 쓰지 못한 경우
         */
        @Override
        public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
            if (!dir.equals(root)) {
                zip.putNextEntry(new ZipEntry(nameOf(dir) + "/"));
                zip.closeEntry();
            }
            return FileVisitResult.CONTINUE;
        }

        /**
         * 파일 항목을 담는다.
         *
         * @param file  파일
         * @param attrs 속성
         * @return 계속 진행
         * @throws IOException 읽거나 쓰지 못한 경우
         */
        @Override
        public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
            if (attrs.isRegularFile() && (realRoot == null || !excluded.contains(realRoot.resolve(root.relativize(file))))) {
                addFile(zip, file, nameOf(file));
            }
            return FileVisitResult.CONTINUE;
        }

        /**
         * 경로를 "repos/..." 형식의 항목 이름으로 바꾼다.
         *
         * @param path 저장소 디렉토리 안의 경로
         * @return 항목 이름 (슬래시 구분)
         */
        private String nameOf(Path path) {
            StringBuilder sb = new StringBuilder(BackupFormat.REPOS_PREFIX);
            Path relative = root.relativize(path);
            for (int i = 0; i < relative.getNameCount(); i++) {
                if (i > 0) {
                    sb.append('/');
                }
                sb.append(relative.getName(i).toString());
            }
            return sb.toString();
        }
    }

    /**
     * 닫아도 아래쪽 스트림(zip)을 닫지 않는 출력 스트림. zip 항목 하나에 Writer 를 쓸 때 쓴다.
     */
    private static final class NonClosingOutputStream extends FilterOutputStream {

        /**
         * 스트림을 감싼다.
         *
         * @param out 감쌀 스트림
         */
        NonClosingOutputStream(OutputStream out) {
            super(out);
        }

        /**
         * 바이트 배열의 일부를 그대로 쓴다. (기본 구현은 1바이트씩 써서 느리다)
         *
         * @param b   데이터
         * @param off 시작 위치
         * @param len 길이
         * @throws IOException 쓰지 못한 경우
         */
        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
        }

        /**
         * 아래쪽 스트림을 닫지 않고 비우기만 한다.
         *
         * @throws IOException 비우지 못한 경우
         */
        @Override
        public void close() throws IOException {
            flush();
        }
    }

    /**
     * 백업 결과.
     */
    static final class Result {

        /** 담은 저장소 수. */
        private final int repos;

        /** 담은 사용자 수. */
        private final int users;

        /** 백업 파일 크기 (바이트). */
        private final long size;

        /**
         * 결과를 만든다.
         *
         * @param repos 저장소 수
         * @param users 사용자 수
         * @param size  파일 크기
         */
        Result(int repos, int users, long size) {
            this.repos = repos;
            this.users = users;
            this.size = size;
        }

        /**
         * 담은 저장소 수를 반환한다.
         *
         * @return 저장소 수
         */
        int getRepos() {
            return repos;
        }

        /**
         * 담은 사용자 수를 반환한다.
         *
         * @return 사용자 수
         */
        int getUsers() {
            return users;
        }

        /**
         * 백업 파일 크기를 반환한다.
         *
         * @return 바이트 수
         */
        long getSize() {
            return size;
        }
    }
}
