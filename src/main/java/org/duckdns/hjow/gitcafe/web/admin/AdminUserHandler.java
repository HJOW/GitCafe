package org.duckdns.hjow.gitcafe.web.admin;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.PasswordHash;
import org.duckdns.hjow.gitcafe.auth.PasswordHasher;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.LoginFailDao;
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
 *   <li>GET /admin/users : 사용자 목록. 생성 폼은 생성 버튼으로 여는 레이어 팝업에 있다. ({@link #list})</li>
 *   <li>POST /admin/users/new : 사용자 생성 ({@link #create}). 입력 오류이면 생성 팝업이 열린 목록을 다시 그린다.</li>
 *   <li>GET /admin/users/{userNo} : 목록과 사용자 한 명의 관리 팝업 ({@link #detail}). 목록에서 사용자를 누르면 이 팝업이 열린다.</li>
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
 *
 * <p>팝업 (PROGRESS.md 2.17 절): 관리 팝업 안의 작업이 끝나면 사용자 주소로 보내 팝업을 다시 열고 안내 문구를 팝업 안에 보여준다.
 * 생성과 삭제가 끝나면 목록으로 보낸다. 입력 오류는 응답으로 바로 그린 팝업 안에 보여준다.</p>
 */
public final class AdminUserHandler {

    /** 사용자 목록 화면 주소. */
    static final String PATH = "/admin/users";

    /** 사용자 목록 화면 템플릿. */
    private static final String LIST_TEMPLATE = "admin-users.html";

    /** 생성 팝업 본문 템플릿. */
    private static final String CREATE_TEMPLATE = "admin-user-new.html";

    /** 관리 팝업 본문 템플릿. */
    private static final String DETAIL_TEMPLATE = "admin-user.html";

    /** 화면 제목의 문구 키. */
    private static final String TITLE = "admin.users.title";

    /** 사용자를 찾을 수 없을 때의 안내 문구 키. */
    private static final String NOT_FOUND = "admin.users.notFound";

    /** 다른 사용자가 이미 쓰고 있는 닉네임일 때의 안내 문구 키. */
    private static final String NICKNAME_TAKEN = "admin.users.error.nicknameTaken";

    /** 다른 사용자가 이미 쓰고 있는 이메일일 때의 안내 문구 키. */
    private static final String EMAIL_TAKEN = "admin.users.error.emailTaken";

    /** 마스터 관리자를 잠그려 할 때의 안내 문구 키. */
    private static final String MASTER_NO_LOCK = "admin.users.masterNoLock";

    /** 마스터 관리자를 삭제하려 할 때의 안내 문구 키. */
    private static final String MASTER_NO_DELETE = "admin.users.masterNoDelete";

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
        renderList(request, response, createDialog(request, null, "", "", "", false), "");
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
            error = Web.t(request, "admin.users.error.passwordConfirm");
        }
        Database db = context.getDatabase();
        if (error == null) {
            error = db.execute(conn -> {
                if (UserDao.findByUserId(conn, userId) != null) {
                    return Web.t(request, "admin.users.error.idTaken");
                }
                if (UserDao.existsNickname(conn, nickname, 0)) {
                    return Web.t(request, NICKNAME_TAKEN);
                }
                if (UserDao.existsEmail(conn, email, 0)) {
                    return Web.t(request, EMAIL_TAKEN);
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
                error = Web.t(request, "admin.users.error.duplicate");
            }
        }
        if (error != null) {
            renderList(request, response, createDialog(request, error, userId, nickname, email, true), "");
            return;
        }
        AdminPages.log(context, request, "사용자 생성: " + userId + " (닉네임: " + nickname + ")");
        Web.flash(request, false, Web.t(request, "admin.users.flash.created", userId));
        response.redirect(PATH);
    }

    /**
     * 사용자 목록과 그 사용자의 관리 팝업을 보낸다. 팝업은 화면을 열자마자 열린다. (GET /admin/users/{userNo})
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
                    return Web.t(request, NICKNAME_TAKEN);
                }
                if (email != null && UserDao.existsEmail(conn, email, target.getUserNo())) {
                    return Web.t(request, EMAIL_TAKEN);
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
                error = Web.t(request, "admin.users.error.profileDuplicate");
            }
        }
        if (error != null) {
            renderDetail(request, response, target, error, null, nickname, emailInput);
            return;
        }
        AdminPages.log(context, request, "사용자 정보 수정: " + target.getUserId() + " (닉네임: " + nickname
                + ", 이메일: " + (email == null ? "없음" : email) + ")");
        Web.flash(request, false, Web.t(request, "admin.users.flash.profileSaved"));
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
        if (target.getUserNo() == admin.getUserNo()) {
            // 본인 비밀번호는 현재 비밀번호를 확인하는 정보수정 화면에서만 바꾼다. (훔친 세션으로 계정을 빼앗는 것을 막음)
            Web.flash(request, true, Web.t(request, "admin.users.password.selfRedirect"));
            response.redirect("/me#password");
            return;
        }
        String newPassword = Web.form(request, "newPassword");
        String error = Web.t(request, Validators.checkPassword(newPassword));
        if (error == null && !newPassword.equals(Web.form(request, "newPasswordConfirm"))) {
            error = Web.t(request, "admin.users.error.newPasswordConfirm");
        }
        if (error != null) {
            renderDetail(request, response, target, null, error, target.getNickname(), target.getEmail());
            return;
        }
        final PasswordHash hash = PasswordHasher.hash(newPassword);
        context.getDatabase().execute(conn -> Boolean.valueOf(UserDao.updatePassword(conn, target.getUserNo(), hash)));
        int closed = context.getSessionManager().invalidateUser(target.getUserNo(), null);
        boolean revoked = "1".equals(Web.form(request, "revokeToken")) && context.getDatabase()
                .execute(conn -> Boolean.valueOf(TokenDao.revoke(conn, target.getUserNo()))).booleanValue();
        AdminPages.log(context, request, "사용자 비밀번호 변경: " + target.getUserId() + (revoked ? " (토큰 무효화 함께)" : ""));
        Web.flash(request, false, Web.t(request, "admin.users.flash.passwordChanged")
                + (closed > 0 ? " " + Web.t(request, "admin.users.flash.sessionsClosed", closed) : "")
                + (revoked ? " " + Web.t(request, "admin.users.flash.tokenRevokedToo") : ""));
        response.redirect(userUrl(target.getUserNo()));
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
            Web.flash(request, false, Web.t(request, "admin.users.flash.tokenRevoked"));
        } else {
            Web.flash(request, true, Web.t(request, "admin.users.flash.noToken"));
        }
        response.redirect(userUrl(target.getUserNo()));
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
            Web.flash(request, true, Web.t(request, MASTER_NO_DELETE));
            response.redirect(userUrl(target.getUserNo()));
            return;
        }
        Database db = context.getDatabase();
        int owned = db.execute(conn -> Integer.valueOf(RepoDao.countOwnedBy(conn, target.getUserNo()))).intValue();
        boolean deleted = false;
        if (owned == 0) {
            try {
                deleted = db.inTransaction(conn -> {
                    boolean removed = UserDao.delete(conn, target.getUserNo());
                    if (removed) {
                        // 같은 ID 로 새 사용자를 만들었을 때 예전 비밀번호 오입력 기록으로 차단되지 않게 한다.
                        LoginFailDao.deleteByUserId(conn, target.getUserId());
                    }
                    return Boolean.valueOf(removed);
                }).booleanValue();
            } catch (SQLException e) {
                if (!Database.isForeignKeyViolation(e)) {
                    throw e;
                }
                owned = 1;
            }
        }
        if (owned > 0) {
            Web.flash(request, true, ownedRepoMessage(request, owned));
            response.redirect(userUrl(target.getUserNo()));
            return;
        }
        context.getSessionManager().invalidateUser(target.getUserNo(), null);
        if (deleted) {
            AdminPages.log(context, request, "사용자 삭제: " + target.getUserId() + " (닉네임: " + target.getNickname() + ")");
            Web.flash(request, false, Web.t(request, "admin.users.flash.deleted", target.getUserId()));
        } else {
            Web.flash(request, true, Web.t(request, "admin.users.flash.alreadyDeleted"));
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
            Web.flash(request, true, Web.t(request, MASTER_NO_LOCK));
            response.redirect(userUrl(target.getUserNo()));
            return;
        }
        context.getDatabase().execute(conn -> Boolean.valueOf(UserDao.setLocked(conn, target.getUserNo(), locked)));
        if (locked) {
            context.getSessionManager().invalidateUser(target.getUserNo(), null);
            AdminPages.log(context, request, "사용자 잠금: " + target.getUserId());
            Web.flash(request, false, Web.t(request, "admin.users.flash.locked"));
        } else {
            AdminPages.log(context, request, "사용자 잠금 해제: " + target.getUserId());
            Web.flash(request, false, Web.t(request, "admin.users.flash.unlocked"));
        }
        response.redirect(userUrl(target.getUserNo()));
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
            throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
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
     * @param request 요청 (문구 언어)
     * @param owned   소유한 저장소 수
     * @return 안내 문구 (이스케이프 전)
     */
    private static String ownedRepoMessage(HttpRequest request, int owned) {
        return Web.t(request, "admin.users.ownedRepos", owned);
    }

    /**
     * 사용자 목록 화면을 보낸다. 생성 팝업과 (있으면) 관리 팝업을 함께 넣는다.
     *
     * @param request      요청
     * @param response     응답
     * @param createDialog 생성 팝업 HTML ({@link #createDialog})
     * @param itemDialog   관리 팝업 HTML. 없으면 빈 문자열.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderList(HttpRequest request, HttpResponse response, String createDialog, String itemDialog)
            throws Exception {
        Database db = context.getDatabase();
        List<User> users = db.execute(UserDao::listAll);
        Set<Long> withToken = db.execute(TokenDao::listUserNos);
        Map<Long, Integer> owned = db.execute(RepoDao::countOwnedByAll);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<table class=\"gc-table\"><thead><tr><th>").append(AdminPages.t(request, "admin.users.col.userId"))
                .append("</th><th>").append(AdminPages.t(request, "admin.users.col.nickname"))
                .append("</th><th>").append(AdminPages.t(request, "admin.users.col.email"))
                .append("</th><th>").append(AdminPages.t(request, "admin.users.col.status"))
                .append("</th><th>").append(AdminPages.t(request, "admin.users.col.token"))
                .append("</th><th class=\"gc-col-num\">").append(AdminPages.t(request, "admin.users.col.repos"))
                .append("</th><th class=\"gc-col-date\">").append(AdminPages.t(request, "admin.users.col.created"))
                .append("</th></tr></thead><tbody>");
        for (User user : users) {
            Integer repoCount = owned.get(Long.valueOf(user.getUserNo()));
            sb.append(AdminPages.rowStart()).append("<td>")
                    .append(AdminPages.itemLink(userUrl(user.getUserNo()), Html.escape(user.getUserId())))
                    .append("</td><td>").append(Html.escape(user.getNickname())).append("</td><td>")
                    .append(Html.escape(user.getEmail() == null ? "" : user.getEmail())).append("</td><td>")
                    .append(statusBadges(request, user)).append("</td><td>")
                    .append(withToken.contains(Long.valueOf(user.getUserNo()))
                            ? AdminPages.badge(Web.t(request, "admin.users.token.issued"), "ok")
                            : AdminPages.badge(Web.t(request, "admin.users.token.none"), "muted"))
                    .append("</td><td class=\"gc-col-num\">").append(repoCount == null ? 0 : repoCount.intValue())
                    .append("</td><td class=\"gc-col-date\">").append(Html.escape(Dates.format(user.getCreatedAt())))
                    .append("</td></tr>");
        }
        sb.append("</tbody></table>");
        String content = Template.load(LIST_TEMPLATE).render(Values.of(
                "head", AdminPages.listHead(request, Web.t(request, "admin.users.listTitle"),
                        Web.t(request, "admin.users.count", users.size()),
                        AdminPages.createButton(request, "admin.users.create.title")),
                "table", sb.toString(),
                "createDialog", createDialog,
                "itemDialog", itemDialog), Web.lang(request));
        AdminPages.render(layout, request, response, PATH, Web.t(request, TITLE), "", content);
    }

    /**
     * 사용자 생성 팝업 HTML 을 만든다.
     *
     * @param request  요청
     * @param error    팝업에 보여줄 오류 문구. 없으면 null.
     * @param userId   다시 채울 ID
     * @param nickname 다시 채울 닉네임
     * @param email    다시 채울 이메일
     * @param autoOpen 화면을 열자마자 팝업을 열지 여부 (입력 오류로 다시 그릴 때 true)
     * @return 팝업 HTML
     */
    private static String createDialog(HttpRequest request, String error, String userId, String nickname, String email,
            boolean autoOpen) {
        String body = Template.load(CREATE_TEMPLATE).render(Values.of(
                "formAlert", Layout.alert(true, error),
                "csrf", Web.csrfToken(request),
                "userId", userId,
                "nickname", nickname,
                "email", email), Web.lang(request));
        return AdminPages.dialog(request, AdminPages.CREATE_DIALOG_ID, AdminPages.t(request, "admin.users.create.title"),
                PATH, autoOpen, body);
    }

    /**
     * 사용자 목록과 그 사용자의 관리 팝업(자동으로 열림)을 보낸다. 세션의 안내 문구는 팝업 안에 보여준다.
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
            nicknameField = "<div class=\"gc-field\"><span class=\"gc-label\">" + AdminPages.t(request, "admin.users.field.nickname")
                    + "</span><span class=\"gc-readonly\">" + Html.escape(target.getNickname())
                    + "</span><span class=\"gc-help\">" + AdminPages.t(request, "admin.users.help.nicknameMaster") + "</span></div>";
        } else {
            nicknameField = "<label class=\"gc-field\"><span class=\"gc-label\">" + AdminPages.t(request, "admin.users.field.nickname")
                    + "</span><input type=\"text\" name=\"nickname\" value=\"" + Html.escape(nickname)
                    + "\" required minlength=\"2\" maxlength=\"40\" autocomplete=\"off\">"
                    + "<span class=\"gc-help\">" + AdminPages.t(request, "admin.users.help.nickname") + "</span></label>";
        }

        StringBuilder tokenSection = new StringBuilder(512);
        if (token == null) {
            tokenSection.append("<p>").append(AdminPages.t(request, "admin.users.token.noneHelp")).append("</p>");
        } else {
            tokenSection.append("<p>")
                    .append(AdminPages.t(request, "admin.users.token.issuedHelp", Dates.format(token.getIssuedAt())))
                    .append("</p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/token/revoke\" class=\"gc-inline-form\"")
                    .append(" data-confirm=\"").append(AdminPages.t(request, "admin.users.token.revokeConfirm")).append("\">")
                    .append(csrf).append("<button type=\"submit\" class=\"gc-button gc-button-danger\">")
                    .append(AdminPages.t(request, "admin.users.token.revoke")).append("</button></form>");
        }

        StringBuilder lockSection = new StringBuilder(512);
        if (target.isMaster()) {
            lockSection.append("<p class=\"gc-muted\">").append(AdminPages.t(request, MASTER_NO_LOCK)).append("</p>");
        } else if (target.isLocked()) {
            lockSection.append("<p>").append(AdminPages.t(request, "admin.users.lock.lockedHelp")).append("</p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/unlock\" class=\"gc-inline-form\">")
                    .append(csrf).append("<button type=\"submit\" class=\"gc-button\">")
                    .append(AdminPages.t(request, "admin.users.lock.unlock")).append("</button></form>");
        } else {
            lockSection.append("<p>").append(AdminPages.t(request, "admin.users.lock.help")).append("</p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/lock\" class=\"gc-inline-form\"")
                    .append(" data-confirm=\"").append(AdminPages.t(request, "admin.users.lock.confirm")).append("\">")
                    .append(csrf).append("<button type=\"submit\" class=\"gc-button gc-button-danger\">")
                    .append(AdminPages.t(request, "admin.users.lock.submit")).append("</button></form>");
        }

        StringBuilder repoSection = new StringBuilder(512);
        if (repos.isEmpty()) {
            repoSection.append("<p class=\"gc-muted\">").append(AdminPages.t(request, "admin.users.repos.empty")).append("</p>");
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
            deleteSection.append("<p class=\"gc-muted\">").append(AdminPages.t(request, MASTER_NO_DELETE)).append("</p>");
        } else if (!repos.isEmpty()) {
            deleteSection.append("<p>").append(Html.escape(ownedRepoMessage(request, repos.size()))).append("</p>");
        } else {
            deleteSection.append("<p>").append(AdminPages.t(request, "admin.users.delete.help"))
                    .append(" <strong>").append(AdminPages.t(request, "admin.irreversible")).append("</strong></p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/delete\" class=\"gc-inline-form\" data-confirm=\"")
                    .append(AdminPages.t(request, "admin.users.delete.confirm", target.getUserId()))
                    .append("\">").append(csrf)
                    .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">")
                    .append(AdminPages.t(request, "admin.users.delete.submit")).append("</button></form>");
        }

        String body = Template.load(DETAIL_TEMPLATE).render(Values.of(
                "createdAt", Dates.format(target.getCreatedAt()),
                "updatedAt", Dates.format(target.getUpdatedAt()),
                "flash", Layout.takeFlash(request),
                "profileAlert", Layout.alert(true, profileError),
                "passwordSection", passwordSection(request, target, base, csrf, passwordError),
                "base", base,
                "csrf", Web.csrfToken(request),
                "nicknameField", nicknameField,
                "email", email == null ? "" : email,
                "emailRequired", target.isMaster() ? "" : " required",
                "emailHelp", Web.t(request, target.isMaster() ? "admin.users.help.emailMaster" : "admin.users.help.email"),
                "tokenSection", tokenSection.toString(),
                "lockSection", lockSection.toString(),
                "repoSection", repoSection.toString(),
                "deleteSection", deleteSection.toString()), Web.lang(request));
        String itemDialog = AdminPages.dialog(request, AdminPages.ITEM_DIALOG_ID,
                Html.escape(target.getUserId()) + " " + statusBadges(request, target), PATH, true, body);
        renderList(request, response, createDialog(request, null, "", "", "", false), itemDialog);
    }

    /**
     * 비밀번호 변경 영역 HTML 을 만든다. 관리자 본인이면 정보수정 화면으로 가는 안내를, 아니면 새 비밀번호 폼을 보여준다.
     * 폼에는 Git 토큰도 함께 무효화하는 선택 칸이 있고 처음에는 선택되어 있다.
     *
     * @param request       요청
     * @param target        관리할 사용자
     * @param base          사용자 관리 화면 주소
     * @param csrf          CSRF 숨은 입력칸 HTML
     * @param passwordError 보여줄 오류 문구. 없으면 null.
     * @return 비밀번호 변경 영역 HTML
     */
    private static String passwordSection(HttpRequest request, User target, String base, String csrf, String passwordError) {
        User admin = Web.user(request);
        if (admin != null && admin.getUserNo() == target.getUserNo()) {
            return "<p>" + AdminPages.t(request, "admin.users.password.selfHelp") + " <a href=\"/me#password\">"
                    + AdminPages.t(request, "admin.users.password.selfLink") + "</a></p>";
        }
        return "<p class=\"gc-muted\">" + AdminPages.t(request, "admin.users.password.help") + "</p>"
                + Layout.alert(true, passwordError)
                + "<form method=\"post\" action=\"" + base + "/password\" class=\"gc-form\">" + csrf
                + "<label class=\"gc-field\"><span class=\"gc-label\">" + AdminPages.t(request, "admin.users.field.newPassword")
                + "</span><input type=\"password\" name=\"newPassword\" required minlength=\"8\" maxlength=\"128\""
                + " autocomplete=\"new-password\"><span class=\"gc-help\">" + AdminPages.t(request, "admin.users.help.newPassword")
                + "</span></label><label class=\"gc-field\"><span class=\"gc-label\">"
                + AdminPages.t(request, "admin.users.field.newPasswordConfirm")
                + "</span><input type=\"password\" name=\"newPasswordConfirm\" required minlength=\"8\" maxlength=\"128\""
                + " autocomplete=\"new-password\"></label><label class=\"gc-check\"><input type=\"checkbox\" name=\"revokeToken\""
                + " value=\"1\" checked> " + AdminPages.t(request, "admin.users.password.revokeToken") + "</label>"
                + "<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">"
                + AdminPages.t(request, "admin.users.password.submit") + "</button></div></form>";
    }

    /**
     * 사용자 상태(마스터, 잠김, 정상)를 꼬리표 HTML 로 만든다.
     *
     * @param request 요청 (꼬리표 문구 언어)
     * @param user    사용자
     * @return 꼬리표 HTML
     */
    private static String statusBadges(HttpRequest request, User user) {
        if (user.isMaster()) {
            return AdminPages.badge(Web.t(request, "admin.users.status.master"), "ok");
        }
        return user.isLocked() ? AdminPages.badge(Web.t(request, "admin.users.status.locked"), "danger")
                : AdminPages.badge(Web.t(request, "admin.users.status.active"), "muted");
    }
}
