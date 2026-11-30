package org.duckdns.hjow.gitcafe.web;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.Board;
import org.duckdns.hjow.gitcafe.db.BoardDao;
import org.duckdns.hjow.gitcafe.db.Post;
import org.duckdns.hjow.gitcafe.db.PostDao;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.web.view.Markdown;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 로그인 직후 화면("/")을 보여주는 핸들러. 로그인하지 않은 요청은 {@link LoginRequiredFilter} 가 먼저 로그인 화면으로 보낸다.
 *
 * <p>공지사항 게시판(시스템 게시판)에서 가장 최근에 등록된 게시글을 공지사항 문구로 보여준다.
 * 게시글이 없으면 빈 공간으로 둔다. (PROGRESS.md 1.3 절, 2.4 절)</p>
 */
public final class HomeHandler implements HttpHandler {

    /** 로그인 직후 화면 템플릿 파일 이름. */
    private static final String HOME_TEMPLATE = "home.html";

    /** 공지사항을 조회하는 데 쓰는 실행 환경. */
    private final GitCafeContext context;

    /** 공통 화면 틀. */
    private final Layout layout;

    /**
     * 핸들러를 만든다.
     *
     * @param context GitCafe 실행 환경
     * @param layout  공통 화면 틀
     */
    public HomeHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 로그인 직후 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    @Override
    public void handle(HttpRequest request, HttpResponse response) throws Exception {
        Web.requireUser(request);
        Post notice = context.getDatabase().execute(conn -> {
            Board board = BoardDao.findSystemBoard(conn);
            return board == null ? null : PostDao.findLatest(conn, board.getBoardNo());
        });
        String content;
        if (notice == null) {
            content = "<div class=\"gc-notice-empty\"></div>";
        } else {
            content = Template.load(HOME_TEMPLATE).render(Values.of(
                    "boardNo", String.valueOf(notice.getBoardNo()),
                    "postNo", String.valueOf(notice.getPostNo()),
                    "title", notice.getTitle(),
                    "body", Markdown.renderPost(notice.getContent()),
                    "author", notice.getAuthorNickname() == null ? Web.t(request, "common.deletedUser")
                            : notice.getAuthorNickname(),
                    "date", Dates.format(notice.getCreatedAt())), Web.lang(request));
        }
        response.sendHtml(layout.page(request, Web.t(request, "common.home.title"), content));
    }
}
