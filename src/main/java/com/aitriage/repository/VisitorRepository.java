package com.aitriage.repository;

import com.aitriage.domain.Visitor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VisitorRepository extends JpaRepository<Visitor, Long> {
    List<Visitor> findByPatientIdOrderByIdAsc(Long patientId);

    long countByPatientId(Long patientId);
}
