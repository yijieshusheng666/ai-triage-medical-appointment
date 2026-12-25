package com.aitriage.ai;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ComplianceFilter {

    private static final Pattern FORBIDDEN = Pattern.compile(
            "诊断为|确诊为|建议服用|建议口服|推荐服用|可以停药|建议停药|用药建议|推荐用药|调整用药|剂量为|每日服用|每次服用");

    private ComplianceFilter() {
    }

    public static List<String> violations(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        // 文档同时要求固定免责提示“请以医师诊断为准”和禁用“诊断为”。
        // 免责提示本身包含“诊断为”三个字，因此扫描前先剔除该固定提示，避免自相矛盾。
        String scanText = text
                .replace("请以医师诊断为准", "")
                .replace("以医师诊断为准", "");
        Matcher matcher = FORBIDDEN.matcher(scanText);
        return matcher.results().map(result -> result.group()).distinct().toList();
    }

    public static boolean isCompliant(String text) {
        return violations(text).isEmpty();
    }
}
