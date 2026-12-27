package com.aitriage.repository;

import com.aitriage.domain.Schedule;
import jakarta.transaction.Transactional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface ScheduleRepository extends JpaRepository<Schedule, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<Schedule> findLockedById(Long id);


    List<Schedule> findByDoctorIdAndDateBetweenOrderByDateAscPeriodAsc(Long doctorId, LocalDate from, LocalDate to);

    List<Schedule> findByDateBetweenOrderByDateAscPeriodAsc(LocalDate from, LocalDate to);

    List<Schedule> findByDateOrderByPeriodAsc(LocalDate date);

    Optional<Schedule> findFirstByDoctorIdAndDateGreaterThanEqualOrderByDateAscPeriodAsc(Long doctorId, LocalDate date);

    /**
     * 原子占号：仅当未满且开放时 booked+1。并发下由数据库行锁保证只有一单成功。
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update Schedule s set s.booked = s.booked + 1 " +
            "where s.id = :id and s.status = com.aitriage.domain.ScheduleStatus.OPEN and s.booked < s.quota")
    int reserveSlot(@Param("id") Long id);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Transactional
    @Query("update Schedule s set s.booked = case when s.booked > 0 then s.booked - 1 else 0 end where s.id = :id")
    int releaseSlot(@Param("id") Long id);
}
