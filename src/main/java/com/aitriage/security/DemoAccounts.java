package com.aitriage.security;

import com.aitriage.domain.Role;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.PatientRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Properties;

/** 单机演示的账号目录。每个身份使用独立随机访问码，文件只保存在运行机器。 */
@Component
@Order(2)
public class DemoAccounts implements ApplicationRunner {
    private final Properties codes = new Properties();
    private final SecureRandom random = new SecureRandom();
    private final Path file;
    private final DoctorRepository doctors;
    private final PatientRepository patients;

    public DemoAccounts(@Value("${security.accounts-file:keys/accounts.properties}") Path file,
                        DoctorRepository doctors, PatientRepository patients) {
        this.file = file;
        this.doctors = doctors;
        this.patients = patients;
    }

    @Override
    public void run(ApplicationArguments args) throws IOException {
        if (!Files.exists(file)) {
            Properties generated = new Properties();
            patients.findAll().forEach(p -> issue(generated, Role.PATIENT, p.getId()));
            doctors.findAll().forEach(d -> issue(generated, Role.DOCTOR, d.getId()));
            issue(generated, Role.NURSE, 201);
            issue(generated, Role.MANAGER, 301);
            issue(generated, Role.ADMIN, 401);
            Files.createDirectories(file.toAbsolutePath().getParent());
            try (var writer = Files.newBufferedWriter(file, StandardOpenOption.CREATE_NEW)) {
                generated.store(writer, "Local demo only. Keep private.");
            }
        }
        try (var reader = Files.newBufferedReader(file)) {
            codes.load(reader);
        }
    }

    private void issue(Properties accounts, Role role, long id) {
        byte[] bytes = new byte[18];
        random.nextBytes(bytes);
        accounts.setProperty(role + "." + id, Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
    }

    public boolean matches(AuthContext account, String code) {
        String expected = codes.getProperty(account.role() + "." + account.userId());
        return expected != null && expected.length() >= 16 && code != null && code.length() <= 128
                && MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), code.getBytes(StandardCharsets.UTF_8));
    }
}
