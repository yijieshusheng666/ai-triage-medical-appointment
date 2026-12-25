package com.aitriage.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

@Entity
@Table(name = "schedule", indexes = {
        @Index(name = "idx_schedule_doctor_date", columnList = "doctor_id,date"),
        @Index(name = "idx_schedule_date", columnList = "date")
})
@Getter
@Setter
@NoArgsConstructor
public class Schedule {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "doctor_id", nullable = false)
    private Long doctorId;

    @Column(name = "date", nullable = false)
    private LocalDate date;

    @Enumerated(EnumType.STRING)
    @Column(name = "period", length = 16, nullable = false)
    private Period period;

    @Column(name = "quota", nullable = false)
    private Integer quota;

    @Column(name = "booked", nullable = false)
    private Integer booked = 0;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private ScheduleStatus status = ScheduleStatus.OPEN;

    /** 号别：普通/专家/特需。 */
    @Enumerated(EnumType.STRING)
    @Column(name = "reg_type", length = 16, nullable = false)
    private RegType regType = RegType.NORMAL;

    /** 就诊地点，用于生成就诊凭证。 */
    @Column(name = "location", length = 255)
    private String location;
}
