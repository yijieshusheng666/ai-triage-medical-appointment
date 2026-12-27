package com.aitriage.security;

import com.aitriage.domain.Doctor;
import com.aitriage.domain.Role;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.PatientRepository;
import org.springframework.stereotype.Service;

import java.util.Optional;

/**
 * 演示版身份目录。院内护士/门诊管理/系统管理员账号未在文档数据表中定义，
 * 采用固定演示账号：护士 201、门诊管理 301、系统管理员 401。
 */
@Service
public class IdentityService {

    private static final long NURSE_ID = 201L;
    private static final long MANAGER_ID = 301L;
    private static final long ADMIN_ID = 401L;

    private final PatientRepository patientRepository;
    private final DoctorRepository doctorRepository;

    public IdentityService(PatientRepository patientRepository, DoctorRepository doctorRepository) {
        this.patientRepository = patientRepository;
        this.doctorRepository = doctorRepository;
    }

    public boolean exists(Role role, Long userId) {
        return switch (role) {
            case PATIENT -> patientRepository.findById(userId).filter(p -> "ACTIVE".equals(p.getStatus())).isPresent();
            case DOCTOR -> doctorRepository.existsById(userId);
            case NURSE -> userId == NURSE_ID;
            case MANAGER -> userId == MANAGER_ID;
            case ADMIN -> userId == ADMIN_ID;
        };
    }

    public Optional<String> displayName(Role role, Long userId) {
        if (role == Role.DOCTOR) {
            return doctorRepository.findById(userId).map(Doctor::getName);
        }
        return Optional.empty();
    }

    public String auditName(Role role, Long userId) {
        return displayName(role, userId)
                .map(name -> role.name() + ":" + userId + ":" + name)
                .orElse(role.name() + ":" + userId);
    }
}
