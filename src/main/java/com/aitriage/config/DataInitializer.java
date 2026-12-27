package com.aitriage.config;

import com.aitriage.ai.ReportItem;
import com.aitriage.domain.*;
import com.aitriage.repository.*;
import com.aitriage.service.ReportReadingService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component
@Order(1)
public class DataInitializer implements ApplicationRunner {

    private final PatientRepository patientRepository;
    private final VisitorRepository visitorRepository;
    private final DepartmentRepository departmentRepository;
    private final DoctorRepository doctorRepository;
    private final ScheduleRepository scheduleRepository;
    private final AppointmentRepository appointmentRepository;
    private final CheckinRepository checkinRepository;
    private final FollowUpRepository followUpRepository;
    private final ReportRepository reportRepository;
    private final ReportReadingService readingService;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public DataInitializer(PatientRepository patientRepository,
                           VisitorRepository visitorRepository,
                           DepartmentRepository departmentRepository,
                           DoctorRepository doctorRepository,
                           ScheduleRepository scheduleRepository,
                           AppointmentRepository appointmentRepository,
                           CheckinRepository checkinRepository,
                           FollowUpRepository followUpRepository,
                           ReportRepository reportRepository,
                           ReportReadingService readingService,
                           ObjectMapper objectMapper,
                           Clock clock) {
        this.patientRepository = patientRepository;
        this.visitorRepository = visitorRepository;
        this.departmentRepository = departmentRepository;
        this.doctorRepository = doctorRepository;
        this.scheduleRepository = scheduleRepository;
        this.appointmentRepository = appointmentRepository;
        this.checkinRepository = checkinRepository;
        this.followUpRepository = followUpRepository;
        this.reportRepository = reportRepository;
        this.readingService = readingService;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) throws Exception {
        if (patientRepository.count() > 0) {
            replenishSchedules();
            return;
        }
        LocalDate today = LocalDate.now(clock);
        Map<String, Department> departments = seedDepartments();
        Map<String, Doctor> doctors = seedDoctors(departments);
        Map<String, Patient> patients = seedPatients();
        Map<String, Visitor> visitors = seedVisitors(patients);
        seedSchedules(today, doctors.values(), departments.values(), true);
        seedAppointments(today, doctors);
        seedReports(visitors, doctors);
    }

    private Map<String, Department> seedDepartments() {
        List<DeptSeed> seeds = List.of(
                new DeptSeed("INTERNAL", "内科", null),
                new DeptSeed("GENMED", "普通内科", "INTERNAL"),
                new DeptSeed("CARD", "心血管内科", "INTERNAL"),
                new DeptSeed("RESP", "呼吸内科", "INTERNAL"),
                new DeptSeed("GASTRO", "消化内科", "INTERNAL"),
                new DeptSeed("NEURO", "神经内科", "INTERNAL"),
                new DeptSeed("ENDO", "内分泌科", "INTERNAL"),
                new DeptSeed("RHEUM", "风湿免疫科", "INTERNAL"),
                new DeptSeed("PSYCH", "精神心理科", "INTERNAL"),
                new DeptSeed("SURGERY", "外科", null),
                new DeptSeed("GS", "普通外科", "SURGERY"),
                new DeptSeed("ORTHO", "骨科", "SURGERY"),
                new DeptSeed("URO", "泌尿外科", "SURGERY"),
                new DeptSeed("OBGYN", "妇产科", null),
                new DeptSeed("GYN", "妇科", "OBGYN"),
                new DeptSeed("OBST", "产科", "OBGYN"),
                new DeptSeed("PED", "儿科", null),
                new DeptSeed("OPHTH", "眼科", null),
                new DeptSeed("ENT", "耳鼻咽喉科", null),
                new DeptSeed("DERM", "皮肤科", null),
                new DeptSeed("EMERG", "急诊科", null),
                new DeptSeed("FEVER", "发热门诊", null)
        );
        Map<String, Department> result = new LinkedHashMap<>();
        for (DeptSeed seed : seeds) {
            Department dept = new Department();
            dept.setCode(seed.code());
            dept.setName(seed.name());
            dept.setParentId(seed.parentCode() == null ? null : result.get(seed.parentCode()).getId());
            dept.setHisCode("HIS-" + seed.code());
            result.put(seed.code(), departmentRepository.save(dept));
        }
        return result;
    }

