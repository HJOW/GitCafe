package org.duckdns.hjow.gitcafe.web.repo;

import java.sql.SQLException;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.RepoDao;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.http.UrlCodec;
import org.duckdns.hjow.gitcafe.repo.RepoAccess;
import org.duckdns.hjow.gitcafe.repo.RepoRole;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 저장소 화면 핸들러들이 함께 쓰는 도우미 메소드 모음. (저장소 찾기와 권한 확인, 주소 만들기, 경로 표시)
 *
 * <p>저장소 화면의 주소는 모두 /repo/{id}/... 형식이며, {id} 경로 변수에 고유ID 가 들어 있다.</p>
 */
final class RepoPages {

    /** 저장소를 찾을 수 없을 때의 안내 문구 키. */
    static final String NOT_FOUND = "repo.notFound";

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private RepoPages() {
    }

    /**
     * 주소의 {id} 로 저장소를 찾고, 로그인 사용자가 읽을 수 있는지 확인한다.
     *
     * @param context GitCafe 실행 환경
     * @param request 요청 (경로 변수 id 가 있어야 한다)
     * @return 저장소와 사용자의 역할
     * @throws HttpException 고유ID 형식이 틀렸거나 저장소가 없으면 404, 읽을 권한이 없으면 403
     * @throws SQLException  조회에 실패한 경우
     */
    static Loaded load(GitCafeContext context, HttpRequest request) throws SQLException {
        final String repoId = request.getPathVariable("id");
        final User user = Web.requireUser(request);
        if (!Validators.isValidRepoId(repoId)) {
            throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
        }
        return context.getDatabase().execute(conn -> {
            RepoInfo repo = RepoDao.findByRepoId(conn, repoId);
            if (repo == null) {
                throw HttpException.localized(HttpStatus.NOT_FOUND, NOT_FOUND);
            }
            RepoRole role = RepoAccess.roleOf(conn, repo, user);
            if (!role.canRead()) {
                throw HttpException.localized(HttpStatus.FORBIDDEN, "repo.error.noAccess");
            }
            return new Loaded(repo, role);
        });
    }

    /**
     * 저장소 페이지 주소를 만든다.
     *
     * @param repo 저장소
     * @return /repo/{고유ID}
     */
    static String repoUrl(RepoInfo repo) {
        return "/repo/" + UrlCodec.encode(repo.getRepoId());
    }

    /**
     * 폴더 화면 주소를 만든다.
     *
     * @param repo 저장소
     * @param path 폴더 경로. 빈 문자열이면 저장소 페이지 주소.
     * @return /repo/{고유ID}/tree/{경로}
     */
    static String treeUrl(RepoInfo repo, String path) {
        return path.isEmpty() ? repoUrl(repo) : repoUrl(repo) + "/tree/" + UrlCodec.encodePath(path);
    }

    /**
     * 파일 화면 주소를 만든다.
     *
     * @param repo 저장소
     * @param path 파일 경로
     * @return /repo/{고유ID}/blob/{경로}
     */
    static String blobUrl(RepoInfo repo, String path) {
        return repoUrl(repo) + "/blob/" + UrlCodec.encodePath(path);
    }

    /**
     * 이미지 원본 주소를 만든다. (README 의 상대 경로 이미지에 쓴다)
     *
     * @param repo 저장소
     * @param path 파일 경로
     * @return /repo/{고유ID}/raw/{경로}
     */
    static String rawUrl(RepoInfo repo, String path) {
        return repoUrl(repo) + "/raw/" + UrlCodec.encodePath(path);
    }

    /**
     * 저장소 설정 화면 주소를 만든다.
     *
     * @param repo 저장소
     * @param page 하위 화면 (users 또는 delete)
     * @return /repo/{고유ID}/settings/{page}
     */
    static String settingsUrl(RepoInfo repo, String page) {
        return repoUrl(repo) + "/settings/" + page;
    }

    /**
     * git clone 주소를 만든다. 요청의 Host 헤더를 쓴다.
     *
     * @param context GitCafe 실행 환경
     * @param request 요청
     * @param repo    저장소
     * @return http://{호스트}/git/{고유ID}.git
     */
    static String cloneUrl(GitCafeContext context, HttpRequest request, RepoInfo repo) {
        return Web.baseUrl(request, context.getServerConfig().getPort()) + "/git/" + repo.getRepoId() + ".git";
    }

