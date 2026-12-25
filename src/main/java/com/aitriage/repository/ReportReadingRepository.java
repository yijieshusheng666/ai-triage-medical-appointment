package com.aitriage.repository;

import com.aitriage.domain.ReportReading;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ReportReadingRepository extends JpaRepository<ReportReading, Long> {
    Optional<ReportReading> findByReportId(Long reportId);

    boolean existsByReportId(Long reportId);
}
