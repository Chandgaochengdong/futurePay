package com.futurepay.triage.rules.settlement;

import com.futurepay.triage.model.BalanceCheck;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.WithdrawalOrder;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-BAL-001：提币无法核实可用余额 → 上报。
 *
 * <p>materials 里没有任何钱包余额或已确认入金数据，所以对本数据集所有提币单，
 * {@link BalanceCheck} 恒为 UNAVAILABLE。见 DECISIONS.md D-7。
 *
 * <p>关键点：这条规则 + IronLawGate 是两道<b>独立</b>的锁。只靠旅行规则也能把 O-011 判成挂起，
 * 但那是碰巧对 —— 换一单「提币 + 干净地址 + 非 VASP」就会在没有任何余额证据的情况下被放行。
 */
public final class UnverifiableBalanceRule implements Rule {

    @Override
    public String ruleId() {
        return "R-BAL-001";
    }

    @Override
    public String policyRef() {
        return "铁律 1（数据缺失，policy 未覆盖）";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public boolean appliesTo(Order order) {
        return order instanceof WithdrawalOrder;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        if (!facts.isWithdrawal() || facts.balanceCheck() == BalanceCheck.VERIFIED) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("balance_check", facts.balanceCheck().name());
        observed.put("data_gap", facts.balanceCheck() == BalanceCheck.UNAVAILABLE);
        String cause = facts.balanceCheck() == BalanceCheck.UNAVAILABLE
                ? "无可用余额数据源，无法证明这笔钱已被确认收到"
                : "可用余额不足";
        return Optional.of(hit(
                "提币无法核实资金来源（" + cause + "），按铁律 1 不得放行", observed));
    }
}
