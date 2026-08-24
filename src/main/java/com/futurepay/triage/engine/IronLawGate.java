package com.futurepay.triage.engine;

import com.futurepay.triage.config.FundsArithmetic;
import com.futurepay.triage.model.AuthorizedAmount;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Verdict;
import java.math.BigDecimal;

/**
 * 三条铁律的最终闸门。放在规则之后、输出之前，检查的是<b>判决本身</b>而不是订单。
 *
 * <p>为什么需要它：规则是「策略」，会随业务增删改；铁律是「不变量」，不该随策略变。
 * 把铁律做成独立闸门，意味着<b>任何人写错任何一条规则</b>，都不可能产生一个破铁律的输出 ——
 * 最坏情况是这里抛异常、单子被标记为引擎故障转人工，而不是钱被放出去。
 *
 * <p>这是「哪些决定能安全自动化 / 你的设计怎么保证绝不会判错」的核心答案：
 * 不靠测试覆盖率保证，靠一道在所有路径上都必须经过的检查。
 */
public final class IronLawGate {

    public Verdict enforce(Verdict verdict, OrderFacts facts) {
        checkFreezeIsNeverDowngraded(verdict);
        checkOnlyCompleteReleasesFunds(verdict);
        checkNeverReleaseMoreThanConfirmed(verdict, facts);
        return verdict;
    }

    /** 铁律 2：命中合规筛查绝不自动放行。FREEZE 一旦被任何规则要求，终态必须是 FREEZE。 */
    private void checkFreezeIsNeverDowngraded(Verdict verdict) {
        boolean freezeRequired = verdict.findings().stream()
                .anyMatch(f -> f.requiredOutcome() == Outcome.FREEZE);
        if (freezeRequired && verdict.outcome() != Outcome.FREEZE) {
            throw violation("铁律 2", verdict,
                    "有规则要求 FREEZE，但终态是 " + verdict.outcome()
                            + "。severity 排序被破坏，或有代码试图降级 FREEZE。");
        }
        if (verdict.outcome() == Outcome.FREEZE && !verdict.authorizedAmount().isZero()) {
            throw violation("铁律 2", verdict,
                    "FREEZE 的单授权了非零金额 " + verdict.authorizedAmount().amount());
        }
    }

    /** 只有 COMPLETE 会放款；其余一切终态的授权金额必须为 0。 */
    private void checkOnlyCompleteReleasesFunds(Verdict verdict) {
        if (!verdict.outcome().releasesFunds() && !verdict.authorizedAmount().isZero()) {
            throw violation("铁律 1", verdict,
                    "终态 " + verdict.outcome() + " 不应放款，但授权金额为 "
                            + verdict.authorizedAmount().amount());
        }
    }

    /**
     * 铁律 1：放款金额永不超过该单已确认到账的金额。
     *
     * <p>比较在 USD 等值上进行，因为入方向与出方向可能是不同单位
     * （on_ramp 收法币放币，off_ramp 收币放法币）。
     *
     * <p>无法核算（proposedOutboundUsd 为 null）时同样拒绝 ——
     * 「算不出来」必须与「超了」同等对待，这是 D-7 那条原则的一般化。
     */
    private void checkNeverReleaseMoreThanConfirmed(Verdict verdict, OrderFacts facts) {
        if (!verdict.outcome().releasesFunds()) {
            return;
        }
        BigDecimal confirmed = facts.confirmedInboundUsd() == null
                ? BigDecimal.ZERO
                : facts.confirmedInboundUsd();
        BigDecimal proposed = facts.proposedOutboundUsd();

        if (proposed == null) {
            throw violation("铁律 1", verdict,
                    "拟放出金额无法核算成 USD 等值，不得放行");
        }
        BigDecimal allowance = FundsArithmetic.allowanceUsd(confirmed);
        if (FundsArithmetic.exceedsConfirmed(proposed, confirmed)) {
            throw violation("铁律 1", verdict,
                    "拟放出 " + proposed.toPlainString() + " USD 超过已确认到账 "
                            + confirmed.toPlainString() + " USD（含 policy 授权的滑点容忍 "
                            + allowance.toPlainString() + " USD）");
        }
    }

    /** 构造铁律违反异常，并携带被拒判决的全部 finding 用于归因。 */
    private static IronLawViolationException violation(String ironLaw, Verdict verdict, String message) {
        return new IronLawViolationException(ironLaw, verdict, message);
    }
}
