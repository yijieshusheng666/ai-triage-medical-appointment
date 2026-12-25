package com.aitriage.ai;

import com.aitriage.ai.model.DepartmentMapping;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Component
public class ElementExtractor {

    public static final String FIELD_SYMPTOM = "symptom";
    public static final String FIELD_LOCATION = "location";
    public static final String FIELD_DURATION = "duration";
    public static final String FIELD_NATURE = "nature";
    public static final String FIELD_TRIGGER = "trigger";
    public static final String FIELD_ACCOMPANYING = "accompanying";
    public static final String FIELD_HISTORY = "history";

    private static final Pattern DURATION_PATTERN = Pattern.compile(
            "(\\d+(?:\\.\\d+)?|[一二两三四五六七八九十]+|半)\\s*(分钟|小时|钟头|天|日|周|星期|个月|月|年)");

    private final DepartmentMappingProvider mappingProvider;

    public ElementExtractor(DepartmentMappingProvider mappingProvider) {
        this.mappingProvider = mappingProvider;
    }

    public TriageElements extract(String text, String field, TriageElements existing) {
        TriageElements elements = existing == null ? new TriageElements() : existing;
        String normalized = text == null ? "" : text.replaceAll("\\s+", "");
        if (normalized.isEmpty()) {
            return elements;
        }
        DepartmentMapping mapping = mappingProvider.get();

        if (!FIELD_ACCOMPANYING.equals(field) && !FIELD_HISTORY.equals(field)) {
            for (DepartmentMapping.SymptomDef def : mapping.symptoms()) {
                for (String keyword : def.keywords()) {
                    if (TextMatcher.containsPositive(normalized, keyword)) {
                        elements.getSymptoms().add(def.code());
                        break;
                    }
                }
            }
        }

        String location = firstPositive(normalized, mapping.locationKeywords());
        if (location != null) {
            elements.setLocation(location);
        }

        DurationParsed duration = parseDuration(normalized);
        if (duration != null) {
            elements.setDuration(duration.label());
            elements.setDurationMinutes(duration.minutes());
        }

        String nature = firstPositive(normalized, mapping.natureKeywords());
        if (nature != null) {
            elements.setNature(nature);
        }

        List<String> triggers = allPositive(normalized, mapping.triggerKeywords());
        if (!triggers.isEmpty()) {
            elements.setTrigger(merge(elements.getTrigger(), triggers));
        }

        List<String> accompanying = allPositive(normalized, mapping.accompanyingKeywords());
        if (!accompanying.isEmpty()) {
            elements.setAccompanying(merge(elements.getAccompanying(), accompanying));
        }

        List<String> history = allPositive(normalized, mapping.historyKeywords());
        if (!history.isEmpty()) {
            elements.setHistory(merge(elements.getHistory(), history));
        }

        if (field != null) {
            applyFieldFallback(field, normalized, elements);
        }
        return elements;
    }

    public Integer parseDurationMinutes(String text) {
        DurationParsed parsed = parseDuration(text == null ? "" : text.replaceAll("\\s+", ""));
        return parsed == null ? null : parsed.minutes();
    }

