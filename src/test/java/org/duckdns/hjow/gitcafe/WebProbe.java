package org.duckdns.hjow.gitcafe;

import java.io.File;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.duckdns.hjow.gitcafe.auth.LoginGuard;
import org.duckdns.hjow.gitcafe.auth.PasswordHash;
import org.duckdns.hjow.gitcafe.auth.PasswordHasher;
import org.duckdns.hjow.gitcafe.auth.SecureTokens;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.auth.SessionManager;
import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.GitCafeHome;
import org.duckdns.hjow.gitcafe.config.InitialSetup;
import org.duckdns.hjow.gitcafe.config.ServerConfig;
import org.duckdns.hjow.gitcafe.config.SettingKey;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.git.GitEnvironment;
import org.duckdns.hjow.gitcafe.git.RepoBrowser;
import org.duckdns.hjow.gitcafe.git.RepoStorage;
import org.duckdns.hjow.gitcafe.repo.RepoException;
import org.duckdns.hjow.gitcafe.repo.RepoRole;
import org.duckdns.hjow.gitcafe.repo.RepoService;
import org.duckdns.hjow.gitcafe.util.Sizes;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.util.SystemReader;
import org.duckdns.hjow.gitcafe.http.Cookie;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpServer;
import org.duckdns.hjow.gitcafe.log.LogSetup;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.i18n.Messages;
import org.duckdns.hjow.gitcafe.web.LanguageFilter;
import org.duckdns.hjow.gitcafe.web.WebApplication;
import org.duckdns.hjow.gitcafe.web.account.GitSetupGuide;
import org.duckdns.hjow.gitcafe.web.view.Markdown;

/**
 * 실제 웹 화면(WebApplication)을 띄워 검증하는 통합 테스트 프로그램. 단계 3 이후의 기능(초기설정, 로그인, 화면)을 다룬다.
 *
 * <p>두 가지 일을 한다.</p>
 * <ol>
 *   <li>HTTP 를 거치지 않고 직접 호출해 검사할 항목(비밀번호 해시, 토큰, 입력 검증, 시간에 따른 로그인 차단과 세션 만료,
 *       초기설정)을 검사하고 {@code PASS} 또는 {@code FAIL} 을 출력한다. 시간 관련 검사는 가짜 시계를 쓴다.
 *       DB 가 필요한 검사는 세 번째 인자로 받은 별도 디렉토리의 DB 를 쓴다.</li>
 *   <li>운영 코드와 똑같이 조립한 웹 화면을 띄운다. 테스트 스크립트가 DB 를 들여다보거나 설정을 바꿀 수 있도록
 *       {@code /__probe/} 로 시작하는 시험용 주소를 웹 화면 바깥에 덧붙인다. (운영 코드에는 없는 주소이다)
 *       준비되면 {@code PROBE_READY} 를 출력하고, 정지 파일이 생기면 정상 종료 절차대로 끝낸다.</li>
 * </ol>
 *
 * <p>직접 실행하기보다 {@code src/test/scripts/run-web-tests.sh} 로 실행한다.
 * 반드시 JVM 옵션 {@code -Duser.home=빈임시디렉토리} 를 주어 실제 홈 폴더의 .gitcafe 를 건드리지 않게 한다.</p>
 *
 * <p>실행 인자: [0] 서버 포트, [1] 정지 파일 경로, [2] 단위 검사용 작업 디렉토리 (비어 있어야 함)</p>
 */
public final class WebProbe {

    /** 지금까지 실패한 검사 항목의 수. */
    private static int fails = 0;

