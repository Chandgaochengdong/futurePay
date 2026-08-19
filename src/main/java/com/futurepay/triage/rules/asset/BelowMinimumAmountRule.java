package com.futurepay.triage.rules.asset;

import com.futurepay.triage.data.AssetSpec;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-ASSET-004：低于 assets.json 的最小金额 → 转运维回收。
 *
 * <p><b>policy 在这里明确留白</b>，本项目取 OPS_RECOVERY 而不是自动退款，理由见 DECISIONS.md D-6：
 * dust 金额可能连链上手续费都不够，自动退款反而制造净损失，而且退款本身是动钱。
 * 留白处选「交给人」永远可辩护；选「自动动钱」需要授权，而 policy 没给。
 */
public final class BelowMinimumAmountRule implements Rule {

    @Override
    public String ruleId() {
        return "R-ASSET-004";
    }

    @Override
    public String policyRef() {
        return "金额、报价、滑点（最小金额，policy 留白）";
    }

    @Override
    public Outcome outcome() {
        return Outcome.OPS_RECOVERY;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        AssetSpec spec = facts.assetSpec();
        BigDecimal amount = facts.order().nominalCryptoAmount();
        if (spec == null || amount == null) {
            return Optional.empty();
        }
        if (amount.compareTo(spec.minAmount()) >= 0) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("amount", amount.stripTrailingZeros().toPlainString());
        observed.put("min_amount", spec.minAmount().toPlainString());
        observed.put("asset", spec.asset());
        observed.put("network", spec.network());
        observed.put("policy_gap", true);
        return Optional.of(hit(
                "金额 " + amount.stripTrailingZeros().toPlainString() + " 低于 " + spec.asset() + "/"
                        + spec.network() + " 最小金额 " + spec.minAmount().toPlainString()
                        + "（policy 留白，本项目取转运维、不自动退款）",
                observed));
    }
}
