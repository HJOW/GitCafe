package org.duckdns.hjow.gitcafe.web.account;

import java.sql.SQLException;
import java.util.Locale;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.LoginGuard;
import org.duckdns.hjow.gitcafe.auth.PasswordHash;
import org.duckdns.hjow.gitcafe.auth.PasswordHasher;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.TokenDao;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.i18n.Lang;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 정보수정 화면(/me)을 처리하는 핸들러. 로그인한 사용자 본인의 정보만 다룬다.
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /me : 화면 ({@link #show})</li>
 *   <li>POST /me/profile : 닉네임, 이메일 저장 ({@link #updateProfile}). 마스터 관리자의 닉네임(MASTER)은 바꿀 수 없다.</li>
 *   <li>POST /me/password : 비밀번호 변경 ({@link #changePassword}). 현재 비밀번호를 확인하고, 다른 세션은 끊는다.</li>
 *   <li>POST /me/token : git 토큰 발급/재발급 ({@link #issueToken}). 값은 직접 입력할 수 없고 난수로만 만든다.</li>
 * </ul>
 *
 * <p>화면 아래쪽에는 사용자 값(닉네임, 이메일, ID, 토큰, 서버 주소)을 채운 git 설정 명령을 셸별로 보여준다. ({@link GitSetupGuide})</p>
 *
 * <p>화면 문구는 account 문구 묶음(account_ko.properties, account_en.properties)의 account.* 키로 찾는다. 로그 문구는 한국어 그대로 남긴다.</p>
 */
public final class ProfileHandler {

    /** 정보수정 화면 템플릿. */
    private static final String TEMPLATE = "profile.html";

    /** GitCafe 실행 환경. */
    private final GitCafeContext context;

    /** 공통 화면 틀. */
    private final Layout layout;

    /**
     * 핸들러를 만든다.
     *
     * @param context GitCafe 실행 환경
     * @param layout  공통 화면 틀
     */
    public ProfileHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 정보수정 화면을 보여준다. (GET /me)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void show(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        render(request, response, "", user.getNickname(), user.getEmail());
    }

    /**
     * 닉네임과 이메일을 저장한다. (POST /me/profile)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void updateProfile(HttpRequest request, HttpResponse response) throws Exception {
        final User user = Web.requireUser(request);
        final String nickname = user.isMaster() ? user.getNickname() : Validators.trim(Web.form(request, "nickname"));
        String emailInput = Validators.trim(Web.form(request, "email"));
        // 마스터 관리자만 이메일을 비워 둘 수 있다.
        final String email = emailInput.isEmpty() && user.isMaster() ? null : emailInput;
        String error = user.isMaster() ? null : Web.t(request, Validators.checkNickname(nickname, false));
        if (error == null && email != null) {
            error = Web.t(request, Validators.checkEmail(email));
        }
        Database db = context.getDatabase();
        if (error == null) {
            error = db.execute(conn -> {
                if (UserDao.existsNickname(conn, nickname, user.getUserNo())) {
                    return Web.t(request, "account.error.nicknameTaken");
                }
                if (email != null && UserDao.existsEmail(conn, email, user.getUserNo())) {
                    return Web.t(request, "account.error.emailTaken");
                }
                return null;
            });
        }
        if (error == null) {
            try {
                db.execute(conn -> Boolean.valueOf(UserDao.updateProfile(conn, user.getUserNo(), nickname, email)));
            } catch (SQLException e) {
                if (!Database.isUniqueViolation(e)) {
                    throw e;
                }
                error = Web.t(request, "account.error.nicknameOrEmailTaken");
            }
        }
        if (error != null) {
            render(request, response, Layout.alert(true, error), nickname, emailInput);
            return;
        }
        context.getDbLogger().info(LogType.ADMIN, user.getUserId(), request.getRemoteAddress(),
                "정보수정: 닉네임과 이메일을 저장했습니다.");
        Web.flash(request, false, Web.t(request, "account.flash.profileSaved"));
        response.redirect("/me");
    }

    /**
     * 비밀번호를 바꾼다. (POST /me/password)
     * 현재 비밀번호가 틀리면 로그인 실패와 같이 오입력으로 기록하고, 차단 기준에 닿으면 더 시도할 수 없다.
     * 바꾼 뒤에는 지금 쓰는 세션을 뺀 이 사용자의 다른 세션을 모두 끊는다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void changePassword(HttpRequest request, HttpResponse response) throws Exception {
        final User user = Web.requireUser(request);
        String current = Web.form(request, "currentPassword");
        String newPassword = Web.form(request, "newPassword");
        String confirm = Web.form(request, "newPasswordConfirm");
        String ip = request.getRemoteAddress();
        LoginGuard guard = context.getLoginGuard();
        String error = null;
        if (guard.blockedUntil(user.getUserId(), ip) > 0) {
            error = Web.t(request, "account.error.passwordBlocked");
        } else if (!PasswordHasher.verify(current, user.getPwHash(), user.getPwSalt(), user.getPwIterations())) {
            guard.recordFailure(user.getUserId(), ip);
            context.getDbLogger().warn(LogType.AUTH, user.getUserId(), ip, "비밀번호 변경 실패: 현재 비밀번호가 틀렸습니다.");
            error = Web.t(request, "account.error.currentPasswordWrong");
        } else {
            error = Web.t(request, Validators.checkPassword(newPassword));
            if (error == null && !newPassword.equals(confirm)) {
                error = Web.t(request, "account.error.newPasswordMismatch");
            }
        }
        if (error != null) {
            render(request, response, Layout.alert(true, error), user.getNickname(), user.getEmail());
            return;
        }
        final PasswordHash hash = PasswordHasher.hash(newPassword);
        context.getDatabase().execute(conn -> Boolean.valueOf(UserDao.updatePassword(conn, user.getUserNo(), hash)));
        Session session = Web.session(request);
        int closed = context.getSessionManager().invalidateUser(user.getUserNo(), session == null ? null : session.getId());
        context.getDbLogger().info(LogType.ADMIN, user.getUserId(), ip, "정보수정: 비밀번호를 바꿨습니다.");
        String done;
        if (closed > 1) {
            done = Web.t(request, "account.flash.passwordChangedSessions", closed);
        } else if (closed == 1) {
            done = Web.t(request, "account.flash.passwordChangedSession", closed);
        } else {
            done = Web.t(request, "account.flash.passwordChanged");
        }
        Web.flash(request, false, done);
        response.redirect("/me");
    }

    /**
     * git 토큰을 새로 발급한다. 이미 있으면 재발급하며, 이전 토큰은 바로 쓸 수 없게 된다. (POST /me/token)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void issueToken(HttpRequest request, HttpResponse response) throws Exception {
        final User user = Web.requireUser(request);
        boolean reissue = context.getDatabase().execute(conn -> {
            boolean had = TokenDao.find(conn, user.getUserNo()) != null;
            TokenDao.issue(conn, user.getUserNo());
            return Boolean.valueOf(had);
        }).booleanValue();
        context.getDbLogger().info(LogType.ADMIN, user.getUserId(), request.getRemoteAddress(),
                reissue ? "토큰 재발급" : "토큰 발급");
        Web.flash(request, false, Web.t(request, reissue ? "account.flash.tokenReissued" : "account.flash.tokenIssued"));
        response.redirect("/me#token");
    }

    /**
     * 정보수정 화면을 보낸다.
     *
     * @param request   요청
     * @param response  응답
     * @param alertHtml 위쪽에 보여줄 안내 상자 HTML. 없으면 빈 문자열.
     * @param nickname  닉네임 입력칸에 채울 값
     * @param email     이메일 입력칸에 채울 값. null 이면 빈칸.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void render(HttpRequest request, HttpResponse response, String alertHtml, String nickname, String email)
            throws Exception {
        final User user = Web.requireUser(request);
        TokenDao.TokenInfo token = context.getDatabase().execute(conn -> TokenDao.find(conn, user.getUserNo()));
        String nicknameField;
        if (user.isMaster()) {
            nicknameField = "<div class=\"gc-field\"><span class=\"gc-label\">" + t(request, "account.info.nickname")
                    + "</span><span class=\"gc-readonly\">" + Html.escape(user.getNickname())
                    + "</span><span class=\"gc-help\">" + t(request, "account.info.nicknameMasterHelp") + "</span></div>";
        } else {
            nicknameField = "<label class=\"gc-field\"><span class=\"gc-label\">" + t(request, "account.info.nickname")
                    + "</span><input type=\"text\" name=\"nickname\" value=\"" + Html.escape(nickname)
                    + "\" required minlength=\"2\" maxlength=\"40\" autocomplete=\"nickname\">"
                    + "<span class=\"gc-help\">" + t(request, "account.info.nicknameHelp") + "</span></label>";
        }
        String content = Template.load(TEMPLATE).render(Values.of(
                "alert", alertHtml,
                "csrf", Web.csrfToken(request),
                "userId", user.getUserId(),
                "nicknameField", nicknameField,
                "email", email == null ? "" : email,
                "emailRequired", user.isMaster() ? "" : " required",
                "emailHelp", Web.t(request, user.isMaster() ? "account.info.emailHelpMaster" : "account.info.emailHelp"),
                "tokenSection", tokenSection(request, token),
                "guideSection", guideSection(request, user, token)), Web.lang(request));
        response.sendHtml(layout.page(request, Web.t(request, "account.title"), content));
    }

    /**
     * 토큰 영역 HTML 을 만든다. 발급된 토큰이 있으면 값과 발급 일시, 재발급 버튼을, 없으면 발급 버튼을 보여준다.
     *
     * @param request 요청
     * @param token   발급된 토큰. 없으면 null.
     * @return 토큰 영역 HTML
     */
    private static String tokenSection(HttpRequest request, TokenDao.TokenInfo token) {
        StringBuilder sb = new StringBuilder(512);
        if (token == null) {
            sb.append("<p>").append(t(request, "account.token.none")).append("</p>");
        } else {
            sb.append("<div class=\"gc-copyline\"><code class=\"gc-token\" id=\"gc-token\">")
                    .append(Html.escape(token.getToken()))
                    .append("</code><button type=\"button\" class=\"gc-button gc-button-small gc-button-secondary\""
                            + " data-copy=\"gc-token\">").append(t(request, "account.action.copy")).append("</button></div>")
                    .append("<p class=\"gc-muted gc-small\">")
                    .append(Html.escape(Web.t(request, "account.token.issuedAt", Dates.format(token.getIssuedAt()))))
                    .append("</p>");
        }
        sb.append("<form method=\"post\" action=\"/me/token\" class=\"gc-inline-form\"");
        if (token != null) {
            sb.append(" data-confirm=\"").append(t(request, "account.token.reissueConfirm")).append('"');
        }
        sb.append('>').append(Layout.csrfInput(request))
                .append("<button type=\"submit\" class=\"gc-button\">")
                .append(t(request, token == null ? "account.token.issue" : "account.token.reissue"))
                .append("</button></form>");
        return sb.toString();
    }

    /**
     * git 설정 안내 영역 HTML 을 만든다. 셸별 명령 세 벌과 다른 방법을 보여준다.
     *
     * @param request 요청 (서버 주소를 만드는 데 쓴다)
     * @param user    로그인 사용자
     * @param token   발급된 토큰. 없으면 null.
     * @return 안내 영역 HTML
     */
    private String guideSection(HttpRequest request, User user, TokenDao.TokenInfo token) {
        String server = Web.baseUrl(request, context.getServerConfig().getPort());
        Lang lang = Web.lang(request);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<p>").append(withHtml(request, "account.guide.intro", code(server))).append("</p>");
        if (request.isSecure() && context.getServerTls() != null && context.getServerTls().isSelfSigned()) {
            String command = "git config --global http." + server + "/.sslCAInfo \""
                    + Web.t(request, "account.guide.certificatePath") + "\"";
            sb.append("<p>").append(t(request, "account.guide.selfSigned")).append("</p>")
                    .append("<pre class=\"gc-code\">").append(code(command)).append("</pre>");
        }
        if (token == null) {
            sb.append(Layout.alert(true, Web.t(request, "account.guide.noToken", GitSetupGuide.tokenPlaceholder(lang))));
        }
        if (user.getEmail() == null || user.getEmail().isEmpty()) {
            sb.append(Layout.alert(true, Web.t(request, "account.guide.noEmail", GitSetupGuide.emailPlaceholder(lang))));
        }
        for (GitSetupGuide.Shell shell : GitSetupGuide.Shell.values()) {
            String id = "gc-cmd-" + shell.name().toLowerCase(Locale.ROOT);
            String commands = GitSetupGuide.commands(lang, shell, server, user.getNickname(), user.getEmail(),
                    user.getUserId(), token == null ? null : token.getToken(), null);
            sb.append("<div class=\"gc-guide\"><div class=\"gc-guide-head\"><h3>").append(Html.escape(Web.label(request, shell)))
                    .append("</h3><button type=\"button\" class=\"gc-button gc-button-small gc-button-secondary\" data-copy=\"")
                    .append(id).append("\">").append(t(request, "account.action.copy"))
                    .append("</button></div><pre class=\"gc-code\" id=\"").append(id)
                    .append("\" data-shell=\"").append(shell.name().toLowerCase(Locale.ROOT)).append("\"><code>")
                    .append(Html.escape(commands)).append("</code></pre></div>");
        }
        sb.append("<ul class=\"gc-notes\">")
                .append("<li>").append(withHtml(request, "account.guide.noteRepo", code(GitSetupGuide.repoPlaceholder(lang))))
                .append("</li>")
                .append("<li>").append(t(request, "account.guide.noteUnset")).append("</li>")
                .append("<li>").append(t(request, "account.guide.noteEmptyHelper")).append("</li>")
                .append("<li>").append(t(request, "account.guide.noteReissue")).append("</li>")
                .append("<li>").append(withHtml(request, "account.guide.noteStore",
                        code("git config --global credential.helper store"))).append("</li>")
                .append("</ul>");
        return sb.toString();
    }

    /**
     * 화면 문구를 이 요청의 언어로 찾아 HTML 이스케이프한다.
     *
     * @param request 요청
     * @param key     문구 키
     * @return 이스케이프된 문구
     */
    private static String t(HttpRequest request, String key) {
        return Html.escape(Web.t(request, key));
    }

    /**
     * 자리 값에 HTML 조각이 들어가는 화면 문구를 만든다. 문구 자체는 이스케이프하고, {0}, {1} ... 자리에는 주어진 HTML 을 그대로 넣는다.
     * 사용법: {@code withHtml(request, "account.guide.intro", code(server))}
     *
     * @param request  요청
     * @param key      문구 키
     * @param htmlArgs 자리에 넣을 HTML 조각 (이미 이스케이프해서 안전하게 만든 것)
     * @return 완성된 HTML
     */
    private static String withHtml(HttpRequest request, String key, String... htmlArgs) {
        String html = t(request, key);
        for (int i = 0; i < htmlArgs.length; i++) {
            html = html.replace("{" + i + "}", htmlArgs[i]);
        }
        return html;
    }

    /**
     * 글자를 HTML 이스케이프해 code 요소로 감싼다.
     *
     * @param text 글자
     * @return code 요소 HTML
     */
    private static String code(String text) {
        return "<code>" + Html.escape(text) + "</code>";
    }
}