    /**
     * 인스턴스를 만들지 않는다. {@link #main(String[])} 으로만 실행한다.
     */
    private WebProbe() {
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
     * 단위 검사를 한 뒤 웹 화면을 띄운다.
     *
     * @param args [0] 서버 포트, [1] 정지 파일 경로, [2] 단위 검사용 작업 디렉토리
     * @throws Exception 준비나 서버 기동에 실패한 경우
     */
    public static void main(String[] args) throws Exception {
        int port = Integer.parseInt(args[0]);
        File stopFile = new File(args[1]);
        File unitDir = new File(args[2]);

        GitCafeHome home = GitCafeHome.resolve();
        home.ensureDirectories();
        LogSetup.init(home);
        GitEnvironment.install(home);

        unitChecks(unitDir);
        i18nChecks();

        // --- 운영 코드와 같은 순서로 조립한다. (GitCafe.main 참고) ---
        GitEnvironment.install(home);
        ServerConfig config = ServerConfig.load(home);
        Database database = new Database(home);
        database.open();
        GitCafeContext context = new GitCafeContext(home, config, database, "probe");
        context.getRepoStorage().purgeTrash();
        WebApplication application = new WebApplication(context);
        HttpServer server = new HttpServer("127.0.0.1", port, probeRoutes(context, application.getHandler()));
        server.start();
        System.out.println("UNIT_FAILS=" + fails);
        System.out.println("PROBE_READY port=" + server.getPort());
        while (!stopFile.exists()) {
            Thread.sleep(200);
        }
        server.stop();
        context.getDbLogger().stopCleanup();
        database.close();
        LogSetup.shutdown();
        System.out.println("PROBE_STOPPED");
    }

    /**
     * HTTP 를 거치지 않는 단위 검사를 한다.
     *
     * @param unitDir 단위 검사용 DB 를 만들 디렉토리
     * @throws Exception 검사 준비에 실패한 경우
     */
    private static void unitChecks(File unitDir) throws Exception {
        // --- 비밀번호 해시 ---
        long start = System.nanoTime();
        PasswordHash h1 = PasswordHasher.hash("correct horse 한글");
        long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        PasswordHash h2 = PasswordHasher.hash("correct horse 한글");
        check("해시 형식 (64자 해시, 32자 salt)", h1.getHash().length() == 64 && h1.getSalt().length() == 32
                && h1.getIterations() == PasswordHasher.ITERATIONS, "해시 1회 " + elapsedMs + "ms");
        check("같은 비밀번호도 salt 가 달라 해시가 다름", !h1.getHash().equals(h2.getHash()) && !h1.getSalt().equals(h2.getSalt()), null);
        check("맞는 비밀번호 검증", PasswordHasher.verify("correct horse 한글", h1.getHash(), h1.getSalt(), h1.getIterations()), null);
        check("틀린 비밀번호 거부", !PasswordHasher.verify("correct horse 한굴", h1.getHash(), h1.getSalt(), h1.getIterations()), null);
        check("저장 값이 잘못되면 false", !PasswordHasher.verify("x", "zz", h1.getSalt(), 1)
                && !PasswordHasher.verify("x", h1.getHash(), h1.getSalt(), 0), null);

        // --- 토큰 ---
        String token = SecureTokens.newToken();
        check("토큰 형식 64자 16진수 소문자", SecureTokens.isTokenFormat(token) && !token.equals(SecureTokens.newToken()), token);
        check("토큰 형식 아닌 값 거부", !SecureTokens.isTokenFormat(token.toUpperCase()) && !SecureTokens.isTokenFormat("abc")
                && !SecureTokens.isTokenFormat(null), null);
        check("상수 시간 비교", SecureTokens.constantTimeEquals("abc", "abc") && !SecureTokens.constantTimeEquals("abc", "abd")
                && !SecureTokens.constantTimeEquals(null, "a"), null);

        // --- 입력 검증 ---
        check("ID 규칙", Validators.checkUserId("ab_9") == null && Validators.checkUserId("abc") != null
                && Validators.checkUserId("한글아이디") != null && Validators.checkUserId("a-bc") != null
                && Validators.checkUserId(repeat('a', 40)) == null && Validators.checkUserId(repeat('a', 41)) != null, null);
        check("비밀번호 규칙 (6~128자)", Validators.checkPassword("12345") != null && Validators.checkPassword("123456") == null
                && Validators.checkPassword(repeat('p', 129)) != null, null);
        check("닉네임 규칙", Validators.checkNickname("김", false) != null && Validators.checkNickname("김철수", false) == null
                && Validators.checkNickname("a/b", false) != null && Validators.checkNickname("master", false) != null
                && Validators.checkNickname("MASTER", true) == null, null);
        check("이메일 규칙", Validators.checkEmail("a@bc") == null && Validators.checkEmail("abc") != null
                && Validators.checkEmail("a@b@c") != null && Validators.checkEmail("@abc") != null
                && Validators.checkEmail("abc@") != null && Validators.checkEmail("a b@c") != null
                && Validators.checkEmail(repeat('a', 38) + "@b") == null && Validators.checkEmail(repeat('a', 39) + "@b") != null, null);
        check("저장소 이름 규칙", Validators.checkRepoName("내 저장소") == null && Validators.checkRepoName("a") != null
                && Validators.checkRepoName("a&b") != null && Validators.checkRepoName("a!b") != null
                && Validators.checkRepoName("a@b") != null && Validators.checkRepoName("50%") != null
                && Validators.checkRepoName(repeat('n', 255)) == null && Validators.checkRepoName(repeat('n', 256)) != null, null);
        check("저장소 설명 규칙", Validators.checkRepoDescription("") == null && Validators.checkRepoDescription("줄\n바꿈\t탭") == null
                && Validators.checkRepoDescription(repeat('d', 3999)) == null && Validators.checkRepoDescription(repeat('d', 4000)) != null, null);

        // --- 로그인 차단 계산 ---
        long w = TimeUnit.MINUTES.toMillis(5);
        check("5회 미만이면 차단 없음", LoginGuard.computeBlockedUntil(times(0, 1000, 2000, 3000), 5, w) == 0, null);
        check("5분 안에 5회면 마지막 실패 + 5분까지 차단",
                LoginGuard.computeBlockedUntil(times(0, 1000, 2000, 3000, 4000), 5, w) == 4000 + w, null);
        check("5회가 5분보다 넓게 퍼지면 차단 없음",
                LoginGuard.computeBlockedUntil(times(0, 2 * 60_000, 4 * 60_000, 6 * 60_000, 8 * 60_000), 5, w) == 0, null);
        check("뒤쪽 5회 묶음으로도 차단",
                LoginGuard.computeBlockedUntil(times(0, 10 * 60_000, 10 * 60_000 + 1, 10 * 60_000 + 2, 10 * 60_000 + 3, 10 * 60_000 + 4), 5, w)
                        == 10 * 60_000 + 4 + w, null);

        // --- 단계 4: git 설정 안내 명령, 닉네임/이메일 기호 제한, Markdown, 날짜 ---
        String bash = GitSetupGuide.commands(GitSetupGuide.Shell.BASH, "http://h:1", "김 철수", "a@b.c", "user_1", "t0k", "repo_1");
        check("git 안내 명령 (bash)", bash.equals("git config --global user.name '김 철수'\n"
                + "git config --global user.email 'a@b.c'\n"
                + "git config --global --unset-all 'credential.http://h:1.helper'\n"
                + "git config --global --add 'credential.http://h:1.helper' \"\"\n"
                + "git config --global --add 'credential.http://h:1.helper' '!f() { echo username=user_1; echo password=t0k; }; f'\n"
                + "git clone 'http://h:1/git/repo_1.git'\n"), bash);
        String ps = GitSetupGuide.commands(GitSetupGuide.Shell.POWERSHELL, "http://h:1", "n", null, "user_1", null, null);
        check("git 안내 명령 (PowerShell: 인자 전달 방식에 따라 빈 값 지정, 자리 표시)",
                ps.contains(" -in 'Standard', 'Windows') {\n    git config --global --add 'credential.http://h:1.helper' ''\n")
                && ps.contains("} else {\n    git --% config --global --add credential.http://h:1.helper \"\"\n")
                && ps.contains("user.email '{이메일}'") && ps.contains("password={토큰};") && ps.contains("/git/{저장소고유ID}.git'"), ps);
        String cmd = GitSetupGuide.commands(GitSetupGuide.Shell.CMD, "http://h:1", "a'b", "e@x", "u", "t", "r");
        check("git 안내 명령 (cmd: 큰따옴표, 위험한 값은 자리 표시)", cmd.startsWith("git config --global user.name \"{닉네임}\"\n")
                && cmd.contains("--add \"credential.http://h:1.helper\" \"!f() { echo username=u; echo password=t; }; f\"\n"), cmd);
        // 단계 15: 저장소 하나에만 등록 (clone -c 명령, 이미 clone 한 저장소의 명령). 줄 이음 기호는 줄의 마지막 글자여야 한다.
        String cloneBash = GitSetupGuide.cloneCommand(Lang.KO, GitSetupGuide.Shell.BASH, "http://h:1", "김 철수", "a@b.c",
                "user_1", "t0k", "repo_1");
        check("저장소 하나에만 등록: clone 명령 (bash)", cloneBash.equals("git clone \\\n"
                + "  -c 'user.name=김 철수' \\\n"
                + "  -c 'user.email=a@b.c' \\\n"
                + "  -c 'credential.http://h:1.helper=' \\\n"
                + "  -c 'credential.http://h:1.helper=!f() { echo username=user_1; echo password=t0k; }; f' \\\n"
                + "  'http://h:1/git/repo_1.git'\n"), cloneBash);
        String clonePs = GitSetupGuide.cloneCommand(Lang.EN, GitSetupGuide.Shell.POWERSHELL, "http://h:1", "n", null, "u", null, null);
        check("clone 명령 (PowerShell: 줄 이음 `, 영어 자리 표시)",
                clonePs.startsWith("git clone `\n  -c 'user.name=n' `\n  -c 'user.email={email}' `\n")
                && clonePs.contains("\n  -c 'credential.http://h:1.helper=' `\n") && clonePs.contains("password={token}; }; f' `\n")
                && clonePs.endsWith("\n  'http://h:1/git/{repositoryId}.git'\n"), clonePs);
        String cloneCmd = GitSetupGuide.cloneCommand(Lang.KO, GitSetupGuide.Shell.CMD, "http://h:1", "a'b", "e@x", "u", "t", "r");
        check("clone 명령 (cmd: 큰따옴표, 줄 이음 ^, 위험한 값은 자리 표시)",
                cloneCmd.startsWith("git clone ^\n  -c \"user.name={닉네임}\" ^\n")
                && cloneCmd.contains("\n  -c \"credential.http://h:1.helper=\" ^\n")
                && cloneCmd.contains("\n  -c \"credential.http://h:1.helper=!f() { echo username=u; echo password=t; }; f\" ^\n")
                && cloneCmd.endsWith("\n  \"http://h:1/git/r.git\"\n"), cloneCmd);
        String localBash = GitSetupGuide.localCommands(Lang.KO, GitSetupGuide.Shell.BASH, "http://h:1", "김 철수", "a@b.c",
                "user_1", "t0k");
        check("저장소 하나에만 등록: 이미 clone 한 저장소의 명령 (bash, --global 과 clone 줄 없음)", localBash.equals(
                "git config user.name '김 철수'\n"
                + "git config user.email 'a@b.c'\n"
                + "git config --unset-all 'credential.http://h:1.helper'\n"
                + "git config --add 'credential.http://h:1.helper' \"\"\n"
                + "git config --add 'credential.http://h:1.helper' '!f() { echo username=user_1; echo password=t0k; }; f'\n"),
                localBash);
        String localPs = GitSetupGuide.localCommands(Lang.KO, GitSetupGuide.Shell.POWERSHELL, "http://h:1", "n", "e@x", "u", "t");
        check("이미 clone 한 저장소의 명령 (PowerShell: 인자 전달 방식에 따라 빈 값 지정)",
                localPs.contains(" -in 'Standard', 'Windows') {\n    git config --add 'credential.http://h:1.helper' ''\n")
                && localPs.contains("} else {\n    git --% config --add credential.http://h:1.helper \"\"\n")
                && !localPs.contains("--global") && !localPs.contains("git clone"), localPs);
        String localCmd = GitSetupGuide.localCommands(Lang.KO, GitSetupGuide.Shell.CMD, "http://h:1", "n", "e@x", "u", "t");
        check("이미 clone 한 저장소의 명령 (cmd: 큰따옴표)", localCmd.startsWith("git config user.name \"n\"\n")
                && localCmd.contains("git config --add \"credential.http://h:1.helper\" \"\"\n")
                && localCmd.endsWith("git config --add \"credential.http://h:1.helper\" \"!f() { echo username=u; echo password=t; }; f\"\n"),
                localCmd);
        check("닉네임/이메일에 따옴표, 역슬래시, % 불가", Validators.checkNickname("a'b", false) != null
                && Validators.checkNickname("a\"b", false) != null && Validators.checkNickname("a\\b", false) != null
                && Validators.checkNickname("50%", false) != null && Validators.checkNickname("a!b&c$", false) == null
                && Validators.checkEmail("a%b@c") != null && Validators.checkEmail("o'k@c") != null, null);
        String md = Markdown.renderPost("<script>alert(1)</script>\n**굵게**\n[링크](javascript:alert(1)) <b onclick=x>b</b>");
        check("Markdown: HTML 원문 이스케이프, 위험한 주소 제거, 줄바꿈 유지", md.contains("&lt;script&gt;") && !md.contains("<script")
                && md.contains("<strong>굵게</strong>") && !md.contains("javascript:") && md.contains("<br>")
                && !md.contains("<b onclick"), md);
        check("날짜 표시 형식", Dates.format(new java.util.Date(0)).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}")
                && Dates.format(null).isEmpty(), Dates.format(new java.util.Date(0)));

        // --- DB 가 필요한 검사: 별도 디렉토리의 DB 를 쓴다 ---
        GitCafeHome unitHome = new GitCafeHome(new File(unitDir, ".gitcafe"));
        unitHome.ensureDirectories();
        Database db = new Database(unitHome);
        db.open();
        DbSettings settings = new DbSettings(db);
        InitialSetup setup = new InitialSetup(db, settings);
        check("초기설정 전 isComplete=false", !setup.isComplete(), null);

        // 세션 만료 (가짜 시계, 초기설정 전이라 설정은 기본값 30분)
        AtomicLong clock = new AtomicLong(1_000_000_000L);
        SessionManager sessions = new SessionManager(settings, clock::get);
        Session s1 = sessions.create(1);
        Session s2 = sessions.create(1);
        Session s3 = sessions.create(2);
        check("세션 ID 와 CSRF 토큰은 서로 다른 난수", !s1.getId().equals(s2.getId()) && !s1.getCsrfToken().equals(s1.getId())
                && SecureTokens.isTokenFormat(s1.getCsrfToken()), null);
        clock.addAndGet(TimeUnit.MINUTES.toMillis(29));
        check("29분 뒤에는 유지 (마지막 요청 시각 갱신)", sessions.find(s1.getId()) == s1, null);
        clock.addAndGet(TimeUnit.MINUTES.toMillis(29));
        check("마지막 요청 후 29분이면 유지", sessions.find(s1.getId()) == s1, null);
        clock.addAndGet(TimeUnit.MINUTES.toMillis(31));
        check("마지막 요청 후 31분이면 만료", sessions.find(s1.getId()) == null, null);
        Session s4 = sessions.create(1);
        Session s5 = sessions.create(1);
        check("만료 세션은 1분마다 정리", sessions.size() == 2, sessions.size());
        check("사용자의 다른 세션 끊기 (현재 세션 제외)", sessions.invalidateUser(1, s4.getId()) == 1
                && sessions.find(s4.getId()) == s4 && sessions.find(s5.getId()) == null, null);
        check("잘못된 형식의 세션 ID 는 조회하지 않음", sessions.find("../../x") == null && sessions.find(null) == null
                && s2 != null && s3 != null, null);

        // 초기설정
        setup.run("admin_1", "password1");
        check("초기설정 후 isComplete=true", setup.isComplete(), null);
        boolean again = false;
        try {
            setup.run("admin_2", "password2");
        } catch (IllegalStateException e) {
            again = true;
        }
        check("초기설정은 한 번만", again, null);
        User master = db.execute(conn -> UserDao.findByUserId(conn, "ADMIN_1"));
        check("마스터: 닉네임 MASTER, 이메일 없음, 비밀번호 검증 (ID 대소문자 무시)", master != null && master.isMaster()
                && master.getNickname().equals("MASTER") && master.getEmail() == null && !master.isLocked()
                && PasswordHasher.verify("password1", master.getPwHash(), master.getPwSalt(), master.getPwIterations()), null);
        check("기본 게시판 2개 (공지사항: 시스템/관리자만, 자유 게시판)",
                query(db, "SELECT NAME, SORT_ORDER, ADMIN_ONLY_WRITE, IS_SYSTEM FROM GC_BOARD ORDER BY BOARD_NO")
                        .equals("공지사항\t1\tTRUE\tTRUE\n자유 게시판\t2\tFALSE\tFALSE\n"), null);
        check("기본 설정값 저장", query(db, "SELECT COUNT(*) FROM GC_SETTING").equals("5\n"), null);

        // 로그인 차단 (DB, 가짜 시계)
        AtomicLong now = new AtomicLong(System.currentTimeMillis());
        LoginGuard guard = new LoginGuard(db, settings, now::get);
        for (int i = 0; i < 4; i++) {
            guard.recordFailure("admin_1", "10.0.0.1");
            now.addAndGet(1000);
        }
        check("4회 실패는 차단 없음", guard.blockedUntil("admin_1", "10.0.0.9") == 0, null);
        guard.recordFailure("admin_1", "10.0.0.1");
        long fifth = now.get();
        check("5회 실패하면 ID 차단 (다른 IP 에서도)", guard.blockedUntil("ADMIN_1", "10.0.0.9") == fifth + w, null);
        check("5회 실패하면 IP 차단 (다른 ID 로도)", guard.blockedUntil("nobody", "10.0.0.1") == fifth + w, null);
        check("다른 ID, 다른 IP 는 차단 없음", guard.blockedUntil("nobody", "10.0.0.9") == 0, null);
        now.set(fifth + w - 1);
        check("차단 시간 끝나기 직전까지 차단", guard.blockedUntil("admin_1", "10.0.0.9") > 0, null);
        now.set(fifth + w + 1);
        check("차단 시간이 지나면 풀림", guard.blockedUntil("admin_1", "10.0.0.1") == 0, null);
        settings.setInt(SettingKey.LOGIN_FAIL_MAX_COUNT, 3);
        settings.setInt(SettingKey.LOGIN_FAIL_WINDOW_MINUTES, 10);
        guard.recordFailure("admin_1", "10.0.0.2");
        check("설정 변경(3회/10분)이 바로 반영", guard.blockedUntil("admin_1", "10.0.0.3") == now.get() + TimeUnit.MINUTES.toMillis(10), null);
        now.addAndGet(TimeUnit.DAYS.toMillis(4));
        guard.recordFailure("someone", "10.0.0.4");
        check("보관 기간(3일)이 지난 기록은 정리", query(db, "SELECT COUNT(*) FROM GC_LOGIN_FAIL").equals("1\n"), null);

        stage5Checks(unitHome, db, master);
        db.close();
    }

