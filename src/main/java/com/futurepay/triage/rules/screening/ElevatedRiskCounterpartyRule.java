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

/** R-SCREEN-002：类别 mixer / darknet，或风险分 70-89 → 挂起，上报合规。 */
public final class ElevatedRiskCounterpartyRule implements Rule {

    @Override
    public String ruleId() {
        return "R-SCREEN-002";
    }

    @Override
    public String policyRef() {
        return "筛查（地址风险）第 2 条";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        AddressRisk risk = facts.counterpartyRisk();
        if (risk == null) {
            return Optional.empty();
        }
        boolean elevatedCategory = risk.isElevatedCategory();
        boolean inScoreBand = risk.riskScore() >= PolicyConstants.RISK_SCORE_ESCALATE_THRESHOLD
                && risk.riskScore() < PolicyConstants.RISK_SCORE_FREEZE_THRESHOLD;
        if (!elevatedCategory && !inScoreBand) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("address", risk.address());
        observed.put("category", risk.category());
        observed.put("risk_score", risk.riskScore());
        observed.put("matched_on", elevatedCategory ? "category=" + risk.category()
                : PolicyConstants.RISK_SCORE_ESCALATE_THRESHOLD + "<=risk_score<" + PolicyConstants.RISK_SCORE_FREEZE_THRESHOLD);
        return Optional.of(hit(
                "对手方地址 " + risk.address() + " 风险偏高（category=" + risk.category()
                        + ", risk_score=" + risk.riskScore() + "），挂起并上报合规",
                observed));
    }
}
