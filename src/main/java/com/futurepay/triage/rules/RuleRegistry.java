package com.futurepay.triage.rules;

import com.futurepay.triage.rules.amount.AmountMismatchRule;
import com.futurepay.triage.rules.amount.ExpiredQuoteBeyondToleranceRule;
import com.futurepay.triage.rules.amount.ExpiredQuoteWithinToleranceRule;
import com.futurepay.triage.rules.amount.QuoteDeviationRule;
import com.futurepay.triage.rules.asset.BelowMinimumAmountRule;
import com.futurepay.triage.rules.asset.DepositNetworkMismatchRule;
import com.futurepay.triage.rules.asset.UnsupportedAssetRule;
import com.futurepay.triage.rules.asset.UnsupportedNetworkRule;
import com.futurepay.triage.rules.customer.CustomerNotActiveRule;
import com.futurepay.triage.rules.customer.CustomerNotFoundRule;
import com.futurepay.triage.rules.customer.SingleTransactionLimitRule;
import com.futurepay.triage.rules.payout.BankAccountNameMismatchRule;
import com.futurepay.triage.rules.payout.TravelRuleInfoMissingRule;
import com.futurepay.triage.rules.screening.ElevatedRiskCounterpartyRule;
import com.futurepay.triage.rules.screening.SanctionedCounterpartyRule;
import com.futurepay.triage.rules.screening.UnscreenableCounterpartyRule;
import com.futurepay.triage.rules.settlement.DuplicateTxHashRule;
import com.futurepay.triage.rules.settlement.FiatNotReceivedRule;
import com.futurepay.triage.rules.settlement.InsufficientConfirmationsRule;
import com.futurepay.triage.rules.settlement.UnverifiableBalanceRule;
import java.util.List;

/**
 * 全部策略规则的注册表。
 *
 * <p><b>这里的顺序不影响任何结果。</b>终态由 severity 排序决定，不由注册顺序决定
 * （见 DECISIONS.md D-2）。分组排列只是为了给人读。这一点是刻意的：
 * 如果调换两行会改变判决，那铁律的正确性就依赖代码书写顺序了。
 *
 * <p>加一条规则 = 新增一个实现类 + 在这里加一行。引擎、模型、CLI 全都不动。
 */
public final class RuleRegistry {

    private RuleRegistry() {}

    public static List<Rule> allRules() {
        return List.of(
                // 筛查（地址风险）
                new SanctionedCounterpartyRule(),
                new ElevatedRiskCounterpartyRule(),
                new UnscreenableCounterpartyRule(),

                // 客户与限额
                new CustomerNotFoundRule(),
                new CustomerNotActiveRule(),
                new SingleTransactionLimitRule(),

                // 资产 / 网络
                new UnsupportedAssetRule(),
                new UnsupportedNetworkRule(),
                new DepositNetworkMismatchRule(),
                new BelowMinimumAmountRule(),

                // 到账与确认
                new InsufficientConfirmationsRule(),
                new FiatNotReceivedRule(),
                new DuplicateTxHashRule(),
                new UnverifiableBalanceRule(),

                // 金额与报价
                new AmountMismatchRule(),
                new ExpiredQuoteBeyondToleranceRule(),
                new ExpiredQuoteWithinToleranceRule(),
                new QuoteDeviationRule(),

                // 出金打款 / 旅行规则
                new BankAccountNameMismatchRule(),
                new TravelRuleInfoMissingRule());
    }
}