    /**
     * 단계 5 (저장소) 의 단위 검사를 한다. JGit 실행 환경, 역할 판정, 저장소 디렉토리 관리, 저장소 생성/삭제.
     *
     * @param unitHome 단위 검사용 데이터 디렉토리
     * @param db       단위 검사용 DB (초기설정이 끝난 상태)
     * @param master   단위 검사용 DB 의 마스터 관리자
     * @throws Exception 검사 준비에 실패한 경우
     */
    private static void stage5Checks(GitCafeHome unitHome, Database db, User master) throws Exception {
        check("JGit 전용 SystemReader 설치", GitEnvironment.isInstalled(), null);
        check("JGit 시스템/사용자 설정은 빈 설정", SystemReader.getInstance().getSystemConfig().toText().isEmpty()
                && SystemReader.getInstance().getUserConfig().toText().isEmpty(), null);

        check("역할: 읽기", !RepoRole.NONE.canRead() && RepoRole.READ.canRead() && RepoRole.PUSH.canRead()
                && RepoRole.OWNER.canRead() && RepoRole.MASTER.canRead(), null);
        check("역할: push 는 PUSH, OWNER, MASTER", !RepoRole.READ.canPush() && RepoRole.PUSH.canPush()
                && RepoRole.OWNER.canPush() && RepoRole.MASTER.canPush() && !RepoRole.NONE.canPush(), null);
        check("역할: 설정은 소유자만", RepoRole.OWNER.isOwner() && !RepoRole.MASTER.isOwner(), null);
        check("크기 표시", Sizes.format(512).equals("512 B") && Sizes.format(1536).equals("1.5 KB")
                && Sizes.format(5L * 1024 * 1024).equals("5.0 MB"), Sizes.format(1536));

        RepoStorage storage = new RepoStorage(unitHome);
        boolean rejected = false;
        try {
            storage.directoryOf("../evil");
        } catch (IllegalArgumentException e) {
            rejected = true;
        }
        check("형식이 틀린 고유ID 로는 경로를 만들지 않음", rejected, null);
        storage.create("Unit_Repo");
        File dir = storage.directoryOf("Unit_Repo");
        String headFile = new String(java.nio.file.Files.readAllBytes(new File(dir, "HEAD").toPath()), "UTF-8").trim();
        check("bare 저장소 생성, 기본 브랜치 main", dir.isDirectory() && new File(dir, "objects").isDirectory()
                && headFile.equals("ref: refs/heads/main"), headFile);
        try (Repository repo = storage.open("Unit_Repo")) {
            check("빈 저장소는 보여줄 커밋 없음", repo.isBare() && RepoBrowser.resolveHead(repo) == null, null);
        }
        boolean dup = false;
        try {
            storage.create("Unit_Repo");
        } catch (java.io.IOException e) {
            dup = true;
        }
        check("같은 디렉토리가 있으면 만들지 않음", dup, null);
        File trashed = storage.moveToTrash("Unit_Repo");
        check("휴지통으로 옮기기", trashed != null && trashed.isDirectory() && !dir.exists()
                && trashed.getParentFile().equals(unitHome.getTrashDir()), trashed);
        storage.restoreFromTrash(trashed, "Unit_Repo");
        check("휴지통에서 되돌리기", dir.isDirectory() && !trashed.exists(), null);
        trashed = storage.moveToTrash("Unit_Repo");
        storage.purgeTrash();
        check("휴지통 비우기", !trashed.exists() && unitHome.getTrashDir().list().length == 0, null);
        check("없는 저장소는 옮길 것 없음", storage.moveToTrash("Unit_Repo") == null, null);

        RepoService service = new RepoService(db, storage);
        RepoInfo created = service.create(master, "Svc_Repo", "서비스 저장소", "설명");
        check("저장소 생성: DB 행과 디렉토리", created != null && created.getRepoId().equals("Svc_Repo")
                && created.getOwnerNickname().equals("MASTER") && storage.exists("Svc_Repo"), null);
        String message = null;
        try {
            service.create(master, "svc_repo", "중복", "");
        } catch (RepoException e) {
            message = e.getMessage();
        }
        check("대소문자만 다른 고유ID 거부", message != null && message.contains("이미 사용 중"), message);
        new File(unitHome.getReposDir(), "Left_Over.git").mkdirs();
        message = null;
        try {
            service.create(master, "Left_Over", "남은 디렉토리", "");
        } catch (RepoException e) {
            message = e.getMessage();
        }
        check("DB 에 없는 디렉토리가 남아 있으면 거부, DB 에도 넣지 않음", message != null && message.contains("남아 있어")
                && query(db, "SELECT COUNT(*) FROM GC_REPO WHERE REPO_ID = 'Left_Over'").equals("0\n"), message);
        service.delete(created);
        check("저장소 삭제: DB 행, 디렉토리, 휴지통 모두 정리", !storage.exists("Svc_Repo")
                && query(db, "SELECT COUNT(*) FROM GC_REPO").equals("0\n") && unitHome.getTrashDir().list().length == 0, null);
    }

