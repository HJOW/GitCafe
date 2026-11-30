package org.duckdns.hjow.gitcafe.web.repo;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.db.RepoInfo;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.repo.RepoException;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 저장소 생성 화면(/repo/new)을 처리하는 핸들러. 고유ID, 이름, 설명을 받아 저장소를 만들고 저장소 페이지로 보낸다.
 * 접근 권한 부여는 만든 뒤 저장소 설정 화면에서 한다.
 *
 * <p>등록: {@code router.get("/repo/new", h::show); router.post("/repo/new", h::submit);}</p>
 */
public final class RepoCreateHandler {

    /** 저장소 생성 화면 템플릿. */
    private static final String TEMPLATE = "repo-new.html";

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
    public RepoCreateHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 저장소 생성 화면을 보여준다. (GET /repo/new)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void show(HttpRequest request, HttpResponse response) throws Exception {
        Web.requireUser(request);
        render(request, response, null, "", "", "");
    }

    /**
     * 입력 값을 검사하고 저장소를 만든다. (POST /repo/new) 만들면 저장소 페이지로 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void submit(HttpRequest request, HttpResponse response) throws Exception {
        User user = Web.requireUser(request);
        String repoId = Validators.trim(Web.form(request, "repoId"));
        String name = Validators.trim(Web.form(request, "name"));
        String description = Validators.normalizeNewlines(Web.form(request, "description"));
        String error = Web.t(request, Validators.checkRepoId(repoId));
        if (error == null) {
            error = Web.t(request, Validators.checkRepoName(name));
        }
        if (error == null) {
            error = Web.t(request, Validators.checkRepoDescription(description));
        }
        RepoInfo repo = null;
        if (error == null) {
            try {
                repo = context.getRepoService().create(user, repoId, name, description);
            } catch (RepoException e) {
                error = Web.t(request, e.getMsg());
            }
        }
        if (error != null) {
            render(request, response, error, repoId, name, description);
            return;
        }
        context.getDbLogger().info(LogType.ADMIN, user.getUserId(), request.getRemoteAddress(),
                "저장소 생성: " + repo.getRepoId());
        Web.flash(request, false, Web.t(request, "repo.flash.created"));
        response.redirect(RepoPages.repoUrl(repo));
    }

    /**
     * 저장소 생성 화면을 보낸다.
     *
     * @param request     요청
     * @param response    응답
     * @param error       보여줄 오류 문구. 없으면 null.
     * @param repoId      고유ID 입력칸에 채울 값
     * @param name        이름 입력칸에 채울 값
     * @param description 설명 입력칸에 채울 값
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void render(HttpRequest request, HttpResponse response, String error, String repoId, String name,
            String description) throws Exception {
        String content = Template.load(TEMPLATE).render(Values.of(
                "alert", Layout.alert(true, error),
                "csrf", Web.csrfToken(request),
                "repoId", repoId,
                "name", name,
                "description", description), Web.lang(request));
        response.sendHtml(layout.page(request, Web.t(request, "repo.new.title"), content));
    }
}
