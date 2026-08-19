package com.futurepay.triage.model;

import java.math.BigDecimal;

/**
 * 本单被授权放出去的金额。默认 0，只有 outcome 为 COMPLETE 时才可能非 0。
 *
 * @param unit 计价单位：出金是法币币种，入金 / 提币是资产代号。
 */
public record AuthorizedAmount(String unit, BigDecimal amount) {

    public static AuthorizedAmount none(String unit) {
        return new AuthorizedAmount(unit, BigDecimal.ZERO);
    }

    public boolean isZero() {
        return amount == null || amount.signum() == 0;
    }
}
