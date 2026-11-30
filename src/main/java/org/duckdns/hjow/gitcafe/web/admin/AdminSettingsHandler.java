package org.duckdns.hjow.gitcafe.web.admin;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.ServerConfig;
import org.duckdns.hjow.gitcafe.config.SettingKey;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 관리 &gt; 기본 설정 화면을 처리하는 핸들러. 마스터 관리자만 쓸 수 있다.
 *
 * <p>등록</p>
 * <ul>
 *   <li>GET /admin/settings : 설정 화면 ({@link #show})</li>
 *   <li>POST /admin/settings : 실행 중 설정 저장 ({@link #saveRuntime}). 로그인 차단 기준 횟수, 차단 판정 시간,
 *       세션 만료 시간, DB 로그 보관 기간. ({@link SettingKey}) DB 에 저장하며 <strong>바로 적용된다.</strong></li>
 *   <li>POST /admin/settings/server : 서버 기동 설정 저장 ({@link #saveServer}). 포트와 바인딩 주소.
 *       ~/.gitcafe/gitcafe.properties 에 저장하며 <strong>재시작해야 적용된다.</strong></li>
 * </ul>
 *
 * <p>서버 기동 설정은 실행 환경이 가진 {@link ServerConfig}(지금 실행 중인 값)를 고치지 않고, 파일을 새로 읽어 고친 뒤 저장한다.
 * 그래서 화면에는 지금 실행 중인 값과 파일에 저장된 값(재시작 후 값)을 함께 보여준다. 바뀐 값은 ADMIN 로그에 남긴다.</p>
 */
public final class AdminSettingsHandler {

    /** 기본 설정 화면 주소. */
    static final String PATH = "/admin/settings";

    /** 화면 제목. */
    private static final String TITLE = "기본 설정";

    /** 포트 입력칸 이름. */
    private static final String PORT_FIELD = "port";

    /** 바인딩 주소 입력칸 이름. */
    private static final String BIND_FIELD = "bind";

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
    public AdminSettingsHandler(GitCafeContext context, Layout layout) {
        this.context = context;
        this.layout = layout;
    }

    /**
     * 기본 설정 화면을 보낸다. (GET /admin/settings)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void show(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        render(request, response, null, null, null, null, null);
    }

    /**
     * 실행 중 설정을 검사해 저장한다. 하나라도 잘못되었으면 아무것도 저장하지 않는다. (POST /admin/settings)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void saveRuntime(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        DbSettings settings = context.getDbSettings();
        Map<SettingKey, String> inputs = new EnumMap<SettingKey, String>(SettingKey.class);
        Map<SettingKey, Integer> values = new EnumMap<SettingKey, Integer>(SettingKey.class);
        List<String> errors = new ArrayList<String>();
        for (SettingKey key : SettingKey.values()) {
            String input = Web.form(request, key.getKey());
            inputs.put(key, input);
            Integer value = Validators.parseInt(input);
            if (value == null || !key.isValid(value.intValue())) {
                errors.add(key.getLabel() + " 은(는) " + key.getMinValue() + " 이상 " + key.getMaxValue()
                        + " 이하의 숫자로 입력해 주세요.");
            } else {
                values.put(key, value);
            }
        }
        if (!errors.isEmpty()) {
            render(request, response, String.join(" ", errors), inputs, null, null, null);
            return;
        }
        int changed = 0;
        for (Map.Entry<SettingKey, Integer> entry : values.entrySet()) {
            SettingKey key = entry.getKey();
            int before = settings.getInt(key);
            int after = entry.getValue().intValue();
            if (before == after) {
                continue;
            }
            settings.setInt(key, after);
            changed++;
            AdminPages.log(context, request, "기본 설정 변경: " + key.getLabel() + "(" + key.getKey() + ") "
                    + before + " → " + after + key.getUnit());
        }
        Web.flash(request, false, changed == 0 ? "바뀐 값이 없습니다." : "설정 " + changed + "개를 저장했습니다. 바로 적용됩니다.");
        response.redirect(PATH);
    }

    /**
     * 서버 기동 설정(포트, 바인딩 주소)을 파일에 저장한다. 재시작해야 적용된다. (POST /admin/settings/server)
     *
     * @param request  요청
     * @param response 응답
     * @throws Exception 처리 중 오류가 난 경우
     */
    public void saveServer(HttpRequest request, HttpResponse response) throws Exception {
        AdminPages.requireMaster(request);
        String portInput = Web.form(request, PORT_FIELD);
        String bindInput = Validators.trim(Web.form(request, BIND_FIELD));
        ServerConfig saved = ServerConfig.load(context.getHome());
        int beforePort = saved.getPort();
        String beforeBind = saved.getBindAddress();
        String error = null;
        Integer port = Validators.parseInt(portInput);
        if (port == null || port.intValue() < 1 || port.intValue() > 65535) {
            error = "포트는 1 이상 65535 이하의 숫자로 입력해 주세요.";
        } else {
            try {
                saved.setBindAddress(bindInput);
                saved.setPort(port.intValue());
            } catch (IllegalArgumentException e) {
                error = "바인딩 주소는 영문, 숫자, 점(.), 콜론(:), 하이픈(-)만 써서 입력해 주세요. (예: 0.0.0.0, 127.0.0.1)";
            }
        }
        if (error != null) {
            render(request, response, null, null, error, portInput, bindInput);
            return;
        }
        if (beforePort == saved.getPort() && beforeBind.equals(saved.getBindAddress())) {
            Web.flash(request, false, "바뀐 값이 없습니다.");
            response.redirect(PATH + "#server");
            return;
        }
        saved.save();
        AdminPages.log(context, request, "서버 기동 설정 변경: 포트 " + beforePort + " → " + saved.getPort() + ", 바인딩 주소 "
                + beforeBind + " → " + saved.getBindAddress() + " (재시작 후 적용)");
        Web.flash(request, false, "서버 기동 설정을 저장했습니다. GitCafe 를 다시 시작해야 적용됩니다.");
        response.redirect(PATH + "#server");
    }

    /**
     * 기본 설정 화면을 보낸다.
     *
     * @param request      요청
     * @param response     응답
     * @param runtimeError 실행 중 설정 칸에 보여줄 오류 문구. 없으면 null.
     * @param inputs       실행 중 설정 칸에 다시 채울 입력 값. null 이면 현재 값.
     * @param serverError  서버 기동 설정 칸에 보여줄 오류 문구. 없으면 null.
     * @param portInput    포트 칸에 다시 채울 값. null 이면 파일에 저장된 값.
     * @param bindInput    바인딩 주소 칸에 다시 채울 값. null 이면 파일에 저장된 값.
     * @throws Exception 처리 중 오류가 난 경우
     */
    private void render(HttpRequest request, HttpResponse response, String runtimeError, Map<SettingKey, String> inputs,
            String serverError, String portInput, String bindInput) throws Exception {
        DbSettings settings = context.getDbSettings();
        String csrf = Layout.csrfInput(request);
        StringBuilder sb = new StringBuilder(4096);
        sb.append("<section class=\"gc-card gc-medium\" id=\"runtime\"><h2>실행 중 설정</h2>")
                .append("<p class=\"gc-muted\">저장하면 재시작하지 않아도 바로 적용됩니다.</p>")
                .append(Layout.alert(true, runtimeError))
                .append("<form method=\"post\" action=\"").append(PATH).append("\" class=\"gc-form\">").append(csrf);
        for (SettingKey key : SettingKey.values()) {
            String value = inputs == null ? String.valueOf(settings.getInt(key)) : inputs.get(key);
            String id = "gc-setting-" + key.name().toLowerCase(Locale.ROOT);
            sb.append("<div class=\"gc-field\"><label class=\"gc-label\" for=\"").append(id).append("\">")
                    .append(Html.escape(key.getLabel())).append("</label><div class=\"gc-setting-row\">")
                    .append("<input type=\"number\" id=\"").append(id).append("\" name=\"").append(key.getKey())
                    .append("\" value=\"").append(Html.escape(value)).append("\" min=\"").append(key.getMinValue())
                    .append("\" max=\"").append(key.getMaxValue()).append("\" required><span>").append(Html.escape(key.getUnit()))
                    .append("</span></div><span class=\"gc-help\">").append(Html.escape(helpOf(key)))
                    .append(" (").append(key.getMinValue()).append("~").append(key.getMaxValue()).append(key.getUnit())
                    .append(", 기본값 ").append(key.getDefaultValue()).append(key.getUnit()).append(")</span></div>");
        }
        sb.append("<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">저장</button></div></form></section>");

        ServerConfig running = context.getServerConfig();
        ServerConfig saved = ServerConfig.load(context.getHome());
        boolean pending = running.getPort() != saved.getPort() || !running.getBindAddress().equals(saved.getBindAddress());
        sb.append("<section class=\"gc-card gc-medium\" id=\"server\"><h2>서버 기동 설정</h2>")
                .append("<p class=\"gc-muted\">GitCafe 가 접속을 받을 포트와 주소입니다. <strong>저장한 뒤 GitCafe 를 다시 시작해야 적용됩니다.</strong> ")
                .append("저장 위치: <code>").append(Html.escape(saved.getFile().getAbsolutePath())).append("</code></p>")
                .append("<p>지금 실행 중: 포트 <strong>").append(running.getPort()).append("</strong>, 바인딩 주소 <strong>")
                .append(Html.escape(running.getBindAddress())).append("</strong></p>");
        if (pending) {
            sb.append(Layout.alert(false, "저장된 값(포트 " + saved.getPort() + ", 바인딩 주소 " + saved.getBindAddress()
                    + ")은 다시 시작하면 적용됩니다."));
        }
        sb.append(Layout.alert(true, serverError))
                .append("<form method=\"post\" action=\"").append(PATH).append("/server\" class=\"gc-form\">").append(csrf)
                .append("<label class=\"gc-field\"><span class=\"gc-label\">포트</span><input type=\"number\" name=\"")
                .append(PORT_FIELD).append("\" value=\"")
                .append(Html.escape(portInput == null ? String.valueOf(saved.getPort()) : portInput))
                .append("\" min=\"1\" max=\"65535\" required><span class=\"gc-help\">1~65535 (기본값 ")
                .append(ServerConfig.DEFAULT_PORT).append(")</span></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">바인딩 주소</span><input type=\"text\" name=\"")
                .append(BIND_FIELD).append("\" value=\"")
                .append(Html.escape(bindInput == null ? saved.getBindAddress() : bindInput))
                .append("\" required maxlength=\"255\"><span class=\"gc-help\">0.0.0.0 은 모든 네트워크에서, 127.0.0.1 은 이 PC 에서만 접속을 받습니다. (기본값 ")
                .append(ServerConfig.DEFAULT_BIND_ADDRESS).append(")</span></label>")
                .append("<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">저장 (재시작 후 적용)</button></div></form></section>");
        AdminPages.render(layout, request, response, PATH, TITLE, "", sb.toString());
    }

    /**
     * 설정 항목의 설명 문구를 반환한다.
     *
     * @param key 설정 항목
     * @return 설명 문구
     */
    private static String helpOf(SettingKey key) {
        switch (key) {
            case LOGIN_FAIL_MAX_COUNT:
                return "판정 시간 안에 비밀번호를 이 횟수만큼 틀리면 그 ID 와 접속 IP 의 로그인을 막습니다.";
            case LOGIN_FAIL_WINDOW_MINUTES:
                return "틀린 횟수를 세는 시간이며, 차단도 마지막으로 틀린 때부터 이 시간 동안 유지됩니다.";
            case SESSION_TIMEOUT_MINUTES:
                return "마지막 요청 뒤 이 시간이 지나면 로그아웃됩니다.";
            case LOG_RETENTION_DAYS:
                return "이 기간이 지난 DB 로그는 하루 한 번 지웁니다.";
            default:
                return "";
        }
    }
}
