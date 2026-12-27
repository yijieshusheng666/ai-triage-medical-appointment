package com.aitriage.service;

import com.aitriage.ai.ReportAnalyzer;
import com.aitriage.ai.ReportItem;
import com.aitriage.common.BizException;
import com.aitriage.domain.Doctor;
import com.aitriage.domain.Report;
import com.aitriage.domain.ReportReading;
import com.aitriage.domain.Role;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.ReportReadingRepository;
import com.aitriage.repository.ReportRepository;
import com.aitriage.security.Auth;
import com.aitriage.security.AuthContext;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

@Service
public class ReportService {

    private static final String DISCLAIMER = "请以医师诊断为准";

    private final ReportRepository reportRepository;
    private final ReportReadingRepository readingRepository;
    private final ReportReadingService readingService;
    private final DoctorRepository doctorRepository;
    private final VisitorService visitorService;
    private final ReportAnalyzer analyzer;
    private final AuditService auditService;

    public ReportService(ReportRepository reportRepository,
                         ReportReadingRepository readingRepository,
                         ReportReadingService readingService,
                         DoctorRepository doctorRepository,
                         VisitorService visitorService,
                         ReportAnalyzer analyzer,
                         AuditService auditService) {
        this.reportRepository = reportRepository;
        this.readingRepository = readingRepository;
        this.readingService = readingService;
        this.doctorRepository = doctorRepository;
        this.visitorService = visitorService;
        this.analyzer = analyzer;
        this.auditService = auditService;
    }

    public List<ReportSummary> list(Long visitorId) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.DOCTOR);
        visitorService.requireAccessible(visitorId, auth);
        List<Report> reports = reportRepository
                .findByVisitorIdAndPublishedAtIsNotNullOrderByPublishedAtDesc(visitorId);
        auditService.log(auth.auditId(), "REPORT_LIST", "VISITOR", visitorId);
        return reports.stream()
                .map(report -> new ReportSummary(
                        report.getId(),
                        report.getType(),
                        report.getAbnormalFlag(),
                        report.getPublishedAt(),
                        doctorName(report.getDoctorId()),
                        readingAvailable(report)
                ))
                .toList();
    }

    public ReportDetail detail(Long reportId) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.DOCTOR);
        Report report = requireAccessibleReport(reportId, auth);
        if (report.getPublishedAt() == null) {
            throw BizException.conflict("报告正在处理中");
        }
        auditService.log(auth.auditId(), "REPORT_VIEW", "REPORT", reportId);
        List<ReportItem> items = readingService.readItems(report.getItems());
        List<ItemView> itemViews = items.stream().map(this::toItemView).toList();
        return new ReportDetail(
                report.getId(),
                report.getType(),
                itemViews,
                report.getConclusion(),
                report.getAbnormalFlag(),
                analyzer.criticalAlert(items),
                report.getPublishedAt(),
                doctorName(report.getDoctorId()),
                canRead(report, items)
        );
    }

    public ReportReadingView reading(Long reportId) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.DOCTOR);
        Report report = requireAccessibleReport(reportId, auth);
        if (report.getPublishedAt() == null) {
            throw BizException.conflict("报告正在处理中");
        }
        auditService.log(auth.auditId(), "REPORT_READING_VIEW", "REPORT", reportId);
        List<ReportItem> items = readingService.readItems(report.getItems());
        String criticalAlert = analyzer.criticalAlert(items);
        ReportReading reading = readingRepository.findByReportId(reportId).orElse(null);
        if (items.stream().anyMatch(analyzer::needsReview)) {
            return new ReportReadingView(false, "结果与参考范围标记不一致，解读暂停，请联系医师核对。",
                    null, null, null, DISCLAIMER, criticalAlert);
        }
        if (reading == null || items.isEmpty()) {
            return new ReportReadingView(false, "解读暂不可用",
                    null, null, null, DISCLAIMER, criticalAlert);
        }
        return new ReportReadingView(
                true,
                null,
                reading.getSummary(),
                reading.getAbnormalNotes(),
                reading.getGeneratedAt(),
                DISCLAIMER,
                criticalAlert
        );
    }

    private Report requireAccessibleReport(Long reportId, AuthContext auth) {
        Report report = reportRepository.findById(reportId)
                .orElseThrow(() -> BizException.notFound("报告不存在"));
        visitorService.requireAccessible(report.getVisitorId(), auth);
        return report;
    }

    private ItemView toItemView(ReportItem item) {
        String abnormalText = item.abnormalText();
        if (abnormalText == null || abnormalText.isBlank()) {
            String direction = analyzer.direction(item);
            abnormalText = "HIGH".equals(direction) ? "↑ 偏高"
                    : "LOW".equals(direction) ? "↓ 偏低"
                    : item.abnormal() ? "异常" : null;
        }
        return new ItemView(item.name(), item.value(), item.unit(), item.referenceRange(),
                item.abnormal(), abnormalText, analyzer.needsReview(item));
    }

    private boolean readingAvailable(Report report) {
        return canRead(report, readingService.readItems(report.getItems()));
    }

    private boolean canRead(Report report, List<ReportItem> items) {
        return !items.isEmpty() && items.stream().noneMatch(analyzer::needsReview)
                && readingRepository.existsByReportId(report.getId());
    }

    private String doctorName(Long doctorId) {
        if (doctorId == null) {
            return null;
        }
        return doctorRepository.findById(doctorId).map(Doctor::getName).orElse(null);
    }

    public record ReportSummary(Long id, String type, Boolean abnormalFlag, LocalDateTime publishedAt,
                                String doctorName, boolean readingAvailable) {
    }

    public record ItemView(String name, String value, String unit, String referenceRange,
                           boolean abnormal, String abnormalText, boolean needsReview) {
    }

    public record ReportDetail(Long id, String type, List<ItemView> items, String conclusion,
                               Boolean abnormalFlag, String criticalAlert, LocalDateTime publishedAt,
                               String doctorName, boolean readingAvailable) {
    }

    public record ReportReadingView(boolean available, String message, String summary, String abnormalNotes,
                                    LocalDateTime generatedAt, String disclaimer, String criticalAlert) {
    }
}
