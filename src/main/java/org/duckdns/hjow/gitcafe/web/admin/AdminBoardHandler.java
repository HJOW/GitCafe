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
 *   <li>GET /admin/boards : 게시판 목록. 신설 폼은 생성 버튼으로 여는 레이어 팝업에 있다. ({@link #list})</li>
 *   <li>POST /admin/boards/new : 게시판 신설 ({@link #create}). 입력 오류이면 생성 팝업이 열린 목록을 다시 그린다.</li>
 *   <li>GET /admin/boards/{boardNo} : 목록과 게시판 하나의 설정 팝업 ({@link #detail}). 목록에서 게시판을 누르면 이 팝업이 열린다.</li>
 *   <li>POST /admin/boards/{boardNo}/edit : 설정 변경 ({@link #update})</li>
 *   <li>POST /admin/boards/{boardNo}/delete : 게시판과 그 게시글 삭제 ({@link #delete}). 시스템 게시판(공지사항)은 지울 수 없다.</li>
 * </ul>
 *
 * <p>게시판 이름은 1~100자이고 중복될 수 있다. 표시 순서는 0~9999 이며 작은 값이 커뮤니티 메뉴의 앞에 나온다.
 * 모든 변경은 ADMIN 로그에 남긴다.</p>
 *
 * <p>팝업 (PROGRESS.md 2.17 절): 목록 화면에서는 고칠 수 없고 설정 팝업 안에서 고친다. 저장이 끝나면 게시판 주소로 보내
 * 팝업을 다시 열고 안내 문구를 팝업 안에 보여준다. 신설과 삭제가 끝나면 목록으로 보낸다.</p>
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

    /** 시스템 게시판을 지울 수 없다는 안내 문구 키. */
    private static final String SYSTEM_NO_DELETE = "admin.boards.flash.systemNoDelete";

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
     * 게시판 설정 팝업의 주소를 만든다.
     *
     * @param boardNo 게시판 번호
     * @return /admin/boards/{boardNo}
     */
    static String boardUrl(long boardNo) {
        return PATH + "/" + boardNo;
    }

    /**
     * 게시판 목록을 보낸다. (GET /admin/boards)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void list(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        renderList(request, response, createDialog(request, null, "", null, false, false), "");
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
            renderList(request, response, createDialog(request, error, name, sortText, adminOnly, true), "");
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
     * 게시판 목록과 그 게시판의 설정 팝업을 보낸다. 팝업은 화면을 열자마자 열린다. (GET /admin/boards/{boardNo})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void detail(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        Board board = loadBoard(request);
        renderDetail(request, response, board, null, board.getName(), String.valueOf(board.getSortOrder()),
                board.isAdminOnlyWrite());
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
        String sortText = Web.form(request, "sortOrder");
        final Integer sortOrder = Validators.parseBoardSortOrder(sortText);
        final boolean adminOnly = "1".equals(Web.form(request, "adminOnly"));
        String error = Web.t(request, Validators.checkBoardName(name));
        if (error == null && sortOrder == null) {
            error = badSortOrder(request);
        }
        if (error != null) {
            renderDetail(request, response, board, error, name, sortText, adminOnly);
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
        response.redirect(boardUrl(board.getBoardNo()));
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
            Web.flash(request, true, Web.t(request, SYSTEM_NO_DELETE));
            response.redirect(boardUrl(board.getBoardNo()));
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
     * 게시판 목록 화면을 보낸다. 생성 팝업과 (있으면) 설정 팝업을 함께 넣는다.
     *
     * @param request      요청
     * @param response     응답
     * @param createDialog 생성 팝업 HTML ({@link #createDialog})
     * @param itemDialog   설정 팝업 HTML. 없으면 빈 문자열.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderList(HttpRequest request, HttpResponse response, String createDialog, String itemDialog)
            throws Exception {
        Database db = context.getDatabase();
        List<Board> boards = db.execute(BoardDao::listAll);
        Map<Long, Long> postCounts = db.execute(PostDao::countAllBoards);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<section class=\"gc-card\">").append(AdminPages.listHead(request, Web.t(request, "admin.boards.listTitle"),
                Web.t(request, "admin.boards.count", boards.size()),
                AdminPages.createButton(request, "admin.boards.create.title")))
                .append("<p class=\"gc-muted gc-small\">").append(AdminPages.t(request, "admin.boards.help")).append("</p>");
        if (boards.isEmpty()) {
            sb.append("<p class=\"gc-muted\">").append(AdminPages.t(request, "admin.boards.empty")).append("</p>");
        } else {
            sb.append("<table class=\"gc-table\"><thead><tr><th>").append(AdminPages.t(request, "admin.boards.col.name"))
                    .append("</th><th class=\"gc-col-num\">").append(AdminPages.t(request, "admin.boards.col.sortOrder"))
                    .append("</th><th>").append(AdminPages.t(request, "admin.boards.col.write"))
                    .append("</th><th class=\"gc-col-num\">").append(AdminPages.t(request, "admin.boards.col.posts"))
                    .append("</th></tr></thead><tbody>");
            for (Board board : boards) {
                Long count = postCounts.get(Long.valueOf(board.getBoardNo()));
                sb.append(AdminPages.rowStart()).append("<td>")
                        .append(AdminPages.itemLink(boardUrl(board.getBoardNo()), Html.escape(board.getName())));
                if (board.isSystem()) {
                    sb.append(' ').append(AdminPages.badge(Web.t(request, "admin.boards.systemBadge"), "ok"));
                }
                sb.append("</td><td class=\"gc-col-num\">").append(board.getSortOrder()).append("</td><td>")
                        .append(board.isAdminOnlyWrite()
                                ? AdminPages.badge(Web.t(request, "admin.boards.write.adminOnly"), "warn")
                                : AdminPages.badge(Web.t(request, "admin.boards.write.all"), "muted"))
                        .append("</td><td class=\"gc-col-num\">").append(count == null ? 0 : count.longValue())
                        .append("</td></tr>");
            }
            sb.append("</tbody></table>");
        }
        sb.append("</section>").append(createDialog).append(itemDialog);
        AdminPages.render(layout, request, response, PATH, Web.t(request, TITLE), "", sb.toString());
    }

    /**
     * 게시판 신설 팝업 HTML 을 만든다.
     *
     * @param request   요청
     * @param error     팝업에 보여줄 오류 문구. 없으면 null.
     * @param name      다시 채울 이름
     * @param sortText  다시 채울 표시 순서. null 이면 (가장 큰 표시 순서 + 1).
     * @param adminOnly 관리자만 등록 허용을 선택해 둘지 여부
     * @param autoOpen  화면을 열자마자 팝업을 열지 여부 (입력 오류로 다시 그릴 때 true)
     * @return 팝업 HTML
     * @throws Exception 가장 큰 표시 순서를 조회하지 못한 경우
     */
    private String createDialog(HttpRequest request, String error, String name, String sortText, boolean adminOnly,
            boolean autoOpen) throws Exception {
        String sortValue = sortText;
        if (sortValue == null) {
            int max = context.getDatabase().execute(conn -> Integer.valueOf(BoardDao.maxSortOrder(conn))).intValue();
            sortValue = String.valueOf(Math.min(Validators.BOARD_SORT_MAX, max + 1));
        }
        String body = Layout.alert(true, error) + "<form method=\"post\" action=\"" + PATH + "/new\" class=\"gc-form\">"
                + Layout.csrfInput(request) + boardFields(request, name, sortValue, adminOnly, true)
                + "<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">"
                + AdminPages.t(request, "admin.boards.create.submit") + "</button></div></form>";
        return AdminPages.dialog(request, AdminPages.CREATE_DIALOG_ID, AdminPages.t(request, "admin.boards.create.title"),
                PATH, autoOpen, body);
    }

    /**
     * 게시판 목록과 그 게시판의 설정 팝업(자동으로 열림)을 보낸다. 세션의 안내 문구와 오류 문구는 팝업 안에 보여준다.
     *
     * @param request   요청
     * @param response  응답
     * @param board     게시판
     * @param error     보여줄 오류 문구. 없으면 null.
     * @param name      이름 입력칸에 채울 값
     * @param sortText  표시 순서 입력칸에 채울 값
     * @param adminOnly 관리자만 등록 허용을 선택해 둘지 여부
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderDetail(HttpRequest request, HttpResponse response, final Board board, String error, String name,
            String sortText, boolean adminOnly) throws Exception {
        long posts = context.getDatabase()
                .execute(conn -> Long.valueOf(PostDao.countByBoard(conn, board.getBoardNo()))).longValue();
        String base = boardUrl(board.getBoardNo());
        String csrf = Layout.csrfInput(request);
        StringBuilder sb = new StringBuilder(4096);
        sb.append(Layout.takeFlash(request)).append(Layout.alert(true, error))
                .append("<section class=\"gc-card\"><p class=\"gc-muted gc-small gc-meta\"><span>")
                .append(AdminPages.t(request, "admin.boards.postCount", posts))
                .append("</span><a href=\"").append(BoardHandler.boardUrl(board.getBoardNo())).append("\">")
                .append(AdminPages.t(request, "admin.boards.viewBoard")).append("</a></p>")
                .append("<form method=\"post\" action=\"").append(base).append("/edit\" class=\"gc-form\">").append(csrf)
                .append(boardFields(request, name, sortText, adminOnly, false))
                .append("<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">")
                .append(AdminPages.t(request, "admin.boards.save")).append("</button></div></form></section>");

        sb.append("<section class=\"gc-card gc-danger-zone\"><h2>").append(AdminPages.t(request, "admin.boards.delete.title"))
                .append("</h2>");
        if (board.isSystem()) {
            sb.append("<p class=\"gc-muted\">").append(AdminPages.t(request, SYSTEM_NO_DELETE)).append("</p>");
        } else {
            sb.append("<p>").append(AdminPages.t(request, "admin.boards.delete.help"))
                    .append(" <strong>").append(AdminPages.t(request, "admin.irreversible")).append("</strong></p>")
                    .append("<form method=\"post\" action=\"").append(base).append("/delete\" class=\"gc-inline-form\" data-confirm=\"")
                    .append(AdminPages.t(request, "admin.boards.deleteConfirm", board.getName(), posts))
                    .append("\">").append(csrf)
                    .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">")
                    .append(AdminPages.t(request, "admin.boards.delete.submit")).append("</button></form>");
        }
        sb.append("</section>");

        String title = Html.escape(board.getName())
                + (board.isSystem() ? " " + AdminPages.badge(Web.t(request, "admin.boards.systemBadge"), "ok") : "");
        renderList(request, response, createDialog(request, null, "", null, false, false),
                AdminPages.dialog(request, AdminPages.ITEM_DIALOG_ID, title, PATH, true, sb.toString()));
    }

    /**
     * 게시판 입력칸(이름, 표시 순서, 관리자만 등록 허용) HTML 을 만든다. 신설 팝업과 설정 팝업이 함께 쓴다.
     *
     * @param request   요청 (문구 언어)
     * @param name      이름 입력칸에 채울 값
     * @param sortText  표시 순서 입력칸에 채울 값
     * @param adminOnly 관리자만 등록 허용을 선택해 둘지 여부
     * @param autofocus 이름 입력칸에 처음 초점을 둘지 여부 (팝업을 열면 그 칸에 바로 입력할 수 있다)
     * @return 입력칸 HTML
     */
    private static String boardFields(HttpRequest request, String name, String sortText, boolean adminOnly,
            boolean autofocus) {
        return "<label class=\"gc-field\"><span class=\"gc-label\">" + AdminPages.t(request, "admin.boards.field.name")
                + "</span><input type=\"text\" name=\"name\" value=\"" + Html.escape(name) + "\" required maxlength=\""
                + Validators.BOARD_NAME_MAX + "\"" + (autofocus ? " autofocus" : "") + "><span class=\"gc-help\">"
                + AdminPages.t(request, "admin.boards.help.name", Validators.BOARD_NAME_MAX) + "</span></label>"
                + "<label class=\"gc-field\"><span class=\"gc-label\">" + AdminPages.t(request, "admin.boards.field.sortOrder")
                + "</span><input type=\"number\" name=\"sortOrder\" value=\"" + Html.escape(sortText) + "\" min=\""
                + Validators.BOARD_SORT_MIN + "\" max=\"" + Validators.BOARD_SORT_MAX + "\" required><span class=\"gc-help\">"
                + AdminPages.t(request, "admin.boards.help.sortOrder", Validators.BOARD_SORT_MIN, Validators.BOARD_SORT_MAX)
                + "</span></label>"
                + "<label class=\"gc-check\"><input type=\"checkbox\" name=\"adminOnly\" value=\"1\""
                + (adminOnly ? " checked" : "") + "> " + AdminPages.t(request, "admin.boards.field.adminOnly") + "</label>";
    }
}
