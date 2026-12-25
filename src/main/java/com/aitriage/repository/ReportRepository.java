package com.aitriage.repository;

import com.aitriage.domain.Report;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface ReportRepository extends JpaRepository<Report, Long> {

    List<Report> findByVisitorIdAndPublishedAtIsNotNullOrderByPublishedAtDesc(Long visitorId);

    List<Report> findByVisitorIdOrderByIdDesc(Long visitorId);

    @Query("select r from Report r where r.publishedAt is not null " +
            "and not exists (select 1 from ReportReading rr where rr.reportId = r.id)")
    List<Report> findPublishedWithoutReading();
}
