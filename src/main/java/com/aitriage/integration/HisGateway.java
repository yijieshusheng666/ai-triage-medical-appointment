package com.aitriage.integration;

import com.aitriage.common.BizException;
import com.aitriage.domain.Doctor;
import com.aitriage.domain.Schedule;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.ScheduleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Component
public class HisGateway {

    private static final Logger log = LoggerFactory.getLogger(HisGateway.class);

    private final HisAdapter adapter;
    private final ScheduleRepository scheduleRepository;
    private final DoctorRepository doctorRepository;
    private final Clock clock;
    private final CircuitBreaker circuitBreaker;
    private final String degradedNotice;
    private final LocalDateTime startedAt;

    public HisGateway(HisAdapter adapter,
                      ScheduleRepository scheduleRepository,
                      DoctorRepository doctorRepository,
                      Clock clock,
                      @Value("${his.breaker.failure-threshold:10}") int failureThreshold,
                      @Value("${his.breaker.open-seconds:300}") long openSeconds,
                      @Value("${his.degraded-notice}") String degradedNotice) {
        this.adapter = adapter;
        this.scheduleRepository = scheduleRepository;
        this.doctorRepository = doctorRepository;
        this.clock = clock;
        this.circuitBreaker = new CircuitBreaker(failureThreshold, Duration.ofSeconds(openSeconds), clock);
        this.degradedNotice = degradedNotice;
        this.startedAt = LocalDateTime.now(clock);
    }

    public ScheduleQueryResult query(LocalDate from, LocalDate to, Long doctorId, Long deptId) {
        if (circuitBreaker.allowRequest()) {
            try {
                List<Schedule> schedules = adapter.fetchSchedules(from, to, doctorId, deptId);
                circuitBreaker.recordSuccess();
                return new ScheduleQueryResult(schedules, false, null, LocalDateTime.now(clock));
            } catch (RuntimeException ex) {
                circuitBreaker.recordFailure();
                log.warn("HIS 号源查询失败，降级为缓存: {}，熔断器失败次数={}", ex.getMessage(),
                        circuitBreaker.failureCount());
            }
        }
        return new ScheduleQueryResult(cachedSchedules(from, to, doctorId, deptId), true, degradedNotice, startedAt);
    }

    public boolean verifySlot(Long scheduleId) {
        if (!circuitBreaker.allowRequest()) {
            throw BizException.serviceUnavailable("号源实时校验服务暂不可用，请稍后重试");
        }
        try {
            boolean available = adapter.isSlotAvailable(scheduleId);
            circuitBreaker.recordSuccess();
            return available;
        } catch (RuntimeException ex) {
            circuitBreaker.recordFailure();
            log.warn("HIS 实时校验失败: {}，熔断器失败次数={}", ex.getMessage(), circuitBreaker.failureCount());
            throw BizException.serviceUnavailable("号源实时校验失败，请稍后重试");
        }
    }

    public void writeBack(Long appointmentId, String status) {
        if (!circuitBreaker.allowRequest()) {
            log.warn("HIS 回写跳过（熔断中） appointmentId={}", appointmentId);
            return;
        }
        try {
            adapter.writeBackAppointment(appointmentId, status);
            circuitBreaker.recordSuccess();
        } catch (RuntimeException ex) {
            circuitBreaker.recordFailure();
            log.warn("HIS 回写失败 appointmentId={}: {}，需人工核对回写状态", appointmentId, ex.getMessage());
        }
    }

    public boolean isCircuitOpen() {
        return circuitBreaker.isOpen();
    }

    public int failureCount() {
        return circuitBreaker.failureCount();
    }

    public void resetCircuit() {
        circuitBreaker.reset();
    }

    public CircuitBreaker circuitBreaker() {
        return circuitBreaker;
    }

    private List<Schedule> cachedSchedules(LocalDate from, LocalDate to, Long doctorId, Long deptId) {
        if (doctorId != null) {
            return scheduleRepository.findByDoctorIdAndDateBetweenOrderByDateAscPeriodAsc(doctorId, from, to);
        }
        if (deptId != null) {
            List<Schedule> result = new ArrayList<>();
            for (Doctor doctor : doctorRepository.findByDeptIdOrderByIdAsc(deptId)) {
                result.addAll(scheduleRepository.findByDoctorIdAndDateBetweenOrderByDateAscPeriodAsc(
                        doctor.getId(), from, to));
            }
            return result;
        }
        return scheduleRepository.findByDateBetweenOrderByDateAscPeriodAsc(from, to);
    }

    public record ScheduleQueryResult(List<Schedule> schedules, boolean degraded, String notice,
                                      LocalDateTime cachedAt) {
    }
}
