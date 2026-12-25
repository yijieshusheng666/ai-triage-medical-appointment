package com.aitriage.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "doctor", indexes = {
        @Index(name = "idx_doctor_dept", columnList = "dept_id")
})
@Getter
@Setter
@NoArgsConstructor
public class Doctor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "name", length = 64, nullable = false)
    private String name;

    @Column(name = "dept_id", nullable = false)
    private Long deptId;

    @Column(name = "title", length = 64)
    private String title;

    @Column(name = "expertise", columnDefinition = "TEXT")
    private String expertise;

    @Column(name = "his_code", length = 64)
    private String hisCode;
}
