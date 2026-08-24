package com.futurepay.triage.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Verdict;
import com.futurepay.triage.rules.Rule;
import com.futurepay.triage.rules.RuleRegistry;
import com.futurepay.triage.support.TestMaterials;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * D-14 的完整版：不只铁律违反，规则或引擎抛出的<b>任何</b>未预期异常
 * 都必须只影响该单（降级 ENGINE-FAULT 转人工），绝不让整批停摆。
 */
class EngineFaultIsolationTest {

    private static final String BROKEN_ORDER_ID = "O-002";

    /** 一条写错的规则：碰到特定订单就抛未预期异常。 */
    private static final class BrokenRule implements Rule {
        @Override
        public String ruleId() {
            return "R-BROKEN-TEST";
        }

        @Override
        public String policyRef() {
            return "测试用";
        }

        @Override
        public Outcome outcome() {
            return Outcome.COMPLETE;
        }

        @Override
        public Optional<Finding> evaluate(OrderFacts facts) {
            if (facts.order().orderId().equals(BROKEN_ORDER_ID)) {
                throw new IllegalStateException("规则内部 bug：越界访问");
            }
            return Optional.empty();
        }
    }

    @Test
    @DisplayName("规则抛出未预期异常时，该单降级 ENGINE-FAULT 转人工，其余单照常判决")
    void unexpectedRuleExceptionOnlyFaultsThatOrder() {
        // Arrange：真规则集 + 一条故意写错的规则
        Materials materials = TestMaterials.real();
        List<Order> queue = TestMaterials.realQueue();
        List<Rule> withBroken = Stream.concat(
                        RuleRegistry.allRules().stream(), Stream.of(new BrokenRule()))
                .toList();
        TriageEngine broken = new TriageEngine(
                withBroken, new FactResolver(materials, PolicyConstants.POLICY_NOW), new IronLawGate());
        TriageEngine clean = new TriageEngine(
                RuleRegistry.allRules(), new FactResolver(materials, PolicyConstants.POLICY_NOW), new IronLawGate());

        // Act：整批跑完，不因一单的 bug 停摆
        List<Verdict> verdicts = broken.run(queue);
        List<Verdict> cleanVerdicts = clean.run(queue);

        // Assert：每一单都有判决
        assertEquals(queue.size(), verdicts.size());

        // 故障单：ENGINE-FAULT + 转人工 + 绝不放款，且输出里有异常信息可排查
        Verdict fault = verdicts.stream()
                .filter(v -> v.order().orderId().equals(BROKEN_ORDER_ID))
                .findFirst()
                .orElseThrow();
        assertEquals(Outcome.ESCALATE_COMPLIANCE, fault.outcome());
        assertTrue(fault.authorizedAmount().isZero());
        Finding engineFault = fault.findings().stream()
                .filter(f -> f.ruleId().equals(TriageEngine.ENGINE_FAULT_RULE_ID))
                .findFirst()
                .orElseThrow();
        assertTrue(engineFault.message().contains("规则内部 bug：越界访问"),
                "故障 finding 应带出原始异常信息: " + engineFault.message());

        // 其余单：与干净引擎的判决完全一致
        for (int i = 0; i < queue.size(); i++) {
            if (queue.get(i).orderId().equals(BROKEN_ORDER_ID)) {
                continue;
            }
            assertEquals(cleanVerdicts.get(i).outcome(), verdicts.get(i).outcome(),
                    queue.get(i).orderId() + " 被故障单影响");
            assertEquals(cleanVerdicts.get(i).authorizedAmount(), verdicts.get(i).authorizedAmount(),
                    queue.get(i).orderId() + " 被故障单影响");
        }
    }
}
