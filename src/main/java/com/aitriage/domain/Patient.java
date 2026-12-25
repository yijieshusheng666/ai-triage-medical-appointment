package com.aitriage.domain;

import com.aitriage.security.CryptoConverter;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "patient")
@Getter
@Setter
@NoArgsConstructor
public class Patient {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "openid", unique = true, length = 128)
    private String openid;

    @Convert(converter = CryptoConverter.class)
    @Column(name = "phone_enc", length = 512)
    private String phoneEnc;

    @Column(name = "verified")
    private Boolean verified;

    @Column(name = "status", length = 32)
    private String status;
}
