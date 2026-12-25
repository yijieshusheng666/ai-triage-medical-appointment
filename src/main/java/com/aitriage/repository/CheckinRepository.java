package com.aitriage.repository;

import com.aitriage.domain.Checkin;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface CheckinRepository extends JpaRepository<Checkin, Long> {

    Optional<Checkin> findByAppointmentId(Long appointmentId);

    @Query("select count(c) from Checkin c, Appointment a where c.appointmentId = a.id and a.scheduleId = :scheduleId")
    long countByScheduleId(@Param("scheduleId") Long scheduleId);
}
