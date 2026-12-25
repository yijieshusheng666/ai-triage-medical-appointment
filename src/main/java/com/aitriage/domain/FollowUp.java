package com.aitriage.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "follow_up", indexes = {
        @Index(name = "idx_follow_up_appointment", columnList = "appointment_id")
})
@Getter
@Setter
@NoArgsConstructor
public class FollowUp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "appointment_id", nullable = false)
    private Long appointmentId;

    @Column(name = "doctor_id", nullable = false)
    private Long doctorId;

    @Column(name = "advice", columnDefinition = "TEXT")
    private String advice;

    @Column(name = "next_visit_hint", length = 255)
    private String nextVisitHint;
}
