package com.aitriage.domain;

import com.aitriage.security.CryptoConverter;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "visitor", indexes = {
        @Index(name = "idx_visitor_patient", columnList = "patient_id")
})
@Getter
@Setter
@NoArgsConstructor
public class Visitor {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "patient_id", nullable = false)
    private Long patientId;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "name_enc", length = 512, nullable = false)
    private String nameEnc;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "id_card_enc", length = 512, nullable = false)
    private String idCardEnc;

    @Column(name = "relation", length = 32)
    private String relation;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "phone_enc", length = 512)
    private String phoneEnc;
}
