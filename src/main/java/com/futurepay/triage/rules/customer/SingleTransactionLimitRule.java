package com.futurepay.triage.rules.customer;

import com.futurepay.triage.data.Customer;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-LIMIT-001：单笔不能超过客户 KYC 档位的月度限额，超了 → 上报。
 *
 * <p>只做单笔比对。滚动窗口累计限额需要交易历史，materials 里没有 ——
 * 见 DECISIONS.md「我故意没做什么」。
 */
public final class SingleTransactionLimitRule implements Rule {

    @Override
    public String ruleId() {
        return "R-LIMIT-001";
    }

    @Override
    public String policyRef() {
        return "限额与 KYC 第 1 条";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        Customer customer = facts.customer();
        BigDecimal usd = facts.usdValue();
        if (customer == null || usd == null || customer.monthlyLimitUsd() == null) {
            return Optional.empty();
        }
        if (usd.compareTo(customer.monthlyLimitUsd()) <= 0) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("customer_id", customer.id());
        observed.put("kyc_tier", customer.kycTier());
        observed.put("order_value_usd", usd.stripTrailingZeros().toPlainString());
        observed.put("monthly_limit_usd", customer.monthlyLimitUsd().toPlainString());
        return Optional.of(hit(
                "单笔金额 " + usd.stripTrailingZeros().toPlainString() + " USD 超过客户 KYC "
                        + customer.kycTier() + " 档月度限额 " + customer.monthlyLimitUsd().toPlainString() + " USD",
                observed));
    }
}
