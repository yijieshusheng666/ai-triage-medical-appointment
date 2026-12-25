package com.aitriage.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Base64;

@Component
public class EncryptionKeyInitializer {

    @Value("${security.encryption-key}")
    private String base64Key;

    @PostConstruct
    public void init() {
        byte[] raw = Base64.getDecoder().decode(base64Key);
        CryptoConverter.initKey(raw);
    }
}
