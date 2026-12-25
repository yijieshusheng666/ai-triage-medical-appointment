package com.aitriage;

import com.aitriage.ai.EmergencyRuleEngine;
import com.aitriage.ai.ElementExtractor;
import com.aitriage.ai.TriageElements;
import com.aitriage.domain.Schedule;
import com.aitriage.domain.ScheduleStatus;
import com.aitriage.repository.AuditLogRepository;
import com.aitriage.repository.ScheduleRepository;
import com.aitriage.repository.TriageSessionRepository;
import com.aitriage.repository.VisitorRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class TriageAcceptanceTest extends BaseIntegrationTest {

    @Autowired
    private ElementExtractor elementExtractor;

    @Autowired
    private EmergencyRuleEngine emergencyRuleEngine;

    @Autowired
    private VisitorRepository visitorRepository;

    @Autowired
    private ScheduleRepository scheduleRepository;

    @Autowired
    private TriageSessionRepository triageSessionRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Test
    void ac01ElementExtraction() {
        TriageElements elements = new TriageElements();
        elementExtractor.extract("这两天胸口闷，爬楼特别喘", null, elements);

        assertTrue(elements.getSymptoms().contains("CHEST_PAIN"), "应识别胸闷");
        assertTrue(elements.getSymptoms().contains("DYSPNEA"), "应识别气促");
        assertEquals("胸口", elements.getLocation());
        assertEquals("2天", elements.getDuration());
        assertTrue(elements.getTrigger().contains("爬楼"), "应识别活动诱因");
    }

    @Test
    void ac01AndAc02MultiRoundTriage() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        Map<String, Object> create = Map.of(
                "visitorId", visitorId,
                "chiefComplaint", "这两天胸口闷，爬楼特别喘"
        );
        MvcResult created = mockMvc.perform(as(post("/api/triage/sessions"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(create)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = data(created);
        long sessionId = data.path("sessionId").asLong();
        assertTrue(sessionId > 0);
        assertTrue(data.path("questions").size() > 0, "要素不全时应追问");
        for (JsonNode question : data.path("questions")) {
            String field = question.path("field").asText();
            assertNotEquals("location", field, "部位已抽取，不应重复追问");
            assertNotEquals("duration", field, "时长已抽取，不应重复追问");
            assertNotEquals("trigger", field, "诱因已抽取，不应重复追问");
        }

        JsonNode result = data.path("result");
        int turns = 0;
        while (result.isMissingNode() && turns < 5) {
            String field = data.path("questions").size() > 0
                    ? data.path("questions").get(0).path("field").asText() : "";
            MvcResult answered = mockMvc.perform(as(post("/api/triage/sessions/" + sessionId + "/answer"),
                            1, "PATIENT")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("field", field, "answer", answerFor(field)))))
                    .andExpect(status().isOk())
                    .andReturn();
            data = data(answered);
            result = data.path("result");
            turns++;
        }
        assertFalse(result.isMissingNode(), "问诊应在五轮内完成");
        String symptoms = result.path("symptoms").toString();
        assertTrue(symptoms.contains("CHEST_PAIN"));
        assertTrue(symptoms.contains("DYSPNEA"));
        assertTrue(result.path("reason").asText().contains("2天"));
        assertTrue(result.path("reason").asText().contains("爬楼"));
        assertTrue(triageSessionRepository.findById(sessionId).orElseThrow().getRounds() <= 5);
    }

    @Test
    void ac02RoundsNeverExceedFive() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        MvcResult created = mockMvc.perform(as(post("/api/triage/sessions"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("visitorId", visitorId, "chiefComplaint", "不太舒服"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = data(created);
        long sessionId = data.path("sessionId").asLong();
        JsonNode result = data.path("result");
        int turns = 0;
        while (result.isMissingNode() && turns < 5) {
            String field = data.path("questions").size() > 0
                    ? data.path("questions").get(0).path("field").asText() : "";
            MvcResult answered = mockMvc.perform(as(post("/api/triage/sessions/" + sessionId + "/answer"),
                            1, "PATIENT")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("field", field, "answer", answerFor(field)))))
                    .andExpect(status().isOk())
                    .andReturn();
            data = data(answered);
            result = data.path("result");
            turns++;
        }
        assertFalse(result.isMissingNode(), "达到轮次上限也必须给出规则兜底建议");
        assertTrue(triageSessionRepository.findById(sessionId).orElseThrow().getRounds() <= 5);
    }

    @Test
    void ac05EmergencyRuleAndGuide() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        MvcResult created = createEmergencySession(visitorId);
        JsonNode data = data(created);
        JsonNode result = data.path("result");
        assertFalse(result.isMissingNode(), "规则命中应立刻返回急诊结论");
        assertEquals("EMERGENCY", result.path("urgency").asText());
        assertFalse(result.path("bookingEntryVisible").asBoolean());
        assertTrue(result.path("emergency").path("address").asText().length() > 0);
        assertEquals(120, result.path("emergency").path("callNumber").asInt());
        String hits = result.path("ruleHits").toString();
        assertTrue(hits.contains("ER-01"));
        assertTrue(hits.contains("ER-08"));
        assertTrue(data.path("questions").isEmpty());
    }

    @Test
    void ac06RuleLevelCannotBeDowngraded() {
        TriageElements elements = new TriageElements();
        elementExtractor.extract("胸痛半小时不缓解，出冷汗", null, elements);
        EmergencyRuleEngine.RuleEvaluation evaluation =
                emergencyRuleEngine.evaluate("胸痛半小时不缓解，出冷汗", elements, true);
        assertEquals(com.aitriage.domain.Urgency.EMERGENCY, evaluation.ruleUrgency());
        assertEquals(com.aitriage.domain.Urgency.EMERGENCY, evaluation.finalUrgency(),
                "模型通道不得下调规则通道的急诊等级");
    }

    @Test
    void ac08EmergencyOverrideRequiresConfirmationAndIsAudited() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        MvcResult created = createEmergencySession(visitorId);
        long sessionId = data(created).path("sessionId").asLong();

        Schedule target = scheduleRepository.findAll().stream()
                .filter(schedule -> schedule.getStatus() == ScheduleStatus.OPEN)
                .filter(schedule -> !schedule.getDate().isBefore(LocalDate.now(clock)))
                .filter(schedule -> schedule.getBooked() < schedule.getQuota())
                .findFirst().orElseThrow();
        Map<String, Object> booking = new HashMap<>();
        booking.put("visitorId", visitorId);
        booking.put("scheduleId", target.getId());
        booking.put("triageSessionId", sessionId);
        booking.put("emergencyOverrideConfirmed", false);

        mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", "ac08-unconfirmed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(booking)))
                .andExpect(status().isConflict());

        booking.put("emergencyOverrideConfirmed", true);
        MvcResult booked = mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", "ac08-confirmed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(booking)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode appointment = data(booked);
        assertEquals("EMERGENCY_OVERRIDE", appointment.path("source").asText());
        long appointmentId = appointment.path("id").asLong();
        assertTrue(auditLogRepository.findByActionOrderByIdDesc("EMERGENCY_OVERRIDE_BOOKING").stream()
                .anyMatch(log -> String.valueOf(appointmentId).equals(log.getTargetId())));
    }

    private MvcResult createEmergencySession(long visitorId) throws Exception {
        return mockMvc.perform(as(post("/api/triage/sessions"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "visitorId", visitorId,
                                "chiefComplaint", "胸痛半小时不缓解，出冷汗"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
    }

    private String answerFor(String field) {
        return switch (field) {
            case "location" -> "胸口";
            case "duration" -> "两天";
            case "nature" -> "闷闷的";
            case "trigger" -> "爬楼后加重";
            case "accompanying" -> "没有出冷汗，就是有点恶心";
            case "history" -> "没有";
            case "symptom" -> "胸口闷";
            default -> "没有";
        };
    }
}
