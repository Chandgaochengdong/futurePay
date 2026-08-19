package com.futurepay.triage.model;

import java.math.BigDecimal;

/**
 * 一笔入方向到账。
 *
 * @param network 到账网络。可能为 null（订单没声明），非 null 时必须与订单声明的网络一致。
 */
public record Deposit(
        String txHash,
        String fromAddress,
        String network,
        Integer confirmations,
        BigDecimal observedAmount) {

    public int confirmationsOrZero() {
        return confirmations == null ? 0 : confirmations;
    }
}
