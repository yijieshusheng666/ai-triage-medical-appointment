package com.aitriage;

import com.aitriage.repository.VisitorRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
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
class ModelDegradationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MutableClock clock;

    @Autowired
    private VisitorRepository visitorRepository;

    @BeforeEach
    void resetClock() {
        clock.set(LocalDateTime.of(2026, 12, 5, 9, 0));
    }

    @Test
    void ac20ModelUnavailableFallsBackToRules() throws Exception {
        long visitorId = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        MvcResult result = mockMvc.perform(post("/api/triage/sessions")
                        .header("X-User-Id", "1").header("X-Role", "PATIENT")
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
        MvcResult result = mockMvc.perform(post("/api/triage/sessions")
                        .header("X-User-Id", "1").header("X-Role", "PATIENT")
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
