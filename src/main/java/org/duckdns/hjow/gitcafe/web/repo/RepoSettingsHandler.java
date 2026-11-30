package org.duckdns.hjow.gitcafe.web.repo;

import java.sql.SQLException;
import java.util.List;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.PermType;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.RepoPermDao;
import org.duckdns.hjow.gitcafe.db.RepoPermission;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.repo.RepoException;
import org.duckdns.hjow.gitcafe.repo.RepoPermissions;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 저장소 설정 화면을 처리하는 핸들러. 저장소 소유자만 쓸 수 있다. (마스터 관리자도 소유자가 아니면 403. 관리 메뉴에서 관리한다)
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /repo/{id}/settings : 사용자 관리 화면으로 보낸다. ({@link #index})</li>
 *   <li>GET /repo/{id}/settings/users : 권한을 받은 사용자 목록 (소유자, 마스터 제외)과 추가 칸 ({@link #users})</li>
 *   <li>POST /repo/{id}/settings/users/add : 사용자 ID 와 권한 종류로 추가 ({@link #addUser})</li>
 *   <li>POST /repo/{id}/settings/users/update : 권한 종류 변경 ({@link #updateUser})</li>
 *   <li>POST /repo/{id}/settings/users/remove : 권한 철회 ({@link #removeUser})</li>
 *   <li>GET /repo/{id}/settings/delete : 삭제 확인 화면 ({@link #confirmDelete})</li>
 *   <li>POST /repo/{id}/settings/delete : 삭제 후 로그인 직후 화면으로 이동 ({@link #delete})</li>
 * </ul>
 */
public final class RepoSettingsHandler {

    /** 설정 화면 틀 템플릿. */
    private static final String TEMPLATE = "repo-settings.html";

    /** 사용자 관리 화면 이름 (주소의 마지막 조각). */
    private static final String USERS = "users";

    /** 저장소 삭제 화면 이름 (주소의 마지막 조각). */
    private static final String DELETE = "delete";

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
    public RepoSettingsHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 설정의 첫 화면(사용자 관리)으로 보낸다. (GET /repo/{id}/settings)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void index(HttpRequest request, HttpResponse response) throws Exception {
        RepoInfo repo = loadOwned(request);
        response.redirect(RepoPages.settingsUrl(repo, USERS));
    }

    /**
     * 사용자 관리 화면을 보낸다. (GET /repo/{id}/settings/users)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void users(HttpRequest request, HttpResponse response) throws Exception {
        RepoInfo repo = loadOwned(request);
        renderUsers(request, response, repo, null, "");
    }

    /**
     * 사용자에게 권한을 준다. (POST /repo/{id}/settings/users/add)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void addUser(HttpRequest request, HttpResponse response) throws Exception {
        final RepoInfo repo = loadOwned(request);
        final String userId = Validators.trim(Web.form(request, "userId"));
        final PermType type = PermType.parse(Web.form(request, "permType"));
        Database db = context.getDatabase();
        String error;
        if (userId.isEmpty()) {
            error = Web.t(request, "repo.users.idRequired");
        } else if (type == null) {
            error = Web.t(request, "repo.users.typeRequired");
        } else {
            error = Web.t(request, db.execute(conn -> RepoPermissions.grant(conn, repo, userId, type)));
        }
        if (error != null) {
            renderUsers(request, response, repo, error, userId);
            return;
        }
        log(request, "저장소 권한 추가: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
        Web.flash(request, false, Web.t(request, "repo.users.granted", userId, Web.label(request, type)));
        response.redirect(RepoPages.settingsUrl(repo, USERS));
    }

    /**
     * 권한 종류를 바꾼다. (POST /repo/{id}/settings/users/update)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void updateUser(HttpRequest request, HttpResponse response) throws Exception {
        final RepoInfo repo = loadOwned(request);
        final long userNo = userNoParam(request);
        final PermType type = PermType.parse(Web.form(request, "permType"));
        if (type == null) {
            throw HttpException.localized(HttpStatus.BAD_REQUEST, "repo.users.badType");
        }
        boolean updated = context.getDatabase()
                .execute(conn -> Boolean.valueOf(RepoPermDao.update(conn, repo.getRepoNo(), userNo, type))).booleanValue();
        String userId = userIdOf(userNo);
        if (updated) {
            log(request, "저장소 권한 변경: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
            Web.flash(request, false, Web.t(request, "repo.users.changed", userId, Web.label(request, type)));
        } else {
            Web.flash(request, true, Web.t(request, "repo.users.notListed"));
        }
        response.redirect(RepoPages.settingsUrl(repo, USERS));
    }

    /**
     * 권한을 철회한다. (POST /repo/{id}/settings/users/remove)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void removeUser(HttpRequest request, HttpResponse response) throws Exception {
        final RepoInfo repo = loadOwned(request);
        final long userNo = userNoParam(request);
        String userId = userIdOf(userNo);
        boolean removed = context.getDatabase()
                .execute(conn -> Boolean.valueOf(RepoPermDao.delete(conn, repo.getRepoNo(), userNo))).booleanValue();
        if (removed) {
            log(request, "저장소 권한 철회: " + repo.getRepoId() + " / " + userId);
            Web.flash(request, false, Web.t(request, "repo.users.revoked", userId));
        } else {
            Web.flash(request, true, Web.t(request, "repo.users.notListed"));
        }
        response.redirect(RepoPages.settingsUrl(repo, USERS));
    }

    /**
     * 저장소 삭제 확인 화면을 보낸다. (GET /repo/{id}/settings/delete)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void confirmDelete(HttpRequest request, HttpResponse response) throws Exception {
        RepoInfo repo = loadOwned(request);
        renderDelete(request, response, repo, null);
    }

    /**
     * 저장소를 지우고 로그인 직후 화면으로 보낸다. (POST /repo/{id}/settings/delete)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void delete(HttpRequest request, HttpResponse response) throws Exception {
        RepoInfo repo = loadOwned(request);
        try {
            context.getRepoService().delete(repo);
        } catch (RepoException e) {
            renderDelete(request, response, repo, Web.t(request, e.getMsg()));
            return;
        }
        log(request, "저장소 삭제: " + repo.getRepoId());
        Web.flash(request, false, Web.t(request, "repo.flash.deleted", repo.getName(), repo.getRepoId()));
        response.redirect("/");
    }

    /**
     * 주소의 저장소를 찾고, 로그인 사용자가 소유자인지 확인한다.
     *
     * @param request 요청
     * @return 저장소
     * @throws Exception 저장소가 없으면 404, 소유자가 아니면 403
     */
    private RepoInfo loadOwned(HttpRequest request) throws Exception {
        RepoPages.Loaded loaded = RepoPages.load(context, request);
        if (!loaded.getRole().isOwner()) {
            throw HttpException.localized(HttpStatus.FORBIDDEN, "repo.settings.ownerOnly");
        }
        return loaded.getRepo();
    }

    /**
     * 폼의 사용자 일련번호(userNo)를 읽는다.
     *
     * @param request 요청
     * @return 사용자 일련번호
     * @throws Exception 값이 없거나 숫자가 아니면 400
     */
    private static long userNoParam(HttpRequest request) throws Exception {
        try {
            return Long.parseLong(Web.form(request, "userNo"));
        } catch (NumberFormatException e) {
            throw HttpException.localized(HttpStatus.BAD_REQUEST, "repo.users.badUser");
        }
    }

    /**
     * 사용자 일련번호로 로그인 ID 를 찾는다. 안내 문구와 로그에 쓴다.
     *
     * @param userNo 사용자 일련번호
     * @return 로그인 ID. 없는 사용자이면 "#번호".
     * @throws SQLException 조회에 실패한 경우
     */
    private String userIdOf(final long userNo) throws SQLException {
        User user = context.getDatabase().execute(conn -> UserDao.findByNo(conn, userNo));
        return user == null ? "#" + userNo : user.getUserId();
    }

    /**
     * 저장소 관리 작업을 ADMIN 로그로 남긴다.
     *
     * @param request 요청
     * @param message 로그 문구
     */
    private void log(HttpRequest request, String message) {
        context.getDbLogger().info(LogType.ADMIN, Web.requireUser(request).getUserId(), request.getRemoteAddress(), message);
    }

    /**
     * 사용자 관리 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param repo     저장소
     * @param error    보여줄 오류 문구. 없으면 null.
     * @param userId   추가 칸에 다시 채울 ID
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderUsers(HttpRequest request, HttpResponse response, final RepoInfo repo, String error,
            String userId) throws Exception {
        List<RepoPermission> perms = context.getDatabase().execute(conn -> RepoPermDao.listForRepo(conn, repo.getRepoNo()));
        String body = RepoPermissionView.section(request, Web.t(request, "repo.settings.users"),
                RepoPages.settingsUrl(repo, USERS), perms, userId);
        renderFrame(request, response, repo, USERS, Layout.alert(true, error), body);
    }

    /**
     * 저장소 삭제 확인 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param repo     저장소
     * @param error    보여줄 오류 문구. 없으면 null.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderDelete(HttpRequest request, HttpResponse response, RepoInfo repo, String error)
            throws Exception {
        String warning = RepoPages.tHtml(request, "repo.delete.warning", "<strong>" + Html.escape(repo.getName()) + "</strong>",
                Html.escape(repo.getRepoId()), "<strong>" + RepoPages.t(request, "repo.delete.irreversible") + "</strong>");
        String body = "<section class=\"gc-card gc-danger-zone\"><h2>" + RepoPages.t(request, "repo.settings.delete") + "</h2>"
                + "<p>" + warning + "</p>"
                + "<p>" + RepoPages.t(request, "repo.delete.confirm") + "</p><div class=\"gc-actions\">"
                + "<form method=\"post\" action=\"" + RepoPages.settingsUrl(repo, DELETE) + "\" class=\"gc-inline-form\">"
                + Layout.csrfInput(request)
                + "<button type=\"submit\" class=\"gc-button gc-button-danger\">" + RepoPages.t(request, "repo.delete.submit")
                + "</button></form>"
                + "<a class=\"gc-button gc-button-secondary\" href=\"" + RepoPages.repoUrl(repo) + "\">"
                + RepoPages.t(request, "repo.delete.cancel") + "</a></div></section>";
        renderFrame(request, response, repo, DELETE, Layout.alert(true, error), body);
    }

    /**
     * 설정 화면 틀에 본문을 넣어 보낸다.
     *
     * @param request   요청
     * @param response  응답
     * @param repo      저장소
     * @param active    선택된 메뉴 (users 또는 delete)
     * @param alertHtml 안내 상자 HTML. 없으면 빈 문자열.
     * @param bodyHtml  본문 HTML
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderFrame(HttpRequest request, HttpResponse response, RepoInfo repo, String active,
            String alertHtml, String bodyHtml) throws Exception {
        String content = Template.load(TEMPLATE).render(Values.of(
                "name", repo.getName(),
                "repoUrl", RepoPages.repoUrl(repo),
                "usersUrl", RepoPages.settingsUrl(repo, USERS),
                "deleteUrl", RepoPages.settingsUrl(repo, DELETE),
                "usersActive", USERS.equals(active) ? "gc-active" : "",
                "deleteActive", DELETE.equals(active) ? "gc-active" : "",
                "alert", alertHtml,
                "body", bodyHtml), Web.lang(request));
        response.sendHtml(layout.page(request, Web.t(request, "repo.settings.pageTitle", repo.getDisplayName()), content));
    }
}
