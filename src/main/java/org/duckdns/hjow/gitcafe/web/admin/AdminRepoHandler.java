package org.duckdns.hjow.gitcafe.web.admin;

import java.util.List;
import java.util.Map;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.PermType;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.RepoPermDao;
import org.duckdns.hjow.gitcafe.db.RepoPermission;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.http.UrlCodec;
import org.duckdns.hjow.gitcafe.repo.RepoException;
import org.duckdns.hjow.gitcafe.repo.RepoPermissions;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.repo.RepoPermissionView;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 관리 &gt; 저장소 관리 화면을 처리하는 핸들러. 이 서버의 모든 저장소를 보고, 삭제, 소유자 변경, 사용자 권한 관리를 한다.
 * 마스터 관리자만 쓸 수 있다.
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /admin/repos : 전체 저장소 목록 ({@link #list}). 생성 버튼은 저장소 생성 화면(/repo/new)으로 가는 링크이다.
 *       (PROGRESS.md 1.9 절의 사용자 결정. 만든 저장소의 소유자는 마스터가 된다)</li>
 *   <li>GET /admin/repos/{id} : 목록과 저장소 하나의 관리 팝업 ({@link #detail}). 목록에서 저장소를 누르면 이 팝업이 열린다.</li>
 *   <li>POST /admin/repos/{id}/owner : 소유자 변경 ({@link #changeOwner})</li>
 *   <li>POST /admin/repos/{id}/users/add, /update, /remove : 사용자 권한 추가, 변경, 철회 ({@link #addUser},
 *       {@link #updateUser}, {@link #removeUser})</li>
 *   <li>POST /admin/repos/{id}/delete : 저장소 삭제 ({@link #delete}). 확인 창을 거친다.</li>
 * </ul>
 *
 * <p>권한 규칙은 저장소 설정 화면과 같다. ({@link RepoPermissions}) 삭제는 {@link org.duckdns.hjow.gitcafe.repo.RepoService#delete}
 * 를 써서 Git 전송 중인 저장소를 옮기지 않는다. 모든 변경은 ADMIN 로그에 남긴다.</p>
 *
 * <p>팝업 (PROGRESS.md 2.17 절): 관리 팝업 안의 작업이 끝나면 저장소 주소로 보내 팝업을 다시 열고 안내 문구를 팝업 안에 보여준다.
 * 삭제가 끝나면 목록으로 보낸다. 입력 오류는 응답으로 바로 그린 팝업 안에 보여준다.</p>
 */
public final class AdminRepoHandler {

    /** 저장소 목록 화면 주소. */
    static final String PATH = "/admin/repos";

    /** 화면 제목의 문구 키. */
    private static final String TITLE = "admin.repos.title";

    /** 저장소를 찾을 수 없을 때의 안내 문구 키. */
    private static final String NOT_FOUND = "admin.repos.notFound";

    /** 권한 목록에 없는 사용자일 때의 안내 문구 키. */
    private static final String NOT_IN_LIST = "admin.repos.flash.notInList";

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
    public AdminRepoHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 저장소 관리 화면 주소를 만든다.
     *
     * @param repo 저장소
     * @return /admin/repos/{고유ID}
     */
    static String repoUrl(RepoInfo repo) {
        return PATH + "/" + UrlCodec.encode(repo.getRepoId());
    }

    /**
     * 전체 저장소 목록을 보낸다. (GET /admin/repos)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void list(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        renderList(request, response, "");
    }

    /**
     * 저장소 목록 화면을 보낸다. (있으면) 관리 팝업을 함께 넣는다.
     *
     * @param request    요청
     * @param response   응답
     * @param itemDialog 관리 팝업 HTML. 없으면 빈 문자열.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderList(HttpRequest request, HttpResponse response, String itemDialog) throws Exception {
        Database db = context.getDatabase();
        List<RepoInfo> repos = db.execute(RepoDao::listAll);
        Map<Long, Integer> permCounts = db.execute(RepoPermDao::countByRepo);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<section class=\"gc-card\">").append(AdminPages.listHead(request, Web.t(request, "admin.repos.listTitle"),
                Web.t(request, "admin.repos.count", repos.size()),
                "<a class=\"gc-button gc-button-small\" href=\"/repo/new\">" + AdminPages.t(request, "admin.repos.create")
                        + "</a>"));
        if (repos.isEmpty()) {
            sb.append("<p class=\"gc-muted\">").append(AdminPages.t(request, "admin.repos.empty")).append("</p>");
        } else {
            sb.append("<table class=\"gc-table\"><thead><tr><th>").append(AdminPages.t(request, "admin.repos.col.repoId"))
                    .append("</th><th>").append(AdminPages.t(request, "admin.repos.col.name"))
                    .append("</th><th>").append(AdminPages.t(request, "admin.repos.col.owner"))
                    .append("</th><th class=\"gc-col-num\">").append(AdminPages.t(request, "admin.repos.col.users"))
                    .append("</th><th class=\"gc-col-date\">").append(AdminPages.t(request, "admin.repos.col.created"))
                    .append("</th></tr></thead><tbody>");
            for (RepoInfo repo : repos) {
                Integer count = permCounts.get(Long.valueOf(repo.getRepoNo()));
                sb.append(AdminPages.rowStart()).append("<td>")
                        .append(AdminPages.itemLink(repoUrl(repo), Html.escape(repo.getRepoId())))
                        .append("</td><td>").append(Html.escape(repo.getName())).append("</td><td>")
                        .append(Html.escape(repo.getOwnerNickname())).append("</td><td class=\"gc-col-num\">")
                        .append(count == null ? 0 : count.intValue()).append("</td><td class=\"gc-col-date\">")
                        .append(Html.escape(Dates.format(repo.getCreatedAt()))).append("</td></tr>");
            }
            sb.append("</tbody></table>");
        }
        sb.append("</section>").append(itemDialog);
        AdminPages.render(layout, request, response, PATH, Web.t(request, TITLE), "", sb.toString());
    }

    /**
     * 저장소 목록과 그 저장소의 관리 팝업을 보낸다. 팝업은 화면을 열자마자 열린다. (GET /admin/repos/{id})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void detail(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        renderDetail(request, response, loadRepo(request), null, "", "");
    }

    /**
     * 저장소의 소유자를 바꾼다. (POST /admin/repos/{id}/owner)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void changeOwner(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final RepoInfo repo = loadRepo(request);
        final String ownerId = Validators.trim(Web.form(request, "ownerId"));
        String error = Web.t(request, context.getDatabase().inTransaction(conn -> RepoPermissions.changeOwner(conn, repo, ownerId)));
        if (error != null) {
            renderDetail(request, response, repo, error, ownerId, "");
            return;
        }
        AdminPages.log(context, request, "저장소 소유자 변경: " + repo.getRepoId() + " (" + repo.getOwnerNickname()
                + " → " + ownerId + ")");
        Web.flash(request, false, Web.t(request, "admin.repos.flash.ownerChanged", ownerId));
        response.redirect(repoUrl(repo));
    }

    /**
     * 사용자에게 저장소 권한을 준다. (POST /admin/repos/{id}/users/add)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void addUser(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final RepoInfo repo = loadRepo(request);
        final String userId = Validators.trim(Web.form(request, "userId"));
        final PermType type = PermType.parse(Web.form(request, "permType"));
        String error;
        if (userId.isEmpty()) {
            error = Web.t(request, "admin.repos.error.userIdRequired");
        } else if (type == null) {
            error = Web.t(request, "admin.repos.error.permTypeRequired");
        } else {
            error = Web.t(request, context.getDatabase().execute(conn -> RepoPermissions.grant(conn, repo, userId, type)));
        }
        if (error != null) {
            renderDetail(request, response, repo, error, "", userId);
            return;
        }
        AdminPages.log(context, request, "저장소 권한 추가: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
        Web.flash(request, false, Web.t(request, "admin.repos.flash.granted", userId, Web.label(request, type)));
        response.redirect(repoUrl(repo));
    }

    /**
     * 권한 종류를 바꾼다. (POST /admin/repos/{id}/users/update)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void updateUser(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final RepoInfo repo = loadRepo(request);
        final long userNo = userNoParam(request);
        final PermType type = PermType.parse(Web.form(request, "permType"));
        if (type == null) {
            throw HttpException.localized(HttpStatus.BAD_REQUEST, "admin.repos.error.badPermType");
        }
        boolean updated = context.getDatabase()
                .execute(conn -> Boolean.valueOf(RepoPermDao.update(conn, repo.getRepoNo(), userNo, type))).booleanValue();
        String userId = userIdOf(userNo);
        if (updated) {
            AdminPages.log(context, request, "저장소 권한 변경: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
            Web.flash(request, false, Web.t(request, "admin.repos.flash.permChanged", userId, Web.label(request, type)));
        } else {
            Web.flash(request, true, Web.t(request, NOT_IN_LIST));
        }
        response.redirect(repoUrl(repo));
    }

    /**
     * 권한을 철회한다. (POST /admin/repos/{id}/users/remove)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void removeUser(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final RepoInfo repo = loadRepo(request);
        final long userNo = userNoParam(request);
        String userId = userIdOf(userNo);
        boolean removed = context.getDatabase()
                .execute(conn -> Boolean.valueOf(RepoPermDao.delete(conn, repo.getRepoNo(), userNo))).booleanValue();
        if (removed) {
            AdminPages.log(context, request, "저장소 권한 철회: " + repo.getRepoId() + " / " + userId);
            Web.flash(request, false, Web.t(request, "admin.repos.flash.revoked", userId));
        } else {
            Web.flash(request, true, Web.t(request, NOT_IN_LIST));
        }
        response.redirect(repoUrl(repo));
    }

    /**
     * 저장소를 지우고 저장소 목록으로 보낸다. (POST /admin/repos/{id}/delete)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void delete(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        RepoInfo repo = loadRepo(request);
        try {
            context.getRepoService().delete(repo);
        } catch (RepoException e) {
            Web.flash(request, true, Web.t(request, e.getMsg()));
            response.redirect(repoUrl(repo));
            return;
        }
        AdminPages.log(context, request, "저장소 삭제: " + repo.getRepoId() + " (소유자: " + repo.getOwnerNickname() + ")");
        Web.flash(request, false, Web.t(request, "admin.repos.flash.deleted", repo.getName(), repo.getRepoId()));
        response.redirect(PATH);
    }

    /**
     * 주소의 {id} 로 저장소를 찾는다.
     *
     * @param request 요청
     * @return 저장소
     * @throws Exception 고유ID 형식이 틀렸거나 저장소가 없으면 404
     */
    private RepoInfo loadRepo(HttpRequest request) throws Exception {
        final String repoId = request.getPathVariable("id");
        if (!Validators.isValidRepoId(repoId)) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        RepoInfo repo = context.getDatabase().execute(conn -> RepoDao.findByRepoId(conn, repoId));
        if (repo == null) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        return repo;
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
            throw HttpException.localized(HttpStatus.BAD_REQUEST, "admin.repos.error.badUserNo");
        }
    }

    /**
     * 사용자 일련번호로 로그인 ID 를 찾는다. 안내 문구와 로그에 쓴다.
     *
     * @param userNo 사용자 일련번호
     * @return 로그인 ID. 없는 사용자이면 "#번호".
     * @throws Exception 조회에 실패한 경우
     */
    private String userIdOf(final long userNo) throws Exception {
        User user = context.getDatabase().execute(conn -> UserDao.findByNo(conn, userNo));
        return user == null ? "#" + userNo : user.getUserId();
    }

    /**
     * 저장소 목록과 그 저장소의 관리 팝업(자동으로 열림)을 보낸다. 세션의 안내 문구와 오류 문구는 팝업 안에 보여준다.
     *
     * @param request    요청
     * @param response   응답
     * @param repo       저장소
     * @param error      보여줄 오류 문구. 없으면 null.
     * @param ownerInput 소유자 변경 칸에 다시 채울 ID
     * @param addUserId  사용자 추가 칸에 다시 채울 ID
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderDetail(HttpRequest request, HttpResponse response, final RepoInfo repo, String error,
            String ownerInput, String addUserId) throws Exception {
        Database db = context.getDatabase();
        User owner = db.execute(conn -> UserDao.findByNo(conn, repo.getOwnerNo()));
        List<RepoPermission> perms = db.execute(conn -> RepoPermDao.listForRepo(conn, repo.getRepoNo()));
        String base = repoUrl(repo);
        String csrf = Layout.csrfInput(request);
        StringBuilder sb = new StringBuilder(4096);
        sb.append(Layout.takeFlash(request)).append(Layout.alert(true, error))
                .append("<section class=\"gc-card\">")
                .append("<table class=\"gc-table gc-info-table\"><tbody>")
                .append("<tr><th>").append(AdminPages.t(request, "admin.repos.col.repoId")).append("</th><td>")
                .append(Html.escape(repo.getRepoId())).append("</td></tr>")
                .append("<tr><th>").append(AdminPages.t(request, "admin.repos.col.owner")).append("</th><td>")
                .append(Html.escape(repo.getOwnerNickname()));
        if (owner != null) {
            sb.append(" <span class=\"gc-muted\">(<a href=\"").append(AdminUserHandler.userUrl(owner.getUserNo())).append("\">")
                    .append(Html.escape(owner.getUserId())).append("</a>)</span>");
        }
        String ownerPlaceholder = AdminPages.t(request, "admin.repos.owner.placeholder");
        sb.append("</td></tr><tr><th>").append(AdminPages.t(request, "admin.repos.col.created")).append("</th><td>")
                .append(Html.escape(Dates.format(repo.getCreatedAt())))
                .append("</td></tr><tr><th>").append(AdminPages.t(request, "admin.repos.col.description"))
                .append("</th><td class=\"gc-repo-desc\">").append(Html.escape(repo.getDescription()))
                .append("</td></tr></tbody></table><p><a class=\"gc-button gc-button-small gc-button-secondary\" href=\"/repo/")
                .append(UrlCodec.encode(repo.getRepoId())).append("\">").append(AdminPages.t(request, "admin.repos.viewPage"))
                .append("</a></p></section>");

        sb.append("<section class=\"gc-card\"><h2>").append(AdminPages.t(request, "admin.repos.owner.title"))
                .append("</h2><p class=\"gc-muted\">").append(AdminPages.t(request, "admin.repos.owner.help")).append("</p>")
                .append("<form method=\"post\" action=\"").append(base).append("/owner\" class=\"gc-row-form\"")
                .append(" data-confirm=\"").append(AdminPages.t(request, "admin.repos.owner.confirm")).append("\">").append(csrf)
                .append("<input type=\"text\" name=\"ownerId\" value=\"").append(Html.escape(ownerInput))
                .append("\" placeholder=\"").append(ownerPlaceholder).append("\" aria-label=\"").append(ownerPlaceholder)
                .append("\" required maxlength=\"40\">")
                .append("<button type=\"submit\" class=\"gc-button gc-button-small\">")
                .append(AdminPages.t(request, "admin.repos.owner.submit")).append("</button></form></section>");

        sb.append(RepoPermissionView.section(request, Web.t(request, "admin.repos.users.title"), base + "/users", perms,
                addUserId));

        sb.append("<section class=\"gc-card gc-danger-zone\"><h2>")
                .append(AdminPages.t(request, "admin.repos.delete.title")).append("</h2>")
                .append("<p>").append(AdminPages.t(request, "admin.repos.delete.help"))
                .append(" <strong>").append(AdminPages.t(request, "admin.irreversible")).append("</strong></p>")
                .append("<form method=\"post\" action=\"").append(base).append("/delete\" class=\"gc-inline-form\" data-confirm=\"")
                .append(AdminPages.t(request, "admin.repos.delete.confirm", repo.getName(), repo.getRepoId()))
                .append("\">").append(csrf)
                .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">")
                .append(AdminPages.t(request, "admin.repos.delete.submit")).append("</button></form></section>");
        renderList(request, response, AdminPages.dialog(request, AdminPages.ITEM_DIALOG_ID, Html.escape(repo.getName()),
                PATH, true, sb.toString()));
    }
}
