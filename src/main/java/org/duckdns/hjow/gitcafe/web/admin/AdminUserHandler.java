package org.duckdns.hjow.gitcafe.web.admin;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.PasswordHash;
import org.duckdns.hjow.gitcafe.auth.PasswordHasher;
import org.duckdns.hjow.gitcafe.auth.Session;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.TokenDao;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 관리 &gt; 사용자 관리 화면을 처리하는 핸들러. 마스터 관리자만 쓸 수 있다.
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /admin/users : 사용자 목록과 생성 칸 ({@link #list})</li>
 *   <li>POST /admin/users/new : 사용자 생성 ({@link #create})</li>
 *   <li>GET /admin/users/{userNo} : 사용자 한 명의 관리 화면 ({@link #detail})</li>
 *   <li>POST /admin/users/{userNo}/profile : 닉네임, 이메일 저장 ({@link #updateProfile})</li>
 *   <li>POST /admin/users/{userNo}/password : 비밀번호 변경 (현재 비밀번호 확인 없음) ({@link #changePassword})</li>
 *   <li>POST /admin/users/{userNo}/token/revoke : git 토큰 무효화 ({@link #revokeToken})</li>
 *   <li>POST /admin/users/{userNo}/lock, /unlock : 잠금, 잠금 해제 ({@link #lock}, {@link #unlock})</li>
 *   <li>POST /admin/users/{userNo}/delete : 삭제 ({@link #delete})</li>
 * </ul>
 *
 * <p>규칙 (PROGRESS.md 2.4 절): 마스터 관리자는 잠그거나 지울 수 없고 닉네임(MASTER)도 바꿀 수 없다.
 * 소유한 저장소가 있는 사용자는 지울 수 없다. 잠그거나 지우거나 비밀번호를 바꾸면 그 사용자의 웹 세션을 끊는다.
 * 모든 변경은 ADMIN 로그에 남기며 비밀번호와 토큰 값은 기록하지 않는다.</p>
 */
public final class AdminUserHandler {

    /** 사용자 목록 화면 주소. */
    static final String PATH = "/admin/users";

    /** 사용자 목록 화면 템플릿. */
    private static final String LIST_TEMPLATE = "admin-users.html";

    /** 사용자 관리 화면 템플릿. */
    private static final String DETAIL_TEMPLATE = "admin-user.html";

    /** 화면 제목. */
    private static final String TITLE = "사용자 관리";

    /** 사용자를 찾을 수 없을 때의 안내 문구. */
    private static final String NOT_FOUND = "사용자를 찾을 수 없습니다.";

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
    public AdminUserHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 사용자 목록 화면을 보낸다. (GET /admin/users)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void list(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        renderList(request, response, null, "", "", "");
    }

    /**
     * 사용자를 만든다. (POST /admin/users/new)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void create(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final String userId = Validators.trim(Web.form(request, "userId"));
        final String nickname = Validators.trim(Web.form(request, "nickname"));
        final String email = Validators.trim(Web.form(request, "email"));
        String password = Web.form(request, "password");
        String error = Web.t(request, Validators.checkUserId(userId));
        if (error == null) {
            error = Web.t(request, Validators.checkNickname(nickname, false));
        }
        if (error == null) {
            error = Web.t(request, Validators.checkEmail(email));
        }
        if (error == null) {
            error = Web.t(request, Validators.checkPassword(password));
        }
        if (error == null && !password.equals(Web.form(request, "passwordConfirm"))) {
            error = "비밀번호 확인이 일치하지 않습니다.";
        }
        Database db = context.getDatabase();
        if (error == null) {
            error = db.execute(conn -> {
                if (UserDao.findByUserId(conn, userId) != null) {
                    return "이미 쓰이고 있는 ID 입니다. (대소문자만 다른 ID 도 쓸 수 없습니다)";
                }
                if (UserDao.existsNickname(conn, nickname, 0)) {
                    return "이미 다른 사용자가 쓰고 있는 닉네임입니다.";
                }
                if (UserDao.existsEmail(conn, email, 0)) {
                    return "이미 다른 사용자가 쓰고 있는 이메일입니다.";
                }
                return null;
            });
        }
        long userNo = 0;
        if (error == null) {
            final PasswordHash hash = PasswordHasher.hash(password);
            try {
                userNo = db.execute(conn -> Long.valueOf(UserDao.insert(conn, userId, nickname, email, hash, false)))
                        .longValue();
            } catch (SQLException e) {
                if (!Database.isUniqueViolation(e)) {
                    throw e;
                }
                error = "이미 쓰이고 있는 ID, 닉네임 또는 이메일입니다.";
            }
        }
        if (error != null) {
            renderList(request, response, error, userId, nickname, email);
            return;
        }
        AdminPages.log(context, request, "사용자 생성: " + userId + " (닉네임: " + nickname + ")");
        Web.flash(request, false, "사용자 " + userId + " 을(를) 만들었습니다.");
        response.redirect(userUrl(userNo));
    }

    /**
     * 사용자 한 명의 관리 화면을 보낸다. (GET /admin/users/{userNo})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void detail(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        User target = loadUser(request);
        renderDetail(request, response, target, null, null, target.getNickname(), target.getEmail());
    }

    /**
     * 사용자의 닉네임과 이메일을 저장한다. 마스터 관리자의 닉네임은 바꾸지 않는다. (POST /admin/users/{userNo}/profile)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void updateProfile(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final User target = loadUser(request);
        final String nickname = target.isMaster() ? target.getNickname() : Validators.trim(Web.form(request, "nickname"));
        String emailInput = Validators.trim(Web.form(request, "email"));
        // 마스터 관리자만 이메일을 비워 둘 수 있다.
        final String email = emailInput.isEmpty() && target.isMaster() ? null : emailInput;
        String error = target.isMaster() ? null : Web.t(request, Validators.checkNickname(nickname, false));
        if (error == null && email != null) {
            error = Web.t(request, Validators.checkEmail(email));
        }
        Database db = context.getDatabase();
        if (error == null) {
            error = db.execute(conn -> {
                if (UserDao.existsNickname(conn, nickname, target.getUserNo())) {
                    return "이미 다른 사용자가 쓰고 있는 닉네임입니다.";
                }
                if (email != null && UserDao.existsEmail(conn, email, target.getUserNo())) {
                    return "이미 다른 사용자가 쓰고 있는 이메일입니다.";
                }
                return null;
            });
        }
        if (error == null) {
            try {
                db.execute(conn -> Boolean.valueOf(UserDao.updateProfile(conn, target.getUserNo(), nickname, email)));
            } catch (SQLException e) {
                if (!Database.isUniqueViolation(e)) {
                    throw e;
                }
                error = "이미 다른 사용자가 쓰고 있는 닉네임 또는 이메일입니다.";
            }
        }
        if (error != null) {
            renderDetail(request, response, target, error, null, nickname, emailInput);
            return;
        }
        AdminPages.log(context, request, "사용자 정보 수정: " + target.getUserId() + " (닉네임: " + nickname
                + ", 이메일: " + (email == null ? "없음" : email) + ")");
        Web.flash(request, false, "사용자 정보를 저장했습니다.");
        response.redirect(userUrl(target.getUserNo()));
    }

    /**
     * 사용자의 비밀번호를 바꾼다. 그 사용자의 웹 세션은 모두 끊는다. (자기 자신이면 지금 세션은 남긴다)
     * (POST /admin/users/{userNo}/password)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void changePassword(HttpRequest request, HttpResponse response) throws Exception {
        User admin = AdminPages.requireMaster(request);
        final User target = loadUser(request);
        String newPassword = Web.form(request, "newPassword");
        String error = Web.t(request, Validators.checkPassword(newPassword));
        if (error == null && !newPassword.equals(Web.form(request, "newPasswordConfirm"))) {
            error = "새 비밀번호 확인이 일치하지 않습니다.";
        }
        if (error != null) {
            renderDetail(request, response, target, null, error, target.getNickname(), target.getEmail());
            return;
        }
        final PasswordHash hash = PasswordHasher.hash(newPassword);
        context.getDatabase().execute(conn -> Boolean.valueOf(UserDao.updatePassword(conn, target.getUserNo(), hash)));
        Session session = Web.session(request);
        String keep = target.getUserNo() == admin.getUserNo() && session != null ? session.getId() : null;
        int closed = context.getSessionManager().invalidateUser(target.getUserNo(), keep);
        AdminPages.log(context, request, "사용자 비밀번호 변경: " + target.getUserId());
        Web.flash(request, false, "비밀번호를 바꿨습니다."
                + (closed > 0 ? " 로그인 중이던 세션 " + closed + "개를 로그아웃시켰습니다." : ""));
        response.redirect(userUrl(target.getUserNo()) + "#password");
    }

    /**
     * 사용자의 git 토큰을 무효화(삭제)한다. 사용자는 정보수정 화면에서 다시 발급받아야 한다.
     * (POST /admin/users/{userNo}/token/revoke)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void revokeToken(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final User target = loadUser(request);
        boolean revoked = context.getDatabase()
                .execute(conn -> Boolean.valueOf(TokenDao.revoke(conn, target.getUserNo()))).booleanValue();
        if (revoked) {
            AdminPages.log(context, request, "토큰 무효화: " + target.getUserId());
            Web.flash(request, false, "토큰을 무효화했습니다. 이 사용자는 정보수정 화면에서 토큰을 다시 발급받아야 git 을 쓸 수 있습니다.");
        } else {
            Web.flash(request, true, "발급된 토큰이 없습니다.");
        }
        response.redirect(userUrl(target.getUserNo()) + "#token");
    }

    /**
     * 사용자를 잠그고 웹 세션을 끊는다. 잠긴 사용자는 웹 로그인과 git 접근이 모두 막힌다. (POST /admin/users/{userNo}/lock)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void lock(HttpRequest request, HttpResponse response) throws Exception {
        setLocked(request, response, true);
    }

    /**
     * 사용자의 잠금을 푼다. (POST /admin/users/{userNo}/unlock)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void unlock(HttpRequest request, HttpResponse response) throws Exception {
        setLocked(request, response, false);
    }

    /**
     * 사용자를 지운다. 마스터 관리자와 저장소를 소유한 사용자는 지우지 않는다. (POST /admin/users/{userNo}/delete)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void delete(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final User target = loadUser(request);
        if (target.isMaster()) {
            Web.flash(request, true, "마스터 관리자는 삭제할 수 없습니다.");
            response.redirect(userUrl(target.getUserNo()));
            return;
        }
        Database db = context.getDatabase();
        int owned = db.execute(conn -> Integer.valueOf(RepoDao.countOwnedBy(conn, target.getUserNo()))).intValue();
        boolean deleted = false;
        if (owned == 0) {
            try {
                deleted = db.execute(conn -> Boolean.valueOf(UserDao.delete(conn, target.getUserNo()))).booleanValue();
            } catch (SQLException e) {
                if (!Database.isForeignKeyViolation(e)) {
                    throw e;
                }
                owned = 1;
            }
        }
        if (owned > 0) {
            Web.flash(request, true, ownedRepoMessage(owned));
            response.redirect(userUrl(target.getUserNo()) + "#delete");
            return;
        }
        context.getSessionManager().invalidateUser(target.getUserNo(), null);
        if (deleted) {
            AdminPages.log(context, request, "사용자 삭제: " + target.getUserId() + " (닉네임: " + target.getNickname() + ")");
            Web.flash(request, false, "사용자 " + target.getUserId() + " 을(를) 삭제했습니다.");
        } else {
            Web.flash(request, true, "이미 삭제된 사용자입니다.");
        }
        response.redirect(PATH);
    }

    /**
     * 사용자를 잠그거나 잠금을 푼다.
     *
     * @param request  요청
     * @param response 응답
     * @param locked   true 이면 잠그고, false 이면 잠금을 푼다.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void setLocked(HttpRequest request, HttpResponse response, final boolean locked) throws Exception {
        AdminPages.requireMaster(request);
        final User target = loadUser(request);
        if (target.isMaster()) {
            Web.flash(request, true, "마스터 관리자는 잠글 수 없습니다.");
            response.redirect(userUrl(target.getUserNo()) + "#lock");
            return;
        }
        context.getDatabase().execute(conn -> Boolean.valueOf(UserDao.setLocked(conn, target.getUserNo(), locked)));
        if (locked) {
            context.getSessionManager().invalidateUser(target.getUserNo(), null);
            AdminPages.log(context, request, "사용자 잠금: " + target.getUserId());
            Web.flash(request, false, "사용자를 잠갔습니다. 웹 로그인과 git 접근이 모두 막히고, 로그인 중이던 세션은 끊겼습니다.");
        } else {
            AdminPages.log(context, request, "사용자 잠금 해제: " + target.getUserId());
            Web.flash(request, false, "사용자의 잠금을 풀었습니다.");
        }
        response.redirect(userUrl(target.getUserNo()) + "#lock");
    }

    /**
     * 주소의 {userNo} 로 사용자를 찾는다.
     *
     * @param request 요청
     * @return 사용자
     * @throws Exception 번호 형식이 틀렸거나 사용자가 없으면 404
     */
    private User loadUser(HttpRequest request) throws Exception {
        final long userNo = AdminPages.parseNumber(request.getPathVariable("userNo"), NOT_FOUND);
        User user = context.getDatabase().execute(conn -> UserDao.findByNo(conn, userNo));
        if (user == null) {
            throw new HttpException(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        return user;
    }

    /**
     * 사용자 관리 화면 주소를 만든다.
     *
     * @param userNo 사용자 일련번호
     * @return /admin/users/{userNo}
     */
    static String userUrl(long userNo) {
        return PATH + "/" + userNo;
    }

    /**
     * 소유한 저장소 때문에 지울 수 없을 때의 안내 문구를 만든다.
     *
     * @param owned 소유한 저장소 수
     * @return 안내 문구
     */
    private static String ownedRepoMessage(int owned) {
        return "이 사용자가 소유한 저장소가 " + owned + "개 있어 삭제할 수 없습니다. 관리 > 저장소 관리에서 소유자를 먼저 바꿔 주세요.";
    }

    /**
     * 사용자 목록 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param error    생성 칸에 보여줄 오류 문구. 없으면 null.
     * @param userId   생성 칸에 다시 채울 ID
     * @param nickname 생성 칸에 다시 채울 닉네임
     * @param email    생성 칸에 다시 채울 이메일
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderList(HttpRequest request, HttpResponse response, String error, String userId, String nickname,
            String email) throws Exception {
        Database db = context.getDatabase();
        List<User> users = db.execute(UserDao::listAll);
        Set<Long> withToken = db.execute(TokenDao::listUserNos);
        Map<Long, Integer> owned = db.execute(RepoDao::countOwnedByAll);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<table class=\"gc-table\"><thead><tr><th>ID</th><th>닉네임</th><th>이메일</th><th>상태</th>")
                .append("<th>토큰</th><th class=\"gc-col-num\">소유 저장소</th><th class=\"gc-col-date\">생성 일시</th></tr></thead><tbody>");
        for (User user : users) {
            Integer repoCount = owned.get(Long.valueOf(user.getUserNo()));
            sb.append("<tr><td><a href=\"").append(userUrl(user.getUserNo())).append("\">").append(Html.escape(user.getUserId()))
                    .append("</a></td><td>").append(Html.escape(user.getNickname())).append("</td><td>")
                    .append(Html.escape(user.getEmail() == null ? "" : user.getEmail())).append("</td><td>")
                    .append(statusBadges(user)).append("</td><td>")
                    .append(withToken.contains(Long.valueOf(user.getUserNo()))
                            ? AdminPages.badge("발급됨", "ok") : AdminPages.badge("없음", "muted"))
                    .append("</td><td class=\"gc-col-num\">").append(repoCount == null ? 0 : repoCount.intValue())
                    .append("</td><td class=\"gc-col-date\">").append(Html.escape(Dates.format(user.getCreatedAt())))
                    .append("</td></tr>");
        }
        sb.append("</tbody></table>");
        String content = Template.load(LIST_TEMPLATE).render(Values.of(
                "count", String.valueOf(users.size()),
                "table", sb.toString(),
                "formAlert", Layout.alert(true, error),
                "csrf", Web.csrfToken(request),
                "userId", userId,
                "nickname", nickname,
                "email", email));
        AdminPages.render(layout, request, response, PATH, TITLE, "", content);
    }

    /**
     * 사용자 한 명의 관리 화면을 보낸다.
     *
     * @param request       요청
     * @param response      응답
     * @param target        관리할 사용자
     * @param profileError  정보 칸에 보여줄 오류 문구. 없으면 null.
     * @param passwordError 비밀번호 칸에 보여줄 오류 문구. 없으면 null.
     * @param nickname      닉네임 입력칸에 채울 값
     * @param email         이메일 입력칸에 채울 값. null 이면 빈칸.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderDetail(HttpRequest request, HttpResponse response, final User target, String profileError,
            String passwordError, String nickname, String email) throws Exception {
        Database db = context.getDatabase();
        TokenDao.TokenInfo token = db.execute(conn -> TokenDao.find(conn, target.getUserNo()));
        List<RepoInfo> repos = db.execute(conn -> RepoDao.listOwnedBy(conn, target.getUserNo()));
        String base = userUrl(target.getUserNo());
        String csrf = Layout.csrfInput(request);

        String nicknameField;
        if (target.isMaster()) {
            nicknameField = "<div class=\"gc-field\"><span class=\"gc-label\">닉네임</span><span class=\"gc-readonly\">"
                    + Html.escape(target.getNickname())
                    + "</span><span class=\"gc-help\">마스터 관리자의 닉네임은 바꿀 수 없습니다.</span></div>";
        } else {
            nicknameField = "<label class=\"gc-field\"><span class=\"gc-label\">닉네임</span>"
                    + "<input type=\"text\" name=\"nickname\" value=\"" + Html.escape(nickname)
                    + "\" required minlength=\"2\" maxlength=\"40\" autocomplete=\"off\">"
                    + "<span class=\"gc-help\">2~40자. / 기호, 따옴표, 역슬래시, % 기호와 MASTER 는 쓸 수 없습니다.</span></label>";
        }

        StringBuilder tokenSection = new StringBuilder(512);
        if (token == null) {
            tokenSection.append("<p>발급된 토큰이 없습니다. 이 사용자는 정보수정 화면에서 토큰을 발급받을 수 있습니다.</p>");
        } else {
            tokenSection.append("<p>토큰이 발급되어 있습니다. (발급 일시: ").append(Html.escape(Dates.format(token.getIssuedAt())))
                    .append(") 토큰 값은 사용자 본인만 정보수정 화면에서 볼 수 있습니다.</p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/token/revoke\" class=\"gc-inline-form\"")
                    .append(" data-confirm=\"이 사용자의 토큰을 무효화할까요? git 접근이 바로 막힙니다.\">").append(csrf)
                    .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">토큰 무효화</button></form>");
        }

        StringBuilder lockSection = new StringBuilder(512);
        if (target.isMaster()) {
            lockSection.append("<p class=\"gc-muted\">마스터 관리자는 잠글 수 없습니다.</p>");
        } else if (target.isLocked()) {
            lockSection.append("<p>잠긴 사용자입니다. 웹 로그인과 git 접근이 모두 막혀 있습니다.</p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/unlock\" class=\"gc-inline-form\">")
                    .append(csrf).append("<button type=\"submit\" class=\"gc-button\">잠금 해제</button></form>");
        } else {
            lockSection.append("<p>잠그면 웹 로그인과 git 접근이 모두 막히고, 로그인 중이던 세션은 바로 끊깁니다.</p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/lock\" class=\"gc-inline-form\"")
                    .append(" data-confirm=\"이 사용자를 잠글까요?\">").append(csrf)
                    .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">잠금</button></form>");
        }

        StringBuilder repoSection = new StringBuilder(512);
        if (repos.isEmpty()) {
            repoSection.append("<p class=\"gc-muted\">소유한 저장소가 없습니다.</p>");
        } else {
            repoSection.append("<ul class=\"gc-plain-list\">");
            for (RepoInfo repo : repos) {
                repoSection.append("<li><a href=\"").append(AdminRepoHandler.repoUrl(repo)).append("\">")
                        .append(Html.escape(repo.getName())).append("</a> <span class=\"gc-muted gc-small\">(")
                        .append(Html.escape(repo.getRepoId())).append(")</span></li>");
            }
            repoSection.append("</ul>");
        }

        StringBuilder deleteSection = new StringBuilder(512);
        if (target.isMaster()) {
            deleteSection.append("<p class=\"gc-muted\">마스터 관리자는 삭제할 수 없습니다.</p>");
        } else if (!repos.isEmpty()) {
            deleteSection.append("<p>").append(Html.escape(ownedRepoMessage(repos.size()))).append("</p>");
        } else {
            deleteSection.append("<p>사용자를 삭제하면 토큰과 저장소 접근 권한이 함께 지워집니다. ")
                    .append("작성한 게시글은 남고 작성자는 (삭제된 사용자)로 표시됩니다. <strong>되돌릴 수 없습니다.</strong></p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/delete\" class=\"gc-inline-form\" data-confirm=\"")
                    .append(Html.escape("사용자 " + target.getUserId() + " 을(를) 삭제할까요? 되돌릴 수 없습니다."))
                    .append("\">").append(csrf)
                    .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">사용자 삭제</button></form>");
        }

        String content = Template.load(DETAIL_TEMPLATE).render(Values.of(
                "userId", target.getUserId(),
                "badges", statusBadges(target),
                "createdAt", Dates.format(target.getCreatedAt()),
                "updatedAt", Dates.format(target.getUpdatedAt()),
                "profileAlert", Layout.alert(true, profileError),
                "passwordAlert", Layout.alert(true, passwordError),
                "base", base,
                "csrf", Web.csrfToken(request),
                "nicknameField", nicknameField,
                "email", email == null ? "" : email,
                "emailRequired", target.isMaster() ? "" : " required",
                "emailHelp", target.isMaster()
                        ? "4~40자, @ 기호 하나. 마스터 관리자는 비워 둘 수 있습니다."
                        : "4~40자, @ 기호 하나. 다른 사용자와 같은 이메일은 쓸 수 없습니다.",
                "tokenSection", tokenSection.toString(),
                "lockSection", lockSection.toString(),
                "repoSection", repoSection.toString(),
                "deleteSection", deleteSection.toString()));
        AdminPages.render(layout, request, response, PATH, TITLE + " - " + target.getUserId(), "", content);
    }

    /**
     * 사용자 상태(마스터, 잠김, 정상)를 꼬리표 HTML 로 만든다.
     *
     * @param user 사용자
     * @return 꼬리표 HTML
     */
    private static String statusBadges(User user) {
        if (user.isMaster()) {
            return AdminPages.badge("마스터", "ok");
        }
        return user.isLocked() ? AdminPages.badge("잠김", "danger") : AdminPages.badge("정상", "muted");
    }
}
