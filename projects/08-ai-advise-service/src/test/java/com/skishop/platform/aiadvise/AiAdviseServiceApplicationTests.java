package com.skishop.platform.aiadvise;

import com.skishop.platform.aiadvise.config.TestContainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestContainersConfiguration.class)
class AiAdviseServiceApplicationTests {

    @Test
    void contextLoads() {
    }
}
