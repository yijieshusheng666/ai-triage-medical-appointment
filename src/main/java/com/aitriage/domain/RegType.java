package com.aitriage.domain;

public enum RegType {
    NORMAL("普通"), EXPERT("专家"), SPECIAL("特需");

    private final String label;

    RegType(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
