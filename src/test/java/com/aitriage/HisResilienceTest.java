package com.aitriage;

import com.aitriage.common.BizException;
import com.aitriage.integration.HisGateway;
import com.aitriage.integration.MockHisAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class HisResilienceTest extends BaseIntegrationTest {

    @Autowired
    private HisGateway hisGateway;

    @Autowired
    private MockHisAdapter mockHisAdapter;

    @Test
    void ac19CircuitBreakerDegradesAfterTenFailures() {
        try {
            hisGateway.resetCircuit();
            mockHisAdapter.failNext(10);
            LocalDate today = LocalDate.now(clock);
            for (int i = 0; i < 10; i++) {
                HisGateway.ScheduleQueryResult result = hisGateway.query(today, today.plusDays(3), null, null);
                assertTrue(result.degraded(), "HIS 失败时应降级为缓存号源");
            }
            assertTrue(hisGateway.isCircuitOpen(), "连续失败十次后应熔断");
            assertEquals(0, mockHisAdapter.remainingFailures(), "前十个请求应已调用 HIS 适配器");

            HisGateway.ScheduleQueryResult cached = hisGateway.query(today, today.plusDays(3), null, null);
            assertTrue(cached.degraded());
            assertEquals(0, mockHisAdapter.remainingFailures(), "熔断期间请求应直接走降级，不再调用 HIS");
            assertThrows(BizException.class, () -> hisGateway.verifySlot(1L),
                    "熔断期间提交预约应明确失败，不能超卖");
        } finally {
            hisGateway.resetCircuit();
            mockHisAdapter.failNext(0);
        }
    }
}
