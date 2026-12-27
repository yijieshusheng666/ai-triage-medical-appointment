package com.aitriage.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "appointment", indexes = {
        @Index(name = "idx_appointment_visitor", columnList = "visitor_id"),
        @Index(name = "idx_appointment_schedule", columnList = "schedule_id"),
        @Index(name = "idx_appointment_idem", columnList = "idempotency_key", unique = true)
})
@Getter
@Setter
@NoArgsConstructor
public class Appointment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "visitor_id", nullable = false)
    private Long visitorId;

    @Column(name = "schedule_id", nullable = false)
    private Long scheduleId;

    /** 分时预约的到诊时间，旧预约和整班次预约为空。 */
    @Column(name = "visit_time", length = 5)
    private String visitTime;

    @Column(name = "seq_no", nullable = false)
    private Integer seqNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private AppointmentStatus status = AppointmentStatus.BOOKED;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", length = 32, nullable = false)
    private AppointmentSource source = AppointmentSource.ONLINE;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "suspended", nullable = false, columnDefinition = "boolean default false")
    private boolean suspended;

    /** 关联导诊会话，用于将导诊建议随预约单传递给医师。 */
    @Column(name = "triage_session_id")
    private Long triageSessionId;

    /** 预约幂等键，接口层必须携带，防止重复点击造成重复预约。 */
    @Column(name = "idempotency_key", length = 128, unique = true)
    private String idempotencyKey;
}
