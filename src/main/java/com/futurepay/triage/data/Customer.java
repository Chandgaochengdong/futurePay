package com.futurepay.triage.data;

import com.futurepay.triage.config.PolicyConstants;
import java.math.BigDecimal;

/** customers.json 的一条记录。权威来源，不推断其中没有的信息。 */
public record Customer(
        String id,
        String name,
        int kycTier,
        BigDecimal monthlyLimitUsd,
        String verifiedBankName,
        String status) {

    public boolean isActive() {
        return PolicyConstants.CUSTOMER_STATUS_ACTIVE.equals(status);
    }
}
