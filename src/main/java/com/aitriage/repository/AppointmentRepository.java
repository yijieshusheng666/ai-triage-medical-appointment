package com.aitriage.repository;

import com.aitriage.domain.Appointment;
import com.aitriage.domain.AppointmentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AppointmentRepository extends JpaRepository<Appointment, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Appointment> findLockedById(Long id);


    @Query("select a.scheduleId from Appointment a where a.id = :id")
    Optional<Long> scheduleOf(@Param("id") Long id);

    @Query("select coalesce(max(a.seqNo), 0) + 1 from Appointment a where a.scheduleId = :id")
    int nextSequence(@Param("id") Long id);

    boolean existsByScheduleIdAndVisitorIdAndStatusIn(Long scheduleId, Long visitorId, List<AppointmentStatus> statuses);

    Optional<Appointment> findByIdempotencyKey(String idempotencyKey);

    List<Appointment> findAllByOrderByCreatedAtDesc();

    List<Appointment> findByVisitorIdOrderByCreatedAtDesc(Long visitorId);

    List<Appointment> findByScheduleIdAndStatus(Long scheduleId, AppointmentStatus status);

    List<Appointment> findByStatusAndScheduleIdIn(AppointmentStatus status, List<Long> scheduleIds);

    List<Appointment> findByScheduleIdIn(List<Long> scheduleIds);

    @Query("select a from Appointment a, Schedule s where a.scheduleId = s.id " +
            "and s.doctorId = :doctorId order by a.createdAt desc")
    List<Appointment> findByDoctorId(@Param("doctorId") Long doctorId);

    @Query("select a from Appointment a, Schedule s where a.scheduleId = s.id " +
            "and s.date = :date order by s.period asc, a.seqNo asc")
    List<Appointment> findByVisitDate(@Param("date") LocalDate date);

    @Query("select count(a) from Appointment a, Schedule s where a.scheduleId = s.id " +
            "and a.visitorId = :visitorId and a.status = com.aitriage.domain.AppointmentStatus.MISSED " +
            "and s.date >= :from and s.date <= :to")
    long countMissedBetween(@Param("visitorId") Long visitorId,
                            @Param("from") LocalDate from,
                            @Param("to") LocalDate to);

    @Query("select max(s.date) from Appointment a, Schedule s where a.scheduleId = s.id " +
            "and a.visitorId = :visitorId and a.status = com.aitriage.domain.AppointmentStatus.MISSED " +
            "and s.date >= :from and s.date <= :to")
    LocalDate latestMissedDate(@Param("visitorId") Long visitorId,
                               @Param("from") LocalDate from,
                               @Param("to") LocalDate to);

    @Query("select a from Appointment a, Schedule s where a.scheduleId = s.id " +
            "and s.date < :date and a.status = com.aitriage.domain.AppointmentStatus.BOOKED")
    List<Appointment> findPastBookedBefore(@Param("date") LocalDate date);

    @Query("select case when count(a) > 0 then true else false end from Appointment a, Schedule s " +
            "where a.scheduleId = s.id and s.doctorId = :doctorId and a.visitorId = :visitorId " +
            "and a.status = com.aitriage.domain.AppointmentStatus.CHECKED_IN")
    boolean existsDoctorVisitor(@Param("doctorId") Long doctorId, @Param("visitorId") Long visitorId);
}
