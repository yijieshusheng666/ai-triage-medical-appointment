package com.aitriage.ai.model;

import java.util.List;

public record ReportIndicatorMapping(String version, String disclaimer, List<Indicator> indicators) {

    public record Indicator(
            List<String> match,
            String standard,
            String name,
            Double criticalHigh,
            Double criticalLow,
            String high,
            String low
    ) {
    }
}
