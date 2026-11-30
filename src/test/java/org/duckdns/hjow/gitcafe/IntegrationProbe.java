package org.duckdns.hjow.gitcafe;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.config.ServerConfig;
import org.duckdns.hjow.gitcafe.config.SettingKey;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.http.Cookie;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpServer;
import org.duckdns.hjow.gitcafe.http.Router;
import org.duckdns.hjow.gitcafe.http.UrlCodec;
import org.duckdns.hjow.gitcafe.log.DbLogger;
import org.duckdns.hjow.gitcafe.log.LogSetup;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.web.ErrorPages;
import org.duckdns.hjow.gitcafe.web.WebDispatcher;
import org.duckdns.hjow.gitcafe.web.view.PageRenderer;

/**
 * 기반 기능(설정, DB, 로그)과 HTTP 서버를 실제로 띄워서 검증하는 통합 테스트 프로그램.
 *
 * <p>두 가지 일을 한다.</p>
 * <ol>
 *   <li>기동 직후 설정 파일, 스키마 생성, DB 설정, DB 로그, URL 인코딩을 직접 호출해 검사하고
 *       항목마다 {@code PASS} 또는 {@code FAIL} 을 출력한다. 끝에 {@code UNIT_FAILS=실패수} 를 출력한다.</li>
 *   <li>운영 코드의 HTTP 서버에 테스트용 주소(/echo, /form, /stream, /boom 등)를 등록해 띄운다.
 *       준비되면 {@code PROBE_READY} 를 출력하고, 정지 파일이 생길 때까지 요청을 받는다.
 *       이 주소들은 src/test/scripts 의 스크립트가 curl 과 원시 소켓으로 호출한다.</li>
 * </ol>
 *
 * <p>직접 실행하기보다 {@code src/test/scripts/run-integration-tests.sh} 로 실행한다.
 * 반드시 JVM 옵션 {@code -Duser.home=임시디렉토리} 를 주어 실제 홈 폴더의 .gitcafe 를 건드리지 않게 한다.
 * 임시 디렉토리는 매번 비어 있어야 한다. (스키마 생성 전 상태부터 검사하기 때문이다.)</p>
 *
 * <p>실행 인자: 첫 번째는 서버 포트, 두 번째는 정지 파일 경로(이 파일이 생기면 서버를 멈추고 끝낸다).</p>
 */
public final class IntegrationProbe {

    /** 지금까지 실패한 검사 항목의 수. */
    private static int fails = 0;

    /**
     * 인스턴스를 만들지 않는다. {@link #main(String[])} 으로만 실행한다.
     */
    private IntegrationProbe() {
    }

    /**
     * 검사 결과 한 건을 출력하고, 실패했으면 실패 수를 올린다.
     *
     * @param name   검사 항목 이름
     * @param ok     통과했으면 true
     * @param detail 함께 출력할 참고 값. 없으면 null.
     */
    private static void check(String name, boolean ok, Object detail) {
        System.out.println((ok ? "PASS " : "FAIL ") + name + (detail == null ? "" : " : " + detail));
        if (!ok) {
            fails++;
        }
    }

    /**
     * 기반 기능을 검사한 뒤 테스트용 HTTP 서버를 띄운다.
     *
     * @param args [0] 서버 포트, [1] 정지 파일 경로
     * @throws Exception 검사 준비나 서버 기동에 실패한 경우
     */
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        GitCafeHome home = GitCafeHome.resolve();
        home.ensureDirectories();
        LogSetup.init(home);
        ServerConfig config = ServerConfig.load(home);
        check("properties 기본 생성", home.getPropertiesFile().isFile() && config.getPort() == 8080
                && config.getBindAddress().equals("0.0.0.0"), config.getPort() + " " + config.getBindAddress());
        config.setPort(12345); config.setBindAddress("127.0.0.1"); config.save();
        ServerConfig reloaded = ServerConfig.load(home);
        check("properties 저장 후 다시 읽기", reloaded.getPort() == 12345 && reloaded.getBindAddress().equals("127.0.0.1"), null);
        boolean rejected = false;
        try { config.setPort(70000); } catch (IllegalArgumentException e) { rejected = true; }
        check("잘못된 포트 거부", rejected, null);

