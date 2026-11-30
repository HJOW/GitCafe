package org.duckdns.hjow.gitcafe.tools;

import java.util.regex.Pattern;

/**
 * 백업 파일(zip)의 구성을 정의한 상수 모음. 백업({@link BackupWriter})과 복원({@link BackupRestorer})이 함께 쓴다.
 *
 * <pre>
 * gitcafe-backup.properties   백업 정보 (형식 버전, GitCafe 버전, 스키마 버전, 만든 일시, 저장소 수, 사용자 수)
 * db/gitcafe.sql              DB 전체 (H2 SCRIPT 결과, UTF-8)
 * gitcafe.properties          서버 기동 설정 (있으면)
 * repos/{고유ID}.git/...      bare 저장소 파일 (디렉토리 항목 포함)
 * </pre>
 *
 * <p>이 밖의 항목이 들어 있는 zip 은 복원하지 않는다. (경로 조작 방지)</p>
 */
final class BackupFormat {

    /** 백업 파일 형식 버전. 구성을 바꾸면 올리고 복원 쪽에 변환 처리를 넣는다. */
    static final int FORMAT_VERSION = 1;

    /** 백업 정보 항목 이름. 백업 파일의 첫 항목이다. */
    static final String MANIFEST = "gitcafe-backup.properties";

    /** DB 스크립트 항목 이름. */
    static final String DB_SCRIPT = "db/gitcafe.sql";

    /** 서버 기동 설정 항목 이름. */
    static final String PROPERTIES = "gitcafe.properties";

    /** 저장소 항목의 접두어. */
    static final String REPOS_PREFIX = "repos/";

    /** 백업 정보의 키: 형식 버전. */
    static final String KEY_FORMAT = "format";

    /** 백업 정보의 키: 백업을 만든 GitCafe 버전. */
    static final String KEY_VERSION = "gitcafe.version";

    /** 백업 정보의 키: DB 스키마 버전. */
    static final String KEY_SCHEMA = "schema.version";

    /** 백업 정보의 키: 만든 일시 (yyyy-MM-dd HH:mm:ss). */
    static final String KEY_CREATED = "created.at";

    /** 백업 정보의 키: 저장소 수. */
    static final String KEY_REPOS = "repo.count";

    /** 백업 정보의 키: 사용자 수. */
    static final String KEY_USERS = "user.count";

    /** 저장소 항목의 두 번째 조각(저장소 디렉토리 이름) 형식. */
    static final Pattern REPO_DIR = Pattern.compile("[A-Za-z0-9_]{4,40}\\.git");

    /**
     * 인스턴스를 만들지 않는 상수 모음이다.
     */
    private BackupFormat() {
    }

    /**
     * zip 항목 이름이 백업 파일에 들어갈 수 있는 안전한 이름인지 확인한다.
     * 역슬래시, 절대 경로, 드라이브 문자, 빈 조각, "." 과 ".." 조각이 있으면 거부한다.
     *
     * @param name zip 항목 이름
     * @return 허용되는 이름이면 true
     */
    static boolean isAllowedEntry(String name) {
        if (name == null || name.isEmpty() || name.length() > 1000 || name.indexOf('\\') >= 0
                || name.indexOf(':') >= 0 || name.startsWith("/") || name.indexOf('\0') >= 0) {
            return false;
        }
        if (name.equals(MANIFEST) || name.equals(DB_SCRIPT) || name.equals(PROPERTIES) || name.equals(REPOS_PREFIX)) {
            return true;
        }
        if (!name.startsWith(REPOS_PREFIX)) {
            return false;
        }
        String body = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        String[] parts = body.split("/", -1);
        if (parts.length < 2 || !REPO_DIR.matcher(parts[1]).matches()) {
            return false;
        }
        for (String part : parts) {
            if (part.isEmpty() || part.equals(".") || part.equals("..")) {
                return false;
            }
        }
        return true;
    }
}
