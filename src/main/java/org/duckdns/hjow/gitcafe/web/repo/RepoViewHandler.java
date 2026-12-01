package org.duckdns.hjow.gitcafe.web.repo;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.git.RepoBrowser;
import org.duckdns.hjow.gitcafe.git.RepoBrowser.EntryType;
import org.duckdns.hjow.gitcafe.git.RepoBrowser.FileContent;
import org.duckdns.hjow.gitcafe.git.RepoBrowser.Head;
import org.duckdns.hjow.gitcafe.git.RepoBrowser.TreeItem;
import org.duckdns.hjow.gitcafe.git.RepoStorage;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.http.UrlCodec;
import org.duckdns.hjow.gitcafe.util.Dates;
import org.duckdns.hjow.gitcafe.util.Sizes;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;
import org.duckdns.hjow.gitcafe.web.view.Markdown;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;
import org.eclipse.jgit.lib.Repository;

/**
 * 저장소 페이지를 보여주는 핸들러. 기본 브랜치(HEAD)의 내용만 보여준다. (PROGRESS.md 1.3 절)
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /repo/{id} : 저장소 페이지 ({@link #root}) — 제목과 설정 버튼(소유자만), 최상위 파일 목록, clone 주소, README.md</li>
 *   <li>GET /repo/{id}/tree/{path*} : 폴더 ({@link #tree}). 파일 경로이면 파일 화면으로 보낸다.</li>
 *   <li>GET /repo/{id}/blob/{path*} : 파일 내용 ({@link #blob}). 폴더 경로이면 폴더 화면으로 보낸다.
 *       바이너리 파일이나 1MB 를 넘는 파일은 내용 대신 안내 문구를 보여준다.</li>
 *   <li>GET /repo/{id}/raw/{path*} : 이미지 파일 원본 ({@link #raw}). README 안의 상대 경로 이미지를 보여주는 데 쓴다.
 *       브라우저가 실행할 수 있는 형식(HTML, SVG 등)은 내려보내지 않는다.</li>
 * </ul>
 *
 * <p>모든 화면은 읽기 권한(소유자, 읽기 전용, 푸시 허용, 마스터)이 있어야 하며, 없으면 403 이다.
 * 경로는 HTTP 서버가 이미 정리한 값(".." 없음)이며, 저장소 안의 경로로만 쓰인다.</p>
 */
public final class RepoViewHandler {

    /** 저장소 화면 틀 템플릿. */
    private static final String TEMPLATE = "repo.html";

    /** README 로 인정하는 파일 이름. 이 이름이 없으면 대소문자만 다른 이름(readme.md 등)을 찾는다. */
    private static final String README = "README.md";

    /** 파일을 찾을 수 없을 때의 안내 문구 키. */
    private static final String FILE_NOT_FOUND = "repo.error.fileNotFound";

    /** 이미지 원본으로 내려보내는 최대 크기. (10MB) */
    private static final int MAX_RAW_BYTES = 10 * 1024 * 1024;

    /** 원본으로 내려보낼 수 있는 이미지 확장자 → Content-Type. 브라우저가 스크립트를 실행할 수 있는 SVG 는 넣지 않는다. */
    private static final Map<String, String> RAW_TYPES = new HashMap<String, String>();

    static {
        RAW_TYPES.put("png", "image/png");
        RAW_TYPES.put("jpg", "image/jpeg");
        RAW_TYPES.put("jpeg", "image/jpeg");
        RAW_TYPES.put("gif", "image/gif");
        RAW_TYPES.put("webp", "image/webp");
        RAW_TYPES.put("bmp", "image/bmp");
        RAW_TYPES.put("ico", "image/x-icon");
    }

    /** 폴더 아이콘 (SVG). */
    private static final String ICON_DIR = "<svg class=\"gc-icon\" viewBox=\"0 0 16 16\" aria-hidden=\"true\">"
            + "<path fill=\"currentColor\" d=\"M1.5 2h4.3l1.5 1.5h7.2c.3 0 .5.2.5.5v9.5c0 .3-.2.5-.5.5h-13a.5.5 0 0 1-.5-.5v-11c0-.3.2-.5.5-.5z\"/></svg>";

