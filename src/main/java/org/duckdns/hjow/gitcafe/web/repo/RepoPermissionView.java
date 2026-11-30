package org.duckdns.hjow.gitcafe.web.repo;

import java.util.List;

import org.duckdns.hjow.gitcafe.db.PermType;
import org.duckdns.hjow.gitcafe.db.RepoPermission;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.web.Layout;
import org.duckdns.hjow.gitcafe.web.Web;
import org.duckdns.hjow.gitcafe.web.view.Html;

/**
 * 저장소 접근 권한 목록(권한 변경, 철회 버튼)과 사용자 추가 칸을 그리는 클래스.
 * 저장소 설정 &gt; 사용자 관리 화면과 관리 &gt; 저장소 관리 화면이 같은 모양으로 쓴다.
 *
 * <p>폼은 {@code {actionBase}/update}, {@code {actionBase}/remove}, {@code {actionBase}/add} 로 POST 한다.
 * 변경과 철회는 사용자 일련번호(userNo)와 권한 종류(permType)를, 추가는 사용자 ID(userId)와 권한 종류를 보낸다.</p>
 */
public final class RepoPermissionView {

    /**
     * 인스턴스를 만들지 않는 유틸리티 클래스이다.
     */
    private RepoPermissionView() {
    }

    /**
     * 권한 목록과 사용자 추가 칸이 든 카드 HTML 을 만든다.
     *
     * @param request    요청 (CSRF 토큰과 화면 언어에 쓴다)
     * @param heading    카드 제목 (화면 언어로 바꾼 글자. 이스케이프 전)
     * @param actionBase 폼을 보낼 주소의 앞부분 (예: /repo/abcd/settings/users). 이미 인코딩된 값이어야 한다.
     * @param perms      권한을 받은 사용자 목록 (소유자, 마스터 제외)
     * @param addUserId  추가 칸에 다시 채울 ID
     * @return 카드 HTML
     */
    public static String section(HttpRequest request, String heading, String actionBase, List<RepoPermission> perms,
            String addUserId) {
        String csrf = Layout.csrfInput(request);
        StringBuilder sb = new StringBuilder(2048);
        sb.append("<section class=\"gc-card\"><h2>").append(Html.escape(heading)).append("</h2>")
                .append("<p class=\"gc-muted\">").append(RepoPages.t(request, "repo.perm.intro")).append("</p>");
        if (perms.isEmpty()) {
            sb.append("<p>").append(RepoPages.t(request, "repo.perm.empty")).append("</p>");
        } else {
            sb.append("<table class=\"gc-table\"><thead><tr><th>").append(RepoPages.t(request, "repo.perm.colId"))
                    .append("</th><th>").append(RepoPages.t(request, "repo.perm.colNickname"))
                    .append("</th><th>").append(RepoPages.t(request, "repo.perm.colType"))
                    .append("</th><th></th></tr></thead><tbody>");
            for (RepoPermission perm : perms) {
                String userNo = String.valueOf(perm.getUserNo());
                sb.append("<tr><td>").append(Html.escape(perm.getUserId())).append("</td><td>")
                        .append(Html.escape(perm.getNickname())).append("</td><td>")
                        .append("<form method=\"post\" action=\"").append(actionBase).append("/update")
                        .append("\" class=\"gc-row-form\">").append(csrf)
                        .append("<input type=\"hidden\" name=\"userNo\" value=\"").append(userNo).append("\">")
                        .append(permSelect(request, perm.getType()))
                        .append("<button type=\"submit\" class=\"gc-button gc-button-small gc-button-secondary\">")
                        .append(RepoPages.t(request, "repo.perm.change")).append("</button></form></td><td>")
                        .append("<form method=\"post\" action=\"").append(actionBase).append("/remove")
                        .append("\" class=\"gc-row-form\" data-confirm=\"")
                        .append(RepoPages.t(request, "repo.perm.revokeConfirm", perm.getUserId())).append("\">").append(csrf)
                        .append("<input type=\"hidden\" name=\"userNo\" value=\"").append(userNo).append("\">")
                        .append("<button type=\"submit\" class=\"gc-button gc-button-small gc-button-danger\">")
                        .append(RepoPages.t(request, "repo.perm.revoke")).append("</button></form></td></tr>");
            }
            sb.append("</tbody></table>");
        }
        sb.append("<h3 class=\"gc-subtitle\">").append(RepoPages.t(request, "repo.perm.addTitle"))
                .append("</h3><form method=\"post\" action=\"")
                .append(actionBase).append("/add\" class=\"gc-row-form gc-add-form\">").append(csrf)
                .append("<input type=\"text\" name=\"userId\" value=\"").append(Html.escape(addUserId))
                .append("\" placeholder=\"").append(RepoPages.t(request, "repo.perm.addPlaceholder"))
                .append("\" aria-label=\"").append(RepoPages.t(request, "repo.perm.addLabel"))
                .append("\" required maxlength=\"40\">")
                .append(permSelect(request, PermType.READ))
                .append("<button type=\"submit\" class=\"gc-button gc-button-small\">")
                .append(RepoPages.t(request, "repo.perm.add")).append("</button></form></section>");
        return sb.toString();
    }

    /**
     * 권한 종류 선택 상자 HTML 을 만든다. 선택지 이름은 요청의 화면 언어로 쓴다.
     *
     * @param request  요청 (화면 언어)
     * @param selected 처음에 선택해 둘 권한
     * @return 선택 상자 HTML
     */
    public static String permSelect(HttpRequest request, PermType selected) {
        StringBuilder sb = new StringBuilder(160);
        sb.append("<select name=\"permType\" aria-label=\"").append(RepoPages.t(request, "repo.perm.typeLabel")).append("\">");
        for (PermType type : PermType.values()) {
            sb.append("<option value=\"").append(type.name()).append('"').append(type == selected ? " selected" : "")
                    .append('>').append(Html.escape(Web.label(request, type))).append("</option>");
        }
        sb.append("</select>");
        return sb.toString();
    }
}
