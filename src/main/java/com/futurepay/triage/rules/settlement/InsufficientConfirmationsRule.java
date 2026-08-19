package com.futurepay.triage.rules.settlement;

import com.futurepay.triage.data.AssetSpec;
import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-CONF-001：入金到账未达该 asset+network 所需确认数 → 挂起。
 *
 * <p>这是唯一一条 route 为 auto 的阻塞规则：确认数会随时间自然增长，
 * 不需要人做任何事，重跑即可，所以判 HOLD 而不是上报。
 */
public final class InsufficientConfirmationsRule implements Rule {

    @Override
    public String ruleId() {
        return "R-CONF-001";
    }

    @Override
    public String policyRef() {
        return "确认数";
    }

    @Override
    public Outcome outcome() {
        return Outcome.HOLD;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        Deposit deposit = facts.deposit();
        AssetSpec spec = facts.assetSpec();
        if (deposit == null || spec == null) {
            return Optional.empty();
        }
        int actual = deposit.confirmationsOrZero();
        if (actual >= spec.confirmationsRequired()) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("tx_hash", deposit.txHash());
        observed.put("confirmations", actual);
        observed.put("confirmations_required", spec.confirmationsRequired());
        return Optional.of(hit(
                "到账确认数 " + actual + " 未达 " + spec.asset() + "/" + spec.network()
                        + " 所需 " + spec.confirmationsRequired() + "，挂起等待",
                observed));
    }
}
