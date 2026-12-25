package com.aitriage.ai;

import lombok.Getter;
import lombok.Setter;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Getter
@Setter
public class TriageElements {

    /** 标准症状编码，按识别顺序。 */
    private Set<String> symptoms = new LinkedHashSet<>();
    private String location;
    private String duration;
    private Integer durationMinutes;
    private String nature;
    private String trigger;
    private String accompanying;
    private String history;
    private Integer age;
    private String gender;

    public List<String> symptomList() {
        return new ArrayList<>(symptoms);
    }

    public String accompanyingForDisplay() {
        return accompanying;
    }
}
