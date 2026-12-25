package com.aitriage.integration;

import java.time.LocalDate;
import java.util.List;

public interface HisAdapter {

    List<com.aitriage.domain.Schedule> fetchSchedules(LocalDate from, LocalDate to, Long doctorId, Long deptId);

    boolean isSlotAvailable(Long scheduleId);

    void writeBackAppointment(Long appointmentId, String status);
}
