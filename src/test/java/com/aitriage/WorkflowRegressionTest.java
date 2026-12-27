package com.aitriage;

import com.aitriage.ai.TextMatcher;
import com.aitriage.config.DataInitializer;
import com.aitriage.domain.Period;
import com.aitriage.domain.Schedule;
import com.aitriage.domain.ScheduleStatus;
import com.aitriage.repository.ReportRepository;
import com.aitriage.repository.ScheduleRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@Transactional
class WorkflowRegressionTest extends BaseIntegrationTest {
    @Autowired ScheduleRepository schedules;
    @Autowired ReportRepository reports;
    @Autowired DataInitializer initializer;
    @Autowired JdbcTemplate jdbc;

    private Schedule slot(int days, Period period) {
        LocalDate date = LocalDate.now(clock).plusDays(days);
        return schedules.findByDoctorIdAndDateBetweenOrderByDateAscPeriodAsc(1L, date, date)
                .stream().filter(s -> s.getPeriod() == period).findFirst().orElseThrow();
    }

    private JsonNode book(long visitor, long schedule, String key, int expected) throws Exception {
        return data(mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("visitorId", visitor, "scheduleId", schedule))))
                .andExpect(status().is(expected)).andReturn());
    }

    @Test
    void headerOnlyAccessDeniedAndLoginIsBoundToServerSession() throws Exception {
        mockMvc.perform(get("/api/appointments").header("X-Role", "PATIENT").header("X-User-Id", "1"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/session")).andExpect(status().isForbidden());
        mockMvc.perform(post("/api/session").header("X-Requested-With", "triage")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("role", "PATIENT", "userId", 1, "code", "invalid"))))
                .andExpect(status().isUnauthorized());

        Properties accounts = new Properties();
        try (var reader = Files.newBufferedReader(Path.of("target/test-keys/accounts.properties"))) {
            accounts.load(reader);
        }
        var result = mockMvc.perform(post("/api/session").header("X-Requested-With", "triage")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("role", "PATIENT", "userId", 1, "code", accounts.getProperty("PATIENT.1")))))
                .andExpect(status().isOk()).andReturn();
        MockHttpSession session = (MockHttpSession) result.getRequest().getSession(false);
        assertNotNull(session);
        mockMvc.perform(get("/api/stats/appointments").session(session)
                .header("X-Role", "ADMIN").header("X-User-Id", "401")).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/visitors").session(session).header("X-Account", "PATIENT:2"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/visitors").session(session))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(delete("/api/session").session(session).header("X-Requested-With", "triage"))
                .andExpect(status().isOk());
        assertTrue(session.isInvalid());
    }

    @Test
    void malformedRequestReturnsClientError() throws Exception {
        mockMvc.perform(as(put("/api/session"), 1, "PATIENT"))
                .andExpect(status().isMethodNotAllowed()).andExpect(jsonPath("$.code").value(405));
        mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .contentType(MediaType.TEXT_PLAIN).content("invalid"))
                .andExpect(status().isUnsupportedMediaType()).andExpect(jsonPath("$.code").value(415));
    }

    @Test
    void sameVisitorCannotDuplicateOrReuseKeyForAnotherSlot() throws Exception {
        long id = slot(2, Period.AM).getId();
        book(1, id, "original", 200);
        book(1, id, "second", 409);
        book(1, slot(3, Period.PM).getId(), "original", 409);
        book(2, id, "original", 409);
        book(2, id, "x".repeat(129), 400);
        assertEquals(1, schedules.findById(id).orElseThrow().getBooked());
    }

    @Test
    void cancellationFollowedByRebookingDoesNotDuplicateSequence() throws Exception {
        long id = slot(2, Period.AM).getId();
        JsonNode first = book(1, id, "a1", 200);
        JsonNode second = book(2, id, "a2", 200);
        String path = "/api/appointments/" + first.path("id").asLong();
        mockMvc.perform(as(delete(path), 1, "PATIENT")).andExpect(status().isOk());
        mockMvc.perform(as(delete(path), 1, "PATIENT")).andExpect(status().isConflict());
        JsonNode third = book(1, id, "a3", 200);
        assertTrue(third.path("seqNo").asInt() > second.path("seqNo").asInt());
        assertEquals(2, schedules.findById(id).orElseThrow().getBooked());
    }

    @Test
    void suspensionPersistsAndRollingWindowPreservesExistingSlots() throws Exception {
        long id = slot(2, Period.AM).getId();
        long appointmentId = book(1, id, "s1", 200).path("id").asLong();
        mockMvc.perform(as(put("/api/schedules/" + id), 301, "MANAGER")
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("status", "SUSPENDED"))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.affected.length()").value(1));
        mockMvc.perform(as(get("/api/appointments").param("status","CANCELLED"), 1, "PATIENT"))
                .andExpect(jsonPath("$.data[0].id").value(appointmentId))
                .andExpect(jsonPath("$.data[0].suspended").value(true))
                .andExpect(jsonPath("$.data[0].canChange").value(false));
        book(1, slot(2, Period.PM).getId(), "s2", 200);
        clock.set(LocalDateTime.now(clock).plusDays(1));
        initializer.replenishSchedules();
        long count = schedules.count();
        initializer.replenishSchedules();
        assertEquals(count, schedules.count());
        assertEquals(ScheduleStatus.SUSPENDED, slot(1, Period.AM).getStatus());
        assertEquals(1, slot(1, Period.PM).getBooked());
        assertNotNull(slot(13, Period.PM));
    }

    @Test
    void timeWindowBoundariesAndRepeatCheckin() throws Exception {
        long id = slot(0, Period.AM).getId();
        JsonNode a = book(1, id, "morning", 200);
        assertTrue(a.path("canCheckin").asBoolean());
        assertFalse(a.path("canChange").asBoolean());
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(as(post("/api/appointments/" + a.path("id") + "/checkin"), 1, "PATIENT"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.appointment.queueNo").value(1));
        }
        clock.set(LocalDate.now(clock).atTime(12, 0));
        book(2, id, "noon", 409);
        mockMvc.perform(get("/api/schedules").param("doctorId", "1"))
                .andExpect(jsonPath("$.data.items[0].ended").value(true))
                .andExpect(jsonPath("$.data.items[0].bookable").value(false));
    }

    @Test
    void statisticsExcludeCancelledAndPendingAppointmentsFromNoShowRate() throws Exception {
        jdbc.update("update appointment set status='MISSED' where idempotency_key='SEED-FUTURE-2'");
        long id = book(1, slot(2, Period.AM).getId(), "stats-cancel", 200).path("id").asLong();
        mockMvc.perform(as(delete("/api/appointments/" + id), 1, "PATIENT")).andExpect(status().isOk());
        mockMvc.perform(as(get("/api/stats/appointments").param("to", "2026-12-08"), 301, "MANAGER"))
                .andExpect(jsonPath("$.data.checkedIn").value(1))
                .andExpect(jsonPath("$.data.missed").value(1))
                .andExpect(jsonPath("$.data.cancelled").value(1))
                .andExpect(jsonPath("$.data.noShowRate").value(0.5));
    }

    @Test
    void invalidRescheduleLeavesOriginalReservationAndCapacityIntact() throws Exception {
        long original = slot(2, Period.AM).getId();
        long id = book(1, original, "change", 200).path("id").asLong();
        String path = "/api/appointments/" + id + "/reschedule";
        mockMvc.perform(as(put(path), 1, "PATIENT").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        LocalDate date = LocalDate.now(clock).plusDays(2);
        long other = schedules.findByDoctorIdAndDateBetweenOrderByDateAscPeriodAsc(3L, date, date).get(0).getId();
        mockMvc.perform(as(put(path), 1, "PATIENT").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("scheduleId", other))))
                .andExpect(status().isBadRequest());
        assertEquals(1, schedules.findById(original).orElseThrow().getBooked());
        assertEquals(0, schedules.findById(other).orElseThrow().getBooked());
        long target = slot(2, Period.PM).getId();
        mockMvc.perform(as(put(path), 1, "PATIENT").contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("scheduleId", target))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.scheduleId").value(target));
        assertEquals(0, schedules.findById(original).orElseThrow().getBooked());
        assertEquals(1, schedules.findById(target).orElseThrow().getBooked());
    }

    @Test
    void futureBookingDoesNotGrantReportAccessAndNurseCannotReadAdvice() throws Exception {
        mockMvc.perform(as(get("/api/reports").param("visitorId","5"), 3, "DOCTOR"))
                .andExpect(status().isForbidden());
        mockMvc.perform(as(get("/api/appointments").param("status","CHECKED_IN"), 201, "NURSE"))
                .andExpect(jsonPath("$.data[0].followUp").doesNotExist());
    }

    @Test
    void legacyInconsistentReportPausesReadingWithoutChangingOriginal() throws Exception {
        var report = reports.findByVisitorIdOrderByIdDesc(1L).stream()
                .filter(r -> r.getType().equals("心肌标志物")).findFirst().orElseThrow();
        String path = "/api/reports/" + report.getId();
        mockMvc.perform(as(get(path), 1, "PATIENT")).andExpect(jsonPath("$.data.items[2].abnormal").value(true));
        var items = objectMapper.readTree(report.getItems());
        ((com.fasterxml.jackson.databind.node.ObjectNode) items.get(2)).put("abnormal", false);
        report.setItems(items.toString());
        reports.saveAndFlush(report);
        mockMvc.perform(as(get(path), 1, "PATIENT"))
                .andExpect(jsonPath("$.data.items[2].needsReview").value(true))
                .andExpect(jsonPath("$.data.readingAvailable").value(false));
        mockMvc.perform(as(get(path + "/reading"), 1, "PATIENT"))
                .andExpect(jsonPath("$.data.available").value(false));
        assertEquals(items.toString(), report.getItems());
    }

    @Test
    void negativeClauseDoesNotSuppressNextSymptomAndNarrativeIsEncrypted() throws Exception {
        assertFalse(TextMatcher.containsPositive("没有胸痛", "胸痛"));
        assertTrue(TextMatcher.containsPositive("没有发热，胸痛", "胸痛"));
        JsonNode turn = data(mockMvc.perform(as(post("/api/triage/sessions"), 1, "PATIENT")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("visitorId", 1, "chiefComplaint", "没有发热，胸痛半小时不缓解，出冷汗"))))
                .andExpect(jsonPath("$.data.result.urgency").value("EMERGENCY")).andReturn());
        assertTrue(jdbc.queryForObject("select chief_complaint from triage_session where id=?",
                String.class, turn.path("sessionId").asLong()).startsWith("enc:v1:"));
        assertTrue(jdbc.queryForObject("select advice from follow_up where appointment_id=1",
                String.class).startsWith("enc:v1:"));
    }
}