    /**
     * 다국어 처리를 직접 호출로 검사한다. (언어 판정, 자리 값 채우기, 두 언어의 키 목록)
     */
    private static void i18nChecks() {
        check("언어 판정: 쿠키가 먼저", LanguageFilter.resolve("en", "ko-KR,ko;q=0.9") == Lang.EN
                && LanguageFilter.resolve("ko", "en-US") == Lang.KO && LanguageFilter.resolve("EN", null) == Lang.EN, null);
        check("언어 판정: 잘못된 쿠키는 무시", LanguageFilter.resolve("ja", "en") == Lang.EN
                && LanguageFilter.resolve("", null) == Lang.KO && LanguageFilter.resolve("<x>", "ko") == Lang.KO, null);
        check("언어 판정: Accept-Language 의 q 순서", LanguageFilter.resolve(null, "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7") == Lang.KO
                && LanguageFilter.resolve(null, "en-US,en;q=0.9,ko;q=0.8") == Lang.EN
                && LanguageFilter.resolve(null, "ja,en;q=0.5,ko;q=0.6") == Lang.KO
                && LanguageFilter.resolve(null, "ko;q=0.2, en;q=0.9") == Lang.EN, null);
        check("언어 판정: 지원 언어가 없으면 영어, 헤더가 없으면 한국어", LanguageFilter.resolve(null, "ja-JP,fr;q=0.8") == Lang.EN
                && LanguageFilter.resolve(null, "*") == Lang.EN && LanguageFilter.resolve(null, null) == Lang.KO
                && LanguageFilter.resolve(null, "  ") == Lang.KO && LanguageFilter.resolve(null, "en;q=abc,ko;q=0") == Lang.EN, null);
        check("문구 자리 값: 따옴표 그대로, 범위 밖 자리는 그대로", Messages.get(Lang.KO, "repo.perm.noSuchUser", "a'b").equals(
                "ID 가 a'b 인 사용자가 없습니다.") && Messages.get(Lang.EN, "common.validate.passwordLength", 6, 128)
                .equals("Enter a password of 6 to 128 characters."), Messages.get(Lang.EN, "common.validate.passwordLength", 6, 128));
        check("없는 문구 키는 키 그대로", Messages.get(Lang.EN, "no.such.key").equals("no.such.key")
                && Messages.missingKeys().contains("en:no.such.key"), null);
        Set<String> ko = Messages.keys(Lang.KO);
        Set<String> en = Messages.keys(Lang.EN);
        Set<String> onlyKo = new TreeSet<String>(ko);
        onlyKo.removeAll(en);
        Set<String> onlyEn = new TreeSet<String>(en);
        onlyEn.removeAll(ko);
        check("한국어와 영어 문구 묶음의 키가 같음 (" + ko.size() + "개)", onlyKo.isEmpty() && onlyEn.isEmpty(),
                "한국어에만: " + onlyKo + ", 영어에만: " + onlyEn);
        boolean noHangulInEnglish = true;
        for (String key : en) {
            if (Messages.get(Lang.EN, key).matches("(?s).*[가-힣].*")) {
                noHangulInEnglish = false;
                System.out.println("  영어 문구에 한글: " + key);
            }
        }
        check("영어 문구 묶음에 한글 없음", noHangulInEnglish, null);
    }

