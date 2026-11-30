package org.duckdns.hjow.gitcafe.db;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * DB 연결 하나로 수행하는 작업. {@link Database#execute(SqlWork)} 와 {@link Database#inTransaction(SqlWork)} 에 람다로 넘긴다.
 *
 * <p>사용법: {@code User user = database.execute(conn -> UserDao.findByUserId(conn, "admin"));}</p>
 *
 * @param <T> 작업 결과의 타입. 돌려줄 값이 없으면 {@link Void} 를 쓰고 null 을 반환한다.
 */
public interface SqlWork<T> {

    /**
     * 넘겨받은 연결로 작업을 수행한다. 연결을 닫거나 커밋하지 않는다. (호출한 쪽이 맡는다)
     *
     * @param conn DB 연결
     * @return 작업 결과
     * @throws SQLException DB 작업에 실패한 경우
     */
    T run(Connection conn) throws SQLException;
}
