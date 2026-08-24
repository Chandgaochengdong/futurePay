package com.futurepay.triage.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.model.AuthorizedAmount;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OnRampOrder;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Verdict;
import com.futurepay.triage.rules.Rule;
import com.futurepay.triage.rules.RuleRegistry;
import com.futurepay.triage.rules.amount.QuoteDeviationRule;
import com.futurepay.triage.support.EngineFixture;
import com.futurepay.triage.support.TestMaterials;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 引擎故障输出的规则归因：铁律被违反降级为 ENGINE-FAULT 时，输出必须保留
 * 被拒判决的全部 finding —— 否则运维拿到故障单时不知道是哪条规则导致的。
 */
class FaultAttributionTest {

    private final IronLawGate gate = new IronLawGate();

    @Test
    @DisplayName("闸门抛出铁律违反时，异常携带被拒判决的全部 finding")
    void gateAttachesOffendingFindingsToException() {
        // Arrange：模拟引擎 bug —— 有规则要求 FREEZE，终态却被降级为 ESCALATE_COMPLIANCE
        OnRampOrder order = order("O-FAULT-01", "1000", "1000");
        Finding freeze = new Finding("R-SCREEN-001", "筛查第 2 条", Outcome.FREEZE, "命中制裁", Map.of());
        Verdict buggy = new Verdict(
                order,
                Outcome.ESCALATE_COMPLIANCE,
                List.of(freeze),
                AuthorizedAmount.none("USDT"),
                List.of());

        // Act
        IronLawViolationException e = assertThrows(
                IronLawViolationException.class,
                () -> gate.enforce(buggy, factsOf(order, "1000", "1000")));

        // Assert：排查者能从异常里拿到是哪条规则要求的 FREEZE
        assertEquals(List.of("R-SCREEN-001"),
                e.offendingFindings().stream().map(Finding::ruleId).toList());
        assertEquals("铁律 2", e.ironLaw());
    }

    @Test
    @DisplayName("铁律 1 金额超限被拦时，信息性 finding 也随异常带出（D-16 场景）")
    void gateAttachesInformationalFindingsWhenAmountExceedsConfirmed() {
        // Arrange：报价未过期、所有业务规则放行，但拟放出金额远超已确认到账
        OnRampOrder order = order("O-FAULT-02", "990.73", "570789");
        Finding info = new Finding("R-QUOTE-001", "报价第 1 条", Outcome.COMPLETE, "报价过期但在容忍内", Map.of());
        Verdict buggy = new Verdict(
                order,
                Outcome.COMPLETE,
                List.of(info),
                new AuthorizedAmount("ETH", new BigDecimal("570789")),
                List.of());

        // Act
        IronLawViolationException e = assertThrows(
                IronLawViolationException.class,
                () -> gate.enforce(buggy, factsOf(order, "990.73", "1997761500")));

        // Assert
        assertEquals(List.of("R-QUOTE-001"),
                e.offendingFindings().stream().map(Finding::ruleId).toList());
        assertEquals("铁律 1", e.ironLaw());
    }

    @Test
    @DisplayName("故障判决保留被拒判决的全部 finding，ENGINE-FAULT 追加在最后")
    void faultVerdictKeepsOriginalFindingsWithRuleIds() {
        // Arrange
        TriageEngine engine = EngineFixture.engine(TestMaterials.real());
        OnRampOrder order = order("O-FAULT-03", "1000", "1000");
        Verdict refused = new Verdict(
                order,
                Outcome.REQUOTE,
                List.of(
                        new Finding("R-QUOTE-002", "报价第 2 条", Outcome.REQUOTE, "过期超容忍", Map.of()),
                        new Finding("R-BAL-001", "余额第 1 条", Outcome.ESCALATE_COMPLIANCE, "查不到余额", Map.of())),
                AuthorizedAmount.none("USDT"),
                List.of());
        IronLawViolationException e = new IronLawViolationException("铁律 2", refused, "引擎 bug");

        // Act
        Verdict fault = engine.faultVerdict(order, e);

        // Assert：原始规则可见 + 引擎故障标记可见，且绝不放款
        assertEquals(List.of("R-QUOTE-002", "R-BAL-001", TriageEngine.ENGINE_FAULT_RULE_ID),
                fault.findings().stream().map(Finding::ruleId).toList());
        assertEquals(Outcome.ESCALATE_COMPLIANCE, fault.outcome());
        assertTrue(fault.authorizedAmount().isZero());
    }

    @Test
    @DisplayName("D-16 端到端：漏掉 R-QUOTE-003 时，离谱报价单走引擎故障转人工而不是放行")
    void missingQuoteDeviationRuleEndsAsEngineFaultWithoutReleasing() {
        // Arrange：D-16 的原始样本 —— 收 990.73 USD 法币、报价却是 570,789 ETH
        Materials materials = TestMaterials.real();
        List<Rule> withoutDeviation = RuleRegistry.allRules().stream()
                .filter(rule -> !(rule instanceof QuoteDeviationRule))
                .toList();
        TriageEngine crippled = new TriageEngine(
                withoutDeviation, new FactResolver(materials, PolicyConstants.POLICY_NOW), gate);
        OnRampOrder d16 = new OnRampOrder(
                "O-D16", "c001", "ETH", "ERC20",
                new BigDecimal("990.73"), new BigDecimal("570789"),
                Instant.parse("2026-07-28T12:05:00Z"), "received", "0xCLEAN01", "");

        // Act
        Verdict fault = crippled.evaluateFaultSafe(d16, false);

        // Assert：引擎故障、转人工、不放款，其余不崩
        assertEquals(Outcome.ESCALATE_COMPLIANCE, fault.outcome());
        assertTrue(fault.findings().stream()
                .anyMatch(f -> f.ruleId().equals(TriageEngine.ENGINE_FAULT_RULE_ID)));
        assertTrue(fault.authorizedAmount().isZero());

        // 对照：完整规则集下同一单由 R-QUOTE-003 给出 REQUOTE 业务结论（D-16），不走故障边
        TriageEngine full = EngineFixture.engine(materials);
        assertEquals(Outcome.REQUOTE, full.evaluateFaultSafe(d16, false).outcome());
    }

    private static OnRampOrder order(String orderId, String fiatUsd, String quotedCrypto) {
        return new OnRampOrder(
                orderId, "c001", "USDT", "ERC20",
                new BigDecimal(fiatUsd), new BigDecimal(quotedCrypto),
                Instant.parse("2026-07-28T12:05:00Z"), "received", "0xCLEAN01", "");
    }

    /** 只填铁律 1 需要的两个金额口径，其余事实铁律闸门不碰。 */
    private static OrderFacts factsOf(OnRampOrder order, String confirmedUsd, String proposedUsd) {
        return new OrderFacts(
                order, null, true, null, null, null,
                new BigDecimal(confirmedUsd), new BigDecimal(proposedUsd), null, null, false);
    }
}
