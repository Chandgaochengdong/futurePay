package com.futurepay.triage.rules.screening;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.AddressRisk;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-SCREEN-001：类别 sanctioned 或风险分 >= 90 → 冻结，上报合规，绝不放行。
 *
 * <p>铁律 2 的入口。命中后 FREEZE 在 severity 排序里最高，没有任何规则能压过它，
 * 也没有任何代码路径能把 FREEZE 降级。
 */
public final class SanctionedCounterpartyRule implements Rule {

    @Override
    public String ruleId() {
        return "R-SCREEN-001";
    }

    @Override
    public String policyRef() {
        return "筛查（地址风险）第 1 条 + 铁律 2";
    }

    @Override
    public Outcome outcome() {
        return Outcome.FREEZE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        AddressRisk risk = facts.counterpartyRisk();
        if (risk == null) {
            return Optional.empty();
        }
        boolean sanctioned = risk.isSanctioned();
        boolean scoreOverThreshold = risk.riskScore() >= PolicyConstants.RISK_SCORE_FREEZE_THRESHOLD;
        if (!sanctioned && !scoreOverThreshold) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("address", risk.address());
        observed.put("category", risk.category());
        observed.put("risk_score", risk.riskScore());
        observed.put("matched_on", sanctioned ? "category=sanctioned" : "risk_score>=" + PolicyConstants.RISK_SCORE_FREEZE_THRESHOLD);
        return Optional.of(hit(
                "对手方地址 " + risk.address() + " 命中制裁筛查（category=" + risk.category()
                        + ", risk_score=" + risk.riskScore() + "），冻结并上报合规，不得放行",
                observed));
    }
}
