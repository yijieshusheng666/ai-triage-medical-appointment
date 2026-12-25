package com.aitriage;

import com.aitriage.domain.*;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.repository.AuditLogRepository;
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
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class SuspensionAcceptanceTest extends BaseIntegrationTest {

    @Autowired
    private ScheduleRepository scheduleRepository;

    @Autowired
    private AppointmentRepository appointmentRepository;

    @Autowired
    private VisitorRepository visitorRepository;

    @Autowired
    private AuditLogRepository auditLogRepository;

    @Test
    void ac16SuspensionNotifiesAllBookedPatientsAndDoesNotCountAsMissed() throws Exception {
        List<Visitor> visitors = visitorRepository.findByPatientIdOrderByIdAsc(1L);
        Schedule schedule = new Schedule();
        schedule.setDoctorId(1L);
        schedule.setDate(LocalDate.now(clock).plusDays(2));
        schedule.setPeriod(Period.PM);
        schedule.setQuota(10);
        schedule.setBooked(2);
        schedule.setStatus(ScheduleStatus.OPEN);
        schedule.setRegType(RegType.EXPERT);
        schedule.setLocation("门诊楼3层A区");
        schedule = scheduleRepository.saveAndFlush(schedule);

        for (int i = 0; i < 2; i++) {
            Appointment appointment = new Appointment();
            appointment.setVisitorId(visitors.get(i % visitors.size()).getId());
            appointment.setScheduleId(schedule.getId());
            appointment.setSeqNo(i + 1);
            appointment.setStatus(AppointmentStatus.BOOKED);
            appointment.setSource(AppointmentSource.ONLINE);
            appointment.setCreatedAt(LocalDateTime.now(clock));
            appointment.setIdempotencyKey("SUSPEND-SEED-" + i);
            appointmentRepository.save(appointment);
        }
        Long scheduleId = schedule.getId();

        MvcResult result = mockMvc.perform(as(put("/api/schedules/" + scheduleId), 301, "MANAGER")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of("status", "SUSPENDED"))))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode data = data(result);
        assertEquals("SUSPENDED", data.path("schedule").path("status").asText());
        assertEquals(2, data.path("affected").size());
        assertTrue(data.path("alternatives").size() > 0, "应提供同科室改约或顺延选项");

        List<Appointment> cancelled = appointmentRepository.findByScheduleIdAndStatus(
                scheduleId, AppointmentStatus.CANCELLED);
        assertEquals(2, cancelled.size());
        assertTrue(appointmentRepository.findByScheduleIdAndStatus(scheduleId, AppointmentStatus.MISSED).isEmpty(),
                "停诊导致的取消不应计入爽约");
        assertEquals(0, scheduleRepository.findById(scheduleId).orElseThrow().getBooked());
        assertTrue(auditLogRepository.findByActionOrderByIdDesc("SCHEDULE_SUSPEND_NOTIFY").size() >= 2);
    }
}