    /** 파일 아이콘 (SVG). */
    private static final String ICON_FILE = "<svg class=\"gc-icon\" viewBox=\"0 0 16 16\" aria-hidden=\"true\">"
            + "<path fill=\"none\" stroke=\"currentColor\" d=\"M3.5 1.5h6l3 3v10h-9z M9.5 1.5v3h3\"/></svg>";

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
    public RepoViewHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 저장소 페이지를 보낸다. (GET /repo/{id})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void root(HttpRequest request, HttpResponse response) throws Exception {
        RepoPages.Loaded loaded = RepoPages.load(context, request);
        RepoInfo repo = loaded.getRepo();
        String cloneUrl = RepoPages.cloneUrl(context, request, repo);
        StringBuilder body = new StringBuilder(4096);
        try (Repository git = storage().open(repo.getRepoId())) {
            Head head = RepoBrowser.resolveHead(git);
            if (head == null) {
                body.append(emptyRepoHtml(request, repo, cloneUrl));
                body.append(cloneHtml(request, cloneUrl));
            } else {
                List<TreeItem> items = RepoBrowser.list(git, head, "");
                body.append("<section class=\"gc-card gc-files\">").append(headHtml(request, head))
                        .append(listingHtml(request, repo, "", items)).append("</section>");
                body.append(cloneHtml(request, cloneUrl));
                body.append(readmeHtml(git, head, repo, items));
            }
        }
        send(request, response, loaded, body.toString());
    }

