package org.duckdns.hjow.gitcafe.web;

import java.util.function.IntFunction;

import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 목록 화면의 쪽 나누기(페이징) 계산과 쪽 이동 링크 HTML 을 만드는 클래스. 게시판 목록과 로그 조회 화면이 쓴다.
 *
 * <p>사용법</p>
 * <pre>
 * long total = ...;                                     // 전체 건수
 * Paging paging = Paging.of(Web.query(request, "page"), 20, total);
 * List&lt;Post&gt; posts = PostDao.listPage(conn, boardNo, paging.getOffset(), paging.getPageSize());
 * String pagerHtml = paging.html(request, page -&gt; "/board/1?page=" + page);
 * </pre>
 *
 * <p>쪽 번호는 1부터 시작한다. 잘못된 값이나 범위를 벗어난 값은 가장 가까운 쪽으로 바로잡는다.</p>
 */
public final class Paging {

    /** 쪽 이동 링크에서 현재 쪽 앞뒤로 보여줄 쪽 번호 수. */
    private static final int WINDOW = 4;

    /** 현재 쪽 번호 (1부터). */
    private final int page;

    /** 한 쪽에 보여줄 건수. */
    private final int pageSize;

    /** 전체 건수. */
    private final long total;

    /** 전체 쪽 수. 건수가 0 이어도 1 이다. */
    private final int totalPages;

    /**
     * 쪽 나누기 결과를 만든다. {@link #of(String, int, long)} 로 만든다.
     *
     * @param page       현재 쪽 번호 (1 ~ totalPages)
     * @param pageSize   한 쪽에 보여줄 건수
     * @param total      전체 건수
     * @param totalPages 전체 쪽 수
     */
    private Paging(int page, int pageSize, long total, int totalPages) {
        this.page = page;
        this.pageSize = pageSize;
        this.total = total;
        this.totalPages = totalPages;
    }

    /**
     * 쿼리로 받은 쪽 번호와 전체 건수로 쪽 나누기를 계산한다.
     *
     * @param pageParam 쪽 번호 입력 값. 비어 있거나 숫자가 아니면 1쪽.
     * @param pageSize  한 쪽에 보여줄 건수 (1 이상)
     * @param total     전체 건수
     * @return 쪽 나누기 결과. 쪽 번호는 1 ~ 전체 쪽 수로 바로잡힌다.
     */
    public static Paging of(String pageParam, int pageSize, long total) {
        int size = Math.max(1, pageSize);
        long count = Math.max(0, total);
        long pages = Math.max(1, (count + size - 1) / size);
        int totalPages = pages > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) pages;
        Integer requested = Validators.parseInt(pageParam);
        int page = requested == null ? 1 : requested.intValue();
        page = Math.min(Math.max(1, page), totalPages);
        return new Paging(page, size, count, totalPages);
    }

    /**
     * 현재 쪽 번호를 반환한다.
     *
     * @return 현재 쪽 번호 (1부터)
     */
    public int getPage() {
        return page;
    }

    /**
     * 한 쪽에 보여줄 건수를 반환한다.
     *
     * @return 한 쪽 건수
     */
    public int getPageSize() {
        return pageSize;
    }

    /**
     * 전체 건수를 반환한다.
     *
     * @return 전체 건수
     */
    public long getTotal() {
        return total;
    }

    /**
     * 전체 쪽 수를 반환한다.
     *
     * @return 전체 쪽 수 (1 이상)
     */
    public int getTotalPages() {
        return totalPages;
    }

    /**
     * 현재 쪽의 첫 항목 앞에서 건너뛸 건수를 반환한다. DB 조회의 OFFSET 에 쓴다.
     *
     * @return 건너뛸 건수
     */
    public int getOffset() {
        long offset = (long) (page - 1) * pageSize;
        return offset > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) offset;
    }

    /**
     * 현재 쪽에서 index 번째(0부터) 항목의 화면 표시 번호를 계산한다. 가장 최근 항목이 가장 큰 번호이다.
     *
     * @param index 현재 쪽 안에서의 순서 (0부터)
     * @return 표시 번호 (전체 건수 - 앞선 항목 수)
     */
    public long displayNumber(int index) {
        return total - getOffset() - index;
    }

    /**
     * 쪽 이동 링크 HTML 을 만든다. 쪽이 하나뿐이면 빈 문자열을 반환한다.
     *
     * @param request    요청 (링크 글자의 화면 언어를 정하는 데 쓴다)
     * @param urlForPage 쪽 번호로 그 쪽의 주소를 만드는 함수. 결과는 이미 인코딩된 주소여야 한다. (HTML 이스케이프는 이 메소드가 한다)
     * @return 쪽 이동 링크 HTML
     */
    public String html(HttpRequest request, IntFunction<String> urlForPage) {
        if (totalPages <= 1) {
            return "";
        }
        StringBuilder sb = new StringBuilder(512);
        sb.append("<nav class=\"gc-pager\" aria-label=\"").append(Html.escape(Web.t(request, "common.pager.label"))).append("\">");
        if (page > 1) {
            link(sb, urlForPage, 1, Web.t(request, "common.pager.first"));
            link(sb, urlForPage, page - 1, Web.t(request, "common.pager.prev"));
        }
        int start = Math.max(1, page - WINDOW);
        int end = Math.min(totalPages, page + WINDOW);
        for (int i = start; i <= end; i++) {
            if (i == page) {
                sb.append("<strong class=\"gc-pager-current\" aria-current=\"page\">").append(i).append("</strong>");
            } else {
                link(sb, urlForPage, i, String.valueOf(i));
            }
        }
        if (page < totalPages) {
            link(sb, urlForPage, page + 1, Web.t(request, "common.pager.next"));
            link(sb, urlForPage, totalPages, Web.t(request, "common.pager.last"));
        }
        sb.append("</nav>");
        return sb.toString();
    }

    /**
     * 쪽 링크 하나를 덧붙인다.
     *
     * @param sb         덧붙일 대상
     * @param urlForPage 쪽 주소를 만드는 함수
     * @param target     이동할 쪽 번호
     * @param label      링크 글자 (이스케이프 전)
     */
    private static void link(StringBuilder sb, IntFunction<String> urlForPage, int target, String label) {
        sb.append("<a href=\"").append(Html.escape(urlForPage.apply(target)))
                .append("\">").append(Html.escape(label)).append("</a>");
    }
}
