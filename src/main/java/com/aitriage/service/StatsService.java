package com.aitriage.service;

import com.aitriage.common.BizException;
import com.aitriage.domain.*;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.repository.DepartmentRepository;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.ScheduleRepository;
import com.aitriage.security.Auth;
import com.aitriage.security.AuthContext;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class StatsService {

    private final ScheduleRepository scheduleRepository;
    private final AppointmentRepository appointmentRepository;
    private final DoctorRepository doctorRepository;
    private final DepartmentRepository departmentRepository;
    private final Clock clock;

    public StatsService(ScheduleRepository scheduleRepository,
                        AppointmentRepository appointmentRepository,
                        DoctorRepository doctorRepository,
                        DepartmentRepository departmentRepository,
                        Clock clock) {
        this.scheduleRepository = scheduleRepository;
        this.appointmentRepository = appointmentRepository;
        this.doctorRepository = doctorRepository;
        this.departmentRepository = departmentRepository;
        this.clock = clock;
    }

    public StatsResponse appointments(LocalDate from, LocalDate to) {
        AuthContext auth = Auth.require(Role.MANAGER, Role.DOCTOR, Role.NURSE, Role.ADMIN);
        LocalDate today = LocalDate.now(clock);
        LocalDate start = from == null ? today.minusDays(29) : from;
        LocalDate end = to == null ? today : to;
        if (start.isAfter(end) || end.isAfter(start.plusDays(365))) {
            throw BizException.badRequest("请选择一年以内的有效统计日期范围");
        }
        List<Schedule> schedules = scheduleRepository.findByDateBetweenOrderByDateAscPeriodAsc(start, end);
        if (auth.role() == Role.DOCTOR) {
            schedules = schedules.stream()
                    .filter(schedule -> schedule.getDoctorId().equals(auth.userId()))
                    .toList();
        }
        Map<Long, Schedule> scheduleMap = schedules.stream()
                .collect(Collectors.toMap(Schedule::getId, Function.identity()));
        List<Appointment> appointments = scheduleMap.isEmpty()
                ? List.of()
                : appointmentRepository.findByScheduleIdIn(new ArrayList<>(scheduleMap.keySet()));
        Map<Long, Doctor> doctors = doctorRepository.findAll().stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<Long, Department> departments = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));

        Map<String, DimensionAccumulator> byDept = new LinkedHashMap<>();
        Map<String, DimensionAccumulator> byPeriod = new LinkedHashMap<>();
        Map<String, DimensionAccumulator> byDoctor = new LinkedHashMap<>();

        for (Schedule schedule : schedules) {
            Doctor doctor = doctors.get(schedule.getDoctorId());
            Department dept = doctor == null ? null : departments.get(doctor.getDeptId());
            String deptKey = dept == null ? "UNKNOWN" : dept.getCode();
            String deptLabel = dept == null ? "未知科室" : dept.getName();
            String doctorKey = String.valueOf(schedule.getDoctorId());
            String doctorLabel = doctor == null ? "未知医师" : doctor.getName();
            byDept.computeIfAbsent(deptKey, key -> new DimensionAccumulator(deptLabel))
                    .addQuota(schedule.getQuota(), schedule.getBooked());
            byPeriod.computeIfAbsent(schedule.getPeriod().name(),
                            key -> new DimensionAccumulator(schedule.getPeriod().getLabel()))
                    .addQuota(schedule.getQuota(), schedule.getBooked());
            byDoctor.computeIfAbsent(doctorKey, key -> new DimensionAccumulator(doctorLabel))
                    .addQuota(schedule.getQuota(), schedule.getBooked());
        }

        int checkedIn = 0;
        int cancelled = 0;
        int missed = 0;
        for (Appointment appointment : appointments) {
            Schedule schedule = scheduleMap.get(appointment.getScheduleId());
            if (schedule == null) {
                continue;
            }
            Doctor doctor = doctors.get(schedule.getDoctorId());
            Department dept = doctor == null ? null : departments.get(doctor.getDeptId());
            String deptKey = dept == null ? "UNKNOWN" : dept.getCode();
            String doctorKey = String.valueOf(schedule.getDoctorId());
            DimensionAccumulator deptAcc = byDept.get(deptKey);
            DimensionAccumulator periodAcc = byPeriod.get(schedule.getPeriod().name());
            DimensionAccumulator doctorAcc = byDoctor.get(doctorKey);
            for (DimensionAccumulator accumulator : java.util.Arrays.asList(deptAcc, periodAcc, doctorAcc)) {
                if (accumulator == null) {
                    continue;
                }
                accumulator.addAppointment(appointment.getStatus());
            }
            switch (appointment.getStatus()) {
                case CHECKED_IN -> checkedIn++;
                case CANCELLED -> cancelled++;
                case MISSED -> missed++;
                default -> {
                }
            }
        }

        int totalQuota = schedules.stream().mapToInt(Schedule::getQuota).sum();
        int totalBooked = schedules.stream().mapToInt(Schedule::getBooked).sum();
        int totalAppointments = appointments.size();
        return new StatsResponse(
                start,
                end,
                totalQuota,
                totalBooked,
                totalAppointments,
                checkedIn,
                cancelled,
                missed,
                rate(totalBooked, totalQuota),
                rate(missed, missed + checkedIn),
                toList(byDept),
                toList(byPeriod),
                toList(byDoctor)
        );
    }

    private List<DimensionStat> toList(Map<String, DimensionAccumulator> accumulators) {
        List<DimensionStat> result = new ArrayList<>();
        accumulators.forEach((key, accumulator) -> result.add(accumulator.toStat(key)));
        result.sort(Comparator.comparing(DimensionStat::key));
        return result;
    }

    private double rate(int numerator, int denominator) {
        if (denominator <= 0) {
            return 0.0;
        }
        return Math.round(numerator * 10000.0 / denominator) / 10000.0;
    }

    private static final class DimensionAccumulator {
        private final String label;
        private int quota;
        private int booked;
        private int appointments;
        private int checkedIn;
        private int cancelled;
        private int missed;

        private DimensionAccumulator(String label) {
            this.label = label;
        }

        private void addQuota(int quota, int booked) {
            this.quota += quota;
            this.booked += booked;
        }

        private void addAppointment(AppointmentStatus status) {
            appointments++;
            switch (status) {
                case CHECKED_IN -> checkedIn++;
                case CANCELLED -> cancelled++;
                case MISSED -> missed++;
                default -> {
                }
            }
        }

        private DimensionStat toStat(String key) {
            double usage = quota <= 0 ? 0.0 : Math.round(booked * 10000.0 / quota) / 10000.0;
            double noShow = checkedIn + missed == 0 ? 0.0 : Math.round(missed * 10000.0 / (checkedIn + missed)) / 10000.0;
            return new DimensionStat(key, label, quota, booked, appointments, checkedIn, cancelled, missed,
                    usage, noShow);
        }
    }

    public record DimensionStat(String key, String label, int quota, int booked, int appointments,
                                int checkedIn, int cancelled, int missed, double usageRate,
                                double noShowRate) {
    }

    public record StatsResponse(LocalDate from, LocalDate to, int totalQuota, int totalBooked,
                                int totalAppointments, int checkedIn, int cancelled, int missed,
                                double usageRate, double noShowRate, List<DimensionStat> byDepartment,
                                List<DimensionStat> byPeriod, List<DimensionStat> byDoctor) {
    }
}
