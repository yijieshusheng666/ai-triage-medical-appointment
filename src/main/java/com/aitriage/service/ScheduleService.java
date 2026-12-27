package com.aitriage.service;

import com.aitriage.common.BizException;
import com.aitriage.domain.*;
import com.aitriage.integration.HisGateway;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.repository.DepartmentRepository;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.ScheduleRepository;
import com.aitriage.repository.VisitorRepository;
import com.aitriage.security.Auth;
import com.aitriage.security.AuthContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class ScheduleService {

    private final ScheduleRepository scheduleRepository;
    private final DoctorRepository doctorRepository;
    private final DepartmentRepository departmentRepository;
    private final AppointmentRepository appointmentRepository;
    private final VisitorRepository visitorRepository;
    private final HisGateway hisGateway;
    private final AuditService auditService;
    private final NotificationService notificationService;
    private final Clock clock;

    private final int normalWindow;
    private final int expertWindow;
    private final int specialWindow;

    public ScheduleService(ScheduleRepository scheduleRepository,
                           DoctorRepository doctorRepository,
                           DepartmentRepository departmentRepository,
                           AppointmentRepository appointmentRepository,
                           VisitorRepository visitorRepository,
                           HisGateway hisGateway,
                           AuditService auditService,
                           NotificationService notificationService,
                           Clock clock,
                           @Value("${appointment.open-window.NORMAL:3}") int normalWindow,
                           @Value("${appointment.open-window.EXPERT:7}") int expertWindow,
                           @Value("${appointment.open-window.SPECIAL:7}") int specialWindow) {
        this.scheduleRepository = scheduleRepository;
        this.doctorRepository = doctorRepository;
        this.departmentRepository = departmentRepository;
        this.appointmentRepository = appointmentRepository;
        this.visitorRepository = visitorRepository;
        this.hisGateway = hisGateway;
        this.auditService = auditService;
        this.notificationService = notificationService;
        this.clock = clock;
        this.normalWindow = normalWindow;
        this.expertWindow = expertWindow;
        this.specialWindow = specialWindow;
    }

    public ScheduleQueryResponse query(LocalDate date, Long deptId, Long doctorId, Period period) {
        LocalDate today = LocalDate.now(clock);
        LocalDate from = date == null ? today : date;
        LocalDate to = date == null ? today.plusDays(Math.max(expertWindow, specialWindow)) : date;
        HisGateway.ScheduleQueryResult result = hisGateway.query(from, to, doctorId, deptId);
        Map<Long, Doctor> doctors = doctorRepository.findAll().stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<Long, Department> departments = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));

        boolean managing = Auth.hasRole(Role.MANAGER);
        Map<Long, List<Appointment>> visits = appointmentsFor(result.schedules());
        List<ScheduleView> items = result.schedules().stream()
                .filter(schedule -> managing || schedule.getStatus() == ScheduleStatus.OPEN)
                .filter(schedule -> !schedule.getDate().isBefore(today))
                .filter(schedule -> !schedule.getDate().isAfter(today.plusDays(window(schedule.getRegType()))))
                .filter(schedule -> period == null || schedule.getPeriod() == period)
                .filter(schedule -> doctorId == null || schedule.getDoctorId().equals(doctorId))
                .filter(schedule -> deptId == null || deptId.equals(deptOf(schedule, doctors)))
                .sorted(Comparator.comparing(Schedule::getDate)
                        .thenComparing(Schedule::getPeriod)
                        .thenComparing(Schedule::getDoctorId))
                .map(schedule -> toView(schedule, doctors, departments, visits.getOrDefault(schedule.getId(), List.of())))
                .toList();
        return new ScheduleQueryResponse(items, result.degraded(), result.notice(), result.cachedAt());
    }

    public ScheduleQueryResponse doctorSchedules(LocalDate from, LocalDate to) {
        AuthContext auth = Auth.require(Role.DOCTOR);
        LocalDate today = LocalDate.now(clock);
        LocalDate fromDate = from == null ? today : from;
        LocalDate toDate = to == null ? today.plusDays(13) : to;
        if (toDate.isBefore(fromDate) || toDate.isAfter(fromDate.plusDays(365))) {
            throw BizException.badRequest("请选择一年以内的有效排班日期范围");
        }
        HisGateway.ScheduleQueryResult result = hisGateway.query(fromDate, toDate, auth.userId(), null);
        Map<Long, Doctor> doctors = doctorRepository.findAll().stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<Long, Department> departments = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));
        Map<Long, List<Appointment>> visits = appointmentsFor(result.schedules());
        List<ScheduleView> items = result.schedules().stream()
                .filter(schedule -> schedule.getDoctorId().equals(auth.userId()))
                .sorted(Comparator.comparing(Schedule::getDate).thenComparing(Schedule::getPeriod))
                .map(schedule -> toView(schedule, doctors, departments, visits.getOrDefault(schedule.getId(), List.of())))
                .toList();
        return new ScheduleQueryResponse(items, result.degraded(), result.notice(), result.cachedAt());
    }

    @Transactional
    public ScheduleUpdateResponse update(Long scheduleId, UpdateRequest request) {
        AuthContext auth = Auth.require(Role.MANAGER);
        Schedule schedule = lock(scheduleId);
        if (ended(schedule)) throw BizException.conflict("已结束的号源不可调整");
        if (request.quota() == null && (request.status() == null || request.status().isBlank())) {
            throw BizException.badRequest("请提供要调整的号源数量或状态");
        }
        if (request.quota() != null) {
            if (request.quota() < 0 || request.quota() > 10000) {
                throw BizException.badRequest("号源数量须在 0 至 10000 之间");
            }
            if (request.quota() < schedule.getBooked()) {
                throw BizException.conflict("新号源数量不能小于已预约数量 " + schedule.getBooked());
            }
            schedule.setQuota(request.quota());
        }

        List<AffectedAppointment> affected = new ArrayList<>();
        List<ScheduleView> alternatives = new ArrayList<>();
        boolean suspended = false;
        if (request.status() != null && !request.status().isBlank()) {
            ScheduleStatus status;
            try {
                status = ScheduleStatus.valueOf(request.status().trim().toUpperCase());
            } catch (IllegalArgumentException ex) {
                throw BizException.badRequest("号源状态不合法");
            }
            if (status == ScheduleStatus.SUSPENDED && schedule.getStatus() != ScheduleStatus.SUSPENDED) {
                schedule.setStatus(ScheduleStatus.SUSPENDED);
                scheduleRepository.saveAndFlush(schedule);
                suspended = true;
                List<Appointment> booked = appointmentRepository.findByScheduleIdAndStatus(
                        scheduleId, AppointmentStatus.BOOKED);
                for (Appointment appointment : booked) {
                    appointment.setStatus(AppointmentStatus.CANCELLED);
                    appointment.setSuspended(true);
                    appointmentRepository.save(appointment);
                    notificationService.notifyAppointment(appointment.getId(), "SCHEDULE_SUSPEND_NOTIFY",
                            "您预约的" + schedule.getDate() + " " + schedule.getPeriod().getLabel()
                                    + "时段因停诊取消，可改约同科室其他医师或顺延至下一可约时段。退号不计爽约。");
                    affected.add(toAffected(appointment));
                }
                if (!booked.isEmpty()) {
                    schedule.setBooked(Math.max(0, schedule.getBooked() - booked.size()));
                }
                alternatives = alternatives(schedule);
            } else if (status != ScheduleStatus.SUSPENDED) {
                schedule.setStatus(status);
            }
            scheduleRepository.save(schedule);
        } else {
            scheduleRepository.save(schedule);
        }

        auditService.log(auth.auditId(), suspended ? "SCHEDULE_SUSPEND" : "SCHEDULE_UPDATE",
                "SCHEDULE", scheduleId);
        Map<Long, Doctor> doctors = doctorRepository.findAll().stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<Long, Department> departments = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));
        return new ScheduleUpdateResponse(toView(schedule, doctors, departments), affected, alternatives,
                suspended ? "停诊处理完成，已生成通知记录，涉及 " + affected.size() + " 名已约患者；退号不计爽约。" : "号源已更新");
    }

    public Schedule lock(Long id) {
        return scheduleRepository.findLockedById(id)
                .orElseThrow(() -> BizException.notFound("号源不存在"));
    }

    public boolean ended(Schedule schedule) {
        return !LocalDateTime.now(clock).isBefore(periodEnd(schedule.getDate(), schedule.getPeriod()));
    }

    public Schedule require(Long scheduleId) {
        return scheduleRepository.findById(scheduleId)
                .orElseThrow(() -> BizException.notFound("号源不存在"));
    }

    public int window(RegType regType) {
        return switch (regType) {
            case NORMAL -> normalWindow;
            case EXPERT -> expertWindow;
            case SPECIAL -> specialWindow;
        };
    }

    public LocalDateTime periodStart(LocalDate date, Period period) {
        return LocalDateTime.of(date, period == Period.AM ? LocalTime.of(8, 0) : LocalTime.of(14, 0));
    }

    public LocalDateTime periodEnd(LocalDate date, Period period) {
        return LocalDateTime.of(date, period == Period.AM ? LocalTime.of(12, 0) : LocalTime.of(17, 30));
    }

    public ScheduleView toView(Schedule schedule, Map<Long, Doctor> doctors, Map<Long, Department> departments) {
        return toView(schedule, doctors, departments, appointmentRepository.findByScheduleIdIn(List.of(schedule.getId())));
    }

    private Map<Long, List<Appointment>> appointmentsFor(List<Schedule> schedules) {
        List<Long> ids = schedules.stream().map(Schedule::getId).toList();
        if (ids.isEmpty()) return Map.of();
        return appointmentRepository.findByScheduleIdIn(ids).stream()
                .collect(Collectors.groupingBy(Appointment::getScheduleId));
    }

    // 调用方已经持有排班行锁，剩余量与提交校验共用同一分配规则。
    void requireAvailableTime(Schedule schedule, String time) {
        List<Appointment> visits = appointmentRepository.findByScheduleIdIn(List.of(schedule.getId()));
        boolean available = timeSlots(schedule, visits).stream()
                .anyMatch(slot -> slot.time().equals(time) && !slot.ended() && slot.remaining() > 0);
        if (!available) throw BizException.conflict("所选时间已约满或不可用，请重新选择");
    }

    private List<TimeSlot> timeSlots(Schedule schedule, List<Appointment> visits) {
        LocalTime first = schedule.getPeriod() == Period.AM ? LocalTime.of(8, 30) : LocalTime.of(14, 0);
        LocalDateTime now = LocalDateTime.now(clock);
        Map<String, Long> counts = visits.stream()
                .filter(a -> a.getStatus() != AppointmentStatus.CANCELLED && a.getVisitTime() != null)
                .collect(Collectors.groupingBy(Appointment::getVisitTime, Collectors.counting()));
        // 旧预约与调量后超出单时段配额的预约占用整班名额，优先扣减较早时段。
        int left = Math.max(0, schedule.getQuota() - schedule.getBooked());
        List<TimeSlot> slots = new ArrayList<>();
        int size = 7;
        for (int i = size - 1; i >= 0; i--) {
            LocalTime start = first.plusMinutes(30L * i);
            int capacity = schedule.getQuota() / size + (i < schedule.getQuota() % size ? 1 : 0);
            int used = counts.getOrDefault(start.toString(), 0L).intValue();
            int free = Math.min(left, Math.max(0, capacity - used));
            left -= free;
            slots.add(0, new TimeSlot(start.toString(), free, !now.isBefore(schedule.getDate().atTime(start))));
        }
        return slots;
    }

    private ScheduleView toView(Schedule schedule, Map<Long, Doctor> doctors, Map<Long, Department> departments,
                                List<Appointment> visits) {
        Doctor doctor = doctors.get(schedule.getDoctorId());
        Department dept = doctor == null ? null : departments.get(doctor.getDeptId());
        LocalDate today = LocalDate.now(clock);
        boolean bookable = schedule.getStatus() == ScheduleStatus.OPEN
                && !ended(schedule)
                && !schedule.getDate().isAfter(today.plusDays(window(schedule.getRegType())))
                && schedule.getBooked() < schedule.getQuota();
        return new ScheduleView(
                schedule.getId(),
                schedule.getDoctorId(),
                doctor == null ? null : doctor.getName(),
                doctor == null ? null : doctor.getDeptId(),
                dept == null ? null : dept.getName(),
                schedule.getDate(),
                schedule.getPeriod(),
                schedule.getPeriod().getLabel(),
                schedule.getQuota(),
                schedule.getBooked(),
                Math.max(0, schedule.getQuota() - schedule.getBooked()),
                schedule.getRegType(),
                schedule.getRegType().getLabel(),
                schedule.getStatus(),
                schedule.getLocation(),
                bookable, ended(schedule), doctor == null ? null : doctor.getTitle(),
                Auth.hasRole(Role.MANAGER, Role.NURSE, Role.DOCTOR)
                        ? visits.stream().filter(a -> a.getStatus() == AppointmentStatus.CHECKED_IN).count() : null,
                switch (schedule.getRegType()) {
                    case NORMAL -> 20;
                    case EXPERT -> 50;
                    case SPECIAL -> 100;
                }, timeSlots(schedule, visits)
        );
    }

    private Long deptOf(Schedule schedule, Map<Long, Doctor> doctors) {
        Doctor doctor = doctors.get(schedule.getDoctorId());
        return doctor == null ? null : doctor.getDeptId();
    }

    private AffectedAppointment toAffected(Appointment appointment) {
        Visitor visitor = visitorRepository.findById(appointment.getVisitorId()).orElse(null);
        return new AffectedAppointment(
                appointment.getId(),
                appointment.getVisitorId(),
                visitor == null ? null : visitor.getNameEnc(),
                visitor == null ? null : com.aitriage.common.IdCardUtils.maskPhone(visitor.getPhoneEnc()),
                appointment.getSeqNo(),
                appointment.getStatus(),
                true
        );
    }

    private List<ScheduleView> alternatives(Schedule suspended) {
        Doctor suspendedDoctor = doctorRepository.findById(suspended.getDoctorId()).orElse(null);
        if (suspendedDoctor == null) {
            return List.of();
        }
        LocalDate today = LocalDate.now(clock);
        LocalDate to = today.plusDays(Math.max(expertWindow, specialWindow));
        Map<Long, Doctor> doctors = doctorRepository.findAll().stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));
        Map<Long, Department> departments = departmentRepository.findAll().stream()
                .collect(Collectors.toMap(Department::getId, Function.identity()));
        return scheduleRepository.findByDateBetweenOrderByDateAscPeriodAsc(suspended.getDate(), to).stream()
                .filter(schedule -> !schedule.getId().equals(suspended.getId()) && !ended(schedule))
                .filter(schedule -> schedule.getStatus() == ScheduleStatus.OPEN)
                .filter(schedule -> schedule.getBooked() < schedule.getQuota())
                .filter(schedule -> {
                    Doctor doctor = doctors.get(schedule.getDoctorId());
                    return doctor != null && doctor.getDeptId().equals(suspendedDoctor.getDeptId());
                })
                .filter(schedule -> !schedule.getDate().isAfter(today.plusDays(window(schedule.getRegType()))))
                .sorted(Comparator.comparing(Schedule::getDate)
                        .thenComparing(Schedule::getPeriod)
                        .thenComparing(Schedule::getDoctorId))
                .limit(5)
                .map(schedule -> toView(schedule, doctors, departments))
                .toList();
    }

    public record ScheduleQueryResponse(List<ScheduleView> items, boolean degraded, String notice,
                                        LocalDateTime cachedAt) {
    }

    public record ScheduleView(Long id, Long doctorId, String doctorName, Long deptId, String deptName,
                               LocalDate date, Period period, String periodLabel, Integer quota, Integer booked,
                               Integer remaining, RegType regType, String regTypeLabel,
                               ScheduleStatus status, String location, boolean bookable, boolean ended,
                               String doctorTitle, Long checkedIn, int fee, List<TimeSlot> slots) {
    }

    public record TimeSlot(String time, int remaining, boolean ended) {
    }

    public record UpdateRequest(String status, Integer quota) {
    }

    public record AffectedAppointment(Long appointmentId, Long visitorId, String visitorName,
                                      String phoneMasked, Integer seqNo, AppointmentStatus status,
                                      boolean notified) {
    }

    public record ScheduleUpdateResponse(ScheduleView schedule, List<AffectedAppointment> affected,
                                         List<ScheduleView> alternatives, String notice) {
    }
}
