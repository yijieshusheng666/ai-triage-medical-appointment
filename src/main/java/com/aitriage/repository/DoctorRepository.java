package com.aitriage.repository;

import com.aitriage.domain.Doctor;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DoctorRepository extends JpaRepository<Doctor, Long> {
    List<Doctor> findByDeptIdOrderByIdAsc(Long deptId);

    List<Doctor> findAllByOrderByIdAsc();
}
