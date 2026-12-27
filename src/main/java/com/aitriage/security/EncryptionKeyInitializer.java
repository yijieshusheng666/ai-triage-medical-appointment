package com.aitriage.security;

import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.Base64;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.context.annotation.DependsOn;

@Component
@DependsOn("entityManagerFactory")
public class EncryptionKeyInitializer {

    @Value("${security.encryption-key}")
    private String base64Key;

    private final JdbcTemplate jdbc;

    public EncryptionKeyInitializer(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @PostConstruct
    public void init() throws IOException {
        if (base64Key.isBlank()) {
            Path path = Path.of("keys", "field.key");
            if (!Files.exists(path)) {
                if (Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from patient)", Boolean.class))) {
                    throw new IllegalStateException("已有数据库缺少密钥，请恢复 keys/field.key 或设置 AITRIAGE_ENC_KEY");
                }
                Files.createDirectories(path.getParent());
                byte[] generated = new byte[32];
                new SecureRandom().nextBytes(generated);
                Files.writeString(path, Base64.getEncoder().encodeToString(generated), StandardOpenOption.CREATE_NEW);
            }
            base64Key = Files.readString(path).trim();
        }
        byte[] raw = Base64.getDecoder().decode(base64Key);
        CryptoConverter.initKey(raw);
    }
}
