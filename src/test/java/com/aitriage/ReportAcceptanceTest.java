package com.aitriage;

import com.aitriage.ai.ComplianceFilter;
import com.aitriage.domain.Report;
import com.aitriage.domain.Visitor;
import com.aitriage.repository.AuditLogRepository;
import com.aitriage.repository.ReportRepository;
import com.aitriage.repository.VisitorRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class ReportAcceptanceTest extends BaseIntegrationTest {

    @Autowired
    private ReportRepository reportRepository;

    @Autowired
    private VisitorRepository visitorRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void ac12CrossVisitorReportAccessDeniedAndAudited() throws Exception {
        Visitor otherPatientVisitor = visitorRepository.findByPatientIdOrderByIdAsc(3L).get(0);
        mockMvc.perform(as(get("/api/reports").param("visitorId", String.valueOf(otherPatientVisitor.getId())),
                        1, "PATIENT"))
                .andExpect(status().isForbidden());
        assertTrue(auditLogRepository.findByActionOrderByIdDesc("REPORT_ACCESS_DENIED").stream()
                .anyMatch(log -> String.valueOf(otherPatientVisitor.getId()).equals(log.getTargetId())));
    }

    @Test
    void ac13AbnormalItemsHaveTextAndColorFlag() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        long reportId = reportId(visitorId, "生化检查");
        MvcResult result = mockMvc.perform(as(get("/api/reports/" + reportId), 1, "PATIENT"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode items = data(result).path("items");
        assertTrue(items.size() > 0);
        boolean found = false;
        for (JsonNode item : items) {
            if (item.path("abnormal").asBoolean()) {
                found = true;
                assertTrue(item.path("abnormalText").asText().contains("偏高")
                        || item.path("abnormalText").asText().contains("偏低")
                        || item.path("abnormalText").asText().contains("异常"));
            }
        }
        assertTrue(found, "生化报告应含异常项");
    }

    @Test
    void ac14ReadingIsCompliantAndHasDisclaimer() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        long reportId = reportId(visitorId, "生化检查");
        MvcResult result = mockMvc.perform(as(get("/api/reports/" + reportId + "/reading"), 1, "PATIENT"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode reading = data(result);
        assertTrue(reading.path("available").asBoolean());
        String summary = reading.path("summary").asText();
        String notes = reading.path("abnormalNotes").asText();
        assertTrue(summary.contains("请以医师诊断为准"));
        assertTrue(ComplianceFilter.isCompliant(summary + "\n" + notes),
                "解读不得包含诊断结论或用药建议");
    }

    @Test
    void unpublishedReportShowsProcessing() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        Report unpublished = reportRepository.findByVisitorIdOrderByIdDesc(visitorId).stream()
                .filter(report -> report.getPublishedAt() == null)
                .findFirst().orElseThrow();
        mockMvc.perform(as(get("/api/reports/" + unpublished.getId()), 1, "PATIENT"))
                .andExpect(status().isConflict());
    }

    @Test
    void reportListExcludesUnpublishedAndDoctorAccessIsScoped() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        MvcResult result = mockMvc.perform(as(get("/api/reports").param("visitorId", String.valueOf(visitorId)),
                        1, "PATIENT"))
                .andExpect(status().isOk())
                .andReturn();
        for (JsonNode item : data(result)) {
            assertTrue(item.path("publishedAt").asText().length() > 0);
        }
        mockMvc.perform(as(get("/api/reports").param("visitorId", String.valueOf(visitorId)), 1, "DOCTOR"))
                .andExpect(status().isOk());
        mockMvc.perform(as(get("/api/reports").param("visitorId", String.valueOf(visitorId)), 3, "DOCTOR"))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(get("/api/reports").param("visitorId", String.valueOf(visitorId)), 301, "MANAGER"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ac21SensitiveFieldsAreEncryptedAtRest() {
        String visitorName = jdbcTemplate.queryForObject(
                "select name_enc from visitor where id = 1", String.class);
        String visitorIdCard = jdbcTemplate.queryForObject(
                "select id_card_enc from visitor where id = 1", String.class);
        String patientPhone = jdbcTemplate.queryForObject(
                "select phone_enc from patient where id = 1", String.class);
        String reportItems = jdbcTemplate.queryForObject(
                "select items from report where id = 1", String.class);
        String reportConclusion = jdbcTemplate.queryForObject(
                "select conclusion from report where id = 1", String.class);

        assertTrue(visitorName.startsWith("enc:v1:"));
        assertTrue(visitorIdCard.startsWith("enc:v1:"));
        assertTrue(patientPhone.startsWith("enc:v1:"));
        assertTrue(reportItems.startsWith("enc:v1:"));
        assertTrue(reportConclusion.startsWith("enc:v1:"));
        assertFalse(visitorName.contains("张伟"));
        assertFalse(reportConclusion.contains("转氨酶"));
    }

    @Test
    void ac22ReportViewAuditedAndAuditImmutable() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        long reportId = reportId(visitorId, "生化检查");
        mockMvc.perform(as(get("/api/reports/" + reportId), 1, "PATIENT"))
                .andExpect(status().isOk());
        assertTrue(auditLogRepository.findByActionOrderByIdDesc("REPORT_VIEW").stream()
                .anyMatch(log -> String.valueOf(reportId).equals(log.getTargetId())));

        assertThrows(DataAccessException.class, () -> jdbcTemplate.execute("delete from audit_log"));
        assertThrows(DataAccessException.class,
                () -> jdbcTemplate.execute("update audit_log set action = 'TAMPERED'"));
    }

    @Test
    void criticalReportProducesAlert() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        long reportId = reportId(visitorId, "心肌标志物");
        MvcResult detail = mockMvc.perform(as(get("/api/reports/" + reportId), 1, "PATIENT"))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(data(detail).path("criticalAlert").asText().contains("尽快"));
        MvcResult reading = mockMvc.perform(as(get("/api/reports/" + reportId + "/reading"), 1, "PATIENT"))
                .andExpect(status().isOk())
                .andReturn();
        assertTrue(data(reading).path("criticalAlert").asText().contains("尽快"));
    }

    private long reportId(long visitorId, String type) {
        return reportRepository.findByVisitorIdAndPublishedAtIsNotNullOrderByPublishedAtDesc(visitorId)
                .stream()
                .filter(report -> type.equals(report.getType()))
                .findFirst()
                .map(Report::getId)
                .orElseThrow();
    }
}
