package org.duckdns.hjow.gitcafe.web.admin;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.Database;
import org.duckdns.hjow.gitcafe.db.LogDao;
import org.duckdns.hjow.gitcafe.db.LogEntry;
import org.duckdns.hjow.gitcafe.db.LogSearch;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.http.UrlCodec;
import org.duckdns.hjow.gitcafe.log.LogLevel;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Paging;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 관리 &gt; 로그 조회 화면을 처리하는 핸들러. DB 에 기록된 로그(GC_LOG)만 보여준다. (파일 로그는 보여주지 않는다)
 * 마스터 관리자만 쓸 수 있다.
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /admin/logs : 검색 조건과 로그 목록 ({@link #list}). 한 쪽에 {@link #PAGE_SIZE} 건, 늦게 기록된 것부터.</li>
 *   <li>GET /admin/logs/{logNo} : 로그 한 건의 상세 내용 (스택 트레이스 등) ({@link #detail})</li>
 * </ul>
 *
 * <p>검색 조건은 쿼리로 받는다: type(유형), level(심각도), from, to(yyyy-MM-dd 기간, 양쪽 포함), q(키워드), page(쪽).
 * 알 수 없는 유형과 심각도는 "전체" 로, 형식이 틀린 날짜는 무시하고 안내한다. 시작일이 종료일보다 늦으면 둘을 바꾼다.
 * 상세 화면 주소에도 같은 조건을 붙여 목록으로 돌아갈 때 조건이 유지되게 한다.</p>
 */
public final class AdminLogHandler {

    /** 로그 조회 화면 주소. */
    static final String PATH = "/admin/logs";

    /** 로그 목록 한 쪽에 보여줄 건수. */
    public static final int PAGE_SIZE = 50;

    /** 화면 제목의 문구 키. */
    private static final String TITLE = "admin.logs.title";

    /** 로그를 찾을 수 없을 때의 안내 문구 키. */
    private static final String NOT_FOUND = "admin.logs.notFound";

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
    public AdminLogHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 검색 조건과 로그 목록을 보낸다. (GET /admin/logs)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void list(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        List<String> notices = new ArrayList<String>();
        final LogSearch search = parseSearch(request, notices);
        Database db = context.getDatabase();
        long total = db.execute(conn -> Long.valueOf(LogDao.count(conn, search))).longValue();
        final Paging paging = Paging.of(Web.query(request, "page"), PAGE_SIZE, total);
        List<LogEntry> entries = db.execute(conn -> LogDao.list(conn, search, paging.getOffset(), PAGE_SIZE));
        final String filter = filterQuery(search);

        String all = Web.t(request, "admin.logs.all");
        StringBuilder sb = new StringBuilder(8192);
        sb.append("<section class=\"gc-card\"><h2>").append(AdminPages.t(request, "admin.logs.search.title")).append("</h2>")
                .append("<form method=\"get\" action=\"").append(PATH).append("\" class=\"gc-form gc-filter\">")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(AdminPages.t(request, "admin.logs.col.type"))
                .append("</span><select name=\"type\">")
                .append(option("", all, search.getType() == null));
        for (LogType type : LogType.values()) {
            sb.append(option(type.name(), Web.label(request, type) + " (" + type.name() + ")", type == search.getType()));
        }
        sb.append("</select></label><label class=\"gc-field\"><span class=\"gc-label\">")
                .append(AdminPages.t(request, "admin.logs.col.level")).append("</span><select name=\"level\">")
                .append(option("", all, search.getLevel() == null));
        for (LogLevel level : LogLevel.values()) {
            sb.append(option(level.name(), level.name(), level == search.getLevel()));
        }
        sb.append("</select></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(AdminPages.t(request, "admin.logs.field.from"))
                .append("</span><input type=\"date\" name=\"from\" value=\"")
                .append(search.getFrom() == null ? "" : search.getFrom().toString()).append("\"></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(AdminPages.t(request, "admin.logs.field.to"))
                .append("</span><input type=\"date\" name=\"to\" value=\"")
                .append(search.getTo() == null ? "" : search.getTo().toString()).append("\"></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(AdminPages.t(request, "admin.logs.field.keyword"))
                .append("</span><input type=\"text\" name=\"q\" value=\"")
                .append(Html.escape(search.getKeyword())).append("\" maxlength=\"").append(LogSearch.MAX_KEYWORD_LENGTH)
                .append("\" placeholder=\"").append(AdminPages.t(request, "admin.logs.field.keywordPlaceholder")).append("\"></label>")
                .append("<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">")
                .append(AdminPages.t(request, "admin.logs.search.submit")).append("</button>")
                .append("<a class=\"gc-button gc-button-secondary\" href=\"").append(PATH).append("\">")
                .append(AdminPages.t(request, "admin.logs.search.reset")).append("</a></div></form></section>");

        sb.append("<section class=\"gc-card\"><h2>").append(AdminPages.t(request, "admin.logs.listTitle"))
                .append(" <span class=\"gc-muted gc-small\">").append(AdminPages.t(request, "admin.logs.count", total))
                .append("</span></h2>");
        if (entries.isEmpty()) {
            sb.append("<p class=\"gc-muted\">").append(AdminPages.t(request, "admin.logs.empty")).append("</p>");
        } else {
            sb.append("<table class=\"gc-table gc-log-table\"><thead><tr><th class=\"gc-col-date\">")
                    .append(AdminPages.t(request, "admin.logs.col.date")).append("</th><th>")
                    .append(AdminPages.t(request, "admin.logs.col.type")).append("</th><th>")
                    .append(AdminPages.t(request, "admin.logs.col.level")).append("</th><th>")
                    .append(AdminPages.t(request, "admin.logs.col.user")).append("</th><th>")
                    .append(AdminPages.t(request, "admin.logs.col.ip")).append("</th><th>")
                    .append(AdminPages.t(request, "admin.logs.col.message")).append("</th></tr></thead><tbody>");
            String noMessage = Web.t(request, "admin.logs.noMessage");
            String hasDetail = Web.t(request, "admin.logs.hasDetail");
            for (LogEntry entry : entries) {
                sb.append("<tr><td class=\"gc-col-date\">").append(Html.escape(Dates.formatSeconds(entry.getCreatedAt())))
                        .append("</td><td>").append(Html.escape(typeLabel(request, entry.getType()))).append("</td><td>")
                        .append(levelBadge(entry.getLevel())).append("</td><td>").append(Html.escape(nullToEmpty(entry.getUserId())))
                        .append("</td><td>").append(Html.escape(nullToEmpty(entry.getClientIp())))
                        .append("</td><td class=\"gc-log-message\"><a href=\"")
                        .append(Html.escape(detailUrl(entry.getLogNo(), filter, paging.getPage()))).append("\">")
                        .append(Html.escape(entry.getMessage().isEmpty() ? noMessage : entry.getMessage())).append("</a>");
                if (entry.hasDetail()) {
                    sb.append(' ').append(AdminPages.badge(hasDetail, "muted"));
                }
                sb.append("</td></tr>");
            }
            sb.append("</tbody></table>");
        }
        sb.append(paging.html(request, page -> listUrl(filter, page))).append("</section>");
        String alert = notices.isEmpty() ? "" : Layout.alert(true, String.join(" ", notices));
        AdminPages.render(layout, request, response, PATH, Web.t(request, TITLE), alert, sb.toString());
    }

    /**
     * 로그 한 건의 상세 내용을 보낸다. (GET /admin/logs/{logNo})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void detail(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        final long logNo = AdminPages.parseNumber(request.getPathVariable("logNo"), NOT_FOUND);
        LogEntry entry = context.getDatabase().execute(conn -> LogDao.findByNo(conn, logNo));
        if (entry == null) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        LogSearch search = parseSearch(request, new ArrayList<String>());
        String back = listUrl(filterQuery(search), Math.max(1, pageParam(request)));
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<p class=\"gc-small\"><a href=\"").append(Html.escape(back)).append("\">")
                .append(AdminPages.t(request, "admin.logs.backToList")).append("</a></p>")
                .append("<section class=\"gc-card\"><h2>").append(AdminPages.t(request, "admin.logs.detailTitle", entry.getLogNo()))
                .append("</h2><table class=\"gc-table gc-info-table\"><tbody>")
                .append(row(request, "admin.logs.col.date", Html.escape(Dates.formatSeconds(entry.getCreatedAt()))))
                .append(row(request, "admin.logs.col.type",
                        Html.escape(typeLabel(request, entry.getType()) + " (" + entry.getType() + ")")))
                .append(row(request, "admin.logs.col.level", levelBadge(entry.getLevel())))
                .append(row(request, "admin.logs.col.user", Html.escape(nullToEmpty(entry.getUserId()))))
                .append(row(request, "admin.logs.col.ip", Html.escape(nullToEmpty(entry.getClientIp()))))
                .append(row(request, "admin.logs.col.message",
                        "<span class=\"gc-log-message\">" + Html.escape(entry.getMessage()) + "</span>"))
                .append("</tbody></table>");
        if (entry.getDetail() != null) {
            sb.append("<h3 class=\"gc-subtitle\">").append(AdminPages.t(request, "admin.logs.detail"))
                    .append("</h3><pre class=\"gc-code gc-log-detail\"><code>")
                    .append(Html.escape(entry.getDetail())).append("</code></pre>");
        }
        sb.append("</section>");
        AdminPages.render(layout, request, response, PATH, Web.t(request, TITLE) + " - #" + entry.getLogNo(), "", sb.toString());
    }

    /**
     * 요청의 쿼리에서 검색 조건을 읽는다.
     *
     * @param request 요청
     * @param notices 무시한 조건이 있으면 안내 문구(화면 언어, 이스케이프 전)를 담을 목록
     * @return 검색 조건
     */
    static LogSearch parseSearch(HttpRequest request, List<String> notices) {
        LogType type = null;
        String typeText = Web.query(request, "type");
        for (LogType candidate : LogType.values()) {
            if (candidate.name().equals(typeText)) {
                type = candidate;
            }
        }
        LogLevel level = null;
        String levelText = Web.query(request, "level");
        for (LogLevel candidate : LogLevel.values()) {
            if (candidate.name().equals(levelText)) {
                level = candidate;
            }
        }
        LocalDate from = parseDate(request, Web.query(request, "from"), "admin.logs.error.badFrom", notices);
        LocalDate to = parseDate(request, Web.query(request, "to"), "admin.logs.error.badTo", notices);
        if (from != null && to != null && from.isAfter(to)) {
            LocalDate swap = from;
            from = to;
            to = swap;
        }
        return new LogSearch(type, level, from, to, Web.query(request, "q"));
    }

    /**
     * yyyy-MM-dd 형식의 날짜를 읽는다.
     *
     * @param request   요청 (안내 문구 언어)
     * @param text      입력 값
     * @param noticeKey 형식이 틀렸을 때 보여줄 안내 문구의 키
     * @param notices   형식이 틀렸을 때 안내 문구를 담을 목록
     * @return 날짜. 비어 있거나 형식이 틀리면 null.
     */
    private static LocalDate parseDate(HttpRequest request, String text, String noticeKey, List<String> notices) {
        String value = text == null ? "" : text.trim();
        if (value.isEmpty()) {
            return null;
        }
        try {
            if (value.length() == 10) {
                return LocalDate.parse(value);
            }
        } catch (DateTimeParseException e) {
            // 아래에서 안내한다.
        }
        notices.add(Web.t(request, noticeKey));
        return null;
    }

    /**
     * 쿼리의 쪽 번호를 읽는다.
     *
     * @param request 요청
     * @return 쪽 번호. 없거나 숫자가 아니면 1.
     */
    private static int pageParam(HttpRequest request) {
        Integer page = Validators.parseInt(Web.query(request, "page"));
        return page == null ? 1 : page.intValue();
    }

    /**
     * 검색 조건을 쿼리 문자열로 만든다. (쪽 번호 제외)
     *
     * @param search 검색 조건
     * @return "type=..&amp;level=.." 형식의 인코딩된 쿼리. 조건이 없으면 빈 문자열.
     */
    static String filterQuery(LogSearch search) {
        StringBuilder sb = new StringBuilder(128);
        appendParam(sb, "type", search.getType() == null ? "" : search.getType().name());
        appendParam(sb, "level", search.getLevel() == null ? "" : search.getLevel().name());
        appendParam(sb, "from", search.getFrom() == null ? "" : search.getFrom().toString());
        appendParam(sb, "to", search.getTo() == null ? "" : search.getTo().toString());
        appendParam(sb, "q", search.getKeyword());
        return sb.toString();
    }

    /**
     * 값이 있으면 쿼리 파라미터 하나를 덧붙인다.
     *
     * @param sb    덧붙일 대상
     * @param name  이름
     * @param value 값. 비어 있으면 덧붙이지 않는다.
     */
    private static void appendParam(StringBuilder sb, String name, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        if (sb.length() > 0) {
            sb.append('&');
        }
        sb.append(name).append('=').append(UrlCodec.encode(value));
    }

    /**
     * 로그 목록 주소를 만든다.
     *
     * @param filter 인코딩된 검색 조건 쿼리
     * @param page   쪽 번호
     * @return /admin/logs?조건&amp;page=쪽
     */
    private static String listUrl(String filter, int page) {
        return PATH + "?" + (filter.isEmpty() ? "" : filter + "&") + "page=" + page;
    }

    /**
     * 로그 상세 주소를 만든다. 목록으로 돌아갈 때 쓰도록 검색 조건과 쪽 번호를 붙인다.
     *
     * @param logNo  로그 일련번호
     * @param filter 인코딩된 검색 조건 쿼리
     * @param page   지금 쪽 번호
     * @return /admin/logs/{logNo}?조건&amp;page=쪽
     */
    private static String detailUrl(long logNo, String filter, int page) {
        return PATH + "/" + logNo + "?" + (filter.isEmpty() ? "" : filter + "&") + "page=" + page;
    }

    /**
     * 선택 상자의 항목 HTML 을 만든다.
     *
     * @param value    값
     * @param label    보여줄 글자
     * @param selected 선택해 둘지 여부
     * @return 항목 HTML
     */
    private static String option(String value, String label, boolean selected) {
        return "<option value=\"" + Html.escape(value) + "\"" + (selected ? " selected" : "") + ">" + Html.escape(label) + "</option>";
    }

    /**
     * 상세 표의 한 줄 HTML 을 만든다.
     *
     * @param request   요청 (항목 이름 언어)
     * @param labelKey  항목 이름의 문구 키 (자동 이스케이프)
     * @param valueHtml 값 HTML (이미 이스케이프한 것)
     * @return 표 줄 HTML
     */
    private static String row(HttpRequest request, String labelKey, String valueHtml) {
        return "<tr><th>" + AdminPages.t(request, labelKey) + "</th><td>" + valueHtml + "</td></tr>";
    }

    /**
     * 로그 유형 이름을 화면 표시 이름으로 바꾼다.
     *
     * @param request 요청 (표시 이름 언어)
     * @param type    유형 이름 (AUTH 등)
     * @return 화면 표시 이름. 알 수 없는 유형이면 이름 그대로.
     */
    private static String typeLabel(HttpRequest request, String type) {
        for (LogType candidate : LogType.values()) {
            if (candidate.name().equals(type)) {
                return Web.label(request, candidate);
            }
        }
        return nullToEmpty(type);
    }

    /**
     * 심각도를 꼬리표 HTML 로 만든다.
     *
     * @param level 심각도 이름 (INFO, WARN, ERROR)
     * @return 꼬리표 HTML
     */
    private static String levelBadge(String level) {
        String style = "muted";
        if (LogLevel.WARN.name().equals(level)) {
            style = "warn";
        } else if (LogLevel.ERROR.name().equals(level)) {
            style = "danger";
        }
        return AdminPages.badge(nullToEmpty(level), style);
    }

    /**
     * null 을 빈 문자열로 바꾼다.
     *
     * @param text 문자열. null 일 수 있다.
     * @return null 이면 빈 문자열, 아니면 그대로
     */
    private static String nullToEmpty(String text) {
        return text == null ? "" : text;
    }
}
