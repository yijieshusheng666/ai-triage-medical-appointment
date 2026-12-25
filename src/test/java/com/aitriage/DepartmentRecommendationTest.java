package com.aitriage;

import com.aitriage.ai.DepartmentRecommender;
import com.aitriage.ai.ElementExtractor;
import com.aitriage.ai.TriageElements;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestClockConfig.class)
class DepartmentRecommendationTest {

    @Autowired
    private ElementExtractor elementExtractor;

    @Autowired
    private DepartmentRecommender recommender;

    @Test
    void ac03DepartmentConsistencyOnRegressionSet() {
        List<Case> cases = List.of(
                new Case("这两天胸口闷，爬楼特别喘", null, null, "CARD"),
                new Case("反酸烧心，饭后加重", null, null, "GASTRO"),
                new Case("咳嗽咳痰一周，发烧", null, null, "RESP"),
                new Case("头晕天旋地转，耳鸣", null, null, "ENT"),
                new Case("肚子疼，拉肚子", null, null, "GASTRO"),
                new Case("尿频尿急尿痛", null, null, "URO"),
                new Case("皮疹瘙痒", null, null, "DERM"),
                new Case("月经不调，痛经", null, null, "GYN"),
                new Case("膝盖疼，上下楼加重", null, null, "ORTHO"),
                new Case("眼睛红，视物模糊", null, null, "OPHTH"),
                new Case("嗓子疼，鼻塞", null, null, "ENT"),
                new Case("失眠焦虑", null, null, "PSYCH"),
                new Case("多饮多尿，体重下降", null, null, "ENDO"),
                new Case("腰痛伴血尿", null, null, "URO"),
                new Case("发热咳嗽，孩子三岁", "MALE", 3, "PED"),
                new Case("胸闷，男性50岁", "MALE", 50, "CARD"),
                new Case("下腹坠痛，白带异常", "FEMALE", 30, "GYN"),
                new Case("咳嗽两周，痰中带血", null, null, "RESP"),
                new Case("体重下降，怕热，手抖", null, null, "ENDO"),
                new Case("便秘，排便困难", null, null, "GASTRO")
        );
        int correct = 0;
        for (Case testCase : cases) {
            TriageElements elements = new TriageElements();
            elements.setGender(testCase.gender());
            elements.setAge(testCase.age());
            elementExtractor.extract(testCase.text(), null, elements);
            String actual = recommender.recommend(elements).first().code();
            if (testCase.expected().equals(actual)) {
                correct++;
            } else {
                System.out.println("科室不一致: " + testCase.text() + " 期望=" + testCase.expected()
                        + " 实际=" + actual);
            }
        }
        double accuracy = correct * 1.0 / cases.size();
        System.out.printf("科室一致率（自建回归集）：%d/%d = %.2f%%%n", correct, cases.size(), accuracy * 100);
        assertTrue(accuracy >= 0.85, "自建回归集首选科室一致率应不低于 85%");
    }

    @Test
    void ac04ReasonPointsToSpecificSymptoms() {
        TriageElements elements = new TriageElements();
        elementExtractor.extract("这两天胸口闷，爬楼特别喘", null, elements);
        DepartmentRecommender.Recommendation recommendation = recommender.recommend(elements);
        String reason = recommendation.reason();
        assertTrue(reason.contains("胸痛/胸闷"));
        assertTrue(reason.contains("2天"));
        assertTrue(reason.contains("爬楼"));
        assertTrue(recommendation.alternatives().size() >= 1);
        assertTrue(recommendation.alternatives().size() <= 2);
    }

    private record Case(String text, String gender, Integer age, String expected) {
    }
}
