package com.aitriage.domain;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "triage_session", indexes = {
        @Index(name = "idx_triage_visitor", columnList = "visitor_id")
})
@Getter
@Setter
@NoArgsConstructor
public class TriageSession {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "visitor_id", nullable = false)
    private Long visitorId;

    @Column(name = "chief_complaint", columnDefinition = "TEXT")
    private String chiefComplaint;

    /** JSON 数组：识别出的标准症状编码。 */
    @Column(name = "symptoms", columnDefinition = "TEXT")
    private String symptoms;

    @Column(name = "duration", length = 128)
    private String duration;

    @Column(name = "history", columnDefinition = "TEXT")
    private String history;

    @Column(name = "rounds", nullable = false)
    private Integer rounds = 0;

    @Column(name = "location", length = 255)
    private String location;

    @Column(name = "nature", length = 255)
    private String nature;

    @Column(name = "trigger_factor", length = 255)
    private String triggerFactor;

    @Column(name = "accompanying_symptoms", length = 512)
    private String accompanyingSymptoms;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private SessionStatus status = SessionStatus.TRIAGING;

    /** 患者补充回答的原始文本，按轮次以 JSON 数组保存，用于留档。 */
    @Column(name = "answers", columnDefinition = "TEXT")
    private String answers;
}
