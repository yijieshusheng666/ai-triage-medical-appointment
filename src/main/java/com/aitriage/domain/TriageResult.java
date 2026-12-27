package com.aitriage.domain;

import com.aitriage.security.CryptoConverter;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "triage_result", indexes = {
        @Index(name = "idx_triage_result_session", columnList = "session_id", unique = true)
})
@Getter
@Setter
@NoArgsConstructor
public class TriageResult {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "session_id", nullable = false, unique = true)
    private Long sessionId;

    @Column(name = "dept_first", length = 64)
    private String deptFirst;

    /** 备选科室编码，逗号分隔（一至两个）。 */
    @Column(name = "dept_alt", length = 128)
    private String deptAlt;

    @Enumerated(EnumType.STRING)
    @Column(name = "urgency", length = 32, nullable = false)
    private Urgency urgency;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    /** 命中的规则编号，逗号分隔；模型语义风险以 MODEL:RISK 标注。 */
    @Column(name = "rule_hit", length = 512)
    private String ruleHit;
}
