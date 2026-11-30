package org.duckdns.hjow.gitcafe.web.auth;

import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.config.InitialSetup;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Template;
import org.duckdns.hjow.gitcafe.web.view.Values;

/**
 * 초기설정 화면(/setup)을 처리하는 핸들러. 마스터 관리자의 ID 와 비밀번호를 받아 초기설정을 수행한다.
 * 닉네임은 MASTER 로 정해지므로 입력받지 않는다.
 *
 * <p>등록: {@code router.get("/setup", h::show); router.post("/setup", h::submit);}
 * 초기설정이 끝난 뒤에는 두 주소 모두 로그인 화면으로 보낸다.</p>
 */
public final class SetupHandler {

    /** 초기설정 화면 템플릿. */
    private static final String TEMPLATE = "setup.html";

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(SetupHandler.class.getName());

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
    public SetupHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 초기설정 화면을 보여준다. (GET /setup)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void show(HttpRequest request, HttpResponse response) throws Exception {
        if (context.getInitialSetup().isComplete()) {
            response.redirect("/login");
            return;
        }
        render(request, response, null, "");
    }

    /**
     * 입력 값을 검사하고 초기설정을 수행한다. (POST /setup) 끝나면 로그인 화면으로 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void submit(HttpRequest request, HttpResponse response) throws Exception {
        InitialSetup setup = context.getInitialSetup();
        if (setup.isComplete()) {
            response.redirect("/login");
            return;
        }
        String userId = Validators.trim(Web.form(request, "userId"));
        String password = Web.form(request, "password");
        String confirm = Web.form(request, "passwordConfirm");
        String error = Web.t(request, Validators.checkUserId(userId));
        if (error == null) {
            error = Web.t(request, Validators.checkPassword(password));
        }
        if (error == null && !password.equals(confirm)) {
            error = Web.t(request, "auth.setup.passwordMismatch");
        }
        if (error != null) {
            render(request, response, error, userId);
            return;
        }
        try {
            setup.run(userId, password);
        } catch (IllegalStateException e) {
            // 다른 요청이 먼저 초기설정을 끝냈다.
            response.redirect("/login");
            return;
        }
        LOG.info("초기설정이 완료되었습니다. 마스터 관리자 ID: " + userId);
        context.getDbLogger().info(LogType.ADMIN, userId, request.getRemoteAddress(),
                "초기설정 완료: 마스터 관리자 계정을 만들었습니다.");
        response.redirect("/login?m=setup");
    }

    /**
     * 초기설정 화면을 보낸다.
     *
     * @param request  요청
     * @param response 응답
     * @param error    보여줄 오류 문구. 없으면 null.
     * @param userId   입력칸에 다시 채울 ID
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void render(HttpRequest request, HttpResponse response, String error, String userId) throws Exception {
        String content = Template.load(TEMPLATE).render(Values.of(
                "csrf", Web.csrfToken(request),
                "alert", Layout.alert(true, error),
                "userId", userId), Web.lang(request));
        response.sendHtml(layout.page(request, Web.t(request, "auth.setup.title"), content));
    }
}