    public List<Question> nextQuestions(TriageElements elements) {
        DepartmentMapping mapping = mappingProvider.get();
        List<Question> missing = new ArrayList<>();

        if (elements.getSymptoms().isEmpty()) {
            missing.add(new Question(FIELD_SYMPTOM,
                    "请再描述一下最主要的不适部位和感觉，例如“上腹隐痛”“右侧头痛”。"));
        }
        boolean askLocation = elements.getSymptoms().stream()
                .map(code -> findSymptom(mapping, code))
                .anyMatch(def -> def != null && def.askLocation());
        if (askLocation && isBlank(elements.getLocation())) {
            missing.add(new Question(FIELD_LOCATION,
                    "不舒服的具体部位在哪里？例如胸口、上腹、头部或腰部。"));
        }
        if (isBlank(elements.getDuration())) {
            missing.add(new Question(FIELD_DURATION,
                    "这种情况持续多久了？例如两小时、两天或一周。"));
        }
        if (isBlank(elements.getAccompanying())) {
            missing.add(new Question(FIELD_ACCOMPANYING,
                    "有没有伴随其他症状？例如出冷汗、恶心、发热或气短；没有也可以直接说“没有”。"));
        }
        boolean askNature = elements.getSymptoms().stream()
                .map(code -> findSymptom(mapping, code))
                .anyMatch(def -> def != null && def.askNature());
        if (askNature && isBlank(elements.getNature())) {
            missing.add(new Question(FIELD_NATURE,
                    "这种不适是什么感觉？例如胀痛、刺痛、烧灼感或闷痛。"));
        }
        if (isBlank(elements.getTrigger())) {
            missing.add(new Question(FIELD_TRIGGER,
                    "什么情况下会加重或缓解？例如活动后、进食后、躺下或休息后。"));
        }
        if (isBlank(elements.getHistory())) {
            missing.add(new Question(FIELD_HISTORY,
                    "既往有高血压、糖尿病、心脏病等慢性病史吗？没有也可以直接说“没有”。"));
        }
        return missing.size() > 2 ? new ArrayList<>(missing.subList(0, 2)) : missing;
    }

    public String symptomName(String code) {
        DepartmentMapping.SymptomDef def = findSymptom(mappingProvider.get(), code);
        return def == null ? code : def.name();
    }

    public DepartmentMapping.SymptomDef findSymptom(DepartmentMapping mapping, String code) {
        return mapping.symptoms().stream()
                .filter(def -> def.code().equals(code))
                .findFirst()
                .orElse(null);
    }

    private void applyFieldFallback(String field, String text, TriageElements elements) {
        boolean negative = isNegative(text);
        switch (field) {
            case FIELD_LOCATION -> {
                if (isBlank(elements.getLocation())) {
                    elements.setLocation(shorten(text));
                }
            }
            case FIELD_DURATION -> {
                if (isBlank(elements.getDuration())) {
                    if (text.contains("几")) {
                        elements.setDuration("数天");
                        elements.setDurationMinutes(3 * 24 * 60);
                    } else {
                        elements.setDuration(shorten(text));
                    }
                }
            }
            case FIELD_NATURE -> {
                if (isBlank(elements.getNature())) {
                    elements.setNature(negative ? "无" : shorten(text));
                }
            }
            case FIELD_TRIGGER -> {
                if (isBlank(elements.getTrigger())) {
                    elements.setTrigger(negative ? "无" : shorten(text));
                }
            }
            case FIELD_ACCOMPANYING -> {
                if (isBlank(elements.getAccompanying())) {
                    elements.setAccompanying(negative ? "无" : shorten(text));
                }
            }
            case FIELD_HISTORY -> {
                if (isBlank(elements.getHistory())) {
                    elements.setHistory(negative ? "无" : shorten(text));
                }
            }
            case FIELD_SYMPTOM -> {
                // 症状未识别时保留问题，不写入噪声
            }
            default -> {
            }
        }
    }

    private String firstPositive(String text, List<String> keywords) {
        if (keywords == null) {
            return null;
        }
        for (String keyword : keywords) {
            if (TextMatcher.containsPositive(text, keyword)) {
                return keyword;
            }
        }
        return null;
    }

    private List<String> allPositive(String text, List<String> keywords) {
        List<String> result = new ArrayList<>();
        if (keywords == null) {
            return result;
        }
        for (String keyword : keywords) {
            if (TextMatcher.containsPositive(text, keyword) && !result.contains(keyword)) {
                result.add(keyword);
            }
        }
        // “出冷汗”与“冷汗”同时命中时只保留更具体的表述，避免理由重复。
        result.removeIf(keyword -> result.stream()
                .anyMatch(other -> !other.equals(keyword) && other.contains(keyword)));
        return result;
    }

