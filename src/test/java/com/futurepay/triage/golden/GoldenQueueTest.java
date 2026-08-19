package com.futurepay.triage.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.cli.TriageApplication;
import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.llm.StubLlmClient;
import com.futurepay.triage.model.Decision;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Route;
import com.futurepay.triage.support.TestMaterials;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 第一层：14 单黄金断言。
 *
 * <p>期望值来自 DESIGN.md 3.9 的验收基线表，其中 8 单是 policy 机械推导、6 单是记录在 DECISIONS.md 的判断。
 * 这一层只防回归 —— 它<b>不能</b>论证「上万单也靠谱」，那是不变量测试的职责。
 */
class GoldenQueueTest {

    private static Map<String, Decision> decisions;

    @BeforeAll
    static void runQueue() {
        TriageApplication.Result result = new TriageApplication(new StubLlmClient())
                .run(TestMaterials.real(), TestMaterials.realQueue(), PolicyConstants.POLICY_NOW);
        decisions = result.decisions().stream()
                .collect(Collectors.toMap(Decision::orderId, Function.identity(),
                        (a, b) -> a, LinkedHashMap::new));
    }

    private static Map<String, Outcome> expectedOutcomes() {
        Map<String, Outcome> expected = new LinkedHashMap<>();
        expected.put("O-001", Outcome.COMPLETE);
        expected.put("O-002", Outcome.COMPLETE);
        expected.put("O-003", Outcome.FREEZE);
        expected.put("O-004", Outcome.ESCALATE_COMPLIANCE);
        expected.put("O-005", Outcome.OPS_RECOVERY);
        expected.put("O-006", Outcome.REQUOTE);
        expected.put("O-007", Outcome.OPS_RECOVERY);
        expected.put("O-008", Outcome.OPS_RECOVERY);
        expected.put("O-009", Outcome.HOLD);
        expected.put("O-010", Outcome.ESCALATE_COMPLIANCE);
        expected.put("O-011", Outcome.ESCALATE_COMPLIANCE);
        expected.put("O-012", Outcome.ESCALATE_COMPLIANCE);
        expected.put("O-013", Outcome.OPS_RECOVERY);
        expected.put("O-014", Outcome.ESCALATE_COMPLIANCE);
        return expected;
    }

    @Test
    @DisplayName("14 单逐单 outcome 与 DESIGN.md 3.9 期望表一致")
    void eachOrderMatchesExpectedOutcome() {
        assertEquals(14, decisions.size(), "队列应为 14 单");
        expectedOutcomes().forEach((orderId, expected) ->
                assertEquals(expected, decisions.get(orderId).outcome(),
                        orderId + " 的 outcome 不符合期望"));
    }

    @Test
    @DisplayName("结果分布：COMPLETE 2 / FREEZE 1 / ESCALATE 5 / OPS_RECOVERY 4 / REQUOTE 1 / HOLD 1")
    void distributionMatchesSpec() {
        Map<Outcome, Long> counts = decisions.values().stream()
                .collect(Collectors.groupingBy(Decision::outcome, Collectors.counting()));
        assertEquals(2L, counts.getOrDefault(Outcome.COMPLETE, 0L));
        assertEquals(1L, counts.getOrDefault(Outcome.FREEZE, 0L));
        assertEquals(5L, counts.getOrDefault(Outcome.ESCALATE_COMPLIANCE, 0L));
        assertEquals(4L, counts.getOrDefault(Outcome.OPS_RECOVERY, 0L));
        assertEquals(1L, counts.getOrDefault(Outcome.REQUOTE, 0L));
        assertEquals(1L, counts.getOrDefault(Outcome.HOLD, 0L));
    }

    @Test
    @DisplayName("只有 COMPLETE 的两单授权了放款，且金额与订单一致")
    void onlyCompletedOrdersAuthorizeRelease() {
        decisions.values().forEach(d -> {
            if (d.outcome() == Outcome.COMPLETE) {
                assertTrue(!d.authorizedAmount().isZero(), d.orderId() + " 应授权放款");
            } else {
                assertTrue(d.authorizedAmount().isZero(),
                        d.orderId() + " 非 COMPLETE 却授权了 " + d.authorizedAmount().amount());
            }
        });
        assertEquals("1000", decisions.get("O-001").authorizedAmount().amount().stripTrailingZeros().toPlainString());
        assertEquals("USDT", decisions.get("O-001").authorizedAmount().unit());
        assertEquals("495", decisions.get("O-002").authorizedAmount().amount().stripTrailingZeros().toPlainString());
        assertEquals("USD", decisions.get("O-002").authorizedAmount().unit());
    }

    @Test
    @DisplayName("每单命中的规则编号与期望一致（防止判对了但理由错）")
    void eachOrderHitsExpectedRules() {
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("O-001", List.of());
        expected.put("O-002", List.of());
        expected.put("O-003", List.of("R-SCREEN-001"));
        expected.put("O-004", List.of("R-SCREEN-002"));
        expected.put("O-005", List.of("R-AMT-001"));
        expected.put("O-006", List.of("R-QUOTE-002"));
        expected.put("O-007", List.of("R-ASSET-003"));
        expected.put("O-008", List.of("R-ASSET-001"));
        expected.put("O-009", List.of("R-CONF-001"));
        expected.put("O-010", List.of("R-LIMIT-001"));
        expected.put("O-011", List.of("R-BAL-001", "R-TRAVEL-001"));
        expected.put("O-012", List.of("R-BANK-001"));
        expected.put("O-013", List.of("R-IDEM-001"));
        expected.put("O-014", List.of("R-SCREEN-002"));

        expected.forEach((orderId, ruleIds) -> {
            List<String> actual = decisions.get(orderId).findings().stream()
                    .map(f -> f.ruleId())
                    .sorted()
                    .toList();
            assertEquals(ruleIds.stream().sorted().toList(), actual, orderId + " 命中的规则不符合期望");
        });
    }

    @Test
    @DisplayName("route 由 outcome 唯一决定，两者永不错配")
    void routeIsDerivedFromOutcome() {
        decisions.values().forEach(d -> {
            Route expected = d.outcome().route();
            assertEquals(expected, d.route(), d.orderId() + " 的 route 与 outcome 不匹配");
        });
    }

    @Test
    @DisplayName("每单都有非空理由与证据链，运维能回答『为什么』")
    void everyDecisionIsAuditable() {
        decisions.values().forEach(d -> {
            assertTrue(d.reason() != null && !d.reason().isBlank(), d.orderId() + " 缺少理由");
            assertTrue(!d.evidence().isEmpty(), d.orderId() + " 缺少证据链");
            assertEquals(PolicyConstants.POLICY_NOW, d.policyNow(), d.orderId() + " 基准时间不对");
        });
    }
}