        Database db = new Database(home);
        db.open();
        GitCafeContext ctx = new GitCafeContext(home, config, db, "probe");
        DbSettings settings = ctx.getDbSettings();
        DbLogger dbLogger = ctx.getDbLogger();

        // --- 스키마 생성 전 ---
        check("초기설정 전 isSchemaReady=false", !db.isSchemaReady(), null);
        check("초기설정 전 설정은 기본값", settings.getInt(SettingKey.LOGIN_FAIL_MAX_COUNT) == 5
                && settings.getInt(SettingKey.LOGIN_FAIL_WINDOW_MINUTES) == 5
                && settings.getInt(SettingKey.SESSION_TIMEOUT_MINUTES) == 30
                && settings.getInt(SettingKey.LOG_RETENTION_DAYS) == 90, null);
        dbLogger.info(LogType.AUTH, "x", "1.1.1.1", "테이블 없을 때 기록 (조용히 무시되어야 함)");
        check("초기설정 전 로그 기록은 예외 없이 무시", true, null);

        // --- 스키마 생성 ---
        db.createSchema();
        db.createSchema(); // 두 번 실행해도 문제 없어야 한다.
        check("createSchema 후 isSchemaReady=true", db.isSchemaReady(), null);
        try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
            List<String> tables = new ArrayList<String>();
            try (ResultSet rs = st.executeQuery("SELECT TABLE_NAME FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA='PUBLIC' ORDER BY 1")) {
                while (rs.next()) tables.add(rs.getString(1));
            }
            check("테이블 9개 생성", tables.size() == 9, tables);
            try (ResultSet rs = st.executeQuery("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY='schema.version'")) {
                check("스키마 버전 기록", rs.next() && rs.getString(1).equals("1"), null);
            }
            // 대소문자 구분 없는 고유 제약 확인
            st.execute("INSERT INTO GC_USER (USER_ID, NICKNAME, EMAIL, PW_HASH, PW_SALT, PW_ITERATIONS, IS_MASTER, CREATED_AT, UPDATED_AT)"
                    + " VALUES ('admin', 'MASTER', NULL, 'h', 's', 1, TRUE, NOW(), NOW())");
            boolean dup = false;
            try {
                st.execute("INSERT INTO GC_USER (USER_ID, NICKNAME, EMAIL, PW_HASH, PW_SALT, PW_ITERATIONS, CREATED_AT, UPDATED_AT)"
                        + " VALUES ('ADMIN', 'other', 'a@b.c', 'h', 's', 1, NOW(), NOW())");
            } catch (java.sql.SQLException e) { dup = true; }
            check("USER_ID 대소문자만 다른 중복 거부", dup, null);
            st.execute("INSERT INTO GC_USER (USER_ID, NICKNAME, EMAIL, PW_HASH, PW_SALT, PW_ITERATIONS, CREATED_AT, UPDATED_AT)"
                    + " VALUES ('user1', 'nick1', 'a@b.c', 'h', 's', 1, NOW(), NOW())");
            st.execute("INSERT INTO GC_USER (USER_ID, NICKNAME, EMAIL, PW_HASH, PW_SALT, PW_ITERATIONS, CREATED_AT, UPDATED_AT)"
                    + " VALUES ('user2', 'nick2', NULL, 'h', 's', 1, NOW(), NOW())");
            check("EMAIL NULL 은 여러 명 허용", true, null);
            st.execute("INSERT INTO GC_REPO (REPO_ID, NAME, OWNER_NO, CREATED_AT) SELECT 'Repo_1', '이름', USER_NO, NOW() FROM GC_USER WHERE USER_ID='user1'");
            dup = false;
            try { st.execute("INSERT INTO GC_REPO (REPO_ID, NAME, OWNER_NO, CREATED_AT) SELECT 'repo_1', '이름', USER_NO, NOW() FROM GC_USER WHERE USER_ID='user1'"); }
            catch (java.sql.SQLException e) { dup = true; }
            check("REPO_ID 대소문자만 다른 중복 거부", dup, null);
            boolean fk = false;
            try { st.execute("DELETE FROM GC_USER WHERE USER_ID='user1'"); } catch (java.sql.SQLException e) { fk = true; }
            check("저장소 소유자는 삭제 불가(FK)", fk, null);
            st.execute("INSERT INTO GC_TOKEN (USER_NO, TOKEN, ISSUED_AT) SELECT USER_NO, 'tok', NOW() FROM GC_USER WHERE USER_ID='user2'");
            st.execute("DELETE FROM GC_USER WHERE USER_ID='user2'");
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM GC_TOKEN")) { rs.next(); check("사용자 삭제 시 토큰 함께 삭제", rs.getInt(1) == 0, null); }
        }

        // --- 설정 ---
        settings.setInt(SettingKey.LOGIN_FAIL_MAX_COUNT, 7);
        check("설정 저장 후 즉시 반영", settings.getInt(SettingKey.LOGIN_FAIL_MAX_COUNT) == 7, null);
        settings.clearCache();
        check("캐시 비운 뒤 DB 에서 다시 읽기", settings.getInt(SettingKey.LOGIN_FAIL_MAX_COUNT) == 7, null);
        rejected = false;
        try { settings.setInt(SettingKey.LOGIN_FAIL_MAX_COUNT, 0); } catch (IllegalArgumentException e) { rejected = true; }
        check("범위 밖 설정 거부", rejected, null);
        try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
            st.execute("MERGE INTO GC_SETTING (SETTING_KEY, SETTING_VALUE) KEY (SETTING_KEY) VALUES ('session.timeout.minutes', 'abc')");
        }
        settings.clearCache();
        check("DB 값이 숫자가 아니면 기본값", settings.getInt(SettingKey.SESSION_TIMEOUT_MINUTES) == 30, null);

        // --- DB 로그 ---
        dbLogger.info(LogType.AUTH, "admin", "127.0.0.1", "로그인 성공");
        dbLogger.warn(LogType.GIT, "user1", "::1", "push 거부");
        dbLogger.info(LogType.ADMIN, null, null, "설정 변경");
        dbLogger.error("user1", "10.0.0.1", "오류 발생", new RuntimeException("테스트 예외"));
        StringBuilder longMsg = new StringBuilder();
        for (int i = 0; i < 3000; i++) longMsg.append('가');
        dbLogger.info(LogType.ADMIN, longMsg.toString(), longMsg.toString(), longMsg.toString());
        try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT LOG_TYPE, COUNT(*) FROM GC_LOG GROUP BY LOG_TYPE ORDER BY 1")) {
                StringBuilder sb = new StringBuilder();
                while (rs.next()) sb.append(rs.getString(1)).append('=').append(rs.getInt(2)).append(' ');
                check("유형별 로그 기록", sb.toString().equals("ADMIN=2 AUTH=1 ERROR=1 GIT=1 "), sb);
            }
            try (ResultSet rs = st.executeQuery("SELECT MAX(LENGTH(MESSAGE)), MAX(LENGTH(USER_ID)), MAX(LENGTH(CLIENT_IP)) FROM GC_LOG")) {
                rs.next();
                check("긴 값 잘라서 저장", rs.getInt(1) == 1000 && rs.getInt(2) == 100 && rs.getInt(3) == 64, rs.getInt(1) + "/" + rs.getInt(2) + "/" + rs.getInt(3));
            }
            try (ResultSet rs = st.executeQuery("SELECT DETAIL FROM GC_LOG WHERE LOG_TYPE='ERROR'")) {
                rs.next();
                String d = rs.getString(1);
                check("오류 로그에 스택 트레이스 저장", d.contains("RuntimeException") && d.contains("테스트 예외") && d.contains("IntegrationProbe.main"), null);
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO GC_LOG (LOG_TYPE, LOG_LEVEL, MESSAGE, CREATED_AT) VALUES ('AUTH','INFO','오래된 로그',?)")) {
                ps.setTimestamp(1, new Timestamp(System.currentTimeMillis() - 100L * 24 * 3600 * 1000));
                ps.executeUpdate();
                ps.setTimestamp(1, new Timestamp(System.currentTimeMillis() - 80L * 24 * 3600 * 1000));
                ps.executeUpdate();
            }
        }
        check("보관 기간(90일) 지난 로그만 삭제", dbLogger.purgeOlderThan(90) == 1, null);

        // --- DB 닫았다가 다시 열기 (정상 종료, 데이터 유지) ---
        db.close();
        boolean closedError = false;
        try { db.getConnection(); } catch (java.sql.SQLException e) { closedError = true; }
        check("닫힌 뒤 getConnection 은 예외", closedError, null);
        dbLogger.info(LogType.AUTH, null, null, "DB 닫힌 상태에서 기록 (예외 없이 실패해야 함)");
        db.open();
        check("다시 열면 스키마와 데이터 유지", db.isSchemaReady() && settings.getInt(SettingKey.LOGIN_FAIL_MAX_COUNT) == 7, null);

        // --- UrlCodec ---
        check("encode/decode 한글 왕복", UrlCodec.decode(UrlCodec.encode("문서/a b+c%.md"), false).equals("문서/a b+c%.md"), UrlCodec.encode("문서/a b+c%.md"));
        check("encodePath 는 슬래시 유지", UrlCodec.encodePath("문서/a b.md").equals("%EB%AC%B8%EC%84%9C/a%20b.md"), UrlCodec.encodePath("문서/a b.md"));
        Map<String, List<String>> q = UrlCodec.parseQuery("a=1&b=%ED%95%9C+%EA%B8%80&a=2&c&=x&&d=");
        check("parseQuery", q.get("a").toString().equals("[1, 2]") && q.get("b").get(0).equals("한 글") && q.get("c").get(0).equals("")
                && q.get("d").get(0).equals("") && q.size() == 4, q);
        boolean bad = false;
        try { UrlCodec.decode("%E3%81", false); } catch (IllegalArgumentException e) { bad = true; }
        check("잘못된 UTF-8 거부", bad, null);

        // --- HTTP 서버 (테스트용 주소) ---
        Router router = new Router();
        router.post("/echo", (req, res) -> {
            MessageDigest md = MessageDigest.getInstance("MD5");
            InputStream in = req.getBodyStream();
            byte[] buf = new byte[8192]; long total = 0; int n;
            while ((n = in.read(buf)) >= 0) { md.update(buf, 0, n); total += n; }
            StringBuilder hex = new StringBuilder();
            for (byte b : md.digest()) hex.append(String.format("%02x", b & 0xFF));
            res.sendText(200, "len=" + total + " md5=" + hex + " cl=" + req.getContentLength() + "\n");
        });
        router.post("/noread", (req, res) -> res.sendText(200, "noread\n"));
        router.post("/form", (req, res) -> res.sendText(200, "form=" + req.getFormParams() + " q=" + req.getQueryParams() + " one=" + req.getFormParam("name") + "\n"));
        router.get("/cookie", (req, res) -> {
            res.addCookie(new Cookie("GCSESSION", "abc123"));
            res.addCookie(Cookie.expired("OLD"));
            res.sendText(200, "cookies=" + req.getCookies() + "\n");
        });
        router.get("/stream", (req, res) -> {
            int count = Integer.parseInt(req.getQueryParam("n"));
            res.setHeader("Content-Type", "application/octet-stream");
            OutputStream out = res.getOutputStream();
            byte[] block = new byte[10000];
            for (int i = 0; i < block.length; i++) block[i] = (byte) ('a' + i % 26);
            for (int i = 0; i < count; i++) { out.write(block); if (i % 10 == 0) out.flush(); }
        });
        router.get("/fixed", (req, res) -> {
            byte[] data = "0123456789".getBytes(StandardCharsets.US_ASCII);
            res.setHeader("Content-Length", "10"); res.setHeader("Content-Type", "text/plain");
            res.getOutputStream().write(data);
        });
        router.get("/empty", (req, res) -> { });
        router.get("/boom", (req, res) -> { throw new IllegalStateException("의도한 테스트 오류 secret-detail"); });
        router.get("/partial", (req, res) -> { OutputStream o = res.getOutputStream(); o.write("partial".getBytes()); o.flush(); throw new IllegalStateException("보낸 뒤 오류"); });
        router.get("/forbidden", (req, res) -> { throw new HttpException(403, null); });
        router.get("/xss", (req, res) -> { throw new HttpException(400, "<script>alert(1)</script> & \"q\""); });
        router.get("/git/{repo}/{rest*}", (req, res) -> { throw new HttpException(404, "저장소 없음"); });
        router.get("/redirect", (req, res) -> res.redirect("/repo/abcd/tree/" + UrlCodec.encodePath("문서/새 폴더")));
        router.get("/inject", (req, res) -> { res.setHeader("X-Test", "a\r\nSet-Cookie: evil=1"); res.sendText(200, "x"); });
        router.get("/repo/new", (req, res) -> res.sendText(200, "route=new\n"));
        router.get("/repo/{id}", (req, res) -> res.sendText(200, "route=repo id=" + req.getPathVariable("id") + "\n"));
        router.get("/repo/{id}/tree/{path*}", (req, res) -> res.sendText(200, "route=tree id=" + req.getPathVariable("id") + " path=[" + req.getPathVariable("path") + "] host=" + req.getHost() + " ip=" + req.getRemoteAddress() + "\n"));
        router.get("/logs", (req, res) -> {
            StringBuilder sb = new StringBuilder();
            try (Connection c = db.getConnection(); Statement st = c.createStatement();
                 ResultSet rs = st.executeQuery("SELECT LOG_TYPE, LOG_LEVEL, USER_ID, CLIENT_IP, MESSAGE, LENGTH(DETAIL) FROM GC_LOG WHERE MESSAGE LIKE '요청 처리 중 오류%' ORDER BY LOG_NO")) {
                while (rs.next()) sb.append(rs.getString(1)).append('|').append(rs.getString(2)).append('|').append(rs.getString(3)).append('|')
                        .append(rs.getString(4)).append('|').append(rs.getString(5)).append("|detail=").append(rs.getInt(6) > 0).append('\n');
            }
            res.sendText(200, sb.toString());
        });
        List<HttpFilter> filters = new ArrayList<HttpFilter>();
        filters.add((req, res, next) -> { res.setHeader("X-Filter-1", "a"); req.setAttribute(WebDispatcher.ATTR_USER_ID, "probeuser"); next.handle(req, res); });
        filters.add((req, res, next) -> { if (req.getPath().equals("/blocked")) { res.sendText(403, "blocked by filter\n"); return; } res.setHeader("X-Filter-2", "b"); next.handle(req, res); });
        WebDispatcher dispatcher = new WebDispatcher(filters, router, new ErrorPages(new PageRenderer("probe")), dbLogger);
        HttpServer server = new HttpServer("127.0.0.1", port, dispatcher);
        server.start();
        System.out.println("UNIT_FAILS=" + fails);
        System.out.println("PROBE_READY port=" + server.getPort());
        // 정지 파일이 생기면 종료
        File stopFile = new File(args[1]);
        while (!stopFile.exists()) { Thread.sleep(200); }
        server.stop(); db.close(); LogSetup.shutdown();
        System.out.println("PROBE_STOPPED");
    }
}
