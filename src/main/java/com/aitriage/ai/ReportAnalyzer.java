package com.aitriage.ai;

import com.aitriage.ai.model.ReportIndicatorMapping;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class ReportAnalyzer {

    private static final Pattern NUMBER = Pattern.compile("-?\\d+(?:\\.\\d+)?");

    private final ReportIndicatorProvider provider;

    public ReportAnalyzer(ReportIndicatorProvider provider) {
        this.provider = provider;
    }

    public ReportIndicatorMapping.Indicator indicatorFor(String itemName) {
        if (itemName == null) {
            return null;
        }
        for (ReportIndicatorMapping.Indicator indicator : provider.get().indicators()) {
            for (String token : indicator.match()) {
                if (matches(itemName, token)) {
                    return indicator;
                }
            }
        }
        return null;
    }

    // 只核对明确的单侧数值上限。保留原始报告，不根据参考值自行更改医院标记。
    public boolean needsReview(ReportItem item) {
        if (item.abnormal() || item.referenceRange() == null || item.value() == null) return false;
        String range = item.referenceRange().trim();
        if (!range.startsWith("<")) return false;
        String limit = range.substring(1).trim();
        String value = item.value().trim();
        return NUMBER.matcher(limit).matches() && NUMBER.matcher(value).matches()
                && new java.math.BigDecimal(value).compareTo(new java.math.BigDecimal(limit)) >= 0;
    }

    public boolean isCritical(ReportItem item) {
        ReportIndicatorMapping.Indicator indicator = indicatorFor(item.name());
        if (indicator == null) {
            return false;
        }
        Double value = number(item.value());
        if (value == null) {
            return false;
        }
        String direction = direction(item);
        if ("HIGH".equals(direction) && indicator.criticalHigh() != null) {
            return value >= indicator.criticalHigh();
        }
        if ("LOW".equals(direction) && indicator.criticalLow() != null) {
            return value <= indicator.criticalLow();
        }
        return false;
    }

    public List<ReportItem> criticalItems(List<ReportItem> items) {
        List<ReportItem> critical = new ArrayList<>();
        for (ReportItem item : items) {
            if (item.abnormal() && isCritical(item)) {
                critical.add(item);
            }
        }
        return critical;
    }

    public String criticalAlert(List<ReportItem> items) {
        List<ReportItem> critical = criticalItems(items);
        if (critical.isEmpty()) {
            return null;
        }
        String names = String.join("、", critical.stream().map(ReportItem::name).toList());
        return "关键指标（" + names + "）明显异常，建议尽快联系医师或前往急诊。请以医师诊断为准。";
    }

    public String direction(ReportItem item) {
        if (item.direction() != null) {
            return item.direction().toUpperCase();
        }
        if (item.abnormalText() != null) {
            if (item.abnormalText().contains("高")) {
                return "HIGH";
            }
            if (item.abnormalText().contains("低")) {
                return "LOW";
            }
        }
        return "";
    }

    public Double number(String value) {
        if (value == null) {
            return null;
        }
        Matcher matcher = NUMBER.matcher(value);
        if (!matcher.find()) {
            return null;
        }
        try {
            return Double.parseDouble(matcher.group());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public String fill(String template, ReportIndicatorMapping.Indicator indicator, ReportItem item) {
        if (template == null) {
            return "";
        }
        return template
                .replace("{name}", indicator.name() == null ? item.name() : indicator.name())
                .replace("{value}", item.value() == null ? "" : item.value())
                .replace("{unit}", item.unit() == null ? "" : item.unit())
                .replace("{ref}", item.referenceRange() == null ? "" : item.referenceRange());
    }

    private boolean matches(String itemName, String token) {
        if (token == null || token.isBlank()) {
            return false;
        }
        if (token.matches("[A-Za-z0-9\\-]+") && token.length() <= 3) {
            return itemName.equalsIgnoreCase(token);
        }
        return itemName.contains(token);
    }
}
