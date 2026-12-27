package com.aitriage.repository;

import com.aitriage.domain.Patient;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PatientRepository extends JpaRepository<Patient, Long> {
    // 加密证件号使用随机 IV，演示库通过同一行锁串行化全局查重和绑定。
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    Patient findFirstByOrderByIdAsc();
}