    /**
     * 시험용 주소(/__probe/...)를 웹 화면 바깥에 덧붙인 핸들러를 만든다. 127.0.0.1 에만 열리는 테스트 서버에서만 쓴다.
     *
     * <ul>
     *   <li>{@code /__probe/query?sql=...} : SELECT 결과를 탭과 줄바꿈으로 구분해 돌려준다. (NULL 은 "NULL")</li>
     *   <li>{@code /__probe/update?sql=...} : 변경 SQL 을 실행하고 바뀐 행 수를 돌려준다.</li>
     *   <li>{@code /__probe/setting?key=...&value=...} : 실행 중 설정을 바꾼다. (메모리 값도 함께 바뀐다)</li>
     *   <li>{@code /__probe/sessions} : 보관 중인 세션 수를 돌려준다.</li>
     *   <li>{@code /__probe/adduser?id=&nick=&email=&pw=} : 일반 사용자를 등록하고 일련번호를 돌려준다.</li>
     *   <li>{@code /__probe/login?id=&next=} : 지정한 사용자로 로그인한 세션을 만들고 next 주소로 보낸다. (화면 캡처용)</li>
     *   <li>{@code /__probe/missing-keys} : 지금까지 찾지 못한 화면 문구 키를 줄마다 돌려준다. (단위 검사의 일부러 없는 키는 뺀다)</li>
     * </ul>
     *
     * @param context GitCafe 실행 환경
     * @param app     웹 화면의 최상위 핸들러
     * @return 시험용 주소를 처리한 뒤 나머지는 웹 화면에 넘기는 핸들러
     */
    private static HttpHandler probeRoutes(final GitCafeContext context, final HttpHandler app) {
        return (HttpRequest req, HttpResponse res) -> {
            String path = req.getPath();
            if (!path.startsWith("/__probe/")) {
                app.handle(req, res);
                return;
            }
            Database db = context.getDatabase();
            switch (path) {
                case "/__probe/query":
                    res.sendText(200, query(db, req.getQueryParam("sql")));
                    return;
                case "/__probe/update":
                    try (Connection c = db.getConnection(); Statement st = c.createStatement()) {
                        res.sendText(200, "count=" + st.executeUpdate(req.getQueryParam("sql")));
                    }
                    return;
                case "/__probe/setting":
                    for (SettingKey key : SettingKey.values()) {
                        if (key.getKey().equals(req.getQueryParam("key"))) {
                            context.getDbSettings().setInt(key, Integer.parseInt(req.getQueryParam("value")));
                            res.sendText(200, "ok");
                            return;
                        }
                    }
                    res.sendText(400, "unknown key");
                    return;
                case "/__probe/missing-keys":
                    StringBuilder missing = new StringBuilder();
                    for (String key : Messages.missingKeys()) {
                        if (!key.endsWith(":no.such.key")) {
                            missing.append(key).append('\n');
                        }
                    }
                    res.sendText(200, missing.toString());
                    return;
                case "/__probe/sessions":
                    res.sendText(200, String.valueOf(context.getSessionManager().size()));
                    return;
                case "/__probe/login":
                    // 화면 캡처용: 지정한 사용자로 로그인한 세션을 만들고 next 주소로 보낸다.
                    final String loginId = req.getQueryParam("id");
                    User target = db.execute(conn -> UserDao.findByUserId(conn, loginId));
                    if (target == null) {
                        res.sendText(404, "no user");
                        return;
                    }
                    Session session = context.getSessionManager().create(target.getUserNo());
                    res.addCookie(new Cookie(SessionManager.COOKIE_NAME, session.getId()));
                    res.redirect(req.getQueryParam("next") == null ? "/" : req.getQueryParam("next"));
                    return;
                case "/__probe/adduser":
                    final PasswordHash hash = PasswordHasher.hash(req.getQueryParam("pw"));
                    long no = db.execute(conn -> Long.valueOf(UserDao.insert(conn, req.getQueryParam("id"),
                            req.getQueryParam("nick"), req.getQueryParam("email"), hash, false))).longValue();
                    res.sendText(200, String.valueOf(no));
                    return;
                default:
                    res.sendText(404, "unknown probe");
                    return;
            }
        };
    }