    private Map<String, Doctor> seedDoctors(Map<String, Department> departments) {
        List<DoctorSeed> seeds = List.of(
                new DoctorSeed("张明", "CARD", "主任医师", "冠心病、高血压、心力衰竭"),
                new DoctorSeed("李华", "CARD", "副主任医师", "心律失常、心肌病"),
                new DoctorSeed("王芳", "RESP", "主任医师", "慢阻肺、哮喘、肺部感染"),
                new DoctorSeed("刘强", "RESP", "主治医师", "咳嗽、肺结节"),
                new DoctorSeed("陈静", "GASTRO", "主任医师", "胃食管反流、消化性溃疡"),
                new DoctorSeed("赵磊", "GASTRO", "副主任医师", "肝胆疾病、胰腺炎"),
                new DoctorSeed("孙伟", "NEURO", "主任医师", "脑血管病、头痛"),
                new DoctorSeed("周敏", "NEURO", "副主任医师", "眩晕、癫痫"),
                new DoctorSeed("吴涛", "ENDO", "主任医师", "糖尿病、甲状腺疾病"),
                new DoctorSeed("郑霞", "RHEUM", "副主任医师", "类风湿关节炎、痛风"),
                new DoctorSeed("冯磊", "PSYCH", "主治医师", "焦虑、抑郁、睡眠障碍"),
                new DoctorSeed("何军", "GS", "主任医师", "胃肠外科、疝"),
                new DoctorSeed("许峰", "GS", "副主任医师", "肝胆外科、外伤"),
                new DoctorSeed("马超", "ORTHO", "主任医师", "脊柱、关节疾病"),
                new DoctorSeed("朱琳", "ORTHO", "主治医师", "运动损伤、骨折"),
                new DoctorSeed("胡斌", "URO", "副主任医师", "泌尿系结石、前列腺疾病"),
                new DoctorSeed("高媛", "GYN", "主任医师", "妇科肿瘤、月经病"),
                new DoctorSeed("林静", "GYN", "主治医师", "妇科炎症、宫颈疾病"),
                new DoctorSeed("罗梅", "OBST", "副主任医师", "产前检查、高危妊娠"),
                new DoctorSeed("梁悦", "PED", "主任医师", "儿童呼吸、发热"),
                new DoctorSeed("宋涛", "OPHTH", "副主任医师", "眼底病、青光眼"),
                new DoctorSeed("唐静", "ENT", "主治医师", "鼻炎、咽喉疾病"),
                new DoctorSeed("韩雪", "DERM", "主治医师", "皮炎、湿疹"),
                new DoctorSeed("曹勇", "EMERG", "主任医师", "急诊急救"),
                new DoctorSeed("邓丽", "FEVER", "主治医师", "发热筛查"),
                new DoctorSeed("彭博", "GENMED", "主治医师", "常见内科症状初诊")
        );
        Map<String, Doctor> result = new LinkedHashMap<>();
        int index = 1;
        for (DoctorSeed seed : seeds) {
            Doctor doctor = new Doctor();
            doctor.setName(seed.name());
            doctor.setDeptId(departments.get(seed.deptCode()).getId());
            doctor.setTitle(seed.title());
            doctor.setExpertise(seed.expertise());
            doctor.setHisCode("HIS-D" + String.format("%03d", index++));
            result.put(seed.name(), doctorRepository.save(doctor));
        }
        return result;
    }

    private Map<String, Patient> seedPatients() {
        Map<String, Patient> result = new LinkedHashMap<>();
        result.put("p1", patient("demo-patient-1", "13800138000"));
        result.put("p2", patient("demo-patient-2", "13900139000"));
        result.put("p3", patient("demo-patient-3", "13600136000"));
        return result;
    }

    private Patient patient(String openid, String phone) {
        Patient patient = new Patient();
        patient.setOpenid(openid);
        patient.setPhoneEnc(phone);
        patient.setVerified(true);
        patient.setStatus("ACTIVE");
        return patientRepository.save(patient);
    }

