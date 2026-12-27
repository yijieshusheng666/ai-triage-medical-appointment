package com.aitriage.domain;

import com.aitriage.security.CryptoConverter;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "report_reading", indexes = {
        @Index(name = "idx_reading_report", columnList = "report_id", unique = true)
})
@Getter
@Setter
@NoArgsConstructor
public class ReportReading {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "report_id", nullable = false, unique = true)
    private Long reportId;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "summary", columnDefinition = "TEXT")
    private String summary;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "abnormal_notes", columnDefinition = "TEXT")
    private String abnormalNotes;

    @Column(name = "generated_at", nullable = false)
    private LocalDateTime generatedAt;
}
