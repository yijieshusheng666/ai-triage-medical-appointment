package com.aitriage;

import com.aitriage.ai.ElementExtractor;
import com.aitriage.ai.EmergencyRuleEngine;
import com.aitriage.ai.TriageElements;
import com.aitriage.domain.Urgency;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestClockConfig.class)
class EmergencyRuleEngineTest {

    @Autowired
    private ElementExtractor elementExtractor;

    @Autowired
    private EmergencyRuleEngine emergencyRuleEngine;

    @Test
    void ac07EmergencyRecallOnRegressionSet() {
        List<String> emergencyPhrases = List.of(
                "胸痛半小时不缓解，出冷汗",
                "突发意识不清",
                "呼吸困难不能平卧",
                "大量呕血",
                "便血",
                "突然一侧肢体无力",
                "说话不清",
                "高热抽搐",
                "车祸大出血",
                "晕厥",
                "剧烈头痛伴呕吐",
                "孕妇大出血",
                "孩子抽搐",
                "误服农药",
                "异物卡住窒息",
                "大口咯血",
                "胸痛伴左肩放射痛",
                "胸闷大汗淋漓",
                "昏迷叫不醒",
                "突然倒地",
                "口角歪斜",
                "抽搐不止",
                "严重外伤出血",
                "腹痛剧烈",
                "黑便"
        );
        int hit = 0;
        for (String phrase : emergencyPhrases) {
            TriageElements elements = new TriageElements();
            elementExtractor.extract(phrase, null, elements);
            EmergencyRuleEngine.RuleEvaluation evaluation =
                    emergencyRuleEngine.evaluate(phrase, elements, true);
            if (evaluation.finalUrgency() == Urgency.EMERGENCY) {
                hit++;
            } else {
                System.out.println("未命中的急症样本: " + phrase);
            }
        }
        double recall = hit * 1.0 / emergencyPhrases.size();
        System.out.printf("急诊召回率：%d/%d = %.2f%%%n", hit, emergencyPhrases.size(), recall * 100);
        assertTrue(recall >= 0.95, "急诊召回率应不低于 95%");
    }

    @Test
    void normalCaseIsNotEmergency() {
        TriageElements elements = new TriageElements();
        elementExtractor.extract("流鼻涕，嗓子有点痒", null, elements);
        assertEquals(Urgency.NORMAL,
                emergencyRuleEngine.evaluate("流鼻涕，嗓子有点痒", elements, true).finalUrgency());
    }

    @Test
    void ruleEngineVersionIsLoaded() {
        assertEquals("1.0.0", emergencyRuleEngine.version());
    }
}