    private Map<String, Visitor> seedVisitors(Map<String, Patient> patients) {
        Map<String, Visitor> result = new LinkedHashMap<>();
        result.put("张伟", visitor(patients.get("p1"), "张伟", "110101198001010010", "13800138000", "SELF"));
        result.put("李秀英", visitor(patients.get("p1"), "李秀英", "110101199203150024", "13900139000", "SPOUSE"));
        result.put("王强", visitor(patients.get("p2"), "王强", "110101197506200034", "13700137000", "SELF"));
        result.put("王小宝", visitor(patients.get("p2"), "王小宝", "110101201005120043", "13700137000", "CHILD"));
        result.put("赵敏", visitor(patients.get("p3"), "赵敏", "110101198811110056", "13600136000", "SELF"));
        result.put("刘洋", visitor(patients.get("p3"), "刘洋", "110101196503080060", "13600136000", "PARENT"));
        return result;
    }

    private Visitor visitor(Patient patient, String name, String idCard, String phone, String relation) {
        Visitor visitor = new Visitor();
        visitor.setPatientId(patient.getId());
        visitor.setNameEnc(name);
        visitor.setIdCardEnc(idCard);
        visitor.setPhoneEnc(phone);
        visitor.setRelation(relation);
        return visitorRepository.save(visitor);
    }

    /** 模拟 HIS 滚动供号。只补缺失时段，已调整和停诊的排班保持原样。 */
    @org.springframework.scheduling.annotation.Scheduled(cron = "0 0 0 * * *", zone = "Asia/Shanghai")
    @Transactional
    public void replenishSchedules() {
        seedSchedules(LocalDate.now(clock), doctorRepository.findAll(), departmentRepository.findAll(), false);
    }

    private record Slot(Long doctorId, LocalDate date, Period period) {}

    private void seedSchedules(LocalDate today, Iterable<Doctor> doctors, Iterable<Department> departments,
                               boolean initial) {
        var existing = new java.util.HashSet<Slot>();
        scheduleRepository.findByDateBetweenOrderByDateAscPeriodAsc(today, today.plusDays(13))
                .forEach(s -> existing.add(new Slot(s.getDoctorId(), s.getDate(), s.getPeriod())));
        List<Schedule> schedules = new ArrayList<>();
        Map<String, String> locations = Map.ofEntries(
                Map.entry("GENMED", "门诊楼3层C区"),
                Map.entry("CARD", "门诊楼3层A区"),
                Map.entry("RESP", "门诊楼3层B区"),
                Map.entry("GASTRO", "门诊楼4层A区"),
                Map.entry("NEURO", "门诊楼4层B区"),
                Map.entry("ENDO", "门诊楼5层A区"),
                Map.entry("RHEUM", "门诊楼5层B区"),
                Map.entry("PSYCH", "门诊楼6层D区"),
                Map.entry("GS", "门诊楼2层A区"),
                Map.entry("ORTHO", "门诊楼2层B区"),
                Map.entry("URO", "门诊楼2层C区"),
                Map.entry("GYN", "门诊楼5层C区"),
                Map.entry("OBST", "门诊楼5层D区"),
                Map.entry("PED", "门诊楼1层儿科诊区"),
                Map.entry("OPHTH", "门诊楼6层A区"),
                Map.entry("ENT", "门诊楼6层B区"),
                Map.entry("DERM", "门诊楼6层C区"),
                Map.entry("EMERG", "急诊楼1层东侧"),
                Map.entry("FEVER", "门诊楼1层西侧")
        );
        Map<Long, String> deptCodeById = new LinkedHashMap<>();
        departments.forEach(dept -> deptCodeById.put(dept.getId(), dept.getCode()));

        for (Doctor doctor : doctors) {
            String deptCode = deptCodeById.get(doctor.getDeptId());
            for (int offset = 0; offset <= 13; offset++) {
                LocalDate date = today.plusDays(offset);
                for (Period period : Period.values()) {
                    if (existing.contains(new Slot(doctor.getId(), date, period))) continue;
                    boolean special = "张明".equals(doctor.getName()) && date.getDayOfWeek() == java.time.DayOfWeek.MONDAY && period == Period.PM;
                    RegType regType = special ? RegType.SPECIAL
                            : "主任医师".equals(doctor.getTitle()) ? RegType.EXPERT : RegType.NORMAL;
                    Schedule schedule = new Schedule();
                    schedule.setDoctorId(doctor.getId());
                    schedule.setDate(date);
                    schedule.setPeriod(period);
                    schedule.setQuota(special ? 4 : regType == RegType.EXPERT ? 8 : 16);
                    schedule.setBooked(0);
                    schedule.setStatus(ScheduleStatus.OPEN);
                    schedule.setRegType(regType);
                    schedule.setLocation(locations.getOrDefault(deptCode, "门诊楼"));
                    schedules.add(schedule);
                }
            }
        }

        scheduleRepository.saveAll(schedules);
        if (!initial) return;

        Doctor zhang = doctorRepository.findAll().stream()
                .filter(doctor -> "张明".equals(doctor.getName())).findFirst().orElseThrow();
        Schedule past = new Schedule();
        past.setDoctorId(zhang.getId());
        past.setDate(today.minusDays(1));
        past.setPeriod(Period.AM);
        past.setQuota(10);
        past.setBooked(1);
        past.setStatus(ScheduleStatus.CLOSED);
        past.setRegType(RegType.EXPERT);
        past.setLocation(locations.get("CARD"));
        scheduleRepository.save(past);
    }

