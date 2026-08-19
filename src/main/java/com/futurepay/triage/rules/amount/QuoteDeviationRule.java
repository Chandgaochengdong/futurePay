package com.futurepay.triage.rules.amount;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OnRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.QuoteEvaluation;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-QUOTE-003：报价<b>尚未过期</b>但与当前中间价偏离超过 1% → 重新报价。
 *
 * <p>这条规则不是从 policy 读出来的，是<b>不变量测试逼出来的</b>（见 DECISIONS.md D-16）。
 * policy 只在「报价过期」的分支里要求重算，隐含假设未过期的报价内部一致。
 * 随机样本证伪了这个假设：一单收了 990.73 USD 法币、报价却是 570,789 ETH（约 20 亿美元），
 * 报价没过期，于是所有业务规则都放它过去，只有铁律闸门拦住 —— 表现为引擎故障而不是业务结论。
 *
 * <p>为什么阈值同样取 1%：这不是滑点问题而是铁律 1 的问题。放出超过收到的价值，
 * policy 唯一授权的例外就是滑点条款给的 1%。超过它就不该自动放行，
 * 无论报价时间戳有没有到期。
 *
 * <p>为什么判 REQUOTE 而不是上报合规：一个偏离过大的未过期报价，最可能的原因是
 * 定价服务故障或数据被改写，处理动作就是重新定价，归属运维。
 */
public final class QuoteDeviationRule implements Rule {

    @Override
    public String ruleId() {
        return "R-QUOTE-003";
    }

    @Override
    public String policyRef() {
        return "铁律 1 + 金额、报价、滑点（policy 未覆盖：未过期报价的一致性）";
    }

    @Override
    public Outcome outcome() {
        return Outcome.REQUOTE;
    }

    /**
     * 只作用于入金。
     *
     * <p>出金的报价重算需要 policy 未定义的手续费率（DECISIONS D-5），
     * 强行按 1% 去比会把手续费误判成滑点 —— 实测会让 O-004 / O-009 误报。
     */
    @Override
    public boolean appliesTo(Order order) {
        return order instanceof OnRampOrder;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        QuoteEvaluation quote = facts.quote();
        // 过期分支已由 R-QUOTE-001 / R-QUOTE-002 完整覆盖，这里只管未过期的。
        if (!quote.present() || quote.expired() || quote.withinTolerance()) {
            return Optional.empty();
        }
        if (quote.deviationPct() == null) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("expired", false);
        observed.put("fair_outbound_amount", quote.fairOutboundAmount() == null
                ? null : quote.fairOutboundAmount().toPlainString());
        observed.put("deviation_pct", quote.deviationPct().toPlainString());
        observed.put("tolerance_pct", "1.0");
        observed.put("policy_gap", true);
        return Optional.of(hit(
                "报价尚未过期，但与当前中间价偏离 " + quote.deviationPct().toPlainString()
                        + "%，超出 1% 容忍，按原报价放款会放出多于已确认收到的价值，必须重新报价",
                observed));
    }
}
