package com.aitriage;

import com.aitriage.repository.VisitorRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aitriage_modeloff;MODE=MySQL;DATABASE_TO_LOWER=TRUE;NON_KEYWORDS=DATE,VALUE;DB_CLOSE_DELAY=-1",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "aitriage.rules-dir=target/test-rules-modeloff",
        "ai.model.mode=off"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestClockConfig.class)
@Transactional
class ModelDegradationTest extends BaseIntegrationTest {

    @Autowired
    private VisitorRepository visitorRepository;

    @Test
    void ac20ModelUnavailableFallsBackToRules() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        MvcResult result = mockMvc.perform(as(post("/api/triage/sessions"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitorId", visitorId,
                                "chiefComplaint", "胸痛半小时不缓解，出冷汗"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        assertTrue(data.path("questions").isEmpty(), "模型不可用时不再进行智能追问");
        assertTrue(data.path("notice").asText().contains("智能追问不可用"));
        assertEquals("EMERGENCY", data.path("result").path("urgency").asText());
        assertFalse(data.path("result").path("bookingEntryVisible").asBoolean());
    }

    @Test
    void modelUnavailableStillReturnsDepartmentRecommendation() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        MvcResult result = mockMvc.perform(as(post("/api/triage/sessions"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "visitorId", visitorId,
                                "chiefComplaint", "反酸烧心，饭后加重"
                        ))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = objectMapper.readTree(
                result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
        assertEquals("GASTRO", data.path("result").path("deptFirst").path("code").asText());
        assertTrue(data.path("notice").asText().contains("智能分析未完成"));
    }
}