    private void seedAppointments(LocalDate today, Map<String, Doctor> doctors) {
        Schedule pastSchedule = findSchedule(doctors.get("张明"), today.minusDays(1), Period.AM);
        Appointment past = new Appointment();
        past.setVisitorId(visitorRepository.findAll().stream()
                .filter(visitor -> "张伟".equals(visitor.getNameEnc())).findFirst().orElseThrow().getId());
        past.setScheduleId(pastSchedule.getId());
        past.setSeqNo(1);
        past.setStatus(AppointmentStatus.CHECKED_IN);
        past.setSource(AppointmentSource.ONLINE);
        past.setCreatedAt(LocalDateTime.now(clock).minusDays(1).withHour(8).withMinute(5));
        past.setIdempotencyKey("SEED-PAST-1");
        past = appointmentRepository.save(past);

        Checkin checkin = new Checkin();
        checkin.setAppointmentId(past.getId());
        checkin.setCheckedAt(LocalDateTime.now(clock).minusDays(1).withHour(8).withMinute(10));
        checkin.setChannel(CheckinChannel.ONLINE);
        checkin.setQueueNo(1);
        checkinRepository.save(checkin);

        FollowUp followUp = new FollowUp();
        followUp.setAppointmentId(past.getId());
        followUp.setDoctorId(doctors.get("张明").getId());
        followUp.setAdvice("建议两周后复查血脂与肝功能；如出现胸闷加重、出冷汗，请及时就诊。");
        followUp.setNextVisitHint("两周内");
        followUpRepository.save(followUp);

        Schedule tomorrowCard = findSchedule(doctors.get("张明"), today.plusDays(1), Period.AM);
        tomorrowCard.setBooked(tomorrowCard.getBooked() + 1);
        scheduleRepository.save(tomorrowCard);
        Appointment future = new Appointment();
        future.setVisitorId(visitorRepository.findAll().stream()
                .filter(visitor -> "张伟".equals(visitor.getNameEnc())).findFirst().orElseThrow().getId());
        future.setScheduleId(tomorrowCard.getId());
        future.setVisitTime("09:30");
        future.setSeqNo(tomorrowCard.getBooked());
        future.setStatus(AppointmentStatus.BOOKED);
        future.setSource(AppointmentSource.ONLINE);
        future.setCreatedAt(LocalDateTime.now(clock).minusHours(2));
        future.setIdempotencyKey("SEED-FUTURE-1");
        appointmentRepository.save(future);

        Schedule tomorrowResp = findSchedule(doctors.get("王芳"), today.plusDays(1), Period.PM);
        tomorrowResp.setBooked(tomorrowResp.getBooked() + 1);
        scheduleRepository.save(tomorrowResp);
        Appointment resp = new Appointment();
        resp.setVisitorId(visitorRepository.findAll().stream()
                .filter(visitor -> "赵敏".equals(visitor.getNameEnc())).findFirst().orElseThrow().getId());
        resp.setScheduleId(tomorrowResp.getId());
        resp.setVisitTime("14:30");
        resp.setSeqNo(tomorrowResp.getBooked());
        resp.setStatus(AppointmentStatus.BOOKED);
        resp.setSource(AppointmentSource.ONLINE);
        resp.setCreatedAt(LocalDateTime.now(clock).minusHours(1));
        resp.setIdempotencyKey("SEED-FUTURE-2");
        appointmentRepository.save(resp);
    }

