package com.aitriage.repository;

import com.aitriage.domain.TriageResult;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TriageResultRepository extends JpaRepository<TriageResult, Long> {
    Optional<TriageResult> findBySessionId(Long sessionId);
}
