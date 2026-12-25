package com.aitriage.repository;

import com.aitriage.domain.FollowUp;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface FollowUpRepository extends JpaRepository<FollowUp, Long> {
    Optional<FollowUp> findFirstByAppointmentIdOrderByIdDesc(Long appointmentId);

    List<FollowUp> findByAppointmentIdOrderByIdDesc(Long appointmentId);
}
