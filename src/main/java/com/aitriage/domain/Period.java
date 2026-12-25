package com.aitriage.domain;

public enum Period {
    AM, PM;

    public String getLabel() {
        return this == AM ? "上午" : "下午";
    }
}
