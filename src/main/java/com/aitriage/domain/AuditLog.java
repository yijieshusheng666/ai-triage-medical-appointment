package com.aitriage.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

import java.time.LocalDateTime;

/**
 * 审计日志：仅追加，不提供修改/删除接口；数据库层另有触发器阻止 UPDATE/DELETE。
 */
@Entity
@Immutable
@Table(name = "audit_log", indexes = {
        @Index(name = "idx_audit_target", columnList = "target_type,target_id"),
        @Index(name = "idx_audit_action", columnList = "action"),
        @Index(name = "idx_audit_created", columnList = "created_at")
})
@Getter
@NoArgsConstructor
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", length = 64)
    private String userId;

    @Column(name = "action", length = 64, nullable = false)
    private String action;

    @Column(name = "target_type", length = 64)
    private String targetType;

    @Column(name = "target_id", length = 64)
    private String targetId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public AuditLog(String userId, String action, String targetType, String targetId, LocalDateTime createdAt) {
        this.userId = userId;
        this.action = action;
        this.targetType = targetType;
        this.targetId = targetId;
        this.createdAt = createdAt;
    }
}
