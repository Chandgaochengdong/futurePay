package com.futurepay.triage.model;

/**
 * 提币的余额核验状态。
 *
 * <p>三态而非布尔，见 DECISIONS.md D-7：materials 里没有任何钱包余额数据，
 * 所以真实结果是 UNAVAILABLE。铁律 1 要求「不知道有没有确认」与「没确认」同等对待，
 * 因此 UNAVAILABLE 在 IronLawGate 层面禁止放行 —— 缺数据默认通过是这类系统最典型的破法。
 */
public enum BalanceCheck {
    VERIFIED,
    INSUFFICIENT,
    UNAVAILABLE
}
