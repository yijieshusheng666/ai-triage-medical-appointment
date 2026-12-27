package com.aitriage.ai;

import java.util.regex.Pattern;

public final class TextMatcher {

    private static final Pattern NEGATION_BEFORE = Pattern.compile(".*(没有|否认|不伴|未出现|不是|并非)[^，。！？；,;!?但却\\s]{0,3}$");

    private TextMatcher() {
    }

    /**
     * 关键词正向匹配：若关键词前 5 个字内存在否定词，则不计为命中。
     * 例如“没有胸痛”不会命中“胸痛”，“胸痛不缓解”仍会命中“胸痛”。
     */
    public static boolean containsPositive(String text, String keyword) {
        if (text == null || keyword == null || keyword.isEmpty()) {
            return false;
        }
        int index = text.indexOf(keyword);
        while (index >= 0) {
            int from = Math.max(0, index - 5);
            String before = text.substring(from, index);
            boolean negated = before.endsWith("无") || NEGATION_BEFORE.matcher(before).matches();
            if (!negated) {
                return true;
            }
            index = text.indexOf(keyword, index + 1);
        }
        return false;
    }
}
