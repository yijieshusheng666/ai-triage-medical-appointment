package com.aitriage.job;

import com.aitriage.service.AppointmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/**
 * 启动补偿：应用未运行时错过的爽约标记，在启动后补做（只处理就诊日期早于今天的预约）。
 */
@Component
@Order(3)
@ConditionalOnProperty(name = "aitriage.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class StartupCatchUpJob implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupCatchUpJob.class);

    private final AppointmentService appointmentService;
    private final Clock clock;

    public StartupCatchUpJob(AppointmentService appointmentService, Clock clock) {
        this.appointmentService = appointmentService;
        this.clock = clock;
    }

    @Override
    public void run(ApplicationArguments args) {
        int count = appointmentService.markMissedBefore(LocalDate.now(clock));
        if (count > 0) {
            log.info("启动补偿：标记爽约 {} 条", count);
        }
    }
}
