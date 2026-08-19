package com.futurepay.triage.rules.payout;

import com.futurepay.triage.data.Customer;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OffRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Payout;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-BANK-001：账户持有人姓名与客户 verified_bank_name 不一致 → 第三方代付红旗，上报合规。
 *
 * <p>policy 允许「拒绝 / 上报合规」两种处理。本项目取上报而不新增 REJECT 终态，
 * 见 DECISIONS.md D-12：两者资金效果完全等价（都是不放款 + 需要人），
 * 只为「是否已结案」这个纯状态差异新增枚举值，会让后续每条规则都要做一次没有客观依据的选择。
 */
public final class BankAccountNameMismatchRule implements Rule {

    @Override
    public String ruleId() {
        return "R-BANK-001";
    }

    @Override
    public String policyRef() {
        return "出金打款";
    }

    @Override
    public Outcome outcome() {
        return Outcome.ESCALATE_COMPLIANCE;
    }

    @Override
    public boolean appliesTo(Order order) {
        return order instanceof OffRampOrder;
    }

    @Override
    public Optional<Finding> evaluate(OrderFacts facts) {
        Payout payout = facts.payout();
        Customer customer = facts.customer();
        if (payout == null || customer == null || customer.verifiedBankName() == null) {
            return Optional.empty();
        }
        if (customer.verifiedBankName().equals(payout.bankAccountName())) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("payout_bank_account_name", payout.bankAccountName());
        observed.put("verified_bank_name", customer.verifiedBankName());
        observed.put("flag", "third_party_payment");
        return Optional.of(hit(
                "打款账户持有人「" + payout.bankAccountName() + "」与客户已验证户名「"
                        + customer.verifiedBankName() + "」不一致，第三方代付红旗，上报合规",
                observed));
    }
}
