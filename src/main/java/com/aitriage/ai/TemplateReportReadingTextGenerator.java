package com.aitriage.ai;

import com.aitriage.ai.model.ReportIndicatorMapping;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class TemplateReportReadingTextGenerator implements ReportReadingTextGenerator {

    private final ReportAnalyzer analyzer;
    private final ReportIndicatorProvider provider;

    public TemplateReportReadingTextGenerator(ReportAnalyzer analyzer, ReportIndicatorProvider provider) {
        this.analyzer = analyzer;
        this.provider = provider;
    }

    @Override
    public GeneratedReading generate(String reportType, List<ReportItem> items, String conclusion, boolean strict) {
        long abnormalCount = items.stream().filter(ReportItem::abnormal).count();
        List<ReportItem> criticalItems = analyzer.criticalItems(items);
        boolean critical = !criticalItems.isEmpty();

        StringBuilder summary = new StringBuilder();
        if (strict) {
            summary.append("本报告包含需要关注的指标，建议携带报告咨询开具医师。");
        } else {
            summary.append("本次").append(reportType == null ? "检查检验" : reportType)
                    .append("共").append(items.size()).append("项，其中")
                    .append(abnormalCount).append("项超出参考范围。");
            if (abnormalCount == 0) {
                summary.append("各项指标均在参考范围内。");
            }
            if (critical) {
                String names = String.join("、", criticalItems.stream().map(ReportItem::name).toList());
                summary.append("其中").append(names)
                        .append("明显超出参考范围，建议尽快联系医师或前往急诊。");
            }
        }

        List<String> notes = new ArrayList<>();
        boolean hasUnmappedAbnormal = false;
        for (ReportItem item : items) {
            if (!item.abnormal()) {
                continue;
            }
            ReportIndicatorMapping.Indicator indicator = analyzer.indicatorFor(item.name());
            if (indicator == null) {
                hasUnmappedAbnormal = true;
                continue;
            }
            String direction = analyzer.direction(item);
            String template = "HIGH".equals(direction) ? indicator.high()
                    : "LOW".equals(direction) ? indicator.low() : null;
            if (template == null) {
                hasUnmappedAbnormal = true;
                continue;
            }
            notes.add(analyzer.fill(template, indicator, item));
        }
        if (hasUnmappedAbnormal) {
            summary.append("部分异常项目暂无标准对照，仅展示原值，具体意义请咨询医师。");
        }
        if (notes.isEmpty() && abnormalCount > 0) {
            notes.add("异常项目暂无标准对照，请查看原始结果并由医师判断。");
        }
        if (notes.isEmpty()) {
            notes.add("本次各项指标未见超出参考范围的记录。");
        }
        return new GeneratedReading(summary.toString(), String.join("\n", notes), critical);
    }
}
