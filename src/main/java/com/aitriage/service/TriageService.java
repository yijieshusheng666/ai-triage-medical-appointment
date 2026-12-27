package com.aitriage.service;

import com.aitriage.ai.*;
import com.aitriage.common.BizException;
import com.aitriage.common.IdCardUtils;
import com.aitriage.config.EmergencyProperties;
import com.aitriage.domain.*;
import com.aitriage.repository.*;
import com.aitriage.security.Auth;
import com.aitriage.security.AuthContext;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

@Service
public class TriageService {

    private static final String DISCLAIMER = "本建议仅供参考，请以医师诊断为准";

    private final TriageSessionRepository sessionRepository;
    private final TriageResultRepository resultRepository;
    private final VisitorRepository visitorRepository;
    private final DepartmentRepository departmentRepository;
    private final ElementExtractor elementExtractor;
    private final EmergencyRuleEngine emergencyRuleEngine;
    private final TriageAdvisor triageAdvisor;
    private final EmergencyProperties emergencyProperties;
    private final ModelInvocationLogger modelInvocationLogger;
    private final PromptRepository promptRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final int maxRounds;
    private final boolean modelAvailable;

    public TriageService(TriageSessionRepository sessionRepository,
                         TriageResultRepository resultRepository,
                         VisitorRepository visitorRepository,
                         DepartmentRepository departmentRepository,
                         ElementExtractor elementExtractor,
                         EmergencyRuleEngine emergencyRuleEngine,
                         TriageAdvisor triageAdvisor,
                         EmergencyProperties emergencyProperties,
                         ModelInvocationLogger modelInvocationLogger,
                         PromptRepository promptRepository,
                         AuditService auditService,
                         ObjectMapper objectMapper,
                         Clock clock,
                         @Value("${triage.max-rounds:5}") int maxRounds,
                         @Value("${ai.model.mode:local}") String modelMode) {
        this.sessionRepository = sessionRepository;
        this.resultRepository = resultRepository;
        this.visitorRepository = visitorRepository;
        this.departmentRepository = departmentRepository;
        this.elementExtractor = elementExtractor;
        this.emergencyRuleEngine = emergencyRuleEngine;
        this.triageAdvisor = triageAdvisor;
        this.emergencyProperties = emergencyProperties;
        this.modelInvocationLogger = modelInvocationLogger;
        this.promptRepository = promptRepository;
        this.auditService = auditService;
        this.objectMapper = objectMapper;
        this.clock = clock;
        this.maxRounds = maxRounds;
        this.modelAvailable = !"off".equalsIgnoreCase(modelMode);
    }

