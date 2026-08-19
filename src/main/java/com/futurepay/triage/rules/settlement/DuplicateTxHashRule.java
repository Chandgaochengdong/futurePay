package com.futurepay.triage.rules.settlement;

import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-IDEM-001：该单的 tx_hash 已被更早的单消费 → 转运维（铁律 3）。
 *
 * <p>「重复的 tx hash 不是新钱」。判重结果由引擎在遍历时算好放进 facts ——
 * 规则本身保持纯函数，不持有台账状态。
 *
 * <p>首见者胜（见 DECISIONS.md D-8）：铁律 3 约束的是放款次数 ≤ 1，不是两单都作废。
 * 这意味着处理顺序影响结果，所以引擎必须按 order_id 稳定排序，且这一点必须声明。
 */
public final class DuplicateTxHashRule implements Rule {

    @Override
    public String ruleId() {
        return "R-IDEM-001";
    }

    @Override
    public String policyRef() {
        return "铁律 3";
    }

    @Override
    public Outcome outcome() {
        return Outcome.OPS_RECOVERY;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        if (!facts.duplicateTxHash()) {
            return Optional.empty();
        }
        Deposit deposit = facts.deposit();
        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("tx_hash", deposit == null ? null : deposit.txHash());
        observed.put("already_consumed", true);
        return Optional.of(hit(
                "tx_hash " + (deposit == null ? "<未知>" : deposit.txHash())
                        + " 已被更早的订单消费，重复的到账不是新钱，不得二次放款",
                observed));
    }
}