    private Schedule findSchedule(Doctor doctor, LocalDate date, Period period) {
        return scheduleRepository.findByDoctorIdAndDateBetweenOrderByDateAscPeriodAsc(doctor.getId(), date, date)
                .stream()
                .filter(schedule -> schedule.getPeriod() == period)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("演示排班缺失"));
    }

    private void seedReports(Map<String, Visitor> visitors, Map<String, Doctor> doctors) throws Exception {
        Long zhangWei = visitors.get("张伟").getId();
        Long liXiuying = visitors.get("李秀英").getId();
        Long zhaoMin = visitors.get("赵敏").getId();
        Long zhangMing = doctors.get("张明").getId();
        Long wangFang = doctors.get("王芳").getId();
        LocalDateTime now = LocalDateTime.now(clock);

        List<Report> reports = List.of(
                report(zhangWei, "生化检查", zhangMing, now.minusHours(3), true,
                        "血糖及转氨酶轻度升高，血脂偏高，请结合临床。",
                        item("空腹血糖", "8.6", "mmol/L", "3.9-6.1", true, "HIGH", "↑ 偏高"),
                        item("丙氨酸氨基转移酶", "55", "U/L", "7-40", true, "HIGH", "↑ 偏高"),
                        item("肌酐", "88", "μmol/L", "57-111", false, null, null),
                        item("总胆固醇", "6.2", "mmol/L", "<5.2", true, "HIGH", "↑ 偏高")),
                report(zhangWei, "心肌标志物", zhangMing, now.minusHours(1), true,
                        "肌钙蛋白升高，请结合临床症状及时复诊。",
                        item("肌钙蛋白I", "0.85", "ng/mL", "<0.04", true, "HIGH", "↑ 偏高"),
                        item("肌酸激酶同工酶", "35", "U/L", "0-25", true, "HIGH", "↑ 偏高"),
                        item("利钠肽", "120", "pg/mL", "<100", true, "HIGH", "↑ 偏高")),
                report(zhangWei, "血常规", zhangMing, now.minusHours(4), false,
                        "血常规未见明显异常。",
                        item("白细胞计数", "6.2", "×10^9/L", "4.0-10.0", false, null, null),
                        item("血红蛋白", "135", "g/L", "130-175", false, null, null),
                        item("血小板计数", "220", "×10^9/L", "125-350", false, null, null)),
                report(zhangWei, "胸部CT", zhangMing, null, false,
                        "胸部CT未见明显异常，建议结合临床。",
                        item("CT印象", "未见明显异常", "", "-", false, null, null)),
                report(liXiuying, "血脂检查", zhangMing, now.minusHours(5), true,
                        "血脂升高，请结合临床。",
                        item("总胆固醇", "6.8", "mmol/L", "<5.2", true, "HIGH", "↑ 偏高"),
                        item("低密度脂蛋白胆固醇", "4.2", "mmol/L", "<3.4", true, "HIGH", "↑ 偏高"),
                        item("甘油三酯", "2.6", "mmol/L", "<1.7", true, "HIGH", "↑ 偏高")),
                report(zhaoMin, "血常规", wangFang, now.minusHours(6), true,
                        "白细胞升高，血红蛋白偏低，请结合临床。",
                        item("白细胞计数", "11.2", "×10^9/L", "4.0-10.0", true, "HIGH", "↑ 偏高"),
                        item("血红蛋白", "105", "g/L", "130-175", true, "LOW", "↓ 偏低"))
        );
        List<Report> saved = reportRepository.saveAll(reports);
        for (Report report : saved) {
            if (report.getPublishedAt() != null) {
                readingService.generate(report.getId());
            }
        }
    }

    private Report report(Long visitorId, String type, Long doctorId, LocalDateTime publishedAt,
                          boolean abnormal, String conclusion, ReportItem... items) throws Exception {
        Report report = new Report();
        report.setVisitorId(visitorId);
        report.setType(type);
        report.setDoctorId(doctorId);
        report.setPublishedAt(publishedAt);
        report.setAbnormalFlag(abnormal);
        report.setItems(objectMapper.writeValueAsString(List.of(items)));
        report.setConclusion(conclusion);
        return report;
    }

    private ReportItem item(String name, String value, String unit, String reference,
                            boolean abnormal, String direction, String abnormalText) {
        return new ReportItem(name, value, unit, reference, abnormal, direction, abnormalText);
    }

    private record DeptSeed(String code, String name, String parentCode) {
    }

    private record DoctorSeed(String name, String deptCode, String title, String expertise) {
    }
}
