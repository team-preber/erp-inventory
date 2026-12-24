package com.preber.erpinventory;

import com.preber.erpcommon.testsupport.container.EnablePostgresTestContainer;
import com.preber.erpcommon.testsupport.container.EnableRedisTestContainer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest
@EnablePostgresTestContainer
@EnableRedisTestContainer
class ErpInventoryApplicationTests {

    @Test
    void contextLoads() {
    }

}
