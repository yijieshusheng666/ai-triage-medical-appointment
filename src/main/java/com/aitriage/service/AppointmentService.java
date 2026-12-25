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
import org.springframework.dao.DataIntegrityViolationException;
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

        if (command.idempotencyKey() != null && !command.idempotencyKey().isBlank()) {
            Appointment existing = appointmentRepository.findByIdempotencyKey(command.idempotencyKey().trim())
                    .orElse(null);
            if (existing != null) {
                if (!existing.getVisitorId().equals(command.visitorId())) {
                    throw BizException.conflict("幂等键已被其他就诊人使用");
                }
                return toView(existing, true, true, "该请求已处理，返回原预约");
            }
        }

        Schedule schedule = scheduleService.require(command.scheduleId());
        validateBookable(schedule);
        checkNoShowRestriction(visitor.getId());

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
        int reserved = scheduleRepository.reserveSlot(schedule.getId());
        if (reserved == 0) {
            throw BizException.conflict("该号源已约满，请选择其他号源");
        }
        Schedule fresh = scheduleRepository.findById(schedule.getId())
                .orElseThrow(() -> BizException.notFound("号源不存在"));

        Appointment appointment = new Appointment();
        appointment.setVisitorId(visitor.getId());
        appointment.setScheduleId(schedule.getId());
        appointment.setSeqNo(fresh.getBooked());
        appointment.setStatus(AppointmentStatus.BOOKED);
        appointment.setSource(source);
        appointment.setCreatedAt(LocalDateTime.now(clock));
        appointment.setTriageSessionId(command.triageSessionId());
        appointment.setIdempotencyKey(command.idempotencyKey() == null || command.idempotencyKey().isBlank()
                ? null : command.idempotencyKey().trim());
        try {
            appointment = appointmentRepository.saveAndFlush(appointment);
        } catch (DataIntegrityViolationException ex) {
            if (appointment.getIdempotencyKey() != null) {
                Appointment existing = appointmentRepository
                        .findByIdempotencyKey(appointment.getIdempotencyKey()).orElse(null);
                if (existing != null) {
                    return toView(existing, true, true, "该请求已处理，返回原预约");
                }
            }
            throw BizException.conflict("预约提交冲突，请刷新后重试");
        }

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
            includeFollowUp = auth.role() == Role.NURSE;
        }

        Map<Long, Schedule> schedules = scheduleRepository.findAll().stream()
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
        Appointment appointment = requireAppointment(appointmentId);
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
        Appointment appointment = requireAppointment(appointmentId);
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
        if (!hisGateway.verifySlot(newSchedule.getId())) {
            throw BizException.conflict("新号源已约满，请选择其他号源");
        }
        int reserved = scheduleRepository.reserveSlot(newSchedule.getId());
        if (reserved == 0) {
            throw BizException.conflict("新号源已约满，请选择其他号源");
        }
        Schedule fresh = scheduleRepository.findById(newSchedule.getId())
                .orElseThrow(() -> BizException.notFound("号源不存在"));
        appointment.setScheduleId(newSchedule.getId());
        appointment.setSeqNo(fresh.getBooked());
        appointment = appointmentRepository.saveAndFlush(appointment);
        scheduleRepository.releaseSlot(oldSchedule.getId());
        auditService.log(auth.auditId(), "APPOINTMENT_RESCHEDULE", "APPOINTMENT", appointmentId);
        hisGateway.writeBack(appointmentId, "RESCHEDULED");
        return toView(appointment, true, true, null);
    }

    @Transactional
    public CheckinView checkin(Long appointmentId, String channel) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE);
        Appointment appointment = requireAppointment(appointmentId);
        requireOperableBy(auth, appointment);
        Schedule schedule = scheduleService.require(appointment.getScheduleId());
        LocalDate today = LocalDate.now(clock);
        if (!schedule.getDate().equals(today)) {
            throw BizException.badRequest("仅就诊当日可签到");
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (now.isAfter(scheduleService.periodEnd(schedule.getDate(), schedule.getPeriod()))) {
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
                && LocalDateTime.now(clock).isAfter(scheduleService.periodEnd(schedule.getDate(), schedule.getPeriod()))) {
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
        LocalDate from = today.minusDays(noShowWindowDays);
        long missed = appointmentRepository.countMissedBetween(visitorId, from, today);
        if (missed >= noShowThreshold) {
            LocalDate latest = appointmentRepository.latestMissedDate(visitorId, from, today);
            if (latest != null) {
                LocalDate until = latest.plusDays(restrictDays);
                if (!today.isAfter(until)) {
                    throw BizException.forbidden("该就诊人三十天内爽约三次，预约限制至 " + until);
                }
            }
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

    private Appointment requireAppointment(Long id) {
        return appointmentRepository.findById(id)
                .orElseThrow(() -> BizException.notFound("预约不存在"));
    }

    public AppointmentView toView(Appointment appointment, boolean includeTriage, boolean includeFollowUp,
                                  String warning) {
        Schedule schedule = scheduleRepository.findById(appointment.getScheduleId()).orElse(null);
        Doctor doctor = schedule == null ? null : doctorRepository.findById(schedule.getDoctorId()).orElse(null);
        Department dept = doctor == null ? null : departmentRepository.findById(doctor.getDeptId()).orElse(null);
        Visitor visitor = visitorRepository.findById(appointment.getVisitorId()).orElse(null);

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
                schedule == null ? null : schedule.getLocation(),
                appointment.getSeqNo(),
                appointment.getStatus(),
                appointment.getSource(),
                appointment.getCreatedAt(),
                triageSummary,
                followUpSummary,
                warning
        );
    }

    public record BookCommand(Long visitorId, Long scheduleId, Long triageSessionId,
                              Boolean emergencyOverrideConfirmed, String idempotencyKey) {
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
            String location,
            Integer seqNo,
            AppointmentStatus status,
            AppointmentSource source,
            LocalDateTime createdAt,
            TriageSummary triage,
            FollowUpSummary followUp,
            String warning
    ) {
    }

    public record CheckinView(Long appointmentId, Integer queueNo, CheckinChannel channel,
                              LocalDateTime checkedAt, AppointmentView appointment) {
    }
}
