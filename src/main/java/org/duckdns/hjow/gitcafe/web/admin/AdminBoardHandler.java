package org.duckdns.hjow.gitcafe.web.admin;

import java.util.List;
import java.util.Map;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.Board;
import org.duckdns.hjow.gitcafe.db.BoardDao;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.PostDao;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.board.BoardHandler;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 관리 &gt; 게시판 관리 화면을 처리하는 핸들러. 게시판 신설, 설정 변경(이름, 표시 순서, 관리자만 등록 허용), 삭제를 한다.
 * 마스터 관리자만 쓸 수 있다.
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /admin/boards : 게시판 목록(게시판마다 설정 칸)과 신설 칸 ({@link #list})</li>
 *   <li>POST /admin/boards/new : 게시판 신설 ({@link #create})</li>
 *   <li>POST /admin/boards/{boardNo}/edit : 설정 변경 ({@link #update})</li>
 *   <li>POST /admin/boards/{boardNo}/delete : 게시판과 그 게시글 삭제 ({@link #delete}). 시스템 게시판(공지사항)은 지울 수 없다.</li>
 * </ul>
 *
 * <p>게시판 이름은 1~100자이고 중복될 수 있다. 표시 순서는 0~9999 이며 작은 값이 커뮤니티 메뉴의 앞에 나온다.
 * 모든 변경은 ADMIN 로그에 남긴다.</p>
 */
public final class AdminBoardHandler {

    /** 게시판 관리 화면 주소. */
    static final String PATH = "/admin/boards";

    /** 화면 제목의 문구 키. */
    private static final String TITLE = "admin.boards.title";

    /** 게시판을 찾을 수 없을 때의 안내 문구 키. */
    private static final String NOT_FOUND = "admin.boards.notFound";

    /** 표시 순서가 잘못되었을 때의 안내 문구 키. 자리 값: {0} 최솟값, {1} 최댓값. ({@link #badSortOrder(HttpRequest)}) */
    private static final String BAD_SORT_ORDER = "admin.boards.error.sortOrder";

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
    public AdminBoardHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 게시판 목록과 신설 칸을 보낸다. (GET /admin/boards)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void list(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        render(request, response, null, null, "", null, false);
    }

    /**
     * 게시판을 새로 만든다. (POST /admin/boards/new)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void create(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final String name = Validators.trim(Web.form(request, "name"));
        String sortText = Web.form(request, "sortOrder");
        final Integer sortOrder = Validators.parseBoardSortOrder(sortText);
        final boolean adminOnly = "1".equals(Web.form(request, "adminOnly"));
        String error = Web.t(request, Validators.checkBoardName(name));
        if (error == null && sortOrder == null) {
            error = badSortOrder(request);
        }
        if (error != null) {
            render(request, response, null, error, name, sortText, adminOnly);
            return;
        }
        long boardNo = context.getDatabase().execute(conn -> Long.valueOf(
                BoardDao.insert(conn, name, sortOrder.intValue(), adminOnly, false))).longValue();
        AdminPages.log(context, request, "게시판 신설: " + name + "(#" + boardNo + ") (표시 순서 " + sortOrder
                + ", 관리자만 등록: " + yesNo(adminOnly) + ")");
        Web.flash(request, false, Web.t(request, "admin.boards.flash.created", name));
        response.redirect(PATH);
    }

    /**
     * 게시판의 이름, 표시 순서, 관리자만 등록 허용 여부를 바꾼다. (POST /admin/boards/{boardNo}/edit)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void update(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final Board board = loadBoard(request);
        final String name = Validators.trim(Web.form(request, "name"));
        final Integer sortOrder = Validators.parseBoardSortOrder(Web.form(request, "sortOrder"));
        final boolean adminOnly = "1".equals(Web.form(request, "adminOnly"));
        String error = Web.t(request, Validators.checkBoardName(name));
        if (error == null && sortOrder == null) {
            error = badSortOrder(request);
        }
        if (error != null) {
            render(request, response, Web.t(request, "admin.boards.error.saveFailed", board.getName(), error), null, "", null,
                    false);
            return;
        }
        boolean updated = context.getDatabase().execute(conn -> Boolean.valueOf(
                BoardDao.update(conn, board.getBoardNo(), name, sortOrder.intValue(), adminOnly))).booleanValue();
        if (!updated) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        AdminPages.log(context, request, "게시판 설정 변경: #" + board.getBoardNo() + " 이름 '" + board.getName() + "' → '" + name
                + "', 표시 순서 " + board.getSortOrder() + " → " + sortOrder + ", 관리자만 등록 "
                + yesNo(board.isAdminOnlyWrite()) + " → " + yesNo(adminOnly));
        Web.flash(request, false, Web.t(request, "admin.boards.flash.updated", name));
        response.redirect(PATH);
    }

    /**
     * 게시판과 그 게시글을 모두 지운다. 시스템 게시판은 지우지 않는다. (POST /admin/boards/{boardNo}/delete)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void delete(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final Board board = loadBoard(request);
        if (board.isSystem()) {
            Web.flash(request, true, Web.t(request, "admin.boards.flash.systemNoDelete"));
            response.redirect(PATH);
            return;
        }
        Database db = context.getDatabase();
        long posts = db.execute(conn -> Long.valueOf(PostDao.countByBoard(conn, board.getBoardNo()))).longValue();
        boolean deleted = db.execute(conn -> Boolean.valueOf(BoardDao.delete(conn, board.getBoardNo()))).booleanValue();
        if (deleted) {
            AdminPages.log(context, request, "게시판 삭제: " + board.getName() + "(#" + board.getBoardNo() + "), 게시글 "
                    + posts + "개 함께 삭제");
            Web.flash(request, false, Web.t(request, "admin.boards.flash.deleted", board.getName(), posts));
        } else {
            Web.flash(request, true, Web.t(request, "admin.boards.flash.alreadyDeleted"));
        }
        response.redirect(PATH);
    }

    /**
     * 주소의 {boardNo} 로 게시판을 찾는다.
     *
     * @param request 요청
     * @return 게시판
     * @throws Exception 번호 형식이 틀렸거나 게시판이 없으면 404
     */
    private Board loadBoard(HttpRequest request) throws Exception {
        final long boardNo = AdminPages.parseNumber(request.getPathVariable("boardNo"), NOT_FOUND);
        Board board = context.getDatabase().execute(conn -> BoardDao.findByNo(conn, boardNo));
        if (board == null) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        return board;
    }

    /**
     * 표시 순서가 잘못되었을 때의 안내 문구를 이 요청의 언어로 만든다.
     *
     * @param request 요청
     * @return 안내 문구 (이스케이프 전)
     */
    private static String badSortOrder(HttpRequest request) {
        return Web.t(request, BAD_SORT_ORDER, Validators.BOARD_SORT_MIN, Validators.BOARD_SORT_MAX);
    }

    /**
     * 예/아니오 글자를 만든다. ADMIN 로그에만 쓰므로 한국어 그대로 둔다.
     *
     * @param value 값
     * @return true 이면 "예", false 이면 "아니오"
     */
    private static String yesNo(boolean value) {
        return value ? "예" : "아니오";
    }

    /**
     * 게시판 관리 화면을 보낸다.
     *
     * @param request     요청
     * @param response    응답
     * @param listError   목록 위에 보여줄 오류 문구. 없으면 null.
     * @param createError 신설 칸에 보여줄 오류 문구. 없으면 null.
     * @param name        신설 칸에 다시 채울 이름
     * @param sortText    신설 칸에 다시 채울 표시 순서. null 이면 (가장 큰 표시 순서 + 1).
     * @param adminOnly   신설 칸의 관리자만 등록 허용을 선택해 둘지 여부
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void render(HttpRequest request, HttpResponse response, String listError, String createError, String name,
            String sortText, boolean adminOnly) throws Exception {
        Database db = context.getDatabase();
        List<Board> boards = db.execute(BoardDao::listAll);
        Map<Long, Long> postCounts = db.execute(PostDao::countAllBoards);
        String sortValue = sortText;
        if (sortValue == null) {
            int max = db.execute(conn -> Integer.valueOf(BoardDao.maxSortOrder(conn))).intValue();
            sortValue = String.valueOf(Math.min(Validators.BOARD_SORT_MAX, max + 1));
        }
        String csrf = Layout.csrfInput(request);
        StringBuilder sb = new StringBuilder(4096);
        String nameLabel = AdminPages.t(request, "admin.boards.field.name");
        String sortLabel = AdminPages.t(request, "admin.boards.field.sortOrder");
        sb.append("<section class=\"gc-card\"><h2>").append(AdminPages.t(request, "admin.boards.listTitle"))
                .append(" <span class=\"gc-muted gc-small\">").append(AdminPages.t(request, "admin.boards.count", boards.size()))
                .append("</span></h2><p class=\"gc-muted\">").append(AdminPages.t(request, "admin.boards.help")).append("</p>");
        if (boards.isEmpty()) {
            sb.append("<p class=\"gc-muted\">").append(AdminPages.t(request, "admin.boards.empty")).append("</p>");
        }
        for (Board board : boards) {
            Long count = postCounts.get(Long.valueOf(board.getBoardNo()));
            long posts = count == null ? 0 : count.longValue();
            String base = PATH + "/" + board.getBoardNo();
            sb.append("<div class=\"gc-board-item gc-card\" id=\"board-").append(board.getBoardNo()).append("\">")
                    .append("<form method=\"post\" action=\"").append(base).append("/edit\" class=\"gc-row-form\">").append(csrf)
                    .append("<input type=\"text\" name=\"name\" value=\"").append(Html.escape(board.getName()))
                    .append("\" required maxlength=\"").append(Validators.BOARD_NAME_MAX).append("\" aria-label=\"")
                    .append(AdminPages.t(request, "admin.boards.field.boardName")).append("\">")
                    .append("<label class=\"gc-check\">").append(sortLabel)
                    .append(" <input type=\"number\" name=\"sortOrder\" value=\"")
                    .append(board.getSortOrder()).append("\" min=\"").append(Validators.BOARD_SORT_MIN).append("\" max=\"")
                    .append(Validators.BOARD_SORT_MAX).append("\" required></label>")
                    .append("<label class=\"gc-check\"><input type=\"checkbox\" name=\"adminOnly\" value=\"1\"")
                    .append(board.isAdminOnlyWrite() ? " checked" : "").append("> ")
                    .append(AdminPages.t(request, "admin.boards.field.adminOnlyShort")).append("</label>")
                    .append("<button type=\"submit\" class=\"gc-button gc-button-small\">")
                    .append(AdminPages.t(request, "admin.boards.save")).append("</button></form>")
                    .append("<div class=\"gc-row-form gc-board-meta\"><span class=\"gc-muted gc-small\">")
                    .append(AdminPages.t(request, "admin.boards.postCount", posts))
                    .append(" · <a href=\"").append(BoardHandler.boardUrl(board.getBoardNo())).append("\">")
                    .append(AdminPages.t(request, "admin.boards.viewBoard")).append("</a></span>");
            if (board.isSystem()) {
                sb.append(AdminPages.badge(Web.t(request, "admin.boards.systemBadge"), "ok"));
            } else {
                sb.append("<form method=\"post\" action=\"").append(base).append("/delete\" class=\"gc-inline-form\" data-confirm=\"")
                        .append(AdminPages.t(request, "admin.boards.deleteConfirm", board.getName(), posts))
                        .append("\">").append(csrf)
                        .append("<button type=\"submit\" class=\"gc-button gc-button-small gc-button-danger\">")
                        .append(AdminPages.t(request, "admin.boards.delete")).append("</button></form>");
            }
            sb.append("</div></div>");
        }
        sb.append("</section>");

        sb.append("<section class=\"gc-card gc-medium\" id=\"new-board\"><h2>").append(AdminPages.t(request, "admin.boards.create.title"))
                .append("</h2>").append(Layout.alert(true, createError))
                .append("<form method=\"post\" action=\"").append(PATH).append("/new\" class=\"gc-form\">").append(csrf)
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(nameLabel)
                .append("</span><input type=\"text\" name=\"name\" value=\"")
                .append(Html.escape(name)).append("\" required maxlength=\"").append(Validators.BOARD_NAME_MAX).append("\">")
                .append("<span class=\"gc-help\">").append(AdminPages.t(request, "admin.boards.help.name", Validators.BOARD_NAME_MAX))
                .append("</span></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(sortLabel)
                .append("</span><input type=\"number\" name=\"sortOrder\" value=\"")
                .append(Html.escape(sortValue)).append("\" min=\"").append(Validators.BOARD_SORT_MIN).append("\" max=\"")
                .append(Validators.BOARD_SORT_MAX).append("\" required><span class=\"gc-help\">")
                .append(AdminPages.t(request, "admin.boards.help.sortOrder", Validators.BOARD_SORT_MIN, Validators.BOARD_SORT_MAX))
                .append("</span></label>")
                .append("<label class=\"gc-check\"><input type=\"checkbox\" name=\"adminOnly\" value=\"1\"")
                .append(adminOnly ? " checked" : "").append("> ").append(AdminPages.t(request, "admin.boards.field.adminOnly"))
                .append("</label><div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">")
                .append(AdminPages.t(request, "admin.boards.create.submit")).append("</button></div></form></section>");
        AdminPages.render(layout, request, response, PATH, Web.t(request, TITLE), Layout.alert(true, listError), sb.toString());
    }
}
