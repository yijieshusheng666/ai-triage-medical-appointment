package com.aitriage;

import com.aitriage.repository.VisitorRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class VisitorBindingTest extends BaseIntegrationTest {

    @Autowired
    private VisitorRepository visitorRepository;

    @Test
    void maxFiveVisitorsAndThreeFactorValidation() throws Exception {
        long before = visitorRepository.countByPatientId(1L);
        String[][] additions = {
                {"家属甲", "11010119990101007X", "13500135001"},
                {"家属乙", "110101200001010088", "13500135002"},
                {"家属丙", "110101199505050096", "13500135003"}
        };
        for (String[] addition : additions) {
            mockMvc.perform(as(post("/api/visitors"), 1, "PATIENT")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of(
                                    "name", addition[0],
                                    "idCard", addition[1],
                                    "phone", addition[2],
                                    "relation", "OTHER"
                            ))))
                    .andExpect(status().isOk());
        }
        assertEquals(5, visitorRepository.countByPatientId(1L));
        mockMvc.perform(as(post("/api/visitors"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "name", "家属丁",
                                "idCard", "110101198202020100",
                                "phone", "13500135004",
                                "relation", "OTHER"
                        ))))
                .andExpect(status().isBadRequest());

        mockMvc.perform(as(post("/api/visitors"), 1, "PATIENT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(Map.of(
                                "name", "信息错误",
                                "idCard", "110101199001010000",
                                "phone", "13500135005",
                                "relation", "OTHER"
                        ))))
                .andExpect(status().isBadRequest());
    }
}
