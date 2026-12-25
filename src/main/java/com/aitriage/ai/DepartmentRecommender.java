package com.aitriage.ai;

import com.aitriage.ai.model.DepartmentMapping;
import com.aitriage.domain.Department;
import com.aitriage.repository.DepartmentRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@Component
public class DepartmentRecommender {

    private final DepartmentMappingProvider mappingProvider;
    private final DepartmentRepository departmentRepository;

    public DepartmentRecommender(DepartmentMappingProvider mappingProvider, DepartmentRepository departmentRepository) {
        this.mappingProvider = mappingProvider;
        this.departmentRepository = departmentRepository;
    }

    public Recommendation recommend(TriageElements elements) {
        DepartmentMapping mapping = mappingProvider.get();
        Map<String, Integer> scores = new LinkedHashMap<>();

        for (String code : elements.getSymptoms()) {
            DepartmentMapping.SymptomDef def = findSymptom(mapping, code);
            if (def == null) {
                continue;
            }
            def.departments().forEach((dept, score) -> scores.merge(dept, score, Integer::sum));
        }
        for (DepartmentMapping.Adjustment adjustment : mapping.adjustments()) {
            if (elements.getSymptoms().contains(adjustment.symptom()) && matchesAdjustment(adjustment, elements)) {
                scores.merge(adjustment.department(), adjustment.delta(), Integer::sum);
            }
        }

        List<Map.Entry<String, Integer>> ranked = scores.entrySet().stream()
                .filter(entry -> entry.getValue() > 0)
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed()
                        .thenComparing(Map.Entry.comparingByKey()))
                .toList();

        List<DeptRef> resolved = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : ranked) {
            Optional<Department> department = departmentRepository.findByCode(entry.getKey());
            department.ifPresent(value -> resolved.add(new DeptRef(value.getId(), value.getCode(), value.getName())));
        }

        if (resolved.isEmpty()) {
            Department fallback = departmentRepository.findByCode(mapping.generalFallbackDepartment())
                    .orElseThrow(() -> new IllegalStateException("缺少兜底科室: " + mapping.generalFallbackDepartment()));
            String reason = elements.getSymptoms().isEmpty()
                    ? "根据您目前的描述，暂未匹配到明确的标准症状。建议先到普通内科进行初步评估，必要时由医师转诊。"
                    : "根据您目前的描述，症状对应的专科不明确。建议先到普通内科进行初步评估，必要时由医师转诊。";
            return new Recommendation(
                    new DeptRef(fallback.getId(), fallback.getCode(), fallback.getName()),
                    List.of(), reason, List.of());
        }

        DeptRef first = resolved.get(0);
        List<DeptRef> alternatives = resolved.size() > 1
                ? new ArrayList<>(resolved.subList(1, Math.min(3, resolved.size())))
                : List.of();
        List<String> symptomNames = elements.getSymptoms().stream()
                .map(this::symptomName)
                .toList();
        String reason = buildReason(elements, mapping, first, alternatives, symptomNames);
        return new Recommendation(first, alternatives, reason, symptomNames);
    }

    private String buildReason(TriageElements elements, DepartmentMapping mapping, DeptRef first,
                               List<DeptRef> alternatives, List<String> symptomNames) {
        StringBuilder reason = new StringBuilder();
        reason.append("您描述的主要症状为").append(String.join("、", symptomNames)).append("。");
        if (notBlank(elements.getLocation())) {
            reason.append("不适部位为").append(elements.getLocation()).append("。");
        }
        if (notBlank(elements.getDuration())) {
            reason.append("持续时间约").append(elements.getDuration()).append("。");
        }
        if (notBlank(elements.getTrigger())) {
            reason.append("诱因或加重/缓解因素：").append(elements.getTrigger()).append("。");
        }
        if (notBlank(elements.getAccompanying()) && !"无".equals(elements.getAccompanying())) {
            reason.append("伴随症状：").append(elements.getAccompanying()).append("。");
        }
        if (notBlank(elements.getHistory()) && !"无".equals(elements.getHistory())) {
            reason.append("既往史：").append(elements.getHistory()).append("。");
        }
        reason.append("结合以上信息，建议优先就诊").append(first.name()).append("。");
        for (DeptRef alt : alternatives) {
            reason.append("备选").append(alt.name()).append("：")
                    .append(hintFor(elements.getSymptoms(), alt.code(), mapping)).append("。");
        }
        return reason.toString();
    }

    private String hintFor(Set<String> symptomCodes, String deptCode, DepartmentMapping mapping) {
        for (String code : symptomCodes) {
            DepartmentMapping.SymptomDef def = findSymptom(mapping, code);
            if (def != null && def.reasonHints() != null && def.reasonHints().get(deptCode) != null) {
                return def.reasonHints().get(deptCode);
            }
        }
        return "若症状表现更符合该科室的诊疗范围，可考虑到该科室进一步评估";
    }

    private boolean matchesAdjustment(DepartmentMapping.Adjustment adjustment, TriageElements elements) {
        if (adjustment.gender() != null && !adjustment.gender().equalsIgnoreCase(elements.getGender())) {
            return false;
        }
        if (adjustment.minAge() != null && (elements.getAge() == null || elements.getAge() < adjustment.minAge())) {
            return false;
        }
        if (adjustment.maxAge() != null && (elements.getAge() == null || elements.getAge() > adjustment.maxAge())) {
            return false;
        }
        return true;
    }

    private DepartmentMapping.SymptomDef findSymptom(DepartmentMapping mapping, String code) {
        return mapping.symptoms().stream()
                .filter(def -> def.code().equals(code))
                .findFirst()
                .orElse(null);
    }

    private String symptomName(String code) {
        DepartmentMapping.SymptomDef def = findSymptom(mappingProvider.get(), code);
        return def == null ? code : def.name();
    }

    private boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    public record DeptRef(Long id, String code, String name) {
    }

    public record Recommendation(DeptRef first, List<DeptRef> alternatives, String reason,
                                 List<String> symptomNames) {
    }
}
