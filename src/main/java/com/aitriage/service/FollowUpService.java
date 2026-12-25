package com.aitriage.service;

import com.aitriage.common.BizException;
import com.aitriage.domain.*;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.repository.DoctorRepository;
import com.aitriage.repository.FollowUpRepository;
import com.aitriage.repository.ScheduleRepository;
import com.aitriage.repository.VisitorRepository;
import com.aitriage.security.Auth;
import com.aitriage.security.AuthContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class FollowUpService {

    private final FollowUpRepository followUpRepository;
    private final AppointmentRepository appointmentRepository;
    private final ScheduleRepository scheduleRepository;
    private final DoctorRepository doctorRepository;
    private final VisitorRepository visitorRepository;
    private final AppointmentService appointmentService;
    private final AuditService auditService;

    public FollowUpService(FollowUpRepository followUpRepository,
                           AppointmentRepository appointmentRepository,
                           ScheduleRepository scheduleRepository,
                           DoctorRepository doctorRepository,
                           VisitorRepository visitorRepository,
                           AppointmentService appointmentService,
                           AuditService auditService) {
        this.followUpRepository = followUpRepository;
        this.appointmentRepository = appointmentRepository;
        this.scheduleRepository = scheduleRepository;
        this.doctorRepository = doctorRepository;
        this.visitorRepository = visitorRepository;
        this.appointmentService = appointmentService;
        this.auditService = auditService;
    }

    @Transactional
    public FollowUpResponse submit(FollowUpRequest request) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.DOCTOR, Role.NURSE);
        if (request.appointmentId() == null) {
            throw BizException.badRequest("请提供原就诊预约");
        }
        Appointment appointment = appointmentRepository.findById(request.appointmentId())
                .orElseThrow(() -> BizException.notFound("预约不存在"));
        if (auth.role() == Role.DOCTOR) {
            return doctorAdvice(auth, appointment, request);
        }
        if (request.scheduleId() == null) {
            throw BizException.badRequest("复诊预约请选择号源");
        }
        return bookFollowUp(auth, appointment, request);
    }

    private FollowUpResponse doctorAdvice(AuthContext auth, Appointment appointment, FollowUpRequest request) {
        Schedule schedule = scheduleRepository.findById(appointment.getScheduleId())
                .orElseThrow(() -> BizException.notFound("号源不存在"));
        if (!schedule.getDoctorId().equals(auth.userId())) {
            throw BizException.forbidden("只能为本人接诊的患者填写复诊建议");
        }
        if (appointment.getStatus() != AppointmentStatus.CHECKED_IN) {
            throw BizException.conflict("就诊完成后才能填写复诊建议");
        }
        if (request.advice() == null || request.advice().isBlank()) {
            throw BizException.badRequest("请填写复诊建议");
        }
        FollowUp followUp = new FollowUp();
        followUp.setAppointmentId(appointment.getId());
        followUp.setDoctorId(auth.userId());
        followUp.setAdvice(request.advice().trim());
        followUp.setNextVisitHint(request.nextVisitHint());
        followUp = followUpRepository.save(followUp);
        auditService.log(auth.auditId(), "FOLLOW_UP_ADVICE", "APPOINTMENT", appointment.getId());
        return new FollowUpResponse(toView(followUp), null);
    }

    private FollowUpResponse bookFollowUp(AuthContext auth, Appointment appointment, FollowUpRequest request) {
        if (appointment.getStatus() != AppointmentStatus.CHECKED_IN) {
            throw BizException.conflict("仅已完成就诊的预约可发起复诊");
        }
        if (auth.role() == Role.PATIENT) {
            Visitor visitor = visitorRepository.findById(appointment.getVisitorId())
                    .orElseThrow(() -> BizException.notFound("就诊人不存在"));
            if (!visitor.getPatientId().equals(auth.userId())) {
                throw BizException.forbidden("无权为该就诊人预约复诊");
            }
        }
        FollowUp advice = followUpRepository.findFirstByAppointmentIdOrderByIdDesc(appointment.getId())
                .orElseThrow(() -> BizException.conflict("医师尚未给出复诊建议"));
        Schedule oldSchedule = scheduleRepository.findById(appointment.getScheduleId())
                .orElseThrow(() -> BizException.notFound("原号源不存在"));
        Doctor oldDoctor = doctorRepository.findById(oldSchedule.getDoctorId())
                .orElseThrow(() -> BizException.notFound("原医师不存在"));
        Schedule target = scheduleRepository.findById(request.scheduleId())
                .orElseThrow(() -> BizException.notFound("复诊号源不存在"));
        Doctor targetDoctor = doctorRepository.findById(target.getDoctorId())
                .orElseThrow(() -> BizException.notFound("复诊医师不存在"));
        if (!targetDoctor.getDeptId().equals(oldDoctor.getDeptId())) {
            throw BizException.badRequest("复诊预约需选择原科室号源");
        }
        String idempotencyKey = request.idempotencyKey() == null || request.idempotencyKey().isBlank()
                ? "FOLLOWUP:" + appointment.getId() + ":" + request.scheduleId()
                : request.idempotencyKey();
        AppointmentService.AppointmentView booked = appointmentService.book(new AppointmentService.BookCommand(
                appointment.getVisitorId(),
                request.scheduleId(),
                null,
                null,
                idempotencyKey
        ));
        Appointment newAppointment = appointmentRepository.findById(booked.id())
                .orElseThrow(() -> BizException.notFound("复诊预约不存在"));
        newAppointment.setSource(AppointmentSource.FOLLOW_UP);
        newAppointment = appointmentRepository.save(newAppointment);
        auditService.log(auth.auditId(), "FOLLOW_UP_BOOK", "APPOINTMENT", newAppointment.getId());
        return new FollowUpResponse(toView(advice),
                appointmentService.toView(newAppointment, true, true, null));
    }

    private FollowUpView toView(FollowUp followUp) {
        String doctorName = doctorRepository.findById(followUp.getDoctorId())
                .map(Doctor::getName).orElse(null);
        return new FollowUpView(followUp.getId(), followUp.getAppointmentId(), followUp.getDoctorId(),
                doctorName, followUp.getAdvice(), followUp.getNextVisitHint());
    }

    public record FollowUpRequest(Long appointmentId, String advice, String nextVisitHint,
                                  Long scheduleId, String idempotencyKey) {
    }

    public record FollowUpView(Long id, Long appointmentId, Long doctorId, String doctorName,
                               String advice, String nextVisitHint) {
    }

    public record FollowUpResponse(FollowUpView advice, AppointmentService.AppointmentView appointment) {
    }
}
