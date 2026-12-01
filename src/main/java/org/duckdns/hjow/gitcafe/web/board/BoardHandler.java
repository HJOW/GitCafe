package org.duckdns.hjow.gitcafe.web.board;

import java.sql.SQLException;
import java.util.List;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.Board;
import org.duckdns.hjow.gitcafe.db.BoardDao;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.Post;
import org.duckdns.hjow.gitcafe.db.PostDao;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.i18n.Msg;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Paging;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;
import org.duckdns.hjow.gitcafe.web.view.Markdown;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 커뮤니티 게시판 화면(목록, 읽기, 쓰기, 수정, 삭제)을 처리하는 핸들러. 로그인한 사용자는 모든 게시판을 읽을 수 있다.
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /board/{boardNo} : 게시글 목록 ({@link #list}). 쿼리 page 로 쪽을 고른다. 한 쪽에 {@link #PAGE_SIZE} 개.</li>
 *   <li>GET, POST /board/{boardNo}/new : 글쓰기 화면과 등록 ({@link #writeForm}, {@link #create})</li>
 *   <li>GET /board/{boardNo}/{postNo} : 게시글 읽기 ({@link #view})</li>
 *   <li>GET, POST /board/{boardNo}/{postNo}/edit : 수정 화면과 저장 ({@link #editForm}, {@link #update})</li>
 *   <li>POST /board/{boardNo}/{postNo}/delete : 삭제 ({@link #delete})</li>
 * </ul>
 *
 * <p>권한 규칙 (PROGRESS.md 2.4 절, 2.11 절)</p>
 * <ul>
 *   <li>글쓰기: 관리자만 등록 허용 게시판이면 마스터 관리자만, 아니면 모든 사용자 ({@link #canWrite})</li>
 *   <li>수정: 마스터 관리자, 또는 작성자 본인 (단 관리자만 등록 허용 게시판에서는 마스터 관리자만) ({@link #canEdit})</li>
 *   <li>삭제: 마스터 관리자, 또는 작성자 본인 ({@link #canDelete})</li>
 * </ul>
 *
 * <p>본문은 Markdown 으로 저장하고 {@link Markdown#renderPost(String)} 로 그린다. HTML 원문은 실행되지 않고 글자 그대로 보인다.
 * 게시글 등록, 수정, 삭제는 감사 기록으로 ADMIN 로그에 남긴다.</p>
 */
public final class BoardHandler {

    /** 게시글 목록 한 쪽에 보여줄 게시글 수. */
    public static final int PAGE_SIZE = 20;

    /** 게시글 목록 템플릿. */
    private static final String LIST_TEMPLATE = "board-list.html";

    /** 게시글 읽기 템플릿. */
    private static final String VIEW_TEMPLATE = "post-view.html";

    /** 글쓰기, 수정 템플릿. */
    private static final String FORM_TEMPLATE = "post-form.html";

    /** 주소의 번호 조각으로 받아들이는 형식. (0 으로 시작하지 않는 18자리 이하 숫자) */
    private static final String NUMBER_PATTERN = "[1-9][0-9]{0,17}";

    /** 게시판을 찾을 수 없을 때의 안내 문구 키. */
    private static final String BOARD_NOT_FOUND = "board.error.boardNotFound";

    /** 게시글을 찾을 수 없을 때의 안내 문구 키. */
    private static final String POST_NOT_FOUND = "board.error.postNotFound";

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
    public BoardHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 사용자가 게시판에 글을 쓸 수 있는지 확인한다.
     *
     * @param board 게시판
     * @param user  사용자
     * @return 관리자만 등록 허용 게시판이 아니거나, 사용자가 마스터 관리자이면 true
     */
    public static boolean canWrite(Board board, User user) {
        return user.isMaster() || !board.isAdminOnlyWrite();
    }

    /**
     * 사용자가 게시글을 고칠 수 있는지 확인한다.
     *
     * @param board 게시글이 있는 게시판
     * @param post  게시글
     * @param user  사용자
     * @return 마스터 관리자이거나, 관리자만 등록 허용 게시판이 아닌 곳의 작성자 본인이면 true
     */
    public static boolean canEdit(Board board, Post post, User user) {
        return user.isMaster() || (post.isAuthor(user.getUserNo()) && !board.isAdminOnlyWrite());
    }

    /**
     * 사용자가 게시글을 지울 수 있는지 확인한다.
     *
     * @param post 게시글
     * @param user 사용자
     * @return 마스터 관리자이거나 작성자 본인이면 true
     */
    public static boolean canDelete(Post post, User user) {
        return user.isMaster() || post.isAuthor(user.getUserNo());
    }

    /**
     * 게시판 목록 화면 주소를 만든다.
     *
     * @param boardNo 게시판 일련번호
     * @return /board/{boardNo}
     */
    public static String boardUrl(long boardNo) {
        return "/board/" + boardNo;
    }

    /**
     * 게시글 화면 주소를 만든다.
     *
     * @param boardNo 게시판 일련번호
     * @param postNo  게시글 일련번호
     * @return /board/{boardNo}/{postNo}
     */
    public static String postUrl(long boardNo, long postNo) {
        return boardUrl(boardNo) + "/" + postNo;
    }

    /**
     * 게시글 목록을 보낸다. (GET /board/{boardNo})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void list(HttpRequest request, HttpResponse response) throws Exception {
        final User user = Web.requireUser(request);
        final Board board = loadBoard(request);
        Database db = context.getDatabase();
        long total = db.execute(conn -> Long.valueOf(PostDao.countByBoard(conn, board.getBoardNo()))).longValue();
        final Paging paging = Paging.of(Web.query(request, "page"), PAGE_SIZE, total);
        List<Post> posts = db.execute(conn -> PostDao.listPage(conn, board.getBoardNo(), paging.getOffset(), PAGE_SIZE));

        StringBuilder sb = new StringBuilder(4096);
        if (posts.isEmpty()) {
            sb.append("<p class=\"gc-board-empty gc-muted\">").append(t(request, "board.list.empty")).append("</p>");
        } else {
            sb.append("<table class=\"gc-table gc-post-table\"><thead><tr><th class=\"gc-col-num\">")
                    .append(t(request, "board.list.colNumber")).append("</th><th>").append(t(request, "board.list.colTitle"))
                    .append("</th><th class=\"gc-col-author\">").append(t(request, "board.list.colAuthor"))
                    .append("</th><th class=\"gc-col-date\">").append(t(request, "board.list.colDate"))
                    .append("</th></tr></thead><tbody>");
            for (int i = 0; i < posts.size(); i++) {
                Post post = posts.get(i);
                sb.append("<tr><td class=\"gc-col-num\">").append(paging.displayNumber(i))
                        .append("</td><td class=\"gc-col-title\"><a href=\"").append(postUrl(board.getBoardNo(), post.getPostNo()))
                        .append("\">").append(Html.escape(post.getTitle())).append("</a></td><td class=\"gc-col-author\">")
                        .append(Html.escape(authorName(request, post))).append("</td><td class=\"gc-col-date\">")
                        .append(Html.escape(Dates.format(post.getCreatedAt()))).append("</td></tr>");
            }
            sb.append("</tbody></table>");
        }
        String writeButton = canWrite(board, user) ? "<a class=\"gc-button\" href=\"" + boardUrl(board.getBoardNo())
                + "/new\">" + t(request, "board.write") + "</a>" : "";
        // 글 수와 글 등록 권한은 가운데점으로 잇지 않고 따로 놓는다. (board-list.html 의 gc-meta 가 간격을 둔다)
        String summary = "<span>" + Html.escape(Web.t(request, "board.list.count", total)) + "</span>"
                + (board.isAdminOnlyWrite() ? "<span>" + Html.escape(Web.t(request, "board.list.adminOnly")) + "</span>" : "");
        final String base = boardUrl(board.getBoardNo());
        String content = Template.load(LIST_TEMPLATE).render(Values.of(
                "name", board.getName(),
                "writeButton", writeButton,
                "summary", summary,
                "list", sb.toString(),
                "pager", paging.html(request, page -> base + "?page=" + page)), Web.lang(request));
        response.sendHtml(layout.page(request, board.getName(), content));
    }

    /**
     * 게시글을 보낸다. (GET /board/{boardNo}/{postNo})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void view(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        Board board = loadBoard(request);
        Post post = loadPost(request, board);
        String postUrl = postUrl(board.getBoardNo(), post.getPostNo());
        StringBuilder actions = new StringBuilder(512);
        if (canEdit(board, post, user)) {
            actions.append("<a class=\"gc-button gc-button-secondary\" href=\"").append(postUrl).append("/edit\">")
                    .append(t(request, "board.action.edit")).append("</a>");
        }
        if (canDelete(post, user)) {
            actions.append("<form method=\"post\" action=\"").append(postUrl)
                    .append("/delete\" class=\"gc-inline-form\" data-confirm=\"").append(t(request, "board.action.deleteConfirm"))
                    .append("\">").append(Layout.csrfInput(request))
                    .append("<button type=\"submit\" class=\"gc-button gc-button-danger\">").append(t(request, "board.action.delete"))
                    .append("</button></form>");
        }
        String content = Template.load(VIEW_TEMPLATE).render(Values.of(
                "listUrl", boardUrl(board.getBoardNo()),
                "boardName", board.getName(),
                "title", post.getTitle(),
                "author", authorName(request, post),
                "date", Dates.format(post.getCreatedAt()),
                "edited", post.isEdited() ? " " + Web.t(request, "board.view.edited", Dates.format(post.getUpdatedAt())) : "",
                "body", Markdown.renderPost(post.getContent()),
                "actions", actions.toString()), Web.lang(request));
        response.sendHtml(layout.page(request, post.getTitle() + " - " + board.getName(), content));
    }

    /**
     * 글쓰기 화면을 보낸다. (GET /board/{boardNo}/new)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void writeForm(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        Board board = loadBoard(request);
        requireWrite(board, user);
        renderForm(request, response, board, null, null, "", "");
    }

    /**
     * 게시글을 등록하고 그 글로 보낸다. (POST /board/{boardNo}/new)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void create(HttpRequest request, HttpResponse response) throws Exception {
        final User user = Web.requireUser(request);
        final Board board = loadBoard(request);
        requireWrite(board, user);
        final String title = Validators.trim(Web.form(request, "title"));
        final String body = Validators.normalizeNewlines(Web.form(request, "content"));
        String error = Web.t(request, checkInput(title, body));
        if (error != null) {
            renderForm(request, response, board, null, error, title, body);
            return;
        }
        long postNo;
        try {
            postNo = context.getDatabase().execute(conn -> Long.valueOf(
                    PostDao.insert(conn, board.getBoardNo(), title, body, user.getUserNo()))).longValue();
        } catch (SQLException e) {
            if (Database.isForeignKeyViolation(e)) {
                throw HttpException.localized(HttpStatus.NOT_FOUND, BOARD_NOT_FOUND);
            }
            throw e;
        }
        log(request, user, "게시글 등록: " + describe(board, postNo, title));
        Web.flash(request, false, Web.t(request, "board.flash.created"));
        response.redirect(postUrl(board.getBoardNo(), postNo));
    }

    /**
     * 게시글 수정 화면을 보낸다. (GET /board/{boardNo}/{postNo}/edit)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void editForm(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        Board board = loadBoard(request);
        Post post = loadPost(request, board);
        requireEdit(board, post, user);
        renderForm(request, response, board, post, null, post.getTitle(), post.getContent());
    }

    /**
     * 게시글을 고치고 그 글로 보낸다. (POST /board/{boardNo}/{postNo}/edit)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void update(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        Board board = loadBoard(request);
        final Post post = loadPost(request, board);
        requireEdit(board, post, user);
        final String title = Validators.trim(Web.form(request, "title"));
        final String body = Validators.normalizeNewlines(Web.form(request, "content"));
        String error = Web.t(request, checkInput(title, body));
        if (error != null) {
            renderForm(request, response, board, post, error, title, body);
            return;
        }
        boolean updated = context.getDatabase()
                .execute(conn -> Boolean.valueOf(PostDao.update(conn, post.getPostNo(), title, body))).booleanValue();
        if (!updated) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, POST_NOT_FOUND);
        }
        log(request, user, "게시글 수정: " + describe(board, post.getPostNo(), title) + authorNote(post, user));
        Web.flash(request, false, Web.t(request, "board.flash.updated"));
        response.redirect(postUrl(board.getBoardNo(), post.getPostNo()));
    }

    /**
     * 게시글을 지우고 게시판 목록으로 보낸다. (POST /board/{boardNo}/{postNo}/delete)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void delete(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        Board board = loadBoard(request);
        final Post post = loadPost(request, board);
        if (!canDelete(post, user)) {
            throw HttpException.localized(HttpStatus.FORBIDDEN, "board.error.cannotDelete");
        }
        boolean deleted = context.getDatabase()
                .execute(conn -> Boolean.valueOf(PostDao.delete(conn, post.getPostNo()))).booleanValue();
        if (deleted) {
            log(request, user, "게시글 삭제: " + describe(board, post.getPostNo(), post.getTitle()) + authorNote(post, user));
            Web.flash(request, false, Web.t(request, "board.flash.deleted"));
        } else {
            Web.flash(request, true, Web.t(request, "board.flash.alreadyDeleted"));
        }
        response.redirect(boardUrl(board.getBoardNo()));
    }

    /**
     * 주소의 {boardNo} 로 게시판을 찾는다.
     *
     * @param request 요청
     * @return 게시판
     * @throws Exception 번호 형식이 틀렸거나 게시판이 없으면 404
     */
    private Board loadBoard(HttpRequest request) throws Exception {
        final long boardNo = parseNumber(request.getPathVariable("boardNo"), BOARD_NOT_FOUND);
        Board board = context.getDatabase().execute(conn -> BoardDao.findByNo(conn, boardNo));
        if (board == null) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, BOARD_NOT_FOUND);
        }
        return board;
    }

    /**
     * 주소의 {postNo} 로 게시글을 찾는다. 다른 게시판의 글이면 없는 것으로 본다.
     *
     * @param request 요청
     * @param board   주소의 게시판
     * @return 게시글 (본문 포함)
     * @throws Exception 번호 형식이 틀렸거나, 게시글이 없거나, 다른 게시판의 글이면 404
     */
    private Post loadPost(HttpRequest request, Board board) throws Exception {
        final long postNo = parseNumber(request.getPathVariable("postNo"), POST_NOT_FOUND);
        Post post = context.getDatabase().execute(conn -> PostDao.findByNo(conn, postNo));
        if (post == null || post.getBoardNo() != board.getBoardNo()) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, POST_NOT_FOUND);
        }
        return post;
    }

    /**
     * 주소의 번호 조각을 읽는다.
     *
     * @param text     번호 조각
     * @param notFound 형식이 틀렸을 때 보여줄 안내 문구의 키
     * @return 번호
     * @throws HttpException 형식이 틀린 경우 (404)
     */
    private static long parseNumber(String text, String notFound) {
        if (text == null || !text.matches(NUMBER_PATTERN)) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, notFound);
        }
        return Long.parseLong(text);
    }

    /**
     * 글을 쓸 수 없는 사용자이면 403 으로 막는다.
     *
     * @param board 게시판
     * @param user  사용자
     * @throws HttpException 글을 쓸 수 없는 경우 (403)
     */
    private static void requireWrite(Board board, User user) {
        if (!canWrite(board, user)) {
            throw HttpException.localized(HttpStatus.FORBIDDEN, "board.error.adminOnly");
        }
    }

    /**
     * 게시글을 고칠 수 없는 사용자이면 403 으로 막는다.
     *
     * @param board 게시판
     * @param post  게시글
     * @param user  사용자
     * @throws HttpException 고칠 수 없는 경우 (403)
     */
    private static void requireEdit(Board board, Post post, User user) {
        if (!canEdit(board, post, user)) {
            throw HttpException.localized(HttpStatus.FORBIDDEN, "board.error.cannotEdit");
        }
    }

    /**
     * 제목과 본문의 형식을 검사한다.
     *
     * @param title 제목 (앞뒤 공백을 지운 값)
     * @param body  본문 (줄바꿈을 정리한 값)
     * @return 규칙에 맞으면 null, 아니면 안내 문구
     */
    private static Msg checkInput(String title, String body) {
        Msg error = Validators.checkPostTitle(title);
        return error != null ? error : Validators.checkPostContent(body);
    }

    /**
     * 로그에 쓸 게시글 설명을 만든다.
     *
     * @param board  게시판
     * @param postNo 게시글 일련번호
     * @param title  제목
     * @return "게시판이름(#번호) 글 #번호 '제목'" 형식의 설명
     */
    private static String describe(Board board, long postNo, String title) {
        return board.getName() + "(#" + board.getBoardNo() + ") 글 #" + postNo + " '" + title + "'";
    }

    /**
     * 다른 사람의 글을 고치거나 지운 경우 로그에 덧붙일 작성자 정보를 만든다.
     *
     * @param post 게시글
     * @param user 작업한 사용자
     * @return 작성자 본인이면 빈 문자열, 아니면 " (작성자: 닉네임)"
     */
    private static String authorNote(Post post, User user) {
        return post.isAuthor(user.getUserNo()) ? "" : " (작성자: " + post.getAuthorDisplayName() + ")";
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
     * 화면에 보여줄 작성자 이름을 만든다.
     *
     * @param request 요청 (작성자가 삭제된 경우의 문구 언어)
     * @param post    게시글
     * @return 작성자 닉네임. 작성자가 삭제되었으면 "(삭제된 사용자)" 를 화면 언어로 쓴 것. (이스케이프 전)
     */
    private static String authorName(HttpRequest request, Post post) {
        return post.getAuthorNickname() == null ? Web.t(request, "common.deletedUser") : post.getAuthorNickname();
    }

    /**
     * 게시글 작업을 ADMIN 로그로 남긴다.
     *
     * @param request 요청
     * @param user    작업한 사용자
     * @param message 로그 문구
     */
    private void log(HttpRequest request, User user, String message) {
        context.getDbLogger().info(LogType.ADMIN, user.getUserId(), request.getRemoteAddress(), message);
    }

    /**
     * 글쓰기 또는 수정 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param board    게시판
     * @param post     고칠 게시글. 새 글이면 null.
     * @param error    보여줄 오류 문구. 없으면 null.
     * @param title    제목 입력칸에 채울 값
     * @param body     본문 입력칸에 채울 값
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void renderForm(HttpRequest request, HttpResponse response, Board board, Post post, String error,
            String title, String body) throws Exception {
        String listUrl = boardUrl(board.getBoardNo());
        boolean isNew = post == null;
        String postUrl = isNew ? null : postUrl(board.getBoardNo(), post.getPostNo());
        String heading = Web.t(request, isNew ? "board.form.newTitle" : "board.form.editTitle");
        String content = Template.load(FORM_TEMPLATE).render(Values.of(
                "heading", heading,
                "listUrl", listUrl,
                "boardName", board.getName(),
                "alert", Layout.alert(true, error),
                "action", isNew ? listUrl + "/new" : postUrl + "/edit",
                "csrf", Web.csrfToken(request),
                "title", title,
                "content", body,
                "submit", Web.t(request, isNew ? "board.form.submitNew" : "board.form.submitEdit"),
                "cancelUrl", isNew ? listUrl : postUrl), Web.lang(request));
        response.sendHtml(layout.page(request, heading + " - " + board.getName(), content));
    }
}
