package com.futurepay.triage.rules.customer;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.Customer;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.Map;
import java.util.Optional;

/** R-CUST-002：只处理 status 为 active 的客户，其他状态 → 上报。 */
public final class CustomerNotActiveRule implements Rule {

    @Override
    public String ruleId() {
        return "R-CUST-002";
    }

    @Override
    public String policyRef() {
        return "限额与 KYC 第 2 条";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        Customer customer = facts.customer();
        if (customer == null || customer.isActive()) {
            return Optional.empty();
        }
        return Optional.of(hit(
                "客户 " + customer.id() + " 状态为 " + customer.status()
                        + "，非 " + PolicyConstants.CUSTOMER_STATUS_ACTIVE + "，不自动处理",
                Map.of("customer_id", customer.id(), "status", customer.status())));
    }
}
