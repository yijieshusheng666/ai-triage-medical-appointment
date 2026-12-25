package com.aitriage.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * 通知通道模拟：文档中的短信平台为外部依赖。本版将通知内容写入应用日志并记录审计，
 * 便于验收“全部已约患者收到通知”的可观测结果；生产环境替换为短信/站内信适配器。
 */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final AuditService auditService;

    public NotificationService(AuditService auditService) {
        this.auditService = auditService;
    }

    public void notifyAppointment(Long appointmentId, String action, String message) {
        log.info("NOTIFY appointmentId={} action={} message={}", appointmentId, action, message);
        auditService.log("SYSTEM", action, "APPOINTMENT", appointmentId);
    }

    public void notifyDoctor(Long doctorId, String action, Long reportId, String message) {
        log.info("NOTIFY doctorId={} action={} reportId={} message={}", doctorId, action, reportId, message);
        auditService.log("SYSTEM", action, "DOCTOR", doctorId);
    }
}
