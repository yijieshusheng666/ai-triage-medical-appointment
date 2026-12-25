package com.aitriage.repository;

import com.aitriage.domain.AuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {
    List<AuditLog> findByActionOrderByIdDesc(String action);

    List<AuditLog> findByTargetTypeAndTargetIdOrderByIdDesc(String targetType, String targetId);
}
