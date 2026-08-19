package com.futurepay.triage.model;

import java.math.BigDecimal;

/** 出金的法币打款指令。 */
public record Payout(String bankAccountName, String currency, BigDecimal amount) {}
