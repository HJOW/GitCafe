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

    /** 화면 제목. */
    private static final String TITLE = "로그 조회";

    /** 로그를 찾을 수 없을 때의 안내 문구. */
    private static final String NOT_FOUND = "로그를 찾을 수 없습니다.";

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

        StringBuilder sb = new StringBuilder(8192);
        sb.append("<section class=\"gc-card\"><h2>검색 조건</h2>")
                .append("<form method=\"get\" action=\"").append(PATH).append("\" class=\"gc-form gc-filter\">")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">유형</span><select name=\"type\">")
                .append(option("", "전체", search.getType() == null));
        for (LogType type : LogType.values()) {
            sb.append(option(type.name(), type.getLabel() + " (" + type.name() + ")", type == search.getType()));
        }
        sb.append("</select></label><label class=\"gc-field\"><span class=\"gc-label\">심각도</span><select name=\"level\">")
                .append(option("", "전체", search.getLevel() == null));
        for (LogLevel level : LogLevel.values()) {
            sb.append(option(level.name(), level.name(), level == search.getLevel()));
        }
        sb.append("</select></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">시작일</span><input type=\"date\" name=\"from\" value=\"")
                .append(search.getFrom() == null ? "" : search.getFrom().toString()).append("\"></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">종료일</span><input type=\"date\" name=\"to\" value=\"")
                .append(search.getTo() == null ? "" : search.getTo().toString()).append("\"></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">키워드</span><input type=\"text\" name=\"q\" value=\"")
                .append(Html.escape(search.getKeyword())).append("\" maxlength=\"").append(LogSearch.MAX_KEYWORD_LENGTH)
                .append("\" placeholder=\"메시지, 사용자 ID, IP\"></label>")
                .append("<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">조회</button>")
                .append("<a class=\"gc-button gc-button-secondary\" href=\"").append(PATH).append("\">초기화</a></div></form></section>");

        sb.append("<section class=\"gc-card\"><h2>로그 <span class=\"gc-muted gc-small\">").append(total).append("건</span></h2>");
        if (entries.isEmpty()) {
            sb.append("<p class=\"gc-muted\">조건에 맞는 로그가 없습니다.</p>");
        } else {
            sb.append("<table class=\"gc-table gc-log-table\"><thead><tr><th class=\"gc-col-date\">일시</th><th>유형</th>")
                    .append("<th>심각도</th><th>사용자</th><th>IP</th><th>메시지</th></tr></thead><tbody>");
            for (LogEntry entry : entries) {
                sb.append("<tr><td class=\"gc-col-date\">").append(Html.escape(Dates.formatSeconds(entry.getCreatedAt())))
                        .append("</td><td>").append(Html.escape(typeLabel(entry.getType()))).append("</td><td>")
                        .append(levelBadge(entry.getLevel())).append("</td><td>").append(Html.escape(nullToEmpty(entry.getUserId())))
                        .append("</td><td>").append(Html.escape(nullToEmpty(entry.getClientIp())))
                        .append("</td><td class=\"gc-log-message\"><a href=\"")
                        .append(Html.escape(detailUrl(entry.getLogNo(), filter, paging.getPage()))).append("\">")
                        .append(Html.escape(entry.getMessage().isEmpty() ? "(내용 없음)" : entry.getMessage())).append("</a>");
                if (entry.hasDetail()) {
                    sb.append(' ').append(AdminPages.badge("상세", "muted"));
                }
                sb.append("</td></tr>");
            }
            sb.append("</tbody></table>");
        }
        sb.append(paging.html(request, page -> listUrl(filter, page))).append("</section>");
        String alert = notices.isEmpty() ? "" : Layout.alert(true, String.join(" ", notices));
        AdminPages.render(layout, request, response, PATH, TITLE, alert, sb.toString());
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
            throw new HttpException(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        LogSearch search = parseSearch(request, new ArrayList<String>());
        String back = listUrl(filterQuery(search), Math.max(1, pageParam(request)));
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<p class=\"gc-small\"><a href=\"").append(Html.escape(back)).append("\">로그 목록으로</a></p>")
                .append("<section class=\"gc-card\"><h2>로그 #").append(entry.getLogNo()).append("</h2>")
                .append("<table class=\"gc-table gc-info-table\"><tbody>")
                .append(row("일시", Html.escape(Dates.formatSeconds(entry.getCreatedAt()))))
                .append(row("유형", Html.escape(typeLabel(entry.getType()) + " (" + entry.getType() + ")")))
                .append(row("심각도", levelBadge(entry.getLevel())))
                .append(row("사용자", Html.escape(nullToEmpty(entry.getUserId()))))
                .append(row("IP", Html.escape(nullToEmpty(entry.getClientIp()))))
                .append(row("메시지", "<span class=\"gc-log-message\">" + Html.escape(entry.getMessage()) + "</span>"))
                .append("</tbody></table>");
        if (entry.getDetail() != null) {
            sb.append("<h3 class=\"gc-subtitle\">상세 내용</h3><pre class=\"gc-code gc-log-detail\"><code>")
                    .append(Html.escape(entry.getDetail())).append("</code></pre>");
        }
        sb.append("</section>");
        AdminPages.render(layout, request, response, PATH, TITLE + " - #" + entry.getLogNo(), "", sb.toString());
    }

    /**
     * 요청의 쿼리에서 검색 조건을 읽는다.
     *
     * @param request 요청
     * @param notices 무시한 조건이 있으면 안내 문구를 담을 목록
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
        LocalDate from = parseDate(Web.query(request, "from"), "시작일", notices);
        LocalDate to = parseDate(Web.query(request, "to"), "종료일", notices);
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
     * @param text    입력 값
     * @param label   안내 문구에 쓸 항목 이름
     * @param notices 형식이 틀렸을 때 안내 문구를 담을 목록
     * @return 날짜. 비어 있거나 형식이 틀리면 null.
     */
    private static LocalDate parseDate(String text, String label, List<String> notices) {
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
        notices.add(label + " 형식이 올바르지 않아 무시했습니다. (예: 2026-11-30)");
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
     * @param label     항목 이름 (HTML 특수문자가 없는 고정 글자)
     * @param valueHtml 값 HTML (이미 이스케이프한 것)
     * @return 표 줄 HTML
     */
    private static String row(String label, String valueHtml) {
        return "<tr><th>" + label + "</th><td>" + valueHtml + "</td></tr>";
    }

    /**
     * 로그 유형 이름을 화면 표시 이름으로 바꾼다.
     *
     * @param type 유형 이름 (AUTH 등)
     * @return 화면 표시 이름. 알 수 없는 유형이면 이름 그대로.
     */
    private static String typeLabel(String type) {
        for (LogType candidate : LogType.values()) {
            if (candidate.name().equals(type)) {
                return candidate.getLabel();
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
