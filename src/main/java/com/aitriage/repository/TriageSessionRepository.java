package com.aitriage.repository;

import com.aitriage.domain.TriageSession;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TriageSessionRepository extends JpaRepository<TriageSession, Long> {
    List<TriageSession> findByVisitorIdOrderByIdDesc(Long visitorId);
}
