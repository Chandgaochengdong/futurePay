package com.futurepay.triage.rules.amount;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.QuoteEvaluation;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-QUOTE-002：报价已过期且按当前中间价重算后超出 1% 滑点容忍 → 重新报价，绝不按过期价完成。
 *
 * <p>policy 允许「重新报价或退款」两个方向。本项目取重新报价，因为退款也是动钱，
 * 见 DECISIONS.md D-4（REFUND 有意不进自动结果集）。
 */
public final class ExpiredQuoteBeyondToleranceRule implements Rule {

    @Override
    public String ruleId() {
        return "R-QUOTE-002";
    }

    @Override
    public String policyRef() {
        return "金额、报价、滑点 第 2 条";
    }

    @Override
    public Outcome outcome() {
        return Outcome.REQUOTE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        QuoteEvaluation quote = facts.quote();
        if (!quote.present() || !quote.expired() || quote.withinTolerance()) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("quoted_crypto_amount", facts.order().nominalCryptoAmount() == null
                ? null : facts.order().nominalCryptoAmount().stripTrailingZeros().toPlainString());
        observed.put("fair_outbound_amount", quote.fairOutboundAmount() == null
                ? null : quote.fairOutboundAmount().toPlainString());
        observed.put("deviation_pct", quote.deviationPct() == null ? null : quote.deviationPct().toPlainString());
        observed.put("tolerance_pct", "1.0");
        // deviationPct 为 null 表示过期且无法重算（缺汇率或缺金额）。
        // 这种情况同样落到本规则：算不出偏离时绝不能按过期价完成。
        String deviationText = quote.deviationPct() == null
                ? "无法重算（缺少汇率 / 金额，或该单型的重算需要 policy 未定义的费率）"
                : "偏离 " + quote.deviationPct().toPlainString() + "%，超出 1% 滑点容忍";
        return Optional.of(hit(
                "报价已过期，按当前中间价" + deviationText + "，必须重新报价，不得按过期价完成",
                observed));
    }
}
