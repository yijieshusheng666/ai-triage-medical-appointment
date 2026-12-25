package com.aitriage.service;

import com.aitriage.domain.AuditLog;
import com.aitriage.repository.AuditLogRepository;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;

@Service
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final Clock clock;

    public AuditService(AuditLogRepository auditLogRepository, Clock clock) {
        this.auditLogRepository = auditLogRepository;
        this.clock = clock;
    }

    public void log(String userId, String action, String targetType, Object targetId) {
        auditLogRepository.save(new AuditLog(
                userId,
                action,
                targetType,
                targetId == null ? null : String.valueOf(targetId),
                LocalDateTime.now(clock)
        ));
    }
}
