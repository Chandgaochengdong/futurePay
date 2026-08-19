package com.futurepay.triage.model;

/**
 * 决定由谁接手。
 *
 * <p>与 {@link Outcome} 拆成两个维度，见 DECISIONS.md D-4：
 * 避免 HOLD_FOR_COMPLIANCE / HOLD_FOR_OPS 这类组合爆炸的枚举。
 */
public enum Route {
    AUTO("auto"),
    OPS("ops"),
    COMPLIANCE("compliance");

    private final String wireName;

    Route(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