    /**
     * 폴더 화면을 보낸다. (GET /repo/{id}/tree/{path*})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void tree(HttpRequest request, HttpResponse response) throws Exception {
        RepoPages.Loaded loaded = RepoPages.load(context, request);
        RepoInfo repo = loaded.getRepo();
        String path = request.getPathVariable("path");
        if (path == null || path.isEmpty()) {
            response.redirect(RepoPages.repoUrl(repo));
            return;
        }
        String body;
        try (Repository git = storage().open(repo.getRepoId())) {
            Head head = requireHead(git);
            EntryType type = RepoBrowser.typeOf(git, head, path);
            if (type == EntryType.FILE || type == EntryType.SYMLINK) {
                response.redirect(RepoPages.blobUrl(repo, path));
                return;
            }
            List<TreeItem> items = type == EntryType.DIRECTORY ? RepoBrowser.list(git, head, path) : null;
            if (items == null) {
                throw HttpException.localized(HttpStatus.NOT_FOUND, "repo.error.folderNotFound");
            }
            body = "<section class=\"gc-card gc-files\">" + headHtml(request, head)
                    + RepoPages.breadcrumb(request, repo, path) + listingHtml(request, repo, path, items) + "</section>";
        }
        send(request, response, loaded, body);
    }

    /**
     * 파일 화면을 보낸다. (GET /repo/{id}/blob/{path*})
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void blob(HttpRequest request, HttpResponse response) throws Exception {
        RepoPages.Loaded loaded = RepoPages.load(context, request);
        RepoInfo repo = loaded.getRepo();
        String path = request.getPathVariable("path");
        if (path == null || path.isEmpty()) {
            response.redirect(RepoPages.repoUrl(repo));
            return;
        }
        String body;
        try (Repository git = storage().open(repo.getRepoId())) {
            Head head = requireHead(git);
            EntryType type = RepoBrowser.typeOf(git, head, path);
            if (type == EntryType.DIRECTORY) {
                response.redirect(RepoPages.treeUrl(repo, path));
                return;
            }
            FileContent file = RepoBrowser.read(git, head, path, RepoBrowser.MAX_VIEW_BYTES);
            if (file == null) {
                throw HttpException.localized(HttpStatus.NOT_FOUND, FILE_NOT_FOUND);
            }
            body = "<section class=\"gc-card gc-files\">" + headHtml(request, head)
                    + RepoPages.breadcrumb(request, repo, path) + fileHtml(request, file) + "</section>";
        }
        send(request, response, loaded, body);
    }

    /**
     * 이미지 파일 원본을 보낸다. (GET /repo/{id}/raw/{path*}) 허용한 이미지 확장자가 아니면 404 이다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void raw(HttpRequest request, HttpResponse response) throws Exception {
        RepoPages.Loaded loaded = RepoPages.load(context, request);
        String path = request.getPathVariable("path");
        String contentType = path == null ? null : RAW_TYPES.get(extensionOf(path));
        if (contentType == null) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, "repo.error.rawImageOnly");
        }
        try (Repository git = storage().open(loaded.getRepo().getRepoId())) {
            Head head = requireHead(git);
            FileContent file = RepoBrowser.read(git, head, path, MAX_RAW_BYTES);
            if (file == null || file.getType() != EntryType.FILE || file.isTooLarge()) {
                throw HttpException.localized(HttpStatus.NOT_FOUND, FILE_NOT_FOUND);
            }
            response.send(contentType, file.getBytes());
        }
    }

    /**
     * 저장소 화면 틀에 본문을 넣어 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param loaded   저장소와 역할
     * @param bodyHtml 본문 HTML
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void send(HttpRequest request, HttpResponse response, RepoPages.Loaded loaded, String bodyHtml)
            throws Exception {
        RepoInfo repo = loaded.getRepo();
        String settings = loaded.getRole().isOwner()
                ? "<a class=\"gc-button gc-button-small gc-button-secondary\" href=\""
                        + RepoPages.settingsUrl(repo, "users") + "\">" + RepoPages.t(request, "repo.view.settings") + "</a>"
                : "";
        String description = repo.getDescription().isEmpty() ? ""
                : "<p class=\"gc-repo-desc\">" + Html.escape(repo.getDescription()) + "</p>";
        String content = Template.load(TEMPLATE).render(Values.of(
                "repoUrl", RepoPages.repoUrl(repo),
                "name", repo.getName(),
                "owner", repo.getOwnerNickname(),
                "repoId", repo.getRepoId(),
                "role", Web.label(request, loaded.getRole()),
                "settingsButton", settings,
                "description", description,
                "body", bodyHtml), Web.lang(request));
        response.sendHtml(layout.page(request, repo.getDisplayName(), content));
    }

    /**
     * 저장소 디렉토리 관리자를 반환한다.
     *
     * @return 저장소 디렉토리 관리자
     */
    private RepoStorage storage() {
        return context.getRepoStorage();
    }

