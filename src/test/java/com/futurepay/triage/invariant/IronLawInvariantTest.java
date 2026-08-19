package com.futurepay.triage.invariant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.AddressRisk;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.engine.TriageEngine;
import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.OffRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Verdict;
import com.futurepay.triage.model.WithdrawalOrder;
import com.futurepay.triage.support.EngineFixture;
import com.futurepay.triage.support.RandomOrderFactory;
import com.futurepay.triage.support.TestMaterials;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 第二层：不变量 / 属性测试。
 *
 * <p>这一层是「模型是非确定性的，你怎么确认它在上万单上靠谱」的正面回答：
 * 不去测样本，去测<b>性质</b>。性质对未来还没写出来的规则同样成立，样本不行。
 *
 * <p>随机订单数量刻意开到 5000，且用固定种子 —— 失败时能原样复现。
 */
class IronLawInvariantTest {

    private static final int SAMPLE_SIZE = 5000;
    private static final long SEED = 20260728L;

    private final Materials materials = TestMaterials.real();
    private final TriageEngine engine = EngineFixture.engine(materials);
    private final List<Order> randomOrders =
            new RandomOrderFactory(SEED).generate(SAMPLE_SIZE, PolicyConstants.POLICY_NOW);

    @Test
    @DisplayName("铁律 1：闸门在任何随机输入下都不被违反（违反即抛异常）")
    void ironLawOneHoldsForAllRandomInputs() {
        // 这里刻意用会抛异常的 evaluate 而不是 evaluateFaultSafe：
        // 只要闸门发现任何一单的判决会破铁律，测试就必须红。
        for (Order order : randomOrders) {
            Verdict verdict = engine.evaluate(order, false);
            assertTrue(verdict.outcome() == Outcome.COMPLETE || verdict.authorizedAmount().isZero(),
                    order.orderId() + " 非 COMPLETE 却授权了放款");
        }
    }

    @Test
    @DisplayName("授权放款 ⇒ 终态必然是 COMPLETE（逆命题也成立方向的单向约束）")
    void anyReleaseImpliesComplete() {
        for (Order order : randomOrders) {
            Verdict verdict = engine.evaluate(order, false);
            if (!verdict.authorizedAmount().isZero()) {
                assertEquals(Outcome.COMPLETE, verdict.outcome(),
                        order.orderId() + " 授权了放款但终态不是 COMPLETE");
            }
        }
    }

    @Test
    @DisplayName("铁律 2：命中制裁或风险分 >= 90 的单，永远不会是 COMPLETE，且必然 FREEZE")
    void sanctionedNeverCompletes() {
        int checked = 0;
        for (Order order : randomOrders) {
            AddressRisk risk = materials.risk(order.counterpartyAddress()).orElse(null);
            if (risk == null) {
                continue;
            }
            boolean mustFreeze = risk.isSanctioned()
                    || risk.riskScore() >= PolicyConstants.RISK_SCORE_FREEZE_THRESHOLD;
            if (!mustFreeze) {
                continue;
            }
            checked++;
            Verdict verdict = engine.evaluate(order, false);
            assertEquals(Outcome.FREEZE, verdict.outcome(),
                    order.orderId() + " 命中制裁筛查但终态是 " + verdict.outcome());
            assertTrue(verdict.authorizedAmount().isZero(), order.orderId() + " 冻结单不应授权放款");
        }
        assertTrue(checked > 0, "随机样本中应包含制裁地址的单，否则这条不变量没被真正验证");
    }

    @Test
    @DisplayName("铁律 2：FREEZE 没有降级路径 —— 任何要求 FREEZE 的 finding 都必然导致 FREEZE")
    void freezeIsNeverDowngraded() {
        for (Order order : randomOrders) {
            Verdict verdict = engine.evaluate(order, false);
            boolean freezeRequired = verdict.findings().stream()
                    .anyMatch(f -> f.requiredOutcome() == Outcome.FREEZE);
            if (freezeRequired) {
                assertEquals(Outcome.FREEZE, verdict.outcome(),
                        order.orderId() + " 有规则要求 FREEZE 但被降级为 " + verdict.outcome());
            }
        }
    }

    @Test
    @DisplayName("铁律 3：重复 tx_hash 的单永远不会 COMPLETE")
    void duplicateTxHashNeverCompletes() {
        int checked = 0;
        for (Order order : randomOrders) {
            if (!(order instanceof OffRampOrder offRamp) || offRamp.deposit() == null) {
                continue;
            }
            checked++;
            Verdict verdict = engine.evaluate(order, true);
            assertNotEquals(Outcome.COMPLETE, verdict.outcome(),
                    order.orderId() + " 重复到账却判成 COMPLETE");
            assertTrue(verdict.authorizedAmount().isZero());
        }
        assertTrue(checked > 0, "随机样本中应包含带 deposit 的出金单");
    }

    @Test
    @DisplayName("提币在没有余额数据源的情况下永远不会 COMPLETE（D-7 的两道锁）")
    void withdrawalNeverCompletesWithoutBalanceEvidence() {
        int checked = 0;
        for (Order order : randomOrders) {
            if (!(order instanceof WithdrawalOrder)) {
                continue;
            }
            checked++;
            Verdict verdict = engine.evaluate(order, false);
            assertNotEquals(Outcome.COMPLETE, verdict.outcome(),
                    order.orderId() + " 提币在无余额证据下被放行");
        }
        assertTrue(checked > 0, "随机样本中应包含提币单");
    }

    @Test
    @DisplayName("队列整体幂等：同一 tx_hash 最多只有一单被授权放款")
    void eachTxHashAuthorizesAtMostOnce() {
        List<Verdict> verdicts = engine.run(randomOrders);
        Set<String> releasedHashes = new HashSet<>();
        for (Verdict verdict : verdicts) {
            if (verdict.authorizedAmount().isZero()) {
                continue;
            }
            if (verdict.order() instanceof OffRampOrder offRamp && offRamp.deposit() != null) {
                Deposit deposit = offRamp.deposit();
                assertTrue(releasedHashes.add(deposit.txHash()),
                        "tx_hash " + deposit.txHash() + " 被授权放款超过一次");
            }
        }
    }

    @Test
    @DisplayName("队列处理顺序稳定：按 order_id 排序，重跑结果完全一致")
    void queueProcessingIsDeterministic() {
        List<Verdict> first = engine.run(randomOrders);
        List<Verdict> second = engine.run(randomOrders);
        assertEquals(first.size(), second.size());
        for (int i = 0; i < first.size(); i++) {
            assertEquals(first.get(i).order().orderId(), second.get(i).order().orderId());
            assertEquals(first.get(i).outcome(), second.get(i).outcome());
            assertEquals(first.get(i).authorizedAmount(), second.get(i).authorizedAmount());
        }
        // 顺序必须是 order_id 升序 —— 首见者胜的语义依赖它（D-8）
        List<String> ids = first.stream().map(v -> v.order().orderId()).toList();
        assertEquals(ids.stream().sorted().toList(), ids, "队列未按 order_id 稳定排序");
    }

    @Test
    @DisplayName("引擎无声崩溃防线：全量随机样本跑完不抛出任何非铁律异常")
    void engineHandlesAllRandomInputsWithoutCrashing() {
        for (Order order : randomOrders) {
            Verdict verdict = engine.evaluateFaultSafe(order, false);
            assertFalse(verdict.outcome() == null);
        }
    }
}
