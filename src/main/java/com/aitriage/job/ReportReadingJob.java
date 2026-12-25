package com.aitriage.job;

import com.aitriage.service.ReportReadingService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "aitriage.jobs.enabled", havingValue = "true", matchIfMissing = true)
public class ReportReadingJob {

    private final ReportReadingService readingService;

    public ReportReadingJob(ReportReadingService readingService) {
        this.readingService = readingService;
    }

    @Async
    public void generateAsync(Long reportId) {
        readingService.generate(reportId);
    }

    @Scheduled(fixedDelayString = "${aitriage.reading.scan-interval-ms:60000}", initialDelay = 30000)
    public void scanMissing() {
        readingService.generateMissing();
    }
}
