package com.futurepay.triage.config;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * 铁律 1 的金额算术，被<b>规则层与闸门层共用</b>。
 *
 * <p>共用是刻意的：规则层负责产出「人能看懂的业务 finding」，闸门层负责「无论规则怎么写都不放款」。
 * 两层的判断口径必须完全一致，否则会出现规则放过、闸门抛异常的割裂
 * （表现为一堆本该有明确业务理由的单变成 ENGINE-FAULT）。
 */
public final class FundsArithmetic {

    private FundsArithmetic() {}

    /**
     * 允许的超出额度 = policy 授权的 1% 滑点容忍 + 1 美分表示噪声。
     *
     * <p>为什么铁律 1 需要一个容差，见 DECISIONS.md D-15：policy 的滑点条款与铁律 1 的
     * USD 等值读法按字面是冲突的，1% 是 policy 自己给出的例外额度。
     */
    public static BigDecimal allowanceUsd(BigDecimal confirmedUsd) {
        BigDecimal base = confirmedUsd == null ? BigDecimal.ZERO : confirmedUsd.abs();
        return base.multiply(PolicyConstants.SLIPPAGE_TOLERANCE_PCT)
                .divide(BigDecimal.valueOf(100), MathContext.DECIMAL64)
                .add(PolicyConstants.IRON_LAW_EPSILON_USD);
    }

    /** 拟放出金额是否超过已确认到账金额（含授权容差）。null 的拟放出金额视为「算不出来」= 超出。 */
    public static boolean exceedsConfirmed(BigDecimal proposedUsd, BigDecimal confirmedUsd) {
        if (proposedUsd == null) {
            return true;
        }
        BigDecimal confirmed = confirmedUsd == null ? BigDecimal.ZERO : confirmedUsd;
        return proposedUsd.compareTo(confirmed.add(allowanceUsd(confirmed))) > 0;
    }
}
