package com.minibank.common.health;

import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/** 웹 계층만 띄우고 HealthService는 가짜로 바꿔, 상태별 HTTP 코드 변환을 확인한다. */
@WebMvcTest(HealthController.class)
class HealthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private HealthService healthService;

    @Test
    void DB가_DOWN이면_503과_DOWN을_응답한다() throws Exception {
        given(healthService.check())
                .willReturn(new HealthResponse(HealthStatus.DOWN, HealthStatus.DOWN));

        mockMvc.perform(get("/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().json("""
                        {"status": "DOWN", "db": "DOWN"}
                        """, true));
    }
}