    private String merge(String existing, List<String> additions) {
        Set<String> values = new LinkedHashSet<>();
        if (existing != null && !existing.isBlank() && !"无".equals(existing)) {
            for (String part : existing.split("[、,，]")) {
                if (!part.isBlank()) {
                    values.add(part);
                }
            }
        }
        values.addAll(additions);
        return String.join("、", values);
    }

    private boolean isNegative(String text) {
        return text.equals("无") || text.equals("没") || text.equals("没有")
                || text.startsWith("没有") || text.startsWith("无其他")
                || text.startsWith("否认") || text.startsWith("未出现");
    }

    private String shorten(String text) {
        return text.length() > 60 ? text.substring(0, 60) : text;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private DurationParsed parseDuration(String text) {
        if (text.isEmpty()) {
            return null;
        }
        if (text.contains("好几天") || text.contains("几天")) {
            return new DurationParsed("数天", 3 * 24 * 60);
        }
        if (text.contains("几周")) {
            return new DurationParsed("数周", 3 * 7 * 24 * 60);
        }
        if (text.contains("几个月")) {
            return new DurationParsed("数月", 3 * 30 * 24 * 60);
        }
        if (text.contains("昨天")) {
            return new DurationParsed("1天", 24 * 60);
        }
        if (text.contains("前天")) {
            return new DurationParsed("2天", 2 * 24 * 60);
        }
        Matcher matcher = DURATION_PATTERN.matcher(text);
        if (!matcher.find()) {
            return null;
        }
        String numberText = matcher.group(1);
        String unit = matcher.group(2);
        double number;
        boolean half = "半".equals(numberText);
        if (half) {
            number = 0.5;
        } else {
            Double parsed = parseNumber(numberText);
            if (parsed == null) {
                return null;
            }
            number = parsed;
        }
        int minutes = switch (unit) {
            case "分钟" -> (int) Math.round(number);
            case "小时", "钟头" -> (int) Math.round(number * 60);
            case "天", "日" -> (int) Math.round(number * 24 * 60);
            case "周", "星期" -> (int) Math.round(number * 7 * 24 * 60);
            case "个月", "月" -> (int) Math.round(number * 30 * 24 * 60);
            case "年" -> (int) Math.round(number * 365 * 24 * 60);
            default -> 0;
        };
        return new DurationParsed(formatLabel(number, unit, half), minutes);
    }

    private String formatLabel(double number, String unit, boolean half) {
        String amount = number == Math.floor(number)
                ? String.valueOf((long) number)
                : String.valueOf(number);
        if (half) {
            return switch (unit) {
                case "分钟" -> "30分钟";
                case "小时", "钟头" -> "半小时";
                case "天", "日" -> "半天";
                case "周", "星期" -> "半周";
                case "个月", "月" -> "半个月";
                case "年" -> "半年";
                default -> "半天";
            };
        }
        return amount + unit;
    }

    private Double parseNumber(String text) {
        try {
            return Double.parseDouble(text);
        } catch (NumberFormatException ignored) {
            int value = chineseToInt(text);
            return value > 0 ? (double) value : null;
        }
    }

    private int chineseToInt(String text) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        if (text.contains("十")) {
            String[] parts = text.split("十", -1);
            int tens = parts[0].isEmpty() ? 1 : digit(parts[0].charAt(0));
            int ones = parts.length > 1 && !parts[1].isEmpty() ? digit(parts[1].charAt(0)) : 0;
            return tens * 10 + ones;
        }
        return digit(text.charAt(0));
    }

    private int digit(char ch) {
        return switch (ch) {
            case '一' -> 1;
            case '二', '两' -> 2;
            case '三' -> 3;
            case '四' -> 4;
            case '五' -> 5;
            case '六' -> 6;
            case '七' -> 7;
            case '八' -> 8;
            case '九' -> 9;
            case '十' -> 10;
            default -> 0;
        };
    }

    private record DurationParsed(String label, int minutes) {
    }
}
