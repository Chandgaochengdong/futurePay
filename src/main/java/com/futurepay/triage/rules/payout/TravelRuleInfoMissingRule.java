package com.futurepay.triage.rules.payout;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.model.Counterparty;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.WithdrawalOrder;
import com.futurepay.triage.rules.Rule;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-TRAVEL-001：与另一家 VASP 之间、金额达到 1,000 美元等值及以上的转账缺失发起方 /
 * 受益方信息 → 挂起，上报。
 *
 * <p>vasp_name 为字面 "unknown" 也算信息缺失：一个叫不出名字的 VASP 无法完成旅行规则要求的
 * 对手方尽调，把它当成「有名字」是自欺。
 */
public final class TravelRuleInfoMissingRule implements Rule {

    @Override
    public String ruleId() {
        return "R-TRAVEL-001";
    }

    @Override
    public String policyRef() {
        return "旅行规则（Travel Rule）";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public boolean appliesTo(Order order) {
        return order instanceof WithdrawalOrder;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        if (!(facts.order() instanceof WithdrawalOrder order)) {
            return Optional.empty();
        }
        Counterparty counterparty = order.counterparty();
        BigDecimal usd = facts.usdValue();
        if (counterparty == null || !counterparty.isVasp() || usd == null) {
            return Optional.empty();
        }
        if (usd.compareTo(PolicyConstants.TRAVEL_RULE_THRESHOLD_USD) < 0) {
            return Optional.empty();
        }

        boolean beneficiaryMissing = !counterparty.beneficiaryInfoPresent();
        boolean vaspNameMissing = !counterparty.hasUsableVaspName();
        if (!beneficiaryMissing && !vaspNameMissing) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("is_vasp", true);
        observed.put("vasp_name", counterparty.vaspName());
        observed.put("beneficiary_info_present", counterparty.beneficiaryInfoPresent());
        observed.put("value_usd", usd.stripTrailingZeros().toPlainString());
        observed.put("threshold_usd", PolicyConstants.TRAVEL_RULE_THRESHOLD_USD.toPlainString());
        return Optional.of(hit(
                "VASP 间转账 " + usd.stripTrailingZeros().toPlainString() + " USD 达到旅行规则门槛，但"
                        + (beneficiaryMissing ? "缺受益方信息" : "")
                        + (beneficiaryMissing && vaspNameMissing ? "、" : "")
                        + (vaspNameMissing ? "VASP 名称不可用" : "")
                        + "，挂起并上报",
                observed));
    }
}