    @Transactional
    public TriageTurnResponse create(CreateRequest request) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE);
        if (request.chiefComplaint() == null || request.chiefComplaint().isBlank()) {
            throw BizException.badRequest("请描述您的主要不适");
        }
        if (request.chiefComplaint().length() > 1000) throw BizException.badRequest("主诉最多 1000 字");
        if (request.visitorId() == null) {
            throw BizException.badRequest("请选择就诊人");
        }
        Visitor visitor = visitorRepository.findById(request.visitorId())
                .orElseThrow(() -> BizException.notFound("就诊人不存在"));
        if (auth.role() == Role.PATIENT && !visitor.getPatientId().equals(auth.userId())) {
            throw BizException.forbidden("无权使用该就诊人");
        }

        long start = System.currentTimeMillis();
        TriageElements elements = baseElements(visitor);
        elementExtractor.extract(request.chiefComplaint(), null, elements);
        logModel("triage.extract", request.chiefComplaint(), elements, start, !modelAvailable);

        TriageSession session = new TriageSession();
        session.setVisitorId(visitor.getId());
        session.setChiefComplaint(request.chiefComplaint().trim());
        session.setRounds(0);
        session.setStatus(SessionStatus.TRIAGING);
        session.setAnswers("[]");
        saveElements(session, elements);
        session = sessionRepository.save(session);
        auditService.log(auth.auditId(), "TRIAGE_CREATE", "TRIAGE_SESSION", session.getId());

        String notice = modelAvailable ? null
                : "智能分析未完成，智能追问不可用；已按规则给出科室与急诊判断，请参考常见症状指引。";
        if (!modelAvailable) {
            TriageResultView view = advise(session, elements, notice);
            return new TriageTurnResponse(session.getId(), view.status(), List.of(), view, notice);
        }
        if (isEmergency(session, elements)) {
            TriageResultView view = advise(session, elements, null);
            return new TriageTurnResponse(session.getId(), view.status(), List.of(), view, null);
        }
        List<Question> questions = elementExtractor.nextQuestions(elements);
        if (questions.isEmpty()) {
            TriageResultView view = advise(session, elements, null);
            return new TriageTurnResponse(session.getId(), view.status(), List.of(), view, null);
        }
        session.setStatus(SessionStatus.CLARIFYING);
        sessionRepository.save(session);
        return new TriageTurnResponse(session.getId(), session.getStatus(), questions, null, null);
    }

    @Transactional
    public TriageTurnResponse answer(Long sessionId, AnswerRequest request) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE);
        sessionRepository.findLockedById(sessionId).orElseThrow(() -> BizException.notFound("导诊会话不存在"));
        TriageSession session = requireSession(sessionId, auth);
        if (request.answer() == null || request.answer().isBlank()) {
            throw BizException.badRequest("回答不能为空");
        }
        if (request.answer().length() > 500 || (request.field() != null && request.field().length() > 32)) {
            throw BizException.badRequest("回答最多 500 字，请检查输入");
        }
        TriageResult existing = resultRepository.findBySessionId(sessionId).orElse(null);
        if (existing != null) {
            return new TriageTurnResponse(sessionId, session.getStatus(), List.of(),
                    toView(session, existing, null), null);
        }
        Visitor visitor = visitorRepository.findById(session.getVisitorId())
                .orElseThrow(() -> BizException.notFound("就诊人不存在"));
        TriageElements elements = fromSession(session, visitor);

        long start = System.currentTimeMillis();
        elementExtractor.extract(request.answer(), request.field(), elements);
        logModel("triage.extract", request.answer(), elements, start, !modelAvailable);

        session.setRounds(session.getRounds() + 1);
        appendAnswer(session, request.field(), request.answer());
        saveElements(session, elements);

        if (!modelAvailable) {
            String notice = "智能分析未完成，智能追问不可用；已按规则给出科室与急诊判断，请参考常见症状指引。";
            sessionRepository.save(session);
            TriageResultView view = advise(session, elements, notice);
            return new TriageTurnResponse(sessionId, view.status(), List.of(), view, notice);
        }
        if (isEmergency(session, elements) || session.getRounds() >= maxRounds) {
            sessionRepository.save(session);
            TriageResultView view = advise(session, elements, null);
            return new TriageTurnResponse(sessionId, view.status(), List.of(), view, null);
        }
        List<Question> questions = elementExtractor.nextQuestions(elements);
        if (questions.isEmpty()) {
            sessionRepository.save(session);
            TriageResultView view = advise(session, elements, null);
            return new TriageTurnResponse(sessionId, view.status(), List.of(), view, null);
        }
        session.setStatus(SessionStatus.CLARIFYING);
        sessionRepository.save(session);
        return new TriageTurnResponse(sessionId, session.getStatus(), questions, null, null);
    }

    public TriageResultView result(Long sessionId) {
        AuthContext auth = Auth.require(Role.PATIENT, Role.NURSE);
        TriageSession session = requireSession(sessionId, auth);
        TriageResult result = resultRepository.findBySessionId(sessionId)
                .orElseThrow(() -> BizException.conflict("问诊尚未完成"));
        return toView(session, result, null);
    }

    public TriageSession requireSession(Long sessionId, AuthContext auth) {
        TriageSession session = sessionRepository.findById(sessionId)
                .orElseThrow(() -> BizException.notFound("导诊会话不存在"));
        if (auth.role() == Role.NURSE) {
            return session;
        }
        Visitor visitor = visitorRepository.findById(session.getVisitorId())
                .orElseThrow(() -> BizException.notFound("就诊人不存在"));
        if (!visitor.getPatientId().equals(auth.userId())) {
            throw BizException.forbidden("无权访问该导诊会话");
        }
        return session;
    }

    private TriageResultView advise(TriageSession session, TriageElements elements, String notice) {
        String narrative = narrative(session, elements);
        long start = System.currentTimeMillis();
        TriageAdvisor.Decision decision = triageAdvisor.decide(narrative, elements, modelAvailable);
        logModel("triage.recommend", narrative, decision, start, !modelAvailable);

        TriageResult result = resultRepository.findBySessionId(session.getId()).orElseGet(TriageResult::new);
        result.setSessionId(session.getId());
        result.setDeptFirst(decision.first().code());
        result.setDeptAlt(String.join(",", decision.alternatives().stream()
                .map(DepartmentRecommender.DeptRef::code).toList()));
        result.setUrgency(decision.urgency());
        result.setReason(decision.reason());
        result.setRuleHit(String.join(",", decision.ruleHits()));
        result = resultRepository.save(result);

        session.setStatus(decision.urgency() == Urgency.EMERGENCY
                ? SessionStatus.EMERGENCY : SessionStatus.ADVISED);
        sessionRepository.save(session);
        auditService.log("SYSTEM", "TRIAGE_RESULT", "TRIAGE_SESSION", session.getId());
        return toView(session, result, notice);
    }

    private TriageResultView toView(TriageSession session, TriageResult result, String notice) {
        Department first = departmentRepository.findByCode(result.getDeptFirst()).orElse(null);
        List<DeptView> alternatives = new ArrayList<>();
        if (result.getDeptAlt() != null && !result.getDeptAlt().isBlank()) {
            for (String code : result.getDeptAlt().split(",")) {
                departmentRepository.findByCode(code).ifPresent(dept ->
                        alternatives.add(new DeptView(dept.getId(), dept.getCode(), dept.getName())));
            }
        }
        List<RuleHitView> ruleHits = new ArrayList<>();
        if (result.getRuleHit() != null && !result.getRuleHit().isBlank()) {
            for (String id : result.getRuleHit().split(",")) {
                ruleHits.add(new RuleHitView(id, emergencyRuleEngine.ruleName(id)));
            }
        }
        DeptView firstView = first == null
                ? new DeptView(null, result.getDeptFirst(), result.getDeptFirst())
                : new DeptView(first.getId(), first.getCode(), first.getName());
        boolean emergency = result.getUrgency() == Urgency.EMERGENCY;
        List<String> symptomCodes = parseSymptoms(session.getSymptoms());
        List<String> symptomNames = symptomCodes.stream()
                .map(elementExtractor::symptomName)
                .toList();
        EmergencyGuide guide = emergency
                ? new EmergencyGuide(emergencyProperties.getCallNumber(),
                emergencyProperties.getHospitalAddress(),
                emergencyProperties.getRoute(),
                emergencyProperties.getPrecautions())
                : null;
        return new TriageResultView(
                session.getId(),
                session.getStatus(),
                firstView,
                alternatives,
                result.getUrgency(),
                result.getUrgency().getLabel(),
                result.getUrgency().getAdvice(),
                result.getReason(),
                ruleHits,
                symptomCodes,
                symptomNames,
                DISCLAIMER,
                guide,
                !emergency,
                notice
        );
    }

    private boolean isEmergency(TriageSession session, TriageElements elements) {
        return emergencyRuleEngine.evaluate(narrative(session, elements), elements, false)
                .finalUrgency() == Urgency.EMERGENCY;
    }

    private TriageElements baseElements(Visitor visitor) {
        TriageElements elements = new TriageElements();
        elements.setGender(IdCardUtils.gender(visitor.getIdCardEnc()));
        elements.setAge(IdCardUtils.age(visitor.getIdCardEnc(), LocalDate.now(clock)));
        return elements;
    }

    private TriageElements fromSession(TriageSession session, Visitor visitor) {
        TriageElements elements = baseElements(visitor);
        elements.getSymptoms().addAll(parseSymptoms(session.getSymptoms()));
        elements.setLocation(session.getLocation());
        elements.setDuration(session.getDuration());
        elements.setDurationMinutes(elementExtractor.parseDurationMinutes(session.getDuration()));
        elements.setNature(session.getNature());
        elements.setTrigger(session.getTriggerFactor());
        elements.setAccompanying(session.getAccompanyingSymptoms());
        elements.setHistory(session.getHistory());
        return elements;
    }

    private void saveElements(TriageSession session, TriageElements elements) {
        try {
            session.setSymptoms(objectMapper.writeValueAsString(elements.symptomList()));
        } catch (Exception ex) {
            throw new IllegalStateException("导诊要素序列化失败", ex);
        }
        session.setLocation(elements.getLocation());
        session.setDuration(elements.getDuration());
        session.setNature(elements.getNature());
        session.setTriggerFactor(elements.getTrigger());
        session.setAccompanyingSymptoms(elements.getAccompanying());
        session.setHistory(elements.getHistory());
    }

    private List<String> parseSymptoms(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<String>>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    private void appendAnswer(TriageSession session, String field, String answer) {
        try {
            List<AnswerRecord> answers = session.getAnswers() == null || session.getAnswers().isBlank()
                    ? new ArrayList<>()
                    : objectMapper.readValue(session.getAnswers(), new TypeReference<List<AnswerRecord>>() {
            });
            answers.add(new AnswerRecord(session.getRounds(), field, answer));
            session.setAnswers(objectMapper.writeValueAsString(answers));
        } catch (Exception ex) {
            throw new IllegalStateException("导诊回答序列化失败", ex);
        }
    }

    private List<AnswerRecord> answers(TriageSession session) {
        if (session.getAnswers() == null || session.getAnswers().isBlank()) {
            return List.of();
        }
        try {
            return objectMapper.readValue(session.getAnswers(), new TypeReference<List<AnswerRecord>>() {
            });
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String narrative(TriageSession session, TriageElements elements) {
        StringBuilder narrative = new StringBuilder(session.getChiefComplaint() == null ? "" : session.getChiefComplaint());
        for (AnswerRecord answer : answers(session)) {
            narrative.append(" ").append(answer.answer());
        }
        append(narrative, elements.getLocation());
        append(narrative, elements.getDuration());
        append(narrative, elements.getNature());
        append(narrative, elements.getTrigger());
        append(narrative, elements.getAccompanying());
        append(narrative, elements.getHistory());
        return narrative.toString();
    }

    private void append(StringBuilder builder, String value) {
        if (value != null && !value.isBlank() && !"无".equals(value)) {
            builder.append(" ").append(value);
        }
    }

    private void logModel(String stage, String input, Object output, long start, boolean degraded) {
        try {
            String outputJson = objectMapper.writeValueAsString(output);
            modelInvocationLogger.record(stage, input, outputJson,
                    System.currentTimeMillis() - start, degraded,
                    promptRepository.version(stage.equals("triage.extract")
                            ? "triage-extract.md" : "triage-recommend.md"));
        } catch (Exception ignored) {
            modelInvocationLogger.record(stage, input, null,
                    System.currentTimeMillis() - start, degraded, "unknown");
        }
    }

    public record CreateRequest(Long visitorId, String chiefComplaint) {
    }

    public record AnswerRequest(String field, String answer) {
    }

    public record AnswerRecord(int round, String field, String answer) {
    }

    public record DeptView(Long id, String code, String name) {
    }

    public record RuleHitView(String id, String name) {
    }

    public record EmergencyGuide(int callNumber, String address, String route, List<String> precautions) {
    }

    public record TriageResultView(
            Long sessionId,
            SessionStatus status,
            DeptView deptFirst,
            List<DeptView> deptAlt,
            Urgency urgency,
            String urgencyLabel,
            String urgencyAdvice,
            String reason,
            List<RuleHitView> ruleHits,
            List<String> symptoms,
            List<String> symptomNames,
            String disclaimer,
            EmergencyGuide emergency,
            boolean bookingEntryVisible,
            String notice
    ) {
    }

    public record TriageTurnResponse(
            Long sessionId,
            SessionStatus status,
            List<Question> questions,
            TriageResultView result,
            String notice
    ) {
    }
}
