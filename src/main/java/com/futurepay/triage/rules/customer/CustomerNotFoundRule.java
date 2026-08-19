package com.futurepay.triage.rules.customer;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.Map;
import java.util.Optional;

/**
 * R-CUST-001：客户不在 customers.json 中 → 上报。
 *
 * <p>policy 没有明文写这一条（它只说「只处理 status 为 active 的客户」）。
 * 判给合规而非运维的理由见 DECISIONS.md：客户身份不明是合规问题，
 * 而且 policy 明令「别去推断里面没有的信息」—— 查不到就不能假设它是 active。
 */
public final class CustomerNotFoundRule implements Rule {

    @Override
    public String ruleId() {
        return "R-CUST-001";
    }

    @Override
    public String policyRef() {
        return "限额与 KYC（推论）+ 说明「别去推断里面没有的信息」";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        if (facts.customer() != null) {
            return Optional.empty();
        }
        return Optional.of(hit(
                "客户 " + facts.order().customerId() + " 不在 customers.json 中，身份与限额均无法核实",
                Map.of("customer_id", facts.order().customerId(), "found", false)));
    }
}
