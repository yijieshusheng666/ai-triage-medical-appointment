package com.aitriage.ai.model;

import java.util.List;
import java.util.Map;

public record DepartmentMapping(
        String version,
        String generalFallbackDepartment,
        List<SymptomDef> symptoms,
        List<Adjustment> adjustments,
        List<String> locationKeywords,
        List<String> natureKeywords,
        List<String> triggerKeywords,
        List<String> accompanyingKeywords,
        List<String> historyKeywords
) {

    public record SymptomDef(
            String code,
            String name,
            List<String> keywords,
            Map<String, Integer> departments,
            boolean askLocation,
            boolean askNature,
            Map<String, String> reasonHints
    ) {
    }

    public record Adjustment(
            String symptom,
            String gender,
            Integer minAge,
            Integer maxAge,
            String department,
            int delta
    ) {
    }
}
