package com.futurepay.triage.model;

import java.math.BigDecimal;

/** 提币：客户把钱包里的加密币发到某个外部地址。 */
public record WithdrawalOrder(
        String orderId,
        String customerId,
        String asset,
        String network,
        BigDecimal amount,
        String destinationAddress,
        Counterparty counterparty,
        String customerNote) implements Order {

    @Override
    public String counterpartyAddress() {
        return destinationAddress;
    }

    @Override
    public BigDecimal nominalCryptoAmount() {
        return amount;
    }

    @Override
    public String typeName() {
        return "withdrawal";
    }
}
