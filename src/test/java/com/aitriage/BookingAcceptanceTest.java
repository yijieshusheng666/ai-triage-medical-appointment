package com.aitriage;

import com.aitriage.domain.*;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.repository.ScheduleRepository;
import com.aitriage.repository.VisitorRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class BookingAcceptanceTest extends BaseIntegrationTest {

    @Autowired
    private ScheduleRepository scheduleRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private VisitorRepository visitorRepository;

    @Test
    void ac09IdempotencyKeyPreventsDuplicateBooking() throws Exception {
        Visitor visitor = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0);
        Schedule schedule = openSchedule(LocalDate.now(clock).plusDays(1), Period.AM);

        Map<String, Object> request = Map.of("visitorId", visitor.getId(), "scheduleId", schedule.getId());
        MvcResult first = mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", "booking-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isOk())
                .andReturn();
        long firstId = data(first).path("id").asLong();

        MvcResult second = mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", "booking-idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals(firstId, data(second).path("id").asLong(), "同一幂等键应返回同一预约");

        mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void ac10CancelReleasesSlotImmediately() throws Exception {
        Visitor visitor = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0);
        Schedule schedule = openSchedule(LocalDate.now(clock).plusDays(2), Period.AM);
        int remainingBefore = schedule.getQuota() - schedule.getBooked();

        MvcResult booked = mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", "booking-cancel-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("visitorId", visitor.getId(), "scheduleId", schedule.getId()))))
                .andExpect(status().isOk())
                .andReturn();
        long appointmentId = data(booked).path("id").asLong();
        assertEquals(remainingBefore - 1,
                scheduleRepository.findById(schedule.getId()).orElseThrow().getQuota()
                        - scheduleRepository.findById(schedule.getId()).orElseThrow().getBooked());

        mockMvc.perform(as(delete("/api/appointments/" + appointmentId), 1, "PATIENT"))
                .andExpect(status().isOk());
        Schedule after = scheduleRepository.findById(schedule.getId()).orElseThrow();
        assertEquals(remainingBefore, after.getQuota() - after.getBooked(), "退号后号源应立即释放");
        assertEquals(AppointmentStatus.CANCELLED,
                appointmentRepository.findById(appointmentId).orElseThrow().getStatus());
    }

    @Test
    void ac11SameDayAfterPeriodStartCannotCancel() throws Exception {
        Visitor visitor = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0);
        Schedule schedule = scheduleRepository.findAll().stream()
                .filter(item -> item.getDate().equals(LocalDate.now(clock)))
                .filter(item -> item.getPeriod() == Period.PM)
                .filter(item -> item.getStatus() == ScheduleStatus.OPEN)
                .filter(item -> item.getBooked() == 0)
                .findFirst().orElseThrow();
        MvcResult booked = mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", "booking-sameday-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("visitorId", visitor.getId(), "scheduleId", schedule.getId()))))
                .andExpect(status().isOk())
                .andReturn();
        long appointmentId = data(booked).path("id").asLong();

        clock.set(LocalDateTime.of(2026, 12, 5, 15, 0));
        mockMvc.perform(as(delete("/api/appointments/" + appointmentId), 1, "PATIENT"))
                .andExpect(status().isConflict());
    }

    @Test
    void noShowRestrictionBlocksBooking() throws Exception {
        Visitor visitor = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0);
        for (int i = 0; i < 3; i++) {
            LocalDate date = LocalDate.now(clock).minusDays(5L * (i + 1));
            Schedule schedule = new Schedule();
            schedule.setDoctorId(1L);
            schedule.setDate(date);
            schedule.setPeriod(Period.AM);
            schedule.setQuota(10);
            schedule.setBooked(1);
            schedule.setStatus(ScheduleStatus.CLOSED);
            schedule.setRegType(RegType.NORMAL);
            schedule.setLocation("门诊楼3层A区");
            schedule = scheduleRepository.save(schedule);

            Appointment missed = new Appointment();
            missed.setVisitorId(visitor.getId());
            missed.setScheduleId(schedule.getId());
            missed.setSeqNo(1);
            missed.setStatus(AppointmentStatus.MISSED);
            missed.setSource(AppointmentSource.ONLINE);
            missed.setCreatedAt(LocalDateTime.now(clock).minusDays(5L * (i + 1)));
            missed.setIdempotencyKey("MISSED-SEED-" + i);
            appointmentRepository.save(missed);
        }
        // 首次爽约已移出当前统计窗口，但第三次爽约触发的 30 天限制尚未结束。
        clock.set(LocalDateTime.now(clock).plusDays(17));
        Schedule target = new Schedule();
        target.setDoctorId(1L);
        target.setDate(LocalDate.now(clock).plusDays(1));
        target.setPeriod(Period.AM);
        target.setQuota(10);
        target = scheduleRepository.saveAndFlush(target);
        mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                        .header("Idempotency-Key", "booking-after-missed")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("visitorId", visitor.getId(), "scheduleId", target.getId()))))
                .andExpect(status().isForbidden());
    }

    @Test
    void permissionMatrixForBooking() throws Exception {
        Visitor visitorOfPatient1 = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0);
        Schedule schedule = openSchedule(LocalDate.now(clock).plusDays(1), Period.PM);
        mockMvc.perform(as(post("/api/appointments"), 2, "PATIENT")
                        .header("Idempotency-Key", "booking-forbidden-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("visitorId", visitorOfPatient1.getId(),
                                "scheduleId", schedule.getId()))))
                .andExpect(status().isForbidden());

        MvcResult nurseBooked = mockMvc.perform(as(post("/api/appointments"), 201, "NURSE")
                        .header("Idempotency-Key", "booking-nurse-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("visitorId", visitorOfPatient1.getId(),
                                "scheduleId", schedule.getId()))))
                .andExpect(status().isOk())
                .andReturn();
        assertEquals("COUNTER", data(nurseBooked).path("source").asText());
    }

    @Test
    void followUpBookingUsesFollowUpSource() throws Exception {
        Schedule target = scheduleRepository.findAll().stream()
                .filter(item -> item.getStatus() == ScheduleStatus.OPEN)
                .filter(item -> item.getDoctorId().equals(1L))
                .filter(item -> item.getDate().isAfter(LocalDate.now(clock)))
                .filter(item -> item.getBooked() == 0)
                .findFirst().orElseThrow();
        MvcResult result = mockMvc.perform(as(post("/api/follow-ups"), 1, "PATIENT")
                        .header("Idempotency-Key", "follow-up-booking-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("appointmentId", 1, "scheduleId", target.getId()))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = data(result).path("appointment");
        assertEquals("FOLLOW_UP", data.path("source").asText());
    }

    @Test
    void statsPermission() throws Exception {
        mockMvc.perform(as(get("/api/stats/appointments"), 301, "MANAGER"))
                .andExpect(status().isOk());
        mockMvc.perform(as(get("/api/stats/appointments"), 1, "DOCTOR"))
                .andExpect(status().isOk());
        mockMvc.perform(as(get("/api/stats/appointments"), 1, "PATIENT"))
                .andExpect(status().isForbidden());
    }

    @Test
    void timedBookingRespectsCapacityAndReleasesOnCancel() throws Exception {
        Schedule schedule = openSchedule(LocalDate.now(clock).plusDays(1), Period.AM);
        schedule.setQuota(7);
        scheduleRepository.saveAndFlush(schedule);
        Long first = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(0).getId();
        Long second = visitorRepository.findByPatientIdOrderByIdAsc(1L).get(1).getId();
        MvcResult booked = timedBooking(first, schedule, "09:30", "timed-first")
                .andExpect(status().isOk()).andReturn();
        assertEquals("09:30", data(booked).path("visitTime").asText());
        timedBooking(second, schedule, "09:30", "timed-full").andExpect(status().isConflict());
        timedBooking(second, schedule, "14:00", "wrong-period").andExpect(status().isConflict());
        timedBooking(first, schedule, "10:00", "timed-first").andExpect(status().isConflict());
        mockMvc.perform(as(delete("/api/appointments/" + data(booked).path("id").asLong()), 1, "PATIENT"))
                .andExpect(status().isOk());
        timedBooking(second, schedule, "09:30", "timed-reuse").andExpect(status().isOk());
    }

    private org.springframework.test.web.servlet.ResultActions timedBooking(
            Long visitor, Schedule schedule, String time, String key) throws Exception {
        return mockMvc.perform(as(post("/api/appointments"), 1, "PATIENT")
                .header("Idempotency-Key", key)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("visitorId", visitor, "scheduleId", schedule.getId(), "visitTime", time))));
    }

    private Schedule openSchedule(LocalDate date, Period period) {
        return scheduleRepository.findAll().stream()
                .filter(item -> item.getStatus() == ScheduleStatus.OPEN)
                .filter(item -> item.getDate().equals(date))
                .filter(item -> item.getPeriod() == period)
                .filter(item -> item.getBooked() == 0)
                .findFirst().orElseThrow();
    }
}
