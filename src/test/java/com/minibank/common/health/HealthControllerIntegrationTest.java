package com.minibank.common.health;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.minibank.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** 앱 전체 + 실제 MySQL(Testcontainers)로 /health를 호출한다. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class HealthControllerIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void DB가_정상이면_200과_UP을_응답한다() throws Exception {
        mockMvc.perform(get("/health"))
                .andExpect(status().isOk())
                // strict=true: 이 두 필드 외에 다른 필드(접속 정보 등)가 있으면 실패한다.
                .andExpect(content().json("""
                        {"status": "UP", "db": "UP"}
                        """, true));
    }
}
