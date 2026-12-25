package com.aitriage.integration;

import com.aitriage.domain.Doctor;
import com.aitriage.domain.Schedule;
import com.aitriage.domain.ScheduleStatus;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.ScheduleRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * HIS 适配器模拟：号源数据以院内系统为权威源。本版用本地缓存表模拟 HIS 返回，
 * 并提供故障注入能力，用于验证熔断与降级逻辑。
 */
@Component
public class MockHisAdapter implements HisAdapter {

    private static final Logger log = LoggerFactory.getLogger(MockHisAdapter.class);

    private final ScheduleRepository scheduleRepository;
    private final DoctorRepository doctorRepository;
    private final AtomicInteger remainingFailures = new AtomicInteger(0);

    public MockHisAdapter(ScheduleRepository scheduleRepository, DoctorRepository doctorRepository) {
        this.scheduleRepository = scheduleRepository;
        this.doctorRepository = doctorRepository;
    }

    public void failNext(int count) {
        remainingFailures.set(count);
    }

    public int remainingFailures() {
        return remainingFailures.get();
    }

    @Override
    public List<Schedule> fetchSchedules(LocalDate from, LocalDate to, Long doctorId, Long deptId) {
        maybeFail("fetchSchedules");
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

    @Override
    public boolean isSlotAvailable(Long scheduleId) {
        maybeFail("isSlotAvailable");
        return scheduleRepository.findById(scheduleId)
                .map(schedule -> schedule.getStatus() == ScheduleStatus.OPEN
                        && schedule.getBooked() < schedule.getQuota())
                .orElse(false);
    }

    @Override
    public void writeBackAppointment(Long appointmentId, String status) {
        maybeFail("writeBackAppointment");
        log.info("HIS_WRITEBACK appointmentId={} status={}", appointmentId, status);
    }

    private void maybeFail(String operation) {
        if (remainingFailures.getAndUpdate(value -> value > 0 ? value - 1 : 0) > 0) {
            throw new HisUnavailableException("HIS 接口调用失败(模拟): " + operation);
        }
    }
}