    /**
     * 보여줄 커밋을 찾는다. 빈 저장소이면 404 로 끝낸다.
     *
     * @param git 열린 저장소
     * @return 보여줄 커밋
     * @throws Exception 저장소를 읽지 못했거나 빈 저장소인 경우
     */
    private static Head requireHead(Repository git) throws Exception {
        Head head = RepoBrowser.resolveHead(git);
        if (head == null) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, "repo.error.noCommits");
        }
        return head;
    }

    /**
     * 브랜치와 최신 커밋 정보 HTML 을 만든다.
     *
     * @param request 요청 (화면 언어)
     * @param head    보여줄 커밋
     * @return 커밋 정보 HTML
     */
    private static String headHtml(HttpRequest request, Head head) {
        return "<div class=\"gc-files-head\"><span class=\"gc-branch\">" + RepoPages.t(request, "repo.view.branch")
                + " <strong>" + Html.escape(head.getBranch())
                + "</strong></span><span class=\"gc-commit\"><code>" + Html.escape(head.getShortId()) + "</code> "
                + Html.escape(head.getShortMessage()) + "</span><span class=\"gc-muted\">" + Html.escape(head.getAuthorName())
                + "</span><span class=\"gc-muted\">" + Html.escape(Dates.format(head.getWhen())) + "</span></div>";
    }

    /**
     * 폴더 안의 항목 목록 표를 만든다. 하위 폴더이면 맨 위에 상위 폴더로 가는 줄을 넣는다.
     *
     * @param request 요청 (화면 언어)
     * @param repo    저장소
     * @param path    폴더 경로 (최상위는 빈 문자열)
     * @param items   항목 목록
     * @return 목록 HTML
     */
    private static String listingHtml(HttpRequest request, RepoInfo repo, String path, List<TreeItem> items) {
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<table class=\"gc-tree\"><tbody>");
        if (!path.isEmpty()) {
            int slash = path.lastIndexOf('/');
            String parent = slash < 0 ? "" : path.substring(0, slash);
            sb.append("<tr><td class=\"gc-tree-icon\"></td><td><a href=\"").append(RepoPages.treeUrl(repo, parent))
                    .append("\" title=\"").append(RepoPages.t(request, "repo.tree.parent")).append("\">..</a></td></tr>");
        }
        for (TreeItem item : items) {
            sb.append("<tr><td class=\"gc-tree-icon\">")
                    .append(item.getType() == EntryType.DIRECTORY ? ICON_DIR : ICON_FILE).append("</td><td>");
            switch (item.getType()) {
                case DIRECTORY:
                    sb.append("<a href=\"").append(RepoPages.treeUrl(repo, item.getPath())).append("\">")
                            .append(Html.escape(item.getName())).append("</a>");
                    break;
                case SUBMODULE:
                    sb.append(Html.escape(item.getName())).append(" <span class=\"gc-muted\">")
                            .append(RepoPages.t(request, "repo.tree.submodule")).append("</span>");
                    break;
                default:
                    sb.append("<a href=\"").append(RepoPages.blobUrl(repo, item.getPath())).append("\">")
                            .append(Html.escape(item.getName())).append("</a>");
                    if (item.getType() == EntryType.SYMLINK) {
                        sb.append(" <span class=\"gc-muted\">").append(RepoPages.t(request, "repo.tree.symlink"))
                                .append("</span>");
                    }
                    break;
            }
            sb.append("</td></tr>");
        }
        if (items.isEmpty()) {
            sb.append("<tr><td></td><td class=\"gc-muted\">").append(RepoPages.t(request, "repo.tree.emptyFolder"))
                    .append("</td></tr>");
        }
        sb.append("</tbody></table>");
        return sb.toString();
    }

    /**
     * 파일 내용 영역 HTML 을 만든다. 텍스트는 줄 번호와 함께 보여주고, 바이너리나 큰 파일은 안내 문구를 보여준다.
     *
     * @param request 요청 (화면 언어)
     * @param file    파일 내용
     * @return 파일 내용 HTML
     */
    private static String fileHtml(HttpRequest request, FileContent file) {
        StringBuilder sb = new StringBuilder((int) Math.min(file.getSize() * 2 + 512, 4 * 1024 * 1024));
        sb.append("<div class=\"gc-file-meta gc-muted gc-meta\"><span>").append(Html.escape(Sizes.format(file.getSize())))
                .append("</span>");
        if (file.getType() == EntryType.SYMLINK) {
            sb.append("<span>").append(RepoPages.t(request, "repo.file.symlink")).append("</span>");
        }
        sb.append("</div>");
        if (file.isTooLarge()) {
            sb.append("<p class=\"gc-file-notice\">").append(RepoPages.t(request, "repo.file.tooLarge")).append("</p>");
            return sb.toString();
        }
        if (file.isBinary()) {
            sb.append("<p class=\"gc-file-notice\">").append(RepoPages.t(request, "repo.file.binary")).append("</p>");
            return sb.toString();
        }
        String text = RepoBrowser.decodeText(file.getBytes());
        if (text.isEmpty()) {
            sb.append("<p class=\"gc-file-notice\">").append(RepoPages.t(request, "repo.file.empty")).append("</p>");
            return sb.toString();
        }
        String[] lines = text.split("\n", -1);
        int count = lines.length;
        if (count > 1 && lines[count - 1].isEmpty()) {
            count--;
        }
        sb.append("<pre class=\"gc-code gc-blob\"><code>");
        for (int i = 0; i < count; i++) {
            String line = lines[i];
            if (line.endsWith("\r")) {
                line = line.substring(0, line.length() - 1);
            }
            sb.append("<span class=\"gc-line\">").append(Html.escape(line)).append("</span>\n");
        }
        sb.append("</code></pre>");
        return sb.toString();
    }

    /**
     * 빈 저장소 안내 HTML 을 만든다. 첫 커밋을 올리는 방법을 보여준다.
     *
     * @param request  요청 (화면 언어)
     * @param repo     저장소
     * @param cloneUrl clone 주소
     * @return 안내 HTML
     */
    private static String emptyRepoHtml(HttpRequest request, RepoInfo repo, String cloneUrl) {
        String branch = RepoStorage.DEFAULT_BRANCH;
        return "<section class=\"gc-card gc-files\"><p><strong>" + RepoPages.t(request, "repo.empty.title") + "</strong> "
                + RepoPages.t(request, "repo.empty.hint") + "</p>"
                + "<p class=\"gc-muted\">" + RepoPages.t(request, "repo.empty.newProject") + "</p><pre class=\"gc-code\"><code>"
                + Html.escape("git clone " + cloneUrl + "\ncd " + repo.getRepoId()
                        + "\n" + Web.t(request, "repo.empty.addFiles") + "\ngit add .\ngit commit -m \""
                        + Web.t(request, "repo.empty.firstCommit") + "\"\ngit push -u origin " + branch)
                + "</code></pre>"
                + "<p class=\"gc-muted\">" + RepoPages.t(request, "repo.empty.existingProject")
                + "</p><pre class=\"gc-code\"><code>"
                + Html.escape("git remote add origin " + cloneUrl + "\ngit push -u origin " + branch)
                + "</code></pre></section>";
    }

    /**
     * clone 주소 영역 HTML 을 만든다.
     *
     * @param request  요청 (화면 언어)
     * @param cloneUrl clone 주소
     * @return clone 주소 HTML
     */
    private static String cloneHtml(HttpRequest request, String cloneUrl) {
        String setupLink = "<a href=\"/me#git-setup\">" + RepoPages.t(request, "repo.clone.setupLink") + "</a>";
        return "<section class=\"gc-card gc-clone\"><h2>" + RepoPages.t(request, "repo.clone.title")
                + "</h2><div class=\"gc-copyline\">"
                + "<code class=\"gc-clone-url\" id=\"gc-clone-url\">" + Html.escape(cloneUrl) + "</code>"
                + "<button type=\"button\" class=\"gc-button gc-button-small gc-button-secondary\" data-copy=\"gc-clone-url\">"
                + RepoPages.t(request, "repo.clone.copy") + "</button>"
                + "</div><p class=\"gc-help\">" + RepoPages.tHtml(request, "repo.clone.help", "<code>git clone</code>", setupLink)
                + "</p></section>";
    }

    /**
     * 최상위 README.md 를 찾아 렌더링한 HTML 을 만든다. 없거나 보여줄 수 없는 파일이면 빈 문자열이다.
     * README 안의 상대 경로 링크는 이 저장소의 파일 화면으로, 상대 경로 이미지는 이미지 원본 주소로 바꾼다.
     *
     * @param git   열린 저장소
     * @param head  보여줄 커밋
     * @param repo  저장소
     * @param items 최상위 항목 목록
     * @return README 영역 HTML. 없으면 빈 문자열.
     * @throws Exception 저장소를 읽지 못한 경우
     */
    private static String readmeHtml(Repository git, Head head, final RepoInfo repo, List<TreeItem> items)
            throws Exception {
        TreeItem readme = null;
        for (TreeItem item : items) {
            if (item.getType() == EntryType.FILE && item.getName().equals(README)) {
                readme = item;
                break;
            }
            if (readme == null && item.getType() == EntryType.FILE && item.getName().equalsIgnoreCase(README)) {
                readme = item;
            }
        }
        if (readme == null) {
            return "";
        }
        FileContent file = RepoBrowser.read(git, head, readme.getPath(), RepoBrowser.MAX_VIEW_BYTES);
        if (file == null || file.isTooLarge() || file.isBinary()) {
            return "";
        }
        String html = Markdown.render(RepoBrowser.decodeText(file.getBytes()), ctx -> (node, tagName, attributes) -> {
            if (node instanceof Link) {
                String target = resolveRelative(attributes.get("href"));
                if (target != null) {
                    attributes.put("href", target.isEmpty() ? RepoPages.repoUrl(repo)
                            : RepoPages.blobUrl(repo, target) + fragmentOf(attributes.get("href")));
                }
            } else if (node instanceof Image) {
                String target = resolveRelative(attributes.get("src"));
                if (target != null && !target.isEmpty()) {
                    attributes.put("src", RepoPages.rawUrl(repo, target));
                }
            }
        });
        return "<section class=\"gc-card gc-readme\"><h2 class=\"gc-readme-title\">" + Html.escape(readme.getName())
                + "</h2><div class=\"gc-markdown\">" + html + "</div></section>";
    }

    /**
     * README 안의 상대 경로를 저장소 최상위 기준 경로로 바꾼다. "./", "../" 를 처리한다.
     *
     * @param url 링크 주소
     * @return 저장소 안의 경로 (최상위이면 빈 문자열). 상대 경로가 아니거나(절대 주소, /, #, ? 로 시작) 저장소 밖을 가리키면 null.
     */
    static String resolveRelative(String url) {
        if (url == null || url.isEmpty()) {
            return null;
        }
        char first = url.charAt(0);
        if (first == '/' || first == '#' || first == '?') {
            return null;
        }
        int colon = url.indexOf(':');
        int slash = url.indexOf('/');
        if (colon >= 0 && (slash < 0 || colon < slash)) {
            return null; // http:, mailto: 같은 절대 주소
        }
        String path = url;
        int cut = indexOfAny(path, "#?");
        if (cut >= 0) {
            path = path.substring(0, cut);
        }
        try {
            path = UrlCodec.decode(path, false);
        } catch (IllegalArgumentException e) {
            return null;
        }
        List<String> parts = new ArrayList<String>();
        for (String part : path.split("/")) {
            if (part.isEmpty() || part.equals(".")) {
                continue;
            }
            if (part.equals("..")) {
                if (parts.isEmpty()) {
                    return null;
                }
                parts.remove(parts.size() - 1);
            } else {
                parts.add(part);
            }
        }
        return String.join("/", parts);
    }

    /**
     * 주소에서 "#" 뒤의 조각(앵커)을 반환한다.
     *
     * @param url 주소
     * @return "#..." 조각. 없으면 빈 문자열.
     */
    private static String fragmentOf(String url) {
        int hash = url == null ? -1 : url.indexOf('#');
        return hash < 0 ? "" : url.substring(hash);
    }

    /**
     * 문자열에서 주어진 문자들 중 가장 먼저 나오는 위치를 찾는다.
     *
     * @param text  문자열
     * @param chars 찾을 문자들
     * @return 가장 먼저 나오는 위치. 없으면 -1.
     */
    private static int indexOfAny(String text, String chars) {
        for (int i = 0; i < text.length(); i++) {
            if (chars.indexOf(text.charAt(i)) >= 0) {
                return i;
            }
        }
        return -1;
    }

    /**
     * 파일 경로의 확장자를 소문자로 반환한다.
     *
     * @param path 파일 경로
     * @return 확장자 (점 제외). 없으면 빈 문자열.
     */
    private static String extensionOf(String path) {
        int slash = path.lastIndexOf('/');
        int dot = path.lastIndexOf('.');
        return dot <= slash + 1 ? "" : path.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
