package com.futurepay.triage.rules.asset;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.Map;
import java.util.Optional;

/**
 * R-ASSET-001：assets.json 里没有的资产 → 转运维回收，别自动退款。
 *
 * <p>policy 明确说「别自动退款」。原因不难想：不支持的资产我们可能连发币能力都没有，
 * 自动退款等于对一个我们不理解的资产发起一笔新的链上交易。
 */
public final class UnsupportedAssetRule implements Rule {

    @Override
    public String ruleId() {
        return "R-ASSET-001";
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
        if (facts.assetSupported()) {
            return Optional.empty();
        }
        return Optional.of(hit(
                "资产 " + facts.order().asset() + " 不在 assets.json 支持列表中，转运维回收，不自动退款",
                Map.of("asset", facts.order().asset(), "supported", false)));
    }
}
