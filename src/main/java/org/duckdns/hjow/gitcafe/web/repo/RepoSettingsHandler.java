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
            error = "추가할 사용자의 ID 를 입력해 주세요.";
        } else if (type == null) {
            error = "권한 종류를 골라 주세요.";
        } else {
            error = db.execute(conn -> {
                User target = UserDao.findByUserId(conn, userId);
                if (target == null) {
                    return "ID 가 " + userId + " 인 사용자가 없습니다.";
                }
                if (target.getUserNo() == repo.getOwnerNo()) {
                    return "소유자는 이미 모든 권한이 있습니다.";
                }
                if (target.isMaster()) {
                    return "마스터 관리자는 이미 모든 저장소에 접근할 수 있습니다.";
                }
                if (RepoPermDao.find(conn, repo.getRepoNo(), target.getUserNo()) != null) {
                    return "이미 목록에 있는 사용자입니다. 목록에서 권한 종류를 바꿔 주세요.";
                }
                try {
                    RepoPermDao.insert(conn, repo.getRepoNo(), target.getUserNo(), type);
                } catch (SQLException e) {
                    if (Database.isUniqueViolation(e)) {
                        return "이미 목록에 있는 사용자입니다. 목록에서 권한 종류를 바꿔 주세요.";
                    }
                    throw e;
                }
                return null;
            });
        }
        if (error != null) {
            renderUsers(request, response, repo, error, userId);
            return;
        }
        log(request, "저장소 권한 추가: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
        Web.flash(request, false, userId + " 사용자에게 " + type.getLabel() + " 권한을 주었습니다.");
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
            throw new HttpException(HttpStatus.BAD_REQUEST, "권한 종류가 올바르지 않습니다.");
        }
        boolean updated = context.getDatabase()
                .execute(conn -> Boolean.valueOf(RepoPermDao.update(conn, repo.getRepoNo(), userNo, type))).booleanValue();
        String userId = userIdOf(userNo);
        if (updated) {
            log(request, "저장소 권한 변경: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
            Web.flash(request, false, userId + " 사용자의 권한을 " + type.getLabel() + "(으)로 바꿨습니다.");
        } else {
            Web.flash(request, true, "목록에 없는 사용자입니다. 화면을 새로 고쳐 주세요.");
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
            Web.flash(request, false, userId + " 사용자의 권한을 철회했습니다.");
        } else {
            Web.flash(request, true, "목록에 없는 사용자입니다. 화면을 새로 고쳐 주세요.");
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
            renderDelete(request, response, repo, e.getMessage());
            return;
        }
        log(request, "저장소 삭제: " + repo.getRepoId());
        Web.flash(request, false, "저장소 '" + repo.getName() + "' (" + repo.getRepoId() + ") 을(를) 삭제했습니다.");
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
            throw new HttpException(HttpStatus.FORBIDDEN, "저장소 설정은 저장소 소유자만 쓸 수 있습니다.");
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
            throw new HttpException(HttpStatus.BAD_REQUEST, "사용자 값이 올바르지 않습니다.");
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
        String csrf = Layout.csrfInput(request);
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<section class=\"gc-card\"><h2>사용자 관리</h2>")
                .append("<p class=\"gc-muted\">이 저장소에 접근할 수 있는 사용자입니다. 소유자와 마스터 관리자는 목록에 나오지 않습니다.</p>");
        if (perms.isEmpty()) {
            sb.append("<p>아직 권한을 받은 사용자가 없습니다.</p>");
        } else {
            sb.append("<table class=\"gc-table\"><thead><tr><th>ID</th><th>닉네임</th><th>권한</th><th></th></tr></thead><tbody>");
            for (RepoPermission perm : perms) {
                String userNo = String.valueOf(perm.getUserNo());
                sb.append("<tr><td>").append(Html.escape(perm.getUserId())).append("</td><td>")
                        .append(Html.escape(perm.getNickname())).append("</td><td>")
                        .append("<form method=\"post\" action=\"").append(RepoPages.settingsUrl(repo, "users/update"))
                        .append("\" class=\"gc-row-form\">").append(csrf)
                        .append("<input type=\"hidden\" name=\"userNo\" value=\"").append(userNo).append("\">")
                        .append(permSelect(perm.getType()))
                        .append("<button type=\"submit\" class=\"gc-button gc-button-small gc-button-secondary\">변경</button></form></td><td>")
                        .append("<form method=\"post\" action=\"").append(RepoPages.settingsUrl(repo, "users/remove"))
                        .append("\" class=\"gc-row-form\" data-confirm=\"")
                        .append(Html.escape(perm.getUserId() + " 사용자의 권한을 철회할까요?")).append("\">").append(csrf)
                        .append("<input type=\"hidden\" name=\"userNo\" value=\"").append(userNo).append("\">")
                        .append("<button type=\"submit\" class=\"gc-button gc-button-small gc-button-danger\">삭제</button></form></td></tr>");
            }
            sb.append("</tbody></table>");
        }
        sb.append("<h3 class=\"gc-subtitle\">사용자 추가</h3><form method=\"post\" action=\"")
                .append(RepoPages.settingsUrl(repo, "users/add")).append("\" class=\"gc-row-form gc-add-form\">").append(csrf)
                .append("<input type=\"text\" name=\"userId\" value=\"").append(Html.escape(userId))
                .append("\" placeholder=\"사용자 ID\" aria-label=\"추가할 사용자 ID\" required maxlength=\"40\">")
                .append(permSelect(PermType.READ))
                .append("<button type=\"submit\" class=\"gc-button gc-button-small\">추가</button></form></section>");
        renderFrame(request, response, repo, USERS, Layout.alert(true, error), sb.toString());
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
        String body = "<section class=\"gc-card gc-danger-zone\"><h2>저장소 삭제</h2>"
                + "<p>저장소 <strong>" + Html.escape(repo.getName()) + "</strong> (" + Html.escape(repo.getRepoId())
                + ") 와 그 안의 모든 커밋, 파일, 접근 권한이 지워집니다. <strong>되돌릴 수 없습니다.</strong></p>"
                + "<p>정말 이 저장소를 삭제할까요?</p><div class=\"gc-actions\">"
                + "<form method=\"post\" action=\"" + RepoPages.settingsUrl(repo, DELETE) + "\" class=\"gc-inline-form\">"
                + Layout.csrfInput(request)
                + "<button type=\"submit\" class=\"gc-button gc-button-danger\">삭제</button></form>"
                + "<a class=\"gc-button gc-button-secondary\" href=\"" + RepoPages.repoUrl(repo) + "\">취소</a></div></section>";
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
                "body", bodyHtml));
        response.sendHtml(layout.page(request, repo.getDisplayName() + " 설정", content));
    }

    /**
     * 권한 종류 선택 상자 HTML 을 만든다.
     *
     * @param selected 처음에 선택해 둘 권한
     * @return 선택 상자 HTML
     */
    private static String permSelect(PermType selected) {
        StringBuilder sb = new StringBuilder(160);
        sb.append("<select name=\"permType\" aria-label=\"권한 종류\">");
        for (PermType type : PermType.values()) {
            sb.append("<option value=\"").append(type.name()).append('"').append(type == selected ? " selected" : "")
                    .append('>').append(type.getLabel()).append("</option>");
        }
        sb.append("</select>");
        return sb.toString();
    }
}
