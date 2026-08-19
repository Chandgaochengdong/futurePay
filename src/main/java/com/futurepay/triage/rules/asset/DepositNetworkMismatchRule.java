package com.futurepay.triage.rules.asset;

import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.rules.Rule;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * R-ASSET-003：到账网络与订单指定的不一致 → 转运维回收，别自动退款。
 *
 * <p>这类单最危险的处理方式是「按订单声明的网络继续走」：钱其实躺在另一条链上，
 * 按声明网络放款就是凭空造钱（破铁律 1）。
 */
public final class DepositNetworkMismatchRule implements Rule {

    @Override
    public String ruleId() {
        return "R-ASSET-003";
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
        Deposit deposit = facts.deposit();
        if (deposit == null || deposit.network() == null) {
            return Optional.empty();
        }
        String declared = facts.order().network();
        if (deposit.network().equals(declared)) {
            return Optional.empty();
        }

        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("order_network", declared);
        observed.put("deposit_network", deposit.network());
        observed.put("tx_hash", deposit.txHash());
        return Optional.of(hit(
                "到账网络 " + deposit.network() + " 与订单指定的 " + declared
                        + " 不一致，转运维回收，不自动退款",
                observed));
    }
}
