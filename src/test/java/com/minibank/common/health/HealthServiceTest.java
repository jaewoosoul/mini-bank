package com.minibank.common.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.sql.Connection;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;

/** Spring 없이 HealthService만 떼어 내, DB 실패를 DOWN으로 판단하는지 확인한다. */
class HealthServiceTest {

    private final DataSource dataSource = mock(DataSource.class);
    private final HealthService healthService = new HealthService(dataSource);

    @Test
    void 커넥션을_얻지_못하면_DOWN이다() throws Exception {
        given(dataSource.getConnection()).willThrow(new SQLException("connection refused"));

        HealthResponse response = healthService.check();

        assertThat(response).isEqualTo(new HealthResponse(HealthStatus.DOWN, HealthStatus.DOWN));
    }

    @Test
    void DB가_확인_요청에_응답하지_않으면_DOWN이다() throws Exception {
        Connection connection = mock(Connection.class);
        given(dataSource.getConnection()).willReturn(connection);
        given(connection.isValid(2)).willReturn(false);

        HealthResponse response = healthService.check();

        assertThat(response).isEqualTo(new HealthResponse(HealthStatus.DOWN, HealthStatus.DOWN));
    }
}
