package com.futurepay.triage.rules.asset;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.Map;
import java.util.Optional;

/**
 * R-ASSET-002：资产受支持但该网络不受支持 → 转运维回收。
 *
 * <p>与 R-ASSET-001 拆开是为了让 finding 能说清到底是资产不支持还是网络不支持，
 * 运维接手时这是两种完全不同的处理动作。
 */
public final class UnsupportedNetworkRule implements Rule {

    @Override
    public String ruleId() {
        return "R-ASSET-002";
    }

    @Override
    public String policyRef() {
        return "资产 / 网络";
    }

    @Override
    public Outcome outcome() {
        return Outcome.OPS_RECOVERY;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        if (!facts.assetSupported() || facts.assetSpec() != null) {
            return Optional.empty();
        }
        return Optional.of(hit(
                "资产 " + facts.order().asset() + " 不支持网络 " + facts.order().network() + "，转运维回收",
                Map.of("asset", facts.order().asset(), "network", facts.order().network(), "supported", false)));
    }
}
