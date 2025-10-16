package com.skishop.platform.point;

import com.skishop.platform.point.testing.PostgresTestContainer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest
@ActiveProfiles("test")
class PointServiceApplicationTests extends PostgresTestContainer {

    @Test
    void contextLoads() {
    }
}

