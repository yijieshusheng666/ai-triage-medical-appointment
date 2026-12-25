package com.aitriage.domain;

import com.aitriage.security.CryptoConverter;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "report", indexes = {
        @Index(name = "idx_report_visitor", columnList = "visitor_id"),
        @Index(name = "idx_report_doctor", columnList = "doctor_id")
})
@Getter
@Setter
@NoArgsConstructor
public class Report {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "visitor_id", nullable = false)
    private Long visitorId;

    @Column(name = "type", length = 64)
    private String type;

    /** JSON 数组：项目名称、结果值、参考范围、异常标识等。 */
    @Convert(converter = CryptoConverter.class)
    @Column(name = "items", columnDefinition = "TEXT")
    private String items;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "conclusion", columnDefinition = "TEXT")
    private String conclusion;

    @Column(name = "abnormal_flag")
    private Boolean abnormalFlag;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    @Column(name = "doctor_id")
    private Long doctorId;
}
