package org.duckdns.hjow.gitcafe.web.git;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Base64;
import java.util.List;

import org.duckdns.hjow.gitcafe.GitCafeContext;
import org.duckdns.hjow.gitcafe.auth.SecureTokens;
import org.duckdns.hjow.gitcafe.db.TokenDao;
import org.duckdns.hjow.gitcafe.db.TokenDao.TokenInfo;
import org.duckdns.hjow.gitcafe.db.User;
import org.duckdns.hjow.gitcafe.db.UserDao;
import org.duckdns.hjow.gitcafe.http.HttpException;
import org.duckdns.hjow.gitcafe.http.HttpFilter;
import org.duckdns.hjow.gitcafe.http.HttpHandler;
import org.duckdns.hjow.gitcafe.http.HttpRequest;
import org.duckdns.hjow.gitcafe.http.HttpResponse;
import org.duckdns.hjow.gitcafe.http.HttpStatus;
import org.duckdns.hjow.gitcafe.log.LogType;
import org.duckdns.hjow.gitcafe.util.Validators;
import org.duckdns.hjow.gitcafe.web.WebDispatcher;

/**
 * Git 경로에서 HTTP Basic 인증으로 사용자 ID 와 Git 토큰을 검증한다.
 * 인증한 사용자는 요청에 보관하고, 실패는 웹 로그인 차단과 별도로 기록한다.
 */
public final class GitAuthFilter implements HttpFilter {

    /** Git 인증을 적용할 경로 접두어. */
    private static final String PATH_PREFIX = "/git/";

    /** 인증한 Git 사용자를 보관하는 요청 속성 이름. */
    static final String ATTR_GIT_USER = "gitcafe.gitUser";

    /** 사용자, 토큰, 로그에 접근할 실행 환경. */
    private final GitCafeContext context;

    /**
     * Git 인증 필터를 만든다.
     *
     * @param context GitCafe 실행 환경
     */
    public GitAuthFilter(GitCafeContext context) {
        this.context = context;
    }

    /**
     * Git 요청을 인증하고, 나머지 요청은 그대로 다음 필터로 보낸다.
     *
     * @param request 요청
     * @param response 응답
     * @param next 다음 필터 또는 핸들러
     * @throws Exception 인증에 실패했거나 후속 처리에 오류가 난 경우
     */
    @Override
    public void filter(HttpRequest request, HttpResponse response, HttpHandler next) throws Exception {
        if (request.getPath().startsWith(PATH_PREFIX)) {
            List<String> headers = request.getHeaders().getAll("Authorization");
            String credentials = headers.size() == 1 ? decodeBasic(headers.get(0)) : "";
            int separator = credentials.indexOf(':');
            String basicUserId = separator < 0 ? null : credentials.substring(0, separator);
            String userId = Validators.checkUserId(basicUserId) == null ? basicUserId : null;
            String token = separator < 0 ? null : credentials.substring(separator + 1);
            User user = userId != null && SecureTokens.isTokenFormat(token)
                    ? context.getDatabase().execute(conn -> authenticate(conn, userId, token)) : null;
            if (user == null) {
                String message = headers.isEmpty() ? "Git 인증 정보 없음" : "Git 인증 실패";
                context.getDbLogger().warn(LogType.AUTH, userId, request.getRemoteAddress(), message);
                throw new HttpException(HttpStatus.UNAUTHORIZED, "GitCafe 사용자 ID 와 토큰이 필요합니다.")
                        .header("WWW-Authenticate", "Basic realm=\"GitCafe\"");
            }
            request.setAttribute(ATTR_GIT_USER, user);
            request.setAttribute(WebDispatcher.ATTR_USER_ID, user.getUserId());
        }
        next.handle(request, response);
    }

    /**
     * Basic 헤더의 Base64 본문을 펼친다. GitCafe 사용자 ID 와 토큰은 ASCII 로만 구성된다.
     *
     * @param header 인증 헤더 값
     * @return 사용자 ID 와 토큰이 들어 있는 문자열. 형식이 맞지 않으면 빈 문자열.
     */
    private static String decodeBasic(String header) {
        if (!header.regionMatches(true, 0, "Basic ", 0, 6)) {
            return "";
        }
        try {
            return new String(Base64.getDecoder().decode(header.substring(6).trim()), StandardCharsets.US_ASCII);
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    /**
     * 잠겨 있지 않은 사용자의 저장된 Git 토큰을 비교한다.
     *
     * @param conn DB 연결
     * @param userId 형식을 검증한 사용자 ID
     * @param token 형식을 검증한 Git 토큰
     * @return 인증한 사용자. 인증에 실패하면 null.
     * @throws SQLException 사용자나 토큰 조회에 실패한 경우
     */
    private static User authenticate(Connection conn, String userId, String token) throws SQLException {
        User user = UserDao.findByUserId(conn, userId);
        if (user == null || user.isLocked()) {
            return null;
        }
        TokenInfo stored = TokenDao.find(conn, user.getUserNo());
        return stored != null && SecureTokens.constantTimeEquals(stored.getToken(), token) ? user : null;
    }
}
