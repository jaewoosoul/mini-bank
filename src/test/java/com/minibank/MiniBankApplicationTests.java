package com.minibank;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class MiniBankApplicationTests {

    @Test
    void contextLoads() {
        // 스프링 설정과 테스트용 MySQL 연결이 오류 없이 올라오는지 확인한다.
    }
}
