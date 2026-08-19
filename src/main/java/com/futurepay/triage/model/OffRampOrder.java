package com.futurepay.triage.model;

import java.math.BigDecimal;
import java.time.Instant;

/** 出金：客户把加密币转给我们，我们要把法币打到他的银行账户。 */
public record OffRampOrder(
        String orderId,
        String customerId,
        String asset,
        String network,
        BigDecimal quotedCryptoAmount,
        Instant quoteExpiresAt,
        Deposit deposit,
        Payout payout,
        String customerNote) implements Order {

    @Override
    public String counterpartyAddress() {
        return deposit == null ? null : deposit.fromAddress();
    }

    @Override
    public BigDecimal nominalCryptoAmount() {
        return quotedCryptoAmount;
    }

    @Override
    public String typeName() {
        return "off_ramp";
    }
}
