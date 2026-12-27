package com.aitriage.repository;

import com.aitriage.domain.TriageSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TriageSessionRepository extends JpaRepository<TriageSession, Long> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    java.util.Optional<TriageSession> findLockedById(Long id);

    List<TriageSession> findByVisitorIdOrderByIdDesc(Long visitorId);
}
