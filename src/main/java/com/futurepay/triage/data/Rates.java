package com.futurepay.triage.data;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Map;
import java.util.Optional;

/** reference_rates.json：当前中间价。用于限额换算、旅行规则门槛、过期报价重算。 */
public record Rates(Map<String, BigDecimal> midRates) {

    public Rates {
        midRates = Map.copyOf(midRates);
    }

    /** 该资产兑 USD 的中间价，缺失时返回空 —— 缺失不等于 0，调用方必须显式处理。 */
    public Optional<BigDecimal> usdRate(String asset) {
        return Optional.ofNullable(midRates.get(asset + "/USD"));
    }

    /** 把某资产金额换算成 USD 等值；无汇率或无金额时返回空。 */
    public Optional<BigDecimal> toUsd(String asset, BigDecimal amount) {
        if (amount == null) {
            return Optional.empty();
        }
        return usdRate(asset).map(rate -> amount.multiply(rate, MathContext.DECIMAL64));
    }

    /** 用当前中间价算出 given USD 应得的资产数量；无汇率时返回空。 */
    public Optional<BigDecimal> fairCryptoAmount(String asset, BigDecimal usdAmount) {
        if (usdAmount == null) {
            return Optional.empty();
        }
        return usdRate(asset)
                .filter(rate -> rate.signum() != 0)
                .map(rate -> usdAmount.divide(rate, MathContext.DECIMAL64));
    }
}