    /**
     * 화면 문구를 이 요청의 언어로 찾아 HTML 이스케이프한다. HTML 을 직접 조립할 때 쓴다.
     *
     * @param request 요청 (화면 언어)
     * @param key     문구 키
     * @param args    문구의 {0}, {1} ... 자리에 넣을 값 (이스케이프 전 글자)
     * @return 이스케이프된 문구
     */
    static String t(HttpRequest request, String key, Object... args) {
        return Html.escape(Web.t(request, key, args));
    }

    /**
     * 화면 문구를 이 요청의 언어로 찾아 HTML 이스케이프한 뒤, {0}, {1} ... 자리에 HTML 조각을 그대로 넣는다.
     * 문구 중간에 링크나 강조 태그가 들어가는 경우에 쓴다. 자리는 문구를 처음부터 한 번만 훑으며 바꾸므로,
     * 넣은 조각 안에 "{1}" 같은 글자가 있어도 다시 바뀌지 않는다.
     * 사용법: {@code RepoPages.tHtml(request, "repo.clone.help", "<code>git clone</code>", linkHtml)}
     *
     * @param request 요청 (화면 언어)
     * @param key     문구 키. 자리는 {0} ~ {9} 만 쓴다.
     * @param html    자리에 넣을 HTML 조각. 사용자 입력은 미리 이스케이프해서 넘긴다.
     * @return 완성된 HTML
     */
    static String tHtml(HttpRequest request, String key, String... html) {
        String pattern = Html.escape(Web.t(request, key));
        StringBuilder sb = new StringBuilder(pattern.length() + 128);
        int i = 0;
        while (i < pattern.length()) {
            char c = pattern.charAt(i);
            if (c == '{' && i + 2 < pattern.length() && pattern.charAt(i + 2) == '}') {
                int index = pattern.charAt(i + 1) - '0';
                if (index >= 0 && index < html.length) {
                    sb.append(html[index]);
                    i += 3;
                    continue;
                }
            }
            sb.append(c);
            i++;
        }
        return sb.toString();
    }

    /**
     * 현재 위치를 "저장소이름 / 폴더 / 하위폴더 / 파일" 형식의 링크 목록으로 만든다. 마지막 조각(현재 위치)은 링크 없이 굵게 표시한다.
     *
     * @param request 요청 (화면 언어)
     * @param repo    저장소
     * @param path    현재 경로 (빈 문자열이 아니어야 한다)
     * @return 경로 표시 HTML
     */
    static String breadcrumb(HttpRequest request, RepoInfo repo, String path) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("<nav class=\"gc-breadcrumb\" aria-label=\"").append(t(request, "repo.breadcrumb.label"))
                .append("\"><a href=\"").append(repoUrl(repo)).append("\">")
                .append(Html.escape(repo.getName())).append("</a>");
        String[] parts = path.split("/");
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < parts.length; i++) {
            if (current.length() > 0) {
                current.append('/');
            }
            current.append(parts[i]);
            sb.append("<span class=\"gc-sep\">/</span>");
            if (i == parts.length - 1) {
                sb.append("<strong>").append(Html.escape(parts[i])).append("</strong>");
            } else {
                sb.append("<a href=\"").append(treeUrl(repo, current.toString())).append("\">")
                        .append(Html.escape(parts[i])).append("</a>");
            }
        }
        sb.append("</nav>");
        return sb.toString();
    }

    /**
     * 찾은 저장소와 로그인 사용자의 역할.
     */
    static final class Loaded {

        /** 저장소. */
        private final RepoInfo repo;

        /** 로그인 사용자의 역할. */
        private final RepoRole role;

        /**
         * 결과를 만든다.
         *
         * @param repo 저장소
         * @param role 역할
         */
        Loaded(RepoInfo repo, RepoRole role) {
            this.repo = repo;
            this.role = role;
        }

        /**
         * 저장소를 반환한다.
         *
         * @return 저장소
         */
        RepoInfo getRepo() {
            return repo;
        }

        /**
         * 로그인 사용자의 역할을 반환한다.
         *
         * @return 역할
         */
        RepoRole getRole() {
            return role;
        }
    }
}
