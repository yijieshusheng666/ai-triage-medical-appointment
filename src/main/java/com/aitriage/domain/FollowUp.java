package com.aitriage.domain;

import com.aitriage.security.CryptoConverter;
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

    @Convert(converter = CryptoConverter.class)
    @Column(name = "advice", columnDefinition = "TEXT")
    private String advice;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "next_visit_hint", columnDefinition = "TEXT")
    private String nextVisitHint;
}
