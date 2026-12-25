package com.aitriage.ai;

import com.aitriage.domain.Urgency;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class TriageAdvisor {

    private final EmergencyRuleEngine emergencyRuleEngine;
    private final DepartmentRecommender departmentRecommender;

    public TriageAdvisor(EmergencyRuleEngine emergencyRuleEngine, DepartmentRecommender departmentRecommender) {
        this.emergencyRuleEngine = emergencyRuleEngine;
        this.departmentRecommender = departmentRecommender;
    }

    public Decision decide(String narrative, TriageElements elements, boolean modelAvailable) {
        EmergencyRuleEngine.RuleEvaluation evaluation = emergencyRuleEngine.evaluate(narrative, elements, modelAvailable);
        DepartmentRecommender.Recommendation recommendation = departmentRecommender.recommend(elements);
        Urgency urgency = evaluation.finalUrgency();
        String reason = recommendation.reason();
        if (urgency == Urgency.EMERGENCY) {
            String basis = evaluation.hitNames().isEmpty()
                    ? "模型语义风险"
                    : String.join("、", evaluation.hitNames());
            reason = "存在急诊指征（" + basis + "），建议立即前往急诊或拨打急救电话；以下科室供分诊参考。"
                    + reason;
        }
        return new Decision(
                recommendation.first(),
                recommendation.alternatives(),
                urgency,
                reason,
                evaluation.hits(),
                evaluation.hitNames(),
                recommendation.symptomNames()
        );
    }

    public record Decision(
            DepartmentRecommender.DeptRef first,
            List<DepartmentRecommender.DeptRef> alternatives,
            Urgency urgency,
            String reason,
            List<String> ruleHits,
            List<String> ruleNames,
            List<String> symptomNames
    ) {
    }
}