    /**
     * SELECT 를 실행해 결과를 탭과 줄바꿈으로 구분한 문자열로 만든다.
     *
     * @param db  데이터베이스
     * @param sql SELECT 문
     * @return 결과 문자열. 각 행 끝에 줄바꿈이 붙는다.
     * @throws Exception 실행에 실패한 경우
     */
    private static String query(Database db, String sql) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (Connection c = db.getConnection(); Statement st = c.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            ResultSetMetaData meta = rs.getMetaData();
            while (rs.next()) {
                for (int i = 1; i <= meta.getColumnCount(); i++) {
                    if (i > 1) {
                        sb.append('\t');
                    }
                    String value = rs.getString(i);
                    sb.append(value == null ? "NULL" : value);
                }
                sb.append('\n');
            }
        }
        return sb.toString();
    }

    /**
     * 같은 문자를 여러 번 이어 붙인 문자열을 만든다.
     *
     * @param c     문자
     * @param count 개수
     * @return 문자열
     */
    private static String repeat(char c, int count) {
        char[] chars = new char[count];
        Arrays.fill(chars, c);
        return new String(chars);
    }

    /**
     * 시각 목록을 만든다.
     *
     * @param values 시각(밀리초)들
     * @return 시각 목록 (수정 불가)
     */
    private static List<Long> times(long... values) {
        Long[] boxed = new Long[values.length];
        for (int i = 0; i < values.length; i++) {
            boxed[i] = Long.valueOf(values[i]);
        }
        return Collections.unmodifiableList(Arrays.asList(boxed));
    }
}
