package com.aitriage.job;

import com.aitriage.service.AppointmentService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

@Component
@ConditionalOnProperty(name = "aitriage.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class MissedAppointmentJob {

    private static final Logger log = LoggerFactory.getLogger(MissedAppointmentJob.class);

    private final AppointmentService appointmentService;
    private final Clock clock;

    public MissedAppointmentJob(AppointmentService appointmentService, Clock clock) {
        this.appointmentService = appointmentService;
        this.clock = clock;
    }

    @Scheduled(zone = "Asia/Shanghai", cron = "0 10 0 * * *")
    public void markMissed() {
        int count = appointmentService.markMissedBefore(LocalDate.now(clock));
        if (count > 0) {
            log.info("爽约标记完成，共 {} 条", count);
        }
    }
}
