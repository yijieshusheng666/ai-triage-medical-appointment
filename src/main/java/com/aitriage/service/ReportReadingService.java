package com.aitriage.service;

import com.aitriage.ai.*;
import com.aitriage.domain.Report;
import com.aitriage.domain.ReportReading;
import com.aitriage.domain.Visitor;
import com.aitriage.repository.ReportReadingRepository;
import com.aitriage.repository.ReportRepository;
import com.aitriage.repository.VisitorRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

@Service
public class ReportReadingService {

    private static final Logger log = LoggerFactory.getLogger(ReportReadingService.class);
    private static final String DISCLAIMER = "请以医师诊断为准";
    private static final String FALLBACK_SUMMARY = "本报告包含需要关注的指标，具体意义请咨询开具报告的医师。";
    private static final String FALLBACK_NOTES = "部分指标超出参考范围，请携带报告咨询开具医师。";

    private final ReportRepository reportRepository;
    private final ReportReadingRepository readingRepository;
    private final VisitorRepository visitorRepository;
    private final ReportReadingTextGenerator textGenerator;
    private final ReportAnalyzer analyzer;
    private final NotificationService notificationService;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public ReportReadingService(ReportRepository reportRepository,
                                ReportReadingRepository readingRepository,
                                VisitorRepository visitorRepository,
                                ReportReadingTextGenerator textGenerator,
                                ReportAnalyzer analyzer,
                                NotificationService notificationService,
                                AuditService auditService,
                                ObjectMapper objectMapper,
                                Clock clock) {
        this.reportRepository = reportRepository;
        this.readingRepository = readingRepository;
        this.visitorRepository = visitorRepository;
        this.textGenerator = textGenerator;
        this.analyzer = analyzer;
        this.notificationService = notificationService;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Transactional
    public ReportReading generate(Long reportId) {
        Report report = reportRepository.findById(reportId).orElse(null);
        if (report == null || report.getPublishedAt() == null) {
            return null;
        }
        ReportReading existing = readingRepository.findByReportId(reportId).orElse(null);
        if (existing != null) {
            return existing;
        }
        Visitor visitor = visitorRepository.findById(report.getVisitorId()).orElse(null);
        List<ReportItem> items = parseItems(report.getItems());
        if (items.isEmpty() || items.stream().anyMatch(analyzer::needsReview)) return null;
        String sanitizedConclusion = sanitize(report.getConclusion(), visitor);

        ReportReadingTextGenerator.GeneratedReading generated;
        try {
            generated = textGenerator.generate(report.getType(), items, sanitizedConclusion, false);
            if (!ComplianceFilter.isCompliant(generated.summary() + "\n" + generated.abnormalNotes())) {
                log.warn("报告解读命中禁用表述，重新生成一次 reportId={} violations={}",
                        reportId, ComplianceFilter.violations(
                                generated.summary() + "\n" + generated.abnormalNotes()));
                generated = textGenerator.generate(report.getType(), items, sanitizedConclusion, true);
            }
            if (!ComplianceFilter.isCompliant(generated.summary() + "\n" + generated.abnormalNotes())) {
                log.warn("报告解读二次生成仍不合规，使用通用文案 reportId={}", reportId);
                generated = fallback(items);
            }
        } catch (RuntimeException ex) {
            log.warn("报告解读生成失败 reportId={}: {}", reportId, ex.getMessage());
            return null;
        }

        List<ReportItem> criticalItems = analyzer.criticalItems(items);
        boolean critical = generated.critical() || !criticalItems.isEmpty();
        String summary = generated.summary();
        if (critical) {
            String alert = analyzer.criticalAlert(items);
            if (alert != null && !summary.contains("尽快联系医师")) {
                summary = summary + " " + alert;
            }
        }
        if (!summary.contains(DISCLAIMER)) {
            summary = summary + " " + DISCLAIMER;
        }

        ReportReading reading = new ReportReading();
        reading.setReportId(reportId);
        reading.setSummary(summary);
        reading.setAbnormalNotes(generated.abnormalNotes());
        reading.setGeneratedAt(LocalDateTime.now(clock));
        reading = readingRepository.save(reading);

        if (critical && report.getDoctorId() != null) {
            notificationService.notifyDoctor(report.getDoctorId(), "CRITICAL_REPORT_PUSH", reportId,
                    analyzer.criticalAlert(items));
        }
        return reading;
    }

    @Transactional
    public int generateMissing() {
        int count = 0;
        for (Report report : reportRepository.findPublishedWithoutReading()) {
            if (generate(report.getId()) != null) {
                count++;
            }
        }
        return count;
    }

    private ReportReadingTextGenerator.GeneratedReading fallback(List<ReportItem> items) {
        boolean critical = !analyzer.criticalItems(items).isEmpty();
        String summary = FALLBACK_SUMMARY;
        if (critical) {
            String alert = analyzer.criticalAlert(items);
            if (alert != null) {
                summary = summary + " " + alert;
            }
        }
        if (!summary.contains(DISCLAIMER)) {
            summary = summary + " " + DISCLAIMER;
        }
        return new ReportReadingTextGenerator.GeneratedReading(summary, FALLBACK_NOTES, critical);
    }

    private String sanitize(String text, Visitor visitor) {
        if (text == null) {
            return null;
        }
        String result = text;
        if (visitor != null) {
            if (visitor.getNameEnc() != null) {
                result = result.replace(visitor.getNameEnc(), "[姓名]");
            }
            if (visitor.getIdCardEnc() != null) {
                result = result.replace(visitor.getIdCardEnc(), "[证件号]");
            }
            if (visitor.getPhoneEnc() != null) {
                result = result.replace(visitor.getPhoneEnc(), "[手机号]");
            }
        }
        return result;
    }

    private List<ReportItem> parseItems(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<ReportItem> items = objectMapper.readValue(json, new TypeReference<>() {});
            return items == null || items.stream().anyMatch(java.util.Objects::isNull) ? List.of() : items;
        } catch (Exception ex) {
            log.warn("报告项目解析失败，跳过解读");
            return List.of();
        }
    }

    public List<ReportItem> readItems(String json) {
        return parseItems(json);
    }
}
