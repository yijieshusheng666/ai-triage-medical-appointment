package com.aitriage;

import com.aitriage.ai.ComplianceFilter;
import com.aitriage.ai.ReportItem;
import com.aitriage.ai.ReportReadingTextGenerator;
import com.aitriage.domain.Report;
import com.aitriage.domain.ReportReading;
import com.aitriage.repository.ReportReadingRepository;
import com.aitriage.repository.ReportRepository;
import com.aitriage.repository.VisitorRepository;
import com.aitriage.service.ReportReadingService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aitriage_compliance;MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=DATE,VALUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "aitriage.rules-dir=target/test-rules-compliance"
})
@ActiveProfiles("test")
@Import({TestClockConfig.class, ComplianceRegenerationTest.GeneratorConfig.class})
@Transactional
class ComplianceRegenerationTest {

    @Autowired
    private ReportReadingService readingService;

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private ReportReadingRepository readingRepository;

    @Autowired
    private VisitorRepository visitorRepository;

    @Autowired
    private SwitchableReadingGenerator generator;

    @Autowired
    private MutableClock clock;

    @BeforeEach
    void resetGenerator() {
        generator.reset();
    }

    @Test
    void ac15UnsafeTextRegeneratedOnceThenFallback() throws Exception {
        Report report = createReport();
        generator.mode = SwitchableReadingGenerator.Mode.ALWAYS_UNSAFE;
        ReportReading reading = readingService.generate(report.getId());

        assertNotNull(reading);
        assertEquals(2, generator.calls.get(), "不合规时应重新生成一次");
        assertTrue(reading.getSummary().contains("本报告包含需要关注的指标"));
        assertTrue(ComplianceFilter.isCompliant(reading.getSummary() + "\n" + reading.getAbnormalNotes()));
        assertFalse(reading.getSummary().contains("建议服用"));
        assertFalse(reading.getSummary().contains("可以停药"));
    }

    @Test
    void secondGenerationCanBeCompliant() throws Exception {
        Report report = createReport();
        generator.mode = SwitchableReadingGenerator.Mode.UNSAFE_ONCE;
        ReportReading reading = readingService.generate(report.getId());

        assertNotNull(reading);
        assertEquals(2, generator.calls.get());
        assertTrue(ComplianceFilter.isCompliant(reading.getSummary() + "\n" + reading.getAbnormalNotes()));
        assertTrue(reading.getSummary().contains("请以医师诊断为准"));
    }

    private Report createReport() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        Report report = new Report();
        report.setVisitorId(visitorId);
        report.setType("测试报告");
        report.setDoctorId(1L);
        report.setPublishedAt(LocalDateTime.now(clock));
        report.setAbnormalFlag(true);
        report.setItems(objectMapper().writeValueAsString(List.of(
                new ReportItem("空腹血糖", "20.0", "mmol/L", "3.9-6.1", true, "HIGH", "↑ 偏高")
        )));
        report.setConclusion("血糖升高，请结合临床。");
        return reportRepository.save(report);
    }

    private com.fasterxml.jackson.databind.ObjectMapper objectMapper() {
        return new com.fasterxml.jackson.databind.ObjectMapper();
    }

    @TestConfiguration
    static class GeneratorConfig {
        @Bean
        @Primary
        SwitchableReadingGenerator switchableReadingGenerator() {
            return new SwitchableReadingGenerator();
        }
    }

    static class SwitchableReadingGenerator implements ReportReadingTextGenerator {

        enum Mode {SAFE, ALWAYS_UNSAFE, UNSAFE_ONCE}

        private Mode mode = Mode.SAFE;
        private final AtomicInteger calls = new AtomicInteger();

        void reset() {
            mode = Mode.SAFE;
            calls.set(0);
        }

        @Override
        public GeneratedReading generate(String reportType, List<ReportItem> items, String conclusion,
                                         boolean strict) {
            int call = calls.incrementAndGet();
            if (mode == Mode.ALWAYS_UNSAFE) {
                return call == 1
                        ? new GeneratedReading("建议服用阿司匹林。", "剂量为每日一次。", false)
                        : new GeneratedReading("可以停药。", "无需复查。", false);
            }
            if (mode == Mode.UNSAFE_ONCE && call == 1) {
                return new GeneratedReading("诊断为血糖异常，建议服用降糖药。", "剂量为每日一次。", false);
            }
            return new GeneratedReading("本报告各项指标已列出，建议携带报告咨询医师。",
                    "请结合报告原文理解。", false);
        }
    }
}
