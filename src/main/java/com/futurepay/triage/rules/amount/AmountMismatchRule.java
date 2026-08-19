package com.futurepay.triage.rules.amount;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OffRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-AMT-001：到账金额与报价金额不符（少付或多付）→ 不自动完成，转运维。
 *
 * <p>policy 给了三个处理方向（重新报价 / 部分处理 / 退款），本项目<b>不做自动部分放款</b>，
 * 见 DECISIONS.md D-13：把 600 换算成法币必须先引入一个 policy 里不存在的费率，
 * 等于先编造一个权威数据外的数字，再拿它去真的动钱。代码里不存在这条路径，
 * 铁律 1 就不可能因换算写错而被破。
 */
public final class AmountMismatchRule implements Rule {

    @Override
    public String ruleId() {
        return "R-AMT-001";
    }

    @Override
    public String policyRef() {
        return "金额、报价、滑点 第 1 条";
    }

    @Override
    public Outcome outcome() {
        return Outcome.OPS_RECOVERY;
    }

    @Override
    public boolean appliesTo(Order order) {
        return order instanceof OffRampOrder;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        if (!(facts.order() instanceof OffRampOrder order)) {
            return Optional.empty();
        }
        Deposit deposit = order.deposit();
        BigDecimal quoted = order.quotedCryptoAmount();
        if (deposit == null || deposit.observedAmount() == null || quoted == null || quoted.signum() == 0) {
            return Optional.empty();
        }

        BigDecimal observedAmount = deposit.observedAmount();
        BigDecimal delta = observedAmount.subtract(quoted);
        BigDecimal relative = delta.abs().divide(quoted.abs(), MathContext.DECIMAL64);
        if (relative.compareTo(PolicyConstants.AMOUNT_MATCH_RELATIVE_TOLERANCE) <= 0) {
            return Optional.empty();
        }

        boolean underpaid = delta.signum() < 0;
        BigDecimal deltaPct = delta.divide(quoted, MathContext.DECIMAL64)
                .multiply(BigDecimal.valueOf(100))
                .setScale(3, RoundingMode.HALF_UP);

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("quoted_crypto_amount", quoted.stripTrailingZeros().toPlainString());
        observed.put("observed_amount", observedAmount.stripTrailingZeros().toPlainString());
        observed.put("delta_pct", deltaPct.toPlainString());
        observed.put("direction", underpaid ? "underpaid" : "overpaid");
        return Optional.of(hit(
                (underpaid ? "少付" : "多付") + "：到账 " + observedAmount.stripTrailingZeros().toPlainString()
                        + " " + order.asset() + " 与报价 " + quoted.stripTrailingZeros().toPlainString()
                        + " 不符（" + deltaPct.toPlainString() + "%），不自动完成，转运维处理",
                observed));
    }
}
