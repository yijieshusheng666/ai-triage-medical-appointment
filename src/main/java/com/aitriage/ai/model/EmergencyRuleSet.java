package com.aitriage.ai.model;

import java.util.List;

public record EmergencyRuleSet(
        String version,
        List<EmergencyRule> rules,
        List<UrgentPattern> urgentPatterns
) {

    public record EmergencyRule(String id, String name, List<RuleGroup> groups) {
    }

    public record RuleGroup(
            List<String> any,
            List<String> all,
            Integer minDurationMinutes,
            Integer minAge,
            String gender
    ) {
    }

    public record UrgentPattern(
            List<String> any,
            List<String> all,
            Integer minAge,
            String gender
    ) {
    }
}
