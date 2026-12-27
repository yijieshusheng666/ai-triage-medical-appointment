package com.aitriage.service;

import com.aitriage.ai.EmergencyRuleEngine;
import com.aitriage.common.BizException;
import com.aitriage.common.IdCardUtils;
import com.aitriage.domain.*;
import com.aitriage.integration.HisGateway;
import com.aitriage.repository.*;
import com.aitriage.security.Auth;
import com.aitriage.security.AuthContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AppointmentService {

    private static final Logger log = LoggerFactory.getLogger(AppointmentService.class);

    private final AppointmentRepository appointmentRepository;
    private final ScheduleRepository scheduleRepository;
    private final VisitorRepository visitorRepository;
    private final DoctorRepository doctorRepository;
    private final DepartmentRepository departmentRepository;
    private final TriageSessionRepository triageSessionRepository;
    private final TriageResultRepository triageResultRepository;
    private final FollowUpRepository followUpRepository;
    private final CheckinRepository checkinRepository;
    private final ScheduleService scheduleService;
    private final HisGateway hisGateway;
    private final AuditService auditService;
    private final EmergencyRuleEngine emergencyRuleEngine;
    private final Clock clock;

    private final boolean idempotencyRequired;
    private final int noShowWindowDays;
    private final int noShowThreshold;
    private final int restrictDays;

    public AppointmentService(AppointmentRepository appointmentRepository,
                              ScheduleRepository scheduleRepository,
                              VisitorRepository visitorRepository,
                              DoctorRepository doctorRepository,
                              DepartmentRepository departmentRepository,
                              TriageSessionRepository triageSessionRepository,
                              TriageResultRepository triageResultRepository,
                              FollowUpRepository followUpRepository,
                              CheckinRepository checkinRepository,
                              ScheduleService scheduleService,
                              HisGateway hisGateway,
                              AuditService auditService,
                              EmergencyRuleEngine emergencyRuleEngine,
                              Clock clock,
                              @Value("${appointment.idempotency-required:true}") boolean idempotencyRequired,
                              @Value("${appointment.no-show.window-days:30}") int noShowWindowDays,
                              @Value("${appointment.no-show.threshold:3}") int noShowThreshold,
                              @Value("${appointment.no-show.restrict-days:30}") int restrictDays) {
        this.appointmentRepository = appointmentRepository;
        this.scheduleRepository = scheduleRepository;
        this.visitorRepository = visitorRepository;
        this.doctorRepository = doctorRepository;
        this.departmentRepository = departmentRepository;
        this.triageSessionRepository = triageSessionRepository;
        this.triageResultRepository = triageResultRepository;
        this.followUpRepository = followUpRepository;
        this.checkinRepository = checkinRepository;
        this.scheduleService = scheduleService;
        this.hisGateway = hisGateway;
        this.auditService = auditService;
        this.emergencyRuleEngine = emergencyRuleEngine;
        this.clock = clock;
        this.idempotencyRequired = idempotencyRequired;
        this.noShowWindowDays = noShowWindowDays;
        this.noShowThreshold = noShowThreshold;
        this.restrictDays = restrictDays;
    }

    @Transactional
    public AppointmentView book(BookCommand command) {
        return book(command, false);
    }

    @Transactional
    AppointmentView book(BookCommand command, boolean followUp) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE);
        if (command.visitorId() == null || command.scheduleId() == null) {
            throw BizException.badRequest("请选择就诊人与号源");
        }
        if (idempotencyRequired && (command.idempotencyKey() == null || command.idempotencyKey().isBlank())) {
            throw BizException.badRequest("预约提交必须携带幂等键 Idempotency-Key");
        }

        Visitor visitor = visitorRepository.findById(command.visitorId())
                .orElseThrow(() -> BizException.notFound("就诊人不存在"));
        if (auth.role() == Role.PATIENT && !visitor.getPatientId().equals(auth.userId())) {
            throw BizException.forbidden("无权为该就诊人预约");
        }

        if (command.idempotencyKey() != null && command.idempotencyKey().length() > 128) {
            throw BizException.badRequest("幂等键长度不能超过 128");
        }
        Schedule schedule = scheduleService.lock(command.scheduleId());
        if (command.idempotencyKey() != null && !command.idempotencyKey().isBlank()) {
            Appointment existing = appointmentRepository.findByIdempotencyKey(command.idempotencyKey().trim())
                    .orElse(null);
            if (existing != null) {
                if (!existing.getVisitorId().equals(command.visitorId())
                        || !java.util.Objects.equals(existing.getVisitTime(), command.visitTime())
                        || !existing.getScheduleId().equals(command.scheduleId())
                        || !java.util.Objects.equals(existing.getTriageSessionId(), command.triageSessionId())
                        || followUp != (existing.getSource() == AppointmentSource.FOLLOW_UP)
                        || existing.getStatus() == AppointmentStatus.CANCELLED) {
                    throw BizException.conflict("该提交编号已使用，预约信息已变化，请刷新后重试");
                }
                return toView(existing, true, true, "该请求已处理，返回原预约");
            }
        }

        validateBookable(schedule);
        checkNoShowRestriction(visitor.getId());
        rejectDuplicate(schedule.getId(), visitor.getId());

        AppointmentSource source = auth.role() == Role.NURSE
                ? AppointmentSource.COUNTER : AppointmentSource.ONLINE;
        if (command.triageSessionId() != null) {
            TriageSession session = triageSessionRepository.findById(command.triageSessionId())
                    .orElseThrow(() -> BizException.notFound("导诊会话不存在"));
            if (!session.getVisitorId().equals(visitor.getId())) {
                throw BizException.badRequest("导诊会话与就诊人不一致");
            }
            TriageResult triage = triageResultRepository.findBySessionId(session.getId())
                    .orElseThrow(() -> BizException.conflict("导诊尚未完成，请先完成问诊或直接预约"));
            if (triage.getUrgency() == Urgency.EMERGENCY) {
                if (!Boolean.TRUE.equals(command.emergencyOverrideConfirmed())) {
                    throw new BizException(HttpStatus.CONFLICT,
                            "该症状提示急诊风险，建议立即前往急诊；如仍要预约门诊，请二次确认",
                            "EMERGENCY_OVERRIDE_REQUIRED");
                }
                source = AppointmentSource.EMERGENCY_OVERRIDE;
            } else {
                source = AppointmentSource.TRIAGE;
            }
        }

        if (!hisGateway.verifySlot(schedule.getId())) {
            throw BizException.conflict("该号源已约满，请选择其他号源");
        }
        if (command.visitTime() != null) {
            scheduleService.requireAvailableTime(schedule, command.visitTime());
        }
        int reserved = scheduleRepository.reserveSlot(schedule.getId());
        if (reserved == 0) {
            throw BizException.conflict("该号源已约满，请选择其他号源");
        }
        Appointment appointment = new Appointment();
        appointment.setVisitorId(visitor.getId());
        appointment.setScheduleId(schedule.getId());
        appointment.setVisitTime(command.visitTime());
        appointment.setSeqNo(appointmentRepository.nextSequence(schedule.getId()));
        appointment.setStatus(AppointmentStatus.BOOKED);
        appointment.setSource(followUp ? AppointmentSource.FOLLOW_UP : source);
        appointment.setCreatedAt(LocalDateTime.now(clock));
        appointment.setTriageSessionId(command.triageSessionId());
        appointment.setIdempotencyKey(command.idempotencyKey() == null || command.idempotencyKey().isBlank()
                ? null : command.idempotencyKey().trim());
        appointment = appointmentRepository.saveAndFlush(appointment);

        auditService.log(auth.auditId(), "APPOINTMENT_BOOK", "APPOINTMENT", appointment.getId());
        if (source == AppointmentSource.EMERGENCY_OVERRIDE) {
            log.warn("EMERGENCY_OVERRIDE_BOOKING appointmentId={} triageSessionId={} visitorId={}",
                    appointment.getId(), command.triageSessionId(), visitor.getId());
            auditService.log(auth.auditId(), "EMERGENCY_OVERRIDE_BOOKING", "APPOINTMENT", appointment.getId());
        }
        hisGateway.writeBack(appointment.getId(), "BOOKED");
        return toView(appointment, true, true,
                source == AppointmentSource.EMERGENCY_OVERRIDE
                        ? "已记录本次急诊指征下的强制门诊预约，请同时关注急诊就医指引。" : null);
    }

    @Transactional(readOnly = true)
    public List<AppointmentView> list(LocalDate date, Long deptId, Long visitorId, AppointmentStatus status) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.DOCTOR, Role.NURSE, Role.MANAGER);
        List<Appointment> appointments;
        boolean includeTriage;
        boolean includeFollowUp;
        if (auth.role() == Role.PATIENT) {
            if (visitorId != null) {
                Visitor visitor = visitorRepository.findById(visitorId)
                        .orElseThrow(() -> BizException.notFound("就诊人不存在"));
                if (!visitor.getPatientId().equals(auth.userId())) {
                    throw BizException.forbidden("无权查看该就诊人的预约");
                }
                appointments = appointmentRepository.findByVisitorIdOrderByCreatedAtDesc(visitorId);
            } else {
                appointments = new ArrayList<>();
                for (Visitor visitor : visitorRepository.findByPatientIdOrderByIdAsc(auth.userId())) {
                    appointments.addAll(appointmentRepository.findByVisitorIdOrderByCreatedAtDesc(visitor.getId()));
                }
            }
            includeTriage = true;
            includeFollowUp = true;
        } else if (auth.role() == Role.DOCTOR) {
            appointments = appointmentRepository.findByDoctorId(auth.userId());
            includeTriage = true;
            includeFollowUp = true;
        } else {
            appointments = appointmentRepository.findAllByOrderByCreatedAtDesc();
            includeTriage = false;
            includeFollowUp = false;
        }

        Map<Long, Schedule> schedules = scheduleRepository.findAllById(appointments.stream()
                        .map(Appointment::getScheduleId).distinct().toList()).stream()
                .collect(Collectors.toMap(Schedule::getId, Function.identity()));
        Map<Long, Doctor> doctors = doctorRepository.findAll().stream()
                .collect(Collectors.toMap(Doctor::getId, Function.identity()));

        List<Appointment> filtered = appointments.stream()
                .filter(appointment -> status == null || appointment.getStatus() == status)
                .filter(appointment -> visitorId == null || appointment.getVisitorId().equals(visitorId))
                .filter(appointment -> {
                    Schedule schedule = schedules.get(appointment.getScheduleId());
                    return schedule != null && (date == null || schedule.getDate().equals(date));
                })
                .filter(appointment -> {
                    if (deptId == null) {
                        return true;
                    }
                    Schedule schedule = schedules.get(appointment.getScheduleId());
                    Doctor doctor = schedule == null ? null : doctors.get(schedule.getDoctorId());
                    return doctor != null && doctor.getDeptId().equals(deptId);
                })
                .sorted(Comparator.comparing(Appointment::getCreatedAt).reversed()
                        .thenComparing(Appointment::getId, Comparator.reverseOrder()))
                .toList();
        return filtered.stream()
                .map(appointment -> toView(appointment, includeTriage, includeFollowUp, null))
                .toList();
    }

    @Transactional
    public AppointmentView cancel(Long appointmentId) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE, Role.MANAGER);
        Appointment appointment = lockAppointment(appointmentId, null);
        requireOperableBy(auth, appointment);
        Schedule schedule = scheduleService.require(appointment.getScheduleId());
        validateCancelable(schedule);
        if (appointment.getStatus() != AppointmentStatus.BOOKED) {
            throw BizException.conflict("当前预约状态不可退号");
        }
        appointment.setStatus(AppointmentStatus.CANCELLED);
        appointmentRepository.saveAndFlush(appointment);
        scheduleRepository.releaseSlot(schedule.getId());
        auditService.log(auth.auditId(), "APPOINTMENT_CANCEL", "APPOINTMENT", appointmentId);
        hisGateway.writeBack(appointmentId, "CANCELLED");
        return toView(appointment, true, true, null);
    }

    @Transactional
    public AppointmentView reschedule(Long appointmentId, Long newScheduleId) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE, Role.MANAGER);
        if (newScheduleId == null) throw BizException.badRequest("请选择新号源");
        Appointment appointment = lockAppointment(appointmentId, newScheduleId);
        requireOperableBy(auth, appointment);
        if (appointment.getStatus() != AppointmentStatus.BOOKED) {
            throw BizException.conflict("当前预约状态不可改约");
        }
        Schedule oldSchedule = scheduleService.require(appointment.getScheduleId());
        validateCancelable(oldSchedule);
        if (oldSchedule.getId().equals(newScheduleId)) {
            throw BizException.badRequest("新号源与原号源相同");
        }
        Schedule newSchedule = scheduleService.require(newScheduleId);
        validateBookable(newSchedule);
        rejectDuplicate(newScheduleId, appointment.getVisitorId());
        Doctor oldDoctor = doctorRepository.findById(oldSchedule.getDoctorId()).orElseThrow();
        Doctor newDoctor = doctorRepository.findById(newSchedule.getDoctorId()).orElseThrow();
        if (!newDoctor.getDeptId().equals(oldDoctor.getDeptId())) {
            throw BizException.badRequest("改约请选择原科室的号源");
        }
        if (!hisGateway.verifySlot(newSchedule.getId())) {
            throw BizException.conflict("新号源已约满，请选择其他号源");
        }
        int reserved = scheduleRepository.reserveSlot(newSchedule.getId());
        if (reserved == 0) {
            throw BizException.conflict("新号源已约满，请选择其他号源");
        }
        appointment.setScheduleId(newSchedule.getId());
        appointment.setVisitTime(null);
        appointment.setSeqNo(appointmentRepository.nextSequence(newScheduleId));
        appointment = appointmentRepository.saveAndFlush(appointment);
        scheduleRepository.releaseSlot(oldSchedule.getId());
        auditService.log(auth.auditId(), "APPOINTMENT_RESCHEDULE", "APPOINTMENT", appointmentId);
        hisGateway.writeBack(appointmentId, "RESCHEDULED");
        return toView(appointment, true, true, null);
    }

    @Transactional
    public CheckinView checkin(Long appointmentId, String channel) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE);
        Appointment appointment = lockAppointment(appointmentId, null);
        requireOperableBy(auth, appointment);
        Schedule schedule = scheduleService.require(appointment.getScheduleId());
        LocalDate today = LocalDate.now(clock);
        if (!schedule.getDate().equals(today)) {
            throw BizException.badRequest("仅就诊当日可签到");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (scheduleService.ended(schedule)) {
            throw BizException.conflict("该就诊时段已结束，无法签到");
        }
        CheckinChannel checkinChannel = auth.role() == Role.NURSE
                ? CheckinChannel.COUNTER : CheckinChannel.ONLINE;
        if ("COUNTER".equalsIgnoreCase(channel) && auth.role() != Role.NURSE) {
            throw BizException.forbidden("仅分诊台可代为现场签到");
        }
        if (appointment.getStatus() == AppointmentStatus.CHECKED_IN) {
            Checkin checkin = checkinRepository.findByAppointmentId(appointmentId)
                    .orElseThrow(() -> BizException.conflict("签到记录异常"));
            return new CheckinView(appointmentId, checkin.getQueueNo(), checkin.getChannel(),
                    checkin.getCheckedAt(), toView(appointment, true, true, null));
        }
        if (appointment.getStatus() != AppointmentStatus.BOOKED) {
            throw BizException.conflict("当前预约状态不可签到");
        }
        int queueNo = (int) checkinRepository.countByScheduleId(schedule.getId()) + 1;
        Checkin checkin = new Checkin();
        checkin.setAppointmentId(appointmentId);
        checkin.setCheckedAt(now);
        checkin.setChannel(checkinChannel);
        checkin.setQueueNo(queueNo);
        checkin = checkinRepository.save(checkin);
        appointment.setStatus(AppointmentStatus.CHECKED_IN);
        appointmentRepository.save(appointment);
        auditService.log(auth.auditId(), "APPOINTMENT_CHECKIN", "APPOINTMENT", appointmentId);
        hisGateway.writeBack(appointmentId, "CHECKED_IN");
        return new CheckinView(appointmentId, checkin.getQueueNo(), checkin.getChannel(),
                checkin.getCheckedAt(), toView(appointment, true, true, null));
    }

    @Transactional
    public int markMissedBefore(LocalDate date) {
        List<Appointment> past = appointmentRepository.findPastBookedBefore(date);
        for (Appointment appointment : past) {
            appointment.setStatus(AppointmentStatus.MISSED);
            appointmentRepository.save(appointment);
            auditService.log("SYSTEM", "APPOINTMENT_MISSED", "APPOINTMENT", appointment.getId());
        }
        return past.size();
    }

    public void validateBookable(Schedule schedule) {
        LocalDate today = LocalDate.now(clock);
        if (schedule.getStatus() != ScheduleStatus.OPEN) {
            throw BizException.conflict("该号源已停诊或关闭");
        }
        if (schedule.getDate().isBefore(today)) {
            throw BizException.badRequest("该号源已过期");
        }
        if (schedule.getDate().isAfter(today.plusDays(scheduleService.window(schedule.getRegType())))) {
            throw BizException.conflict("该号源尚未开放");
        }
        if (schedule.getDate().equals(today)
                && scheduleService.ended(schedule)) {
            throw BizException.conflict("该就诊时段已结束");
        }
    }

    private void validateCancelable(Schedule schedule) {
        LocalDate today = LocalDate.now(clock);
        if (schedule.getDate().isBefore(today)) {
            throw BizException.conflict("就诊日期已过，无法退号或改约");
        }
        if (schedule.getDate().equals(today)
                && !LocalDateTime.now(clock).isBefore(scheduleService.periodStart(schedule.getDate(), schedule.getPeriod()))) {
            throw BizException.conflict("就诊时段已开始，无法退号或改约");
        }
    }

    private void checkNoShowRestriction(Long visitorId) {
        LocalDate today = LocalDate.now(clock);
        // 在最后一次爽约当日回看整个统计窗口，避免较早记录移出窗口后提前解禁。
        LocalDate latest = appointmentRepository.latestMissedDate(visitorId, today.minusDays(restrictDays), today);
        if (latest == null) return;
        long missed = appointmentRepository.countMissedBetween(visitorId, latest.minusDays(noShowWindowDays - 1L), latest);
        if (missed >= noShowThreshold) {
            throw BizException.forbidden("该就诊人" + noShowWindowDays + "天内爽约" + noShowThreshold
                    + "次，预约限制至 " + latest.plusDays(restrictDays));
        }
    }

    private void requireOperableBy(AuthContext auth, Appointment appointment) {
        if (auth.role() == Role.PATIENT) {
            Visitor visitor = visitorRepository.findById(appointment.getVisitorId())
                    .orElseThrow(() -> BizException.notFound("就诊人不存在"));
            if (!visitor.getPatientId().equals(auth.userId())) {
                throw BizException.forbidden("无权操作该预约");
            }
        }
    }

    private void rejectDuplicate(Long scheduleId, Long visitorId) {
        if (appointmentRepository.existsByScheduleIdAndVisitorIdAndStatusIn(scheduleId, visitorId,
                List.of(AppointmentStatus.BOOKED, AppointmentStatus.CHECKED_IN))) {
            throw BizException.conflict("该就诊人已预约此号源，请在我的预约中查看");
        }
    }

    // 与停诊使用相同锁顺序。先按 ID 排序锁定涉及的排班，再锁定并复核预约。
    private Appointment lockAppointment(Long id, Long target) {
        Long original = appointmentRepository.scheduleOf(id)
                .orElseThrow(() -> BizException.notFound("预约不存在"));
        if (target != null && target < original) scheduleService.lock(target);
        scheduleService.lock(original);
        if (target != null && target > original) scheduleService.lock(target);
        Appointment appointment = appointmentRepository.findLockedById(id)
                .orElseThrow(() -> BizException.notFound("预约不存在"));
        if (!original.equals(appointment.getScheduleId())) {
            throw BizException.conflict("该预约已改约，请刷新后重试");
        }
        return appointment;
    }

    public AppointmentView toView(Appointment appointment, boolean includeTriage, boolean includeFollowUp,
                                  String warning) {
        Schedule schedule = scheduleRepository.findById(appointment.getScheduleId()).orElse(null);
        Doctor doctor = schedule == null ? null : doctorRepository.findById(schedule.getDoctorId()).orElse(null);
        Department dept = doctor == null ? null : departmentRepository.findById(doctor.getDeptId()).orElse(null);
        Visitor visitor = visitorRepository.findById(appointment.getVisitorId()).orElse(null);

        boolean clinical = Auth.hasRole(Role.PATIENT, Role.DOCTOR);
        includeTriage &= clinical;
        includeFollowUp &= clinical;
        TriageSummary triageSummary = null;
        if (includeTriage && appointment.getTriageSessionId() != null) {
            TriageSession session = triageSessionRepository.findById(appointment.getTriageSessionId()).orElse(null);
            TriageResult result = triageResultRepository
                    .findBySessionId(appointment.getTriageSessionId()).orElse(null);
            if (session != null && result != null) {
                Department first = departmentRepository.findByCode(result.getDeptFirst()).orElse(null);
                List<RuleHit> hits = new ArrayList<>();
                if (result.getRuleHit() != null && !result.getRuleHit().isBlank()) {
                    for (String id : result.getRuleHit().split(",")) {
                        hits.add(new RuleHit(id, emergencyRuleEngine.ruleName(id)));
                    }
                }
                triageSummary = new TriageSummary(
                        session.getId(),
                        session.getChiefComplaint(),
                        first == null ? result.getDeptFirst() : first.getName(),
                        result.getUrgency(),
                        result.getUrgency().getLabel(),
                        result.getReason(),
                        hits
                );
            }
        }
        FollowUpSummary followUpSummary = null;
        if (includeFollowUp) {
            FollowUp followUp = followUpRepository.findFirstByAppointmentIdOrderByIdDesc(appointment.getId())
                    .orElse(null);
            if (followUp != null) {
                followUpSummary = new FollowUpSummary(followUp.getAdvice(), followUp.getNextVisitHint());
            }
        }
        return new AppointmentView(
                appointment.getId(),
                appointment.getVisitorId(),
                visitor == null ? null : visitor.getNameEnc(),
                visitor == null ? null : IdCardUtils.maskPhone(visitor.getPhoneEnc()),
                appointment.getScheduleId(),
                schedule == null ? null : schedule.getDate(),
                schedule == null ? null : schedule.getPeriod(),
                schedule == null ? null : schedule.getPeriod().getLabel(),
                dept == null ? null : dept.getId(),
                dept == null ? null : dept.getName(),
                doctor == null ? null : doctor.getId(),
                doctor == null ? null : doctor.getName(),
                doctor == null ? null : doctor.getTitle(),
                appointment.getVisitTime(),
                schedule == null ? null : schedule.getLocation(),
                appointment.getSeqNo(),
                appointment.getStatus(),
                appointment.getSource(),
                appointment.getCreatedAt(),
                triageSummary,
                followUpSummary,
                appointment.getStatus() == AppointmentStatus.CHECKED_IN
                        ? checkinRepository.findByAppointmentId(appointment.getId()).map(Checkin::getQueueNo).orElse(null) : null,
                schedule != null && appointment.getStatus() == AppointmentStatus.BOOKED
                        && LocalDateTime.now(clock).isBefore(scheduleService.periodStart(schedule.getDate(), schedule.getPeriod())),
                schedule != null && appointment.getStatus() == AppointmentStatus.BOOKED
                        && schedule.getDate().equals(LocalDate.now(clock)) && !scheduleService.ended(schedule),
                appointment.isSuspended(),
                warning
        );
    }

    public record BookCommand(Long visitorId, Long scheduleId, Long triageSessionId,
                              Boolean emergencyOverrideConfirmed, String idempotencyKey, String visitTime) {
        public BookCommand(Long visitorId, Long scheduleId, Long triageSessionId,
                           Boolean emergencyOverrideConfirmed, String idempotencyKey) {
            this(visitorId, scheduleId, triageSessionId, emergencyOverrideConfirmed, idempotencyKey, null);
        }
    }

    public record RuleHit(String id, String name) {
    }

    public record TriageSummary(Long sessionId, String chiefComplaint, String deptFirst,
                                Urgency urgency, String urgencyLabel, String reason, List<RuleHit> ruleHits) {
    }

    public record FollowUpSummary(String advice, String nextVisitHint) {
    }

    public record AppointmentView(
            Long id,
            Long visitorId,
            String visitorName,
            String visitorPhoneMasked,
            Long scheduleId,
            LocalDate date,
            Period period,
            String periodLabel,
            Long deptId,
            String deptName,
            Long doctorId,
            String doctorName,
            String doctorTitle,
            String visitTime,
            String location,
            Integer seqNo,
            AppointmentStatus status,
            AppointmentSource source,
            LocalDateTime createdAt,
            TriageSummary triage,
            FollowUpSummary followUp,
            Integer queueNo,
            boolean canChange,
            boolean canCheckin,
            boolean suspended,
            String warning
    ) {
    }

    public record CheckinView(Long appointmentId, Integer queueNo, CheckinChannel channel,
                              LocalDateTime checkedAt, AppointmentView appointment) {
    }
}
