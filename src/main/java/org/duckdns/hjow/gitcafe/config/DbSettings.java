package org.duckdns.hjow.gitcafe.config;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

import org.duckdns.hjow.gitcafe.db.Database;

/**
 * DB 의 설정 테이블(GC_SETTING)에 저장된 실행 중 설정을 읽고 쓰는 클래스.
 *
 * <p>읽은 값은 메모리에 보관하므로 매번 DB 를 조회하지 않는다. {@link #setInt(SettingKey, int)} 로 값을 바꾸면
 * DB 와 메모리 값이 함께 바뀌어 재시작 없이 바로 적용된다.</p>
 *
 * <p>초기설정 전이라 테이블이 없거나 DB 조회에 실패하면 {@link SettingKey} 의 기본값을 돌려준다.</p>
 */
public final class DbSettings {

    /** 이 클래스의 로거. */
    private static final Logger LOG = Logger.getLogger(DbSettings.class.getName());

    /** 설정 테이블이 있는 데이터베이스. */
    private final Database database;

    /** DB 에서 읽은 값을 보관하는 메모리 캐시. (키 문자열 → 값) */
    private final ConcurrentHashMap<String, Integer> cache = new ConcurrentHashMap<String, Integer>();

    /**
     * 지정한 데이터베이스의 설정 테이블을 사용하는 객체를 만든다.
     *
     * @param database 설정 테이블이 있는 데이터베이스
     */
    public DbSettings(Database database) {
        this.database = database;
    }

    /**
     * 설정 값을 정수로 읽는다. 저장된 값이 없거나, 숫자가 아니거나, 허용 범위를 벗어나면 기본값을 반환한다.
     *
     * @param key 읽을 설정 항목
     * @return 설정 값 또는 기본값
     */
    public int getInt(SettingKey key) {
        Integer cached = cache.get(key.getKey());
        if (cached != null) {
            return cached.intValue();
        }
        if (!database.isSchemaReady()) {
            return key.getDefaultValue();
        }
        int value = key.getDefaultValue();
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement("SELECT SETTING_VALUE FROM GC_SETTING WHERE SETTING_KEY = ?")) {
            ps.setString(1, key.getKey());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String text = rs.getString(1);
                    try {
                        int parsed = Integer.parseInt(text.trim());
                        if (key.isValid(parsed)) {
                            value = parsed;
                        }
                    } catch (RuntimeException e) {
                        LOG.warning("설정 " + key.getKey() + " 의 저장된 값이 올바르지 않아 기본값을 사용합니다.");
                    }
                }
            }
        } catch (SQLException e) {
            LOG.log(Level.WARNING, "설정 " + key.getKey() + " 을 읽지 못해 기본값을 사용합니다.", e);
            return key.getDefaultValue();
        }
        cache.put(key.getKey(), Integer.valueOf(value));
        return value;
    }

    /**
     * 설정 값을 DB 에 저장하고 메모리 값도 바꾼다.
     *
     * @param key   저장할 설정 항목
     * @param value 저장할 값. 항목의 허용 범위 안이어야 한다.
     * @throws IllegalArgumentException 값이 허용 범위를 벗어난 경우
     * @throws SQLException             DB 에 저장하지 못한 경우 (초기설정 전이라 테이블이 없는 경우 포함)
     */
    public void setInt(SettingKey key, int value) throws SQLException {
        if (!key.isValid(value)) {
            throw new IllegalArgumentException(key.getKey() + " 값은 " + key.getMinValue() + " 이상 "
                    + key.getMaxValue() + " 이하여야 합니다: " + value);
        }
        try (Connection conn = database.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "MERGE INTO GC_SETTING (SETTING_KEY, SETTING_VALUE) KEY (SETTING_KEY) VALUES (?, ?)")) {
            ps.setString(1, key.getKey());
            ps.setString(2, String.valueOf(value));
            ps.executeUpdate();
        }
        cache.put(key.getKey(), Integer.valueOf(value));
    }

    /**
     * 모든 설정 항목({@link SettingKey})의 기본값을 설정 테이블에 저장한다. 이미 저장된 값은 기본값으로 덮어쓴다.
     * 초기설정 트랜잭션 안에서 호출한다. 호출한 뒤에는 {@link #clearCache()} 로 메모리 값을 비워야 한다.
     *
     * @param conn DB 연결 (호출한 쪽이 커밋한다)
     * @throws SQLException 저장에 실패한 경우
     */
    public static void writeDefaults(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "MERGE INTO GC_SETTING (SETTING_KEY, SETTING_VALUE) KEY (SETTING_KEY) VALUES (?, ?)")) {
            for (SettingKey key : SettingKey.values()) {
                ps.setString(1, key.getKey());
                ps.setString(2, String.valueOf(key.getDefaultValue()));
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    /**
     * 메모리에 보관한 값을 모두 버린다. 다음에 읽을 때 DB 에서 다시 조회한다.
     * DB 를 직접 고친 뒤나 초기설정 직후에 호출한다.
     */
    public void clearCache() {
        cache.clear();
    }
}
