package com.aitriage.service;

import com.aitriage.common.BizException;
import com.aitriage.common.IdCardUtils;
import com.aitriage.domain.Role;
import com.aitriage.domain.Visitor;
import com.aitriage.integration.RealNameVerifier;
import com.aitriage.repository.AppointmentRepository;
import com.aitriage.repository.VisitorRepository;
import com.aitriage.security.Auth;
import com.aitriage.security.AuthContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class VisitorService {

    private final VisitorRepository visitorRepository;
    private final AppointmentRepository appointmentRepository;
    private final RealNameVerifier realNameVerifier;
    private final AuditService auditService;

    public VisitorService(VisitorRepository visitorRepository,
                          AppointmentRepository appointmentRepository,
                          RealNameVerifier realNameVerifier,
                          AuditService auditService) {
        this.visitorRepository = visitorRepository;
        this.appointmentRepository = appointmentRepository;
        this.realNameVerifier = realNameVerifier;
        this.auditService = auditService;
    }

    public List<VisitorView> listOwn() {
        AuthContext auth = Auth.requirePatient();
        return visitorRepository.findByPatientIdOrderByIdAsc(auth.userId()).stream()
                .map(this::toView)
                .toList();
    }

    @Transactional
    public VisitorView bind(BindRequest request) {
        AuthContext auth = Auth.requirePatient();
        if (visitorRepository.countByPatientId(auth.userId()) >= 5) {
            throw BizException.badRequest("一个账号最多绑定五名就诊人");
        }
        if (!realNameVerifier.verify(request.name(), request.idCard(), request.phone())) {
            throw BizException.badRequest("实名信息校验未通过，请至线下窗口办理");
        }
        List<Visitor> all = visitorRepository.findAll();
        String normalizedIdCard = request.idCard().trim().toUpperCase();
        for (Visitor visitor : all) {
            if (visitor.getIdCardEnc().equalsIgnoreCase(normalizedIdCard)) {
                if (visitor.getPatientId().equals(auth.userId())) {
                    throw BizException.conflict("该就诊人已绑定");
                }
                throw BizException.conflict("该就诊人已被其他账号绑定");
            }
        }
        Visitor visitor = new Visitor();
        visitor.setPatientId(auth.userId());
        visitor.setNameEnc(request.name().trim());
        visitor.setIdCardEnc(request.idCard().trim().toUpperCase());
        visitor.setPhoneEnc(request.phone().trim());
        visitor.setRelation(request.relation() == null || request.relation().isBlank()
                ? "OTHER" : request.relation().trim().toUpperCase());
        visitor = visitorRepository.save(visitor);
        auditService.log(auth.auditId(), "VISITOR_BIND", "VISITOR", visitor.getId());
        return toView(visitor);
    }

    public Visitor requireOwned(Long visitorId, Long patientId) {
        Visitor visitor = visitorRepository.findById(visitorId)
                .orElseThrow(() -> BizException.notFound("就诊人不存在"));
        if (!visitor.getPatientId().equals(patientId)) {
            throw BizException.forbidden("无权访问该就诊人");
        }
        return visitor;
    }

    public Visitor requireAccessible(Long visitorId, AuthContext auth) {
        Visitor visitor = visitorRepository.findById(visitorId)
                .orElseThrow(() -> BizException.notFound("就诊人不存在"));
        if (auth.role() == Role.PATIENT) {
            if (!visitor.getPatientId().equals(auth.userId())) {
                auditService.log(auth.auditId(), "REPORT_ACCESS_DENIED", "VISITOR", visitorId);
                throw BizException.forbidden("无权访问该就诊人的报告");
            }
            return visitor;
        }
        if (auth.role() == Role.DOCTOR) {
            if (!appointmentRepository.existsDoctorVisitor(auth.userId(), visitorId)) {
                auditService.log(auth.auditId(), "REPORT_ACCESS_DENIED", "VISITOR", visitorId);
                throw BizException.forbidden("无权访问非本人接诊患者的报告");
            }
            return visitor;
        }
        auditService.log(auth.auditId(), "REPORT_ACCESS_DENIED", "VISITOR", visitorId);
        throw BizException.forbidden("当前角色无权访问报告");
    }

    public VisitorView toView(Visitor visitor) {
        return new VisitorView(
                visitor.getId(),
                visitor.getNameEnc(),
                IdCardUtils.maskIdCard(visitor.getIdCardEnc()),
                visitor.getRelation(),
                IdCardUtils.maskPhone(visitor.getPhoneEnc()),
                true
        );
    }

    public record BindRequest(String name, String idCard, String phone, String relation) {
    }

    public record VisitorView(Long id, String name, String idCardMasked, String relation,
                              String phoneMasked, boolean verified) {
    }
}
