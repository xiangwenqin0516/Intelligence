package com.xwq.intelligence;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * 完整 Spring 上下文集成测试。
 *
 * <p>会连真实 MySQL（默认 application.yml 指向 NAS 的 dev_db）并执行 DataSeeder，
 * 因此默认不跑，只有显式设置环境变量 {@code RUN_INTEGRATION_TESTS=true} 时才执行：</p>
 * <pre>set RUN_INTEGRATION_TESTS=true &amp;&amp; mvnw.cmd test</pre>
 */
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "RUN_INTEGRATION_TESTS", matches = "true")
class IntelligenceApplicationTests {

    @Test
    void contextLoads() {
    }

}
