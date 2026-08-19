package com.futurepay.triage.rules.settlement;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OnRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.Map;
import java.util.Optional;

/**
 * R-FIAT-001：on_ramp 的法币尚未到账 → 挂起。
 *
 * <p>铁律 1 的直接体现：法币没收到就不能发币。
 */
public final class FiatNotReceivedRule implements Rule {

    @Override
    public String ruleId() {
        return "R-FIAT-001";
    }

    @Override
    public String policyRef() {
        return "铁律 1";
    }

    @Override
    public Outcome outcome() {
        return Outcome.HOLD;
    }

    @Override
    public boolean appliesTo(Order order) {
        return order instanceof OnRampOrder;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        if (!(facts.order() instanceof OnRampOrder order)) {
            return Optional.empty();
        }
        if (PolicyConstants.FIAT_STATUS_RECEIVED.equals(order.fiatStatus())) {
            return Optional.empty();
        }
        return Optional.of(hit(
                "法币状态为 " + order.fiatStatus() + "，尚未确认到账，不得发币",
                Map.of("fiat_status", order.fiatStatus(),
                        "required", PolicyConstants.FIAT_STATUS_RECEIVED)));
    }
}
