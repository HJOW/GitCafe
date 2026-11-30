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
                    return "이미 다른 사용자가 쓰고 있는 닉네임입니다.";
                }
                if (email != null && UserDao.existsEmail(conn, email, user.getUserNo())) {
                    return "이미 다른 사용자가 쓰고 있는 이메일입니다.";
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
                error = "이미 다른 사용자가 쓰고 있는 닉네임 또는 이메일입니다.";
            }
        }
        if (error != null) {
            render(request, response, Layout.alert(true, error), nickname, emailInput);
            return;
        }
        context.getDbLogger().info(LogType.ADMIN, user.getUserId(), request.getRemoteAddress(),
                "정보수정: 닉네임과 이메일을 저장했습니다.");
        Web.flash(request, false, "정보를 저장했습니다.");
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
            error = "비밀번호를 여러 번 잘못 입력해 잠시 차단되었습니다. 잠시 후 다시 시도해 주세요.";
        } else if (!PasswordHasher.verify(current, user.getPwHash(), user.getPwSalt(), user.getPwIterations())) {
            guard.recordFailure(user.getUserId(), ip);
            context.getDbLogger().warn(LogType.AUTH, user.getUserId(), ip, "비밀번호 변경 실패: 현재 비밀번호가 틀렸습니다.");
            error = "현재 비밀번호가 올바르지 않습니다.";
        } else {
            error = Web.t(request, Validators.checkPassword(newPassword));
            if (error == null && !newPassword.equals(confirm)) {
                error = "새 비밀번호 확인이 일치하지 않습니다.";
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
        Web.flash(request, false, closed > 0
                ? "비밀번호를 바꿨습니다. 다른 곳에서 로그인한 세션 " + closed + "개는 로그아웃되었습니다."
                : "비밀번호를 바꿨습니다.");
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
        Web.flash(request, false, reissue
                ? "토큰을 재발급했습니다. 이전 토큰은 더 이상 쓸 수 없으니 git 설정도 새 토큰으로 바꿔 주세요."
                : "토큰을 발급했습니다.");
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
            nicknameField = "<div class=\"gc-field\"><span class=\"gc-label\">닉네임</span><span class=\"gc-readonly\">"
                    + Html.escape(user.getNickname())
                    + "</span><span class=\"gc-help\">마스터 관리자의 닉네임은 바꿀 수 없습니다.</span></div>";
        } else {
            nicknameField = "<label class=\"gc-field\"><span class=\"gc-label\">닉네임</span>"
                    + "<input type=\"text\" name=\"nickname\" value=\"" + Html.escape(nickname)
                    + "\" required minlength=\"2\" maxlength=\"40\" autocomplete=\"nickname\">"
                    + "<span class=\"gc-help\">2~40자. / 기호, 따옴표, 역슬래시, % 기호는 쓸 수 없습니다. MASTER 는 쓸 수 없습니다.</span></label>";
        }
        String content = Template.load(TEMPLATE).render(Values.of(
                "alert", alertHtml,
                "csrf", Web.csrfToken(request),
                "userId", user.getUserId(),
                "nicknameField", nicknameField,
                "email", email == null ? "" : email,
                "emailRequired", user.isMaster() ? "" : " required",
                "emailHelp", user.isMaster()
                        ? "4~40자, @ 기호 하나. 마스터 관리자는 비워 둘 수 있습니다."
                        : "4~40자, @ 기호 하나. 다른 사용자와 같은 이메일은 쓸 수 없습니다.",
                "tokenSection", tokenSection(request, token),
                "guideSection", guideSection(request, user, token)));
        response.sendHtml(layout.page(request, "정보수정", content));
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
            sb.append("<p>발급된 토큰이 없습니다. git 을 쓰려면 토큰을 발급받으세요.</p>");
        } else {
            sb.append("<div class=\"gc-copyline\"><code class=\"gc-token\" id=\"gc-token\">")
                    .append(Html.escape(token.getToken()))
                    .append("</code><button type=\"button\" class=\"gc-button gc-button-small gc-button-secondary\""
                            + " data-copy=\"gc-token\">복사</button></div>")
                    .append("<p class=\"gc-muted gc-small\">발급 일시: ").append(Html.escape(Dates.format(token.getIssuedAt())))
                    .append("</p>");
        }
        sb.append("<form method=\"post\" action=\"/me/token\" class=\"gc-inline-form\"");
        if (token != null) {
            sb.append(" data-confirm=\"토큰을 재발급하면 지금 토큰은 바로 쓸 수 없게 됩니다. 계속할까요?\"");
        }
        sb.append('>').append(Layout.csrfInput(request))
                .append("<button type=\"submit\" class=\"gc-button\">").append(token == null ? "토큰 발급" : "토큰 재발급")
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
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<p>아래 명령을 실행하면 이 서버(<code>").append(Html.escape(server))
                .append("</code>)에 접속할 때 git 이 ID 와 토큰을 자동으로 씁니다. 사용하는 셸에 맞는 명령을 고르세요.</p>");
        if (token == null) {
            sb.append(Layout.alert(true, "아직 토큰이 없어 명령에 " + GitSetupGuide.TOKEN_PLACEHOLDER
                    + " 가 들어 있습니다. 먼저 위에서 토큰을 발급받으세요."));
        }
        if (user.getEmail() == null || user.getEmail().isEmpty()) {
            sb.append(Layout.alert(true, "이메일이 등록되어 있지 않아 명령에 " + GitSetupGuide.EMAIL_PLACEHOLDER
                    + " 가 들어 있습니다. 위의 '내 정보'에서 이메일을 등록하면 채워집니다."));
        }
        for (GitSetupGuide.Shell shell : GitSetupGuide.Shell.values()) {
            String id = "gc-cmd-" + shell.name().toLowerCase(Locale.ROOT);
            String commands = GitSetupGuide.commands(shell, server, user.getNickname(), user.getEmail(),
                    user.getUserId(), token == null ? null : token.getToken(), null);
            sb.append("<div class=\"gc-guide\"><div class=\"gc-guide-head\"><h3>").append(Html.escape(shell.getLabel()))
                    .append("</h3><button type=\"button\" class=\"gc-button gc-button-small gc-button-secondary\" data-copy=\"")
                    .append(id).append("\">복사</button></div><pre class=\"gc-code\" id=\"").append(id)
                    .append("\" data-shell=\"").append(shell.name().toLowerCase(Locale.ROOT)).append("\"><code>")
                    .append(Html.escape(commands)).append("</code></pre></div>");
        }
        sb.append("<ul class=\"gc-notes\">")
                .append("<li>마지막 줄의 <code>").append(Html.escape(GitSetupGuide.REPO_PLACEHOLDER))
                .append("</code> 는 받을 저장소의 고유ID 로 바꿉니다. 저장소 페이지에 clone 주소가 있습니다.</li>")
                .append("<li>세 번째 줄은 전에 등록한 GitCafe 용 설정을 지웁니다. 처음 실행할 때는 지울 것이 없어 오류 코드가 나오지만 무시해도 됩니다.</li>")
                .append("<li>네 번째 줄은 다른 인증 도구(Windows 의 Git Credential Manager 등)가 이 서버 주소에 끼어들지 않게 합니다.</li>")
                .append("<li>토큰을 재발급했다면 세 번째 줄부터 다시 실행합니다.</li>")
                .append("<li>다른 방법: <code>git config --global credential.helper store</code> 를 실행한 뒤, 처음 clone 할 때 ")
                .append("Username 에 ID, Password 에 토큰을 입력합니다.</li>")
                .append("</ul>");
        return sb.toString();
    }
}
