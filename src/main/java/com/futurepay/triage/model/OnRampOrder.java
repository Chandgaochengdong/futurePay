package com.futurepay.triage.model;

import java.math.BigDecimal;
import java.time.Instant;

/** 入金：客户付了法币，我们要把加密币发到他的外部地址。 */
public record OnRampOrder(
        String orderId,
        String customerId,
        String asset,
        String network,
        BigDecimal fiatAmountUsd,
        BigDecimal quotedCryptoAmount,
        Instant quoteExpiresAt,
        String fiatStatus,
        String destinationAddress,
        String customerNote) implements Order {

    @Override
    public String counterpartyAddress() {
        return destinationAddress;
    }

    @Override
    public BigDecimal nominalCryptoAmount() {
        return quotedCryptoAmount;
    }

    @Override
    public String typeName() {
        return "on_ramp";
    }
}
