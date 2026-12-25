package com.aitriage.domain;

public enum Urgency {
    EMERGENCY("急诊", "立即前往急诊或拨打急救电话"),
    URGENT("尽快就诊", "建议二十四至四十八小时内就诊"),
    NORMAL("普通门诊", "可按正常流程预约");

    private final String label;
    private final String advice;

    Urgency(String label, String advice) {
        this.label = label;
        this.advice = advice;
    }

    public String getLabel() {
        return label;
    }

    public String getAdvice() {
        return advice;
    }

    public static Urgency max(Urgency a, Urgency b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return a.ordinal() <= b.ordinal() ? a : b;
    }
}
