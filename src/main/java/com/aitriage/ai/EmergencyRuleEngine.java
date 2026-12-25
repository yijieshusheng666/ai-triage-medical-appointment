package com.aitriage.ai;

import com.aitriage.ai.model.EmergencyRuleSet;
import com.aitriage.domain.Urgency;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class EmergencyRuleEngine {

    private final EmergencyRuleProvider ruleProvider;

    public EmergencyRuleEngine(EmergencyRuleProvider ruleProvider) {
        this.ruleProvider = ruleProvider;
    }

    public RuleEvaluation evaluate(String narrative, TriageElements elements, boolean modelAvailable) {
        EmergencyRuleSet ruleSet = ruleProvider.get();
        List<String> hits = new ArrayList<>();
        List<String> names = new ArrayList<>();

        for (EmergencyRuleSet.EmergencyRule rule : ruleSet.rules()) {
            for (EmergencyRuleSet.RuleGroup group : rule.groups()) {
                if (matches(group, narrative, elements)) {
                    hits.add(rule.id());
                    names.add(rule.name());
                    break;
                }
            }
        }
        Urgency ruleUrgency = hits.isEmpty() ? Urgency.NORMAL : Urgency.EMERGENCY;

        Urgency semanticUrgency = Urgency.NORMAL;
        if (modelAvailable) {
            for (EmergencyRuleSet.UrgentPattern pattern : ruleSet.urgentPatterns()) {
                if (matchesUrgent(pattern, narrative, elements)) {
                    semanticUrgency = Urgency.URGENT;
                    if (!hits.contains("MODEL:RISK")) {
                        hits.add("MODEL:RISK");
                        names.add("模型语义风险提示");
                    }
                    break;
                }
            }
        }
        return new RuleEvaluation(ruleUrgency, semanticUrgency, hits, names);
    }

    public String version() {
        return ruleProvider.get().version();
    }

    public String ruleName(String id) {
        if ("MODEL:RISK".equals(id)) {
            return "模型语义风险提示";
        }
        return ruleProvider.get().rules().stream()
                .filter(rule -> rule.id().equals(id))
                .map(EmergencyRuleSet.EmergencyRule::name)
                .findFirst()
                .orElse(id);
    }

    private boolean matches(EmergencyRuleSet.RuleGroup group, String narrative, TriageElements elements) {
        if (!matchesAny(group.any(), narrative)) {
            return false;
        }
        if (!matchesAll(group.all(), narrative)) {
            return false;
        }
        if (group.minDurationMinutes() != null) {
            Integer minutes = elements.getDurationMinutes();
            if (minutes == null || minutes < group.minDurationMinutes()) {
                return false;
            }
        }
        if (group.minAge() != null) {
            Integer age = elements.getAge();
            if (age == null || age < group.minAge()) {
                return false;
            }
        }
        if (group.gender() != null && !group.gender().equalsIgnoreCase(elements.getGender())) {
            return false;
        }
        return true;
    }

    private boolean matchesUrgent(EmergencyRuleSet.UrgentPattern pattern, String narrative, TriageElements elements) {
        if (!matchesAny(pattern.any(), narrative)) {
            return false;
        }
        if (!matchesAll(pattern.all(), narrative)) {
            return false;
        }
        if (pattern.minAge() != null) {
            Integer age = elements.getAge();
            if (age == null || age < pattern.minAge()) {
                return false;
            }
        }
        if (pattern.gender() != null && !pattern.gender().equalsIgnoreCase(elements.getGender())) {
            return false;
        }
        return true;
    }

    private boolean matchesAny(List<String> keywords, String text) {
        if (keywords == null || keywords.isEmpty()) {
            return true;
        }
        for (String keyword : keywords) {
            if (TextMatcher.containsPositive(text, keyword)) {
                return true;
            }
        }
        return false;
    }

    private boolean matchesAll(List<String> keywords, String text) {
        if (keywords == null || keywords.isEmpty()) {
            return true;
        }
        for (String keyword : keywords) {
            if (!TextMatcher.containsPositive(text, keyword)) {
                return false;
            }
        }
        return true;
    }

    public record RuleEvaluation(Urgency ruleUrgency, Urgency semanticUrgency,
                                 List<String> hits, List<String> hitNames) {

        public Urgency finalUrgency() {
            return Urgency.max(ruleUrgency, semanticUrgency);
        }
    }
}
