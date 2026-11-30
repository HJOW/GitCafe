package org.duckdns.hjow.gitcafe.web.admin;

import java.util.ArrayList;
import java.util.Date;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.config.DbSettings;
import org.duckdns.hjow.gitcafe.config.ServerConfig;
import org.duckdns.hjow.gitcafe.config.ServerTls;
import org.duckdns.hjow.gitcafe.config.SettingKey;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.util.Dates;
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

    /** 화면 제목의 문구 키. */
    private static final String TITLE = "admin.settings.title";

    /** 바뀐 값이 없을 때의 안내 문구 키. */
    private static final String NO_CHANGE = "admin.settings.flash.noChange";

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
                errors.add(Web.t(request, "admin.settings.error.range", Web.label(request, key), key.getMinValue(),
                        key.getMaxValue()));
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
        Web.flash(request, false, changed == 0 ? Web.t(request, NO_CHANGE) : Web.t(request, "admin.settings.flash.saved", changed));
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
            error = Web.t(request, "admin.settings.error.port");
        } else {
            try {
                saved.setBindAddress(bindInput);
                saved.setPort(port.intValue());
            } catch (IllegalArgumentException e) {
                error = Web.t(request, "admin.settings.error.bind");
            }
        }
        if (error != null) {
            render(request, response, null, null, error, portInput, bindInput);
            return;
        }
        if (beforePort == saved.getPort() && beforeBind.equals(saved.getBindAddress())) {
            Web.flash(request, false, Web.t(request, NO_CHANGE));
            response.redirect(PATH + "#server");
            return;
        }
        saved.save();
        AdminPages.log(context, request, "서버 기동 설정 변경: 포트 " + beforePort + " → " + saved.getPort() + ", 바인딩 주소 "
                + beforeBind + " → " + saved.getBindAddress() + " (재시작 후 적용)");
        Web.flash(request, false, Web.t(request, "admin.settings.flash.serverSaved"));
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
        sb.append("<section class=\"gc-card gc-medium\" id=\"runtime\"><h2>").append(AdminPages.t(request, "admin.settings.runtime.title"))
                .append("</h2><p class=\"gc-muted\">").append(AdminPages.t(request, "admin.settings.runtime.help")).append("</p>")
                .append(Layout.alert(true, runtimeError))
                .append("<form method=\"post\" action=\"").append(PATH).append("\" class=\"gc-form\">").append(csrf);
        for (SettingKey key : SettingKey.values()) {
            String value = inputs == null ? String.valueOf(settings.getInt(key)) : inputs.get(key);
            String id = "gc-setting-" + key.name().toLowerCase(Locale.ROOT);
            String unit = Web.t(request, "label.SettingKeyUnit." + key.name());
            String helpKey = helpOf(key);
            String help = helpKey == null ? "" : Web.t(request, helpKey) + " ";
            sb.append("<div class=\"gc-field\"><label class=\"gc-label\" for=\"").append(id).append("\">")
                    .append(Html.escape(Web.label(request, key))).append("</label><div class=\"gc-setting-row\">")
                    .append("<input type=\"number\" id=\"").append(id).append("\" name=\"").append(key.getKey())
                    .append("\" value=\"").append(Html.escape(value)).append("\" min=\"").append(key.getMinValue())
                    .append("\" max=\"").append(key.getMaxValue()).append("\" required><span>").append(Html.escape(unit))
                    .append("</span></div><span class=\"gc-help\">")
                    .append(Html.escape(help + Web.t(request, "admin.settings.rangeHelp", key.getMinValue(), key.getMaxValue(), unit,
                            key.getDefaultValue())))
                    .append("</span></div>");
        }
        sb.append("<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">")
                .append(AdminPages.t(request, "admin.settings.save")).append("</button></div></form></section>");

        ServerConfig running = context.getServerConfig();
        ServerConfig saved = ServerConfig.load(context.getHome());
        boolean pending = running.getPort() != saved.getPort() || !running.getBindAddress().equals(saved.getBindAddress());
        sb.append("<section class=\"gc-card gc-medium\" id=\"server\"><h2>").append(AdminPages.t(request, "admin.settings.server.title"))
                .append("</h2><p class=\"gc-muted\">").append(AdminPages.t(request, "admin.settings.server.help"))
                .append(" <strong>").append(AdminPages.t(request, "admin.settings.server.restartNote")).append("</strong> ")
                .append(AdminPages.html(request, "admin.settings.server.file",
                        "<code>" + Html.escape(saved.getFile().getAbsolutePath()) + "</code>"))
                .append("</p><p>")
                .append(AdminPages.html(request, "admin.settings.server.running", "<strong>" + running.getPort() + "</strong>",
                        "<strong>" + Html.escape(running.getBindAddress()) + "</strong>"))
                .append("</p>");
        ServerTls tls = context.getServerTls();
        sb.append("<p>").append(AdminPages.t(request,
                tls == null ? "admin.settings.ssl.disabled" : "admin.settings.ssl.enabled")).append("</p>");
        if (tls != null) {
            sb.append("<p>").append(AdminPages.t(request, "admin.settings.ssl.certificate", tls.getSubject(),
                    Dates.format(Date.from(tls.getExpiresAt())))).append("</p>");
        }
        if (pending) {
            sb.append(Layout.alert(false, Web.t(request, "admin.settings.server.pending", saved.getPort(), saved.getBindAddress())));
        }
        sb.append(Layout.alert(true, serverError))
                .append("<form method=\"post\" action=\"").append(PATH).append("/server\" class=\"gc-form\">").append(csrf)
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(AdminPages.t(request, "admin.settings.field.port"))
                .append("</span><input type=\"number\" name=\"").append(PORT_FIELD).append("\" value=\"")
                .append(Html.escape(portInput == null ? String.valueOf(saved.getPort()) : portInput))
                .append("\" min=\"1\" max=\"65535\" required><span class=\"gc-help\">")
                .append(AdminPages.t(request, "admin.settings.help.port", ServerConfig.DEFAULT_PORT)).append("</span></label>")
                .append("<label class=\"gc-field\"><span class=\"gc-label\">").append(AdminPages.t(request, "admin.settings.field.bind"))
                .append("</span><input type=\"text\" name=\"").append(BIND_FIELD).append("\" value=\"")
                .append(Html.escape(bindInput == null ? saved.getBindAddress() : bindInput))
                .append("\" required maxlength=\"255\"><span class=\"gc-help\">")
                .append(AdminPages.t(request, "admin.settings.help.bind", ServerConfig.DEFAULT_BIND_ADDRESS)).append("</span></label>")
                .append("<div class=\"gc-actions\"><button type=\"submit\" class=\"gc-button\">")
                .append(AdminPages.t(request, "admin.settings.server.save")).append("</button></div></form></section>");
        AdminPages.render(layout, request, response, PATH, Web.t(request, TITLE), "", sb.toString());
    }

    /**
     * 설정 항목의 설명 문구 키를 반환한다.
     *
     * @param key 설정 항목
     * @return 설명 문구 키. 설명이 없는 항목이면 null.
     */
    private static String helpOf(SettingKey key) {
        switch (key) {
            case LOGIN_FAIL_MAX_COUNT:
                return "admin.settings.help.loginFailMaxCount";
            case LOGIN_FAIL_WINDOW_MINUTES:
                return "admin.settings.help.loginFailWindow";
            case SESSION_TIMEOUT_MINUTES:
                return "admin.settings.help.sessionTimeout";
            case LOG_RETENTION_DAYS:
                return "admin.settings.help.logRetention";
            default:
                return null;
        }
    }
}
