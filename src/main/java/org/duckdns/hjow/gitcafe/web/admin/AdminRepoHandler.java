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
 *   <li>GET /admin/repos : 전체 저장소 목록 ({@link #list})</li>
 *   <li>GET /admin/repos/{id} : 저장소 하나의 관리 화면 ({@link #detail})</li>
 *   <li>POST /admin/repos/{id}/owner : 소유자 변경 ({@link #changeOwner})</li>
 *   <li>POST /admin/repos/{id}/users/add, /update, /remove : 사용자 권한 추가, 변경, 철회 ({@link #addUser},
 *       {@link #updateUser}, {@link #removeUser})</li>
 *   <li>POST /admin/repos/{id}/delete : 저장소 삭제 ({@link #delete}). 확인 창을 거친다.</li>
 * </ul>
 *
 * <p>권한 규칙은 저장소 설정 화면과 같다. ({@link RepoPermissions}) 삭제는 {@link org.duckdns.hjow.gitcafe.repo.RepoService#delete}
 * 를 써서 Git 전송 중인 저장소를 옮기지 않는다. 모든 변경은 ADMIN 로그에 남긴다.</p>
 */
public final class AdminRepoHandler {

    /** 저장소 목록 화면 주소. */
    static final String PATH = "/admin/repos";

    /** 화면 제목. */
    private static final String TITLE = "저장소 관리";

    /** 저장소를 찾을 수 없을 때의 안내 문구. */
    private static final String NOT_FOUND = "저장소를 찾을 수 없습니다.";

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
        Database db = context.getDatabase();
        List<RepoInfo> repos = db.execute(RepoDao::listAll);
        Map<Long, Integer> permCounts = db.execute(RepoPermDao::countByRepo);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<section class=\"gc-card\"><h2>저장소 목록 <span class=\"gc-muted gc-small\">").append(repos.size())
                .append("개</span></h2>");
        if (repos.isEmpty()) {
            sb.append("<p class=\"gc-muted\">이 서버에 만든 저장소가 없습니다.</p>");
        } else {
            sb.append("<table class=\"gc-table\"><thead><tr><th>고유ID</th><th>이름</th><th>소유자</th>")
                    .append("<th class=\"gc-col-num\">권한 사용자</th><th class=\"gc-col-date\">생성 일시</th><th></th></tr></thead><tbody>");
            for (RepoInfo repo : repos) {
                Integer count = permCounts.get(Long.valueOf(repo.getRepoNo()));
                sb.append("<tr><td><a href=\"").append(repoUrl(repo)).append("\">").append(Html.escape(repo.getRepoId()))
                        .append("</a></td><td>").append(Html.escape(repo.getName())).append("</td><td>")
                        .append(Html.escape(repo.getOwnerNickname())).append("</td><td class=\"gc-col-num\">")
                        .append(count == null ? 0 : count.intValue()).append("</td><td class=\"gc-col-date\">")
                        .append(Html.escape(Dates.format(repo.getCreatedAt()))).append("</td><td>")
                        .append("<a class=\"gc-button gc-button-small gc-button-secondary\" href=\"").append(repoUrl(repo))
                        .append("\">관리</a></td></tr>");
            }
            sb.append("</tbody></table>");
        }
        sb.append("</section>");
        AdminPages.render(layout, request, response, PATH, TITLE, "", sb.toString());
    }

    /**
     * 저장소 하나의 관리 화면을 보낸다. (GET /admin/repos/{id})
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
        Web.flash(request, false, "소유자를 " + ownerId + " 사용자로 바꿨습니다.");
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
            error = "추가할 사용자의 ID 를 입력해 주세요.";
        } else if (type == null) {
            error = "권한 종류를 골라 주세요.";
        } else {
            error = Web.t(request, context.getDatabase().execute(conn -> RepoPermissions.grant(conn, repo, userId, type)));
        }
        if (error != null) {
            renderDetail(request, response, repo, error, "", userId);
            return;
        }
        AdminPages.log(context, request, "저장소 권한 추가: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
        Web.flash(request, false, userId + " 사용자에게 " + type.getLabel() + " 권한을 주었습니다.");
        response.redirect(repoUrl(repo) + "#users");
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
            throw new HttpException(HttpStatus.BAD_REQUEST, "권한 종류가 올바르지 않습니다.");
        }
        boolean updated = context.getDatabase()
                .execute(conn -> Boolean.valueOf(RepoPermDao.update(conn, repo.getRepoNo(), userNo, type))).booleanValue();
        String userId = userIdOf(userNo);
        if (updated) {
            AdminPages.log(context, request, "저장소 권한 변경: " + repo.getRepoId() + " / " + userId + " / " + type.getLabel());
            Web.flash(request, false, userId + " 사용자의 권한을 " + type.getLabel() + "(으)로 바꿨습니다.");
        } else {
            Web.flash(request, true, "목록에 없는 사용자입니다. 화면을 새로 고쳐 주세요.");
        }
        response.redirect(repoUrl(repo) + "#users");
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
            Web.flash(request, false, userId + " 사용자의 권한을 철회했습니다.");
        } else {
            Web.flash(request, true, "목록에 없는 사용자입니다. 화면을 새로 고쳐 주세요.");
        }
        response.redirect(repoUrl(repo) + "#users");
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
            response.redirect(repoUrl(repo) + "#delete");
            return;
        }
        AdminPages.log(context, request, "저장소 삭제: " + repo.getRepoId() + " (소유자: " + repo.getOwnerNickname() + ")");
        Web.flash(request, false, "저장소 '" + repo.getName() + "' (" + repo.getRepoId() + ") 을(를) 삭제했습니다.");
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
            throw new HttpException(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        RepoInfo repo = context.getDatabase().execute(conn -> RepoDao.findByRepoId(conn, repoId));
        if (repo == null) {
            throw new HttpException(HttpStatus.NOT_FOUND, NOT_FOUND);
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
            throw new HttpException(HttpStatus.BAD_REQUEST, "사용자 값이 올바르지 않습니다.");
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
     * 저장소 하나의 관리 화면을 보낸다.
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
        sb.append("<p class=\"gc-small\"><a href=\"").append(PATH).append("\">저장소 목록으로</a></p>")
                .append("<section class=\"gc-card\"><h2>").append(Html.escape(repo.getName())).append("</h2>")
                .append("<table class=\"gc-table gc-info-table\"><tbody>")
                .append("<tr><th>고유ID</th><td>").append(Html.escape(repo.getRepoId())).append("</td></tr>")
                .append("<tr><th>소유자</th><td>").append(Html.escape(repo.getOwnerNickname()));
        if (owner != null) {
            sb.append(" <span class=\"gc-muted\">(<a href=\"").append(AdminUserHandler.userUrl(owner.getUserNo())).append("\">")
                    .append(Html.escape(owner.getUserId())).append("</a>)</span>");
        }
        sb.append("</td></tr><tr><th>생성 일시</th><td>").append(Html.escape(Dates.format(repo.getCreatedAt())))
                .append("</td></tr><tr><th>설명</th><td class=\"gc-repo-desc\">").append(Html.escape(repo.getDescription()))
                .append("</td></tr></tbody></table><p><a class=\"gc-button gc-button-small gc-button-secondary\" href=\"/repo/")
                .append(UrlCodec.encode(repo.getRepoId())).append("\">저장소 페이지 보기</a></p></section>");

        sb.append("<section class=\"gc-card\" id=\"owner\"><h2>소유자 변경</h2>")
                .append("<p class=\"gc-muted\">새 소유자의 ID 를 입력합니다. 이전 소유자에게는 이 저장소의 권한이 남지 않으므로, ")
                .append("필요하면 바꾼 뒤 아래 사용자 권한에서 다시 추가해 주세요.</p>")
                .append("<form method=\"post\" action=\"").append(base).append("/owner\" class=\"gc-row-form\"")
                .append(" data-confirm=\"이 저장소의 소유자를 바꿀까요?\">").append(csrf)
                .append("<input type=\"text\" name=\"ownerId\" value=\"").append(Html.escape(ownerInput))
                .append("\" placeholder=\"새 소유자 ID\" aria-label=\"새 소유자 ID\" required maxlength=\"40\">")
                .append("<button type=\"submit\" class=\"gc-button gc-button-small\">소유자 변경</button></form></section>");

        sb.append("<div id=\"users\">")
                .append(RepoPermissionView.section(request, "사용자 권한", base + "/users", perms, addUserId))
                .append("</div>");

        sb.append("<section class=\"gc-card gc-danger-zone\" id=\"delete\"><h2>저장소 삭제</h2>")
                .append("<p>저장소와 그 안의 모든 커밋, 파일, 접근 권한이 지워집니다. <strong>되돌릴 수 없습니다.</strong></p>")
                .append("<form method=\"post\" action=\"").append(base).append("/delete\" class=\"gc-inline-form\" data-confirm=\"")
                .append(Html.escape("저장소 " + repo.getName() + " (" + repo.getRepoId() + ") 을(를) 삭제할까요? 되돌릴 수 없습니다."))
                .append("\">").append(csrf)
                .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">저장소 삭제</button></form></section>");
        AdminPages.render(layout, request, response, PATH, TITLE + " - " + repo.getRepoId(), Layout.alert(true, error),
                sb.toString());
    }
}
