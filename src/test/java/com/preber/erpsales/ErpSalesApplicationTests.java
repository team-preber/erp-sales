package com.preber.erpsales;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

// 테스트 코드 수행시 테스트용 애플리케이션 yml을 사용해 진행
@ActiveProfiles("test")
@EnablePostgresTestContainer
@SpringBootTest
class ErpSalesApplicationTests {

    @Test
    void contextLoads() {
    }

}
