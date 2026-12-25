package com.minibank.common.health;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** 앱과 DB 상태를 확인한다. HTTP는 모르고, 상태 판단만 맡는다. */
@Service
public class HealthService {

    private static final Logger log = LoggerFactory.getLogger(HealthService.class);

    /** DB가 확인 요청에 응답하기를 기다리는 최대 시간(초). */
    private static final int DB_CHECK_TIMEOUT_SECONDS = 2;

    private final DataSource dataSource;

    // 생성자가 하나뿐이면 Spring이 이 생성자로 DataSource 빈을 넣어 준다(생성자 주입).
    public HealthService(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    public HealthResponse check() {
        HealthStatus db = checkDatabase();
        // 지금은 DB가 유일한 구성 요소라 DB 상태가 곧 앱 전체 상태다.
        return new HealthResponse(db, db);
    }

    private HealthStatus checkDatabase() {
        // try-with-resources: 블록이 끝나면 커넥션을 자동으로 close(=풀에 반납)한다.
        try (Connection connection = dataSource.getConnection()) {
            // isValid는 DB 서버에 실제로 확인 요청(MySQL ping)을 보내고 응답을 기다린다.
            return connection.isValid(DB_CHECK_TIMEOUT_SECONDS) ? HealthStatus.UP : HealthStatus.DOWN;
        } catch (SQLException e) {
            // 예외 메시지에는 DB 주소·계정이 들어 있을 수 있어 예외 종류만 남긴다.
            log.warn("DB health check failed: {}", e.getClass().getSimpleName());
            return HealthStatus.DOWN;
        }
    }
}
