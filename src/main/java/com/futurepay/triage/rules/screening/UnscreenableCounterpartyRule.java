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
 * R-SCREEN-003：地址查不到，或类别 unknown → 保守处理，挂起转人工。
 *
 * <p>「查不到」和「类别 unknown」在 policy 里是同一条，也应该是同一个结论：
 * 缺少风险信息不等于没有风险。
 */
public final class UnscreenableCounterpartyRule implements Rule {

    @Override
    public String ruleId() {
        return "R-SCREEN-003";
    }

    @Override
    public String policyRef() {
        return "筛查（地址风险）第 3 条";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        AddressRisk risk = facts.counterpartyRisk();
        String address = facts.order().counterpartyAddress();

        boolean notFound = risk == null;
        boolean unknownCategory = risk != null && risk.isUnknownCategory();
        if (!notFound && !unknownCategory) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("address", address == null ? "<缺失>" : address);
        observed.put("found_in_address_risk", !notFound);
        observed.put("category", risk == null ? null : risk.category());
        String cause = notFound
                ? (address == null ? "订单未提供可筛查的对手方地址" : "地址不在 address_risk.json 中")
                : "风险类别为 " + PolicyConstants.CATEGORY_UNKNOWN;
        return Optional.of(hit("无法完成地址筛查（" + cause + "），保守挂起转人工", observed));
    }
}
