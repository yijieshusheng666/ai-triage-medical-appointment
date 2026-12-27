package com.aitriage.domain;

import com.aitriage.security.CryptoConverter;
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

    @Convert(converter = CryptoConverter.class)
    @Column(name = "chief_complaint", columnDefinition = "TEXT")
    private String chiefComplaint;

    /** JSON 数组：识别出的标准症状编码。 */
    @Convert(converter = CryptoConverter.class)
    @Column(name = "symptoms", columnDefinition = "TEXT")
    private String symptoms;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "duration", columnDefinition = "TEXT")
    private String duration;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "history", columnDefinition = "TEXT")
    private String history;

    @Column(name = "rounds", nullable = false)
    private Integer rounds = 0;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "location", columnDefinition = "TEXT")
    private String location;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "nature", columnDefinition = "TEXT")
    private String nature;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "trigger_factor", columnDefinition = "TEXT")
    private String triggerFactor;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "accompanying_symptoms", columnDefinition = "TEXT")
    private String accompanyingSymptoms;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", length = 32, nullable = false)
    private SessionStatus status = SessionStatus.TRIAGING;

    /** 患者补充回答的原始文本，按轮次以 JSON 数组保存，用于留档。 */
    @Convert(converter = CryptoConverter.class)
    @Column(name = "answers", columnDefinition = "TEXT")
    private String answers;
}
