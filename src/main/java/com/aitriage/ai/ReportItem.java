package com.aitriage.ai;

public record ReportItem(
        String name,
        String value,
        String unit,
        String referenceRange,
        boolean abnormal,
        String direction,
        String abnormalText
) {
}
