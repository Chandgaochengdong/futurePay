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
 * R-QUOTE-001：报价已过期但重算后仍在 1% 滑点容忍内 → 允许按原价走。
 *
 * <p>这是一条<b>信息性规则</b>：outcome 为 COMPLETE（severity 0），不阻塞放行，
 * 但会在审计记录里留下「这单是按一个已过期的报价放的，当时重算偏离 X%」。
 * 没有这条记录，事后无法解释为什么一个过期报价被放行了。
 */
public final class ExpiredQuoteWithinToleranceRule implements Rule {

    @Override
    public String ruleId() {
        return "R-QUOTE-001";
    }

    @Override
    public String policyRef() {
        return "金额、报价、滑点 第 2 条";
    }

    @Override
    public Outcome outcome() {
        return Outcome.COMPLETE;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        QuoteEvaluation quote = facts.quote();
        if (!quote.present() || !quote.expired() || !quote.withinTolerance()) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("informational", true);
        observed.put("fair_outbound_amount", quote.fairOutboundAmount() == null
                ? null : quote.fairOutboundAmount().toPlainString());
        observed.put("deviation_pct", quote.deviationPct() == null ? null : quote.deviationPct().toPlainString());
        return Optional.of(hit(
                "报价已过期，但按当前中间价重算偏离 "
                        + (quote.deviationPct() == null ? "0" : quote.deviationPct().toPlainString())
                        + "% 在 1% 容忍内，允许按原价执行",
                observed));
    }
}
