package com.futurepay.triage.invariant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.cli.DecisionJson;
import com.futurepay.triage.cli.TriageApplication;
import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.llm.LlmClient;
import com.futurepay.triage.llm.StubLlmClient;
import com.futurepay.triage.model.Decision;
import com.futurepay.triage.support.FailingLlmClient;
import com.futurepay.triage.support.TestMaterials;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 不变量：LLM 故障不打断批次、不触碰判决。
 *
 * <p>接真实 LLM 后网络异常是常态而非意外。D-1 的隔离在类型上保证模型改不动资金决策，
 * 这里补上运行时那半：调用失败时该单降级为确定性输出（signals 置空 + 标注失败的理由），
 * 资金字段与干净运行的判决逐字段一致，其余单照常输出。
 */
class LlmFailureIsolationTest {

    private static final String FAILURE_MARKER = "LLM 调用失败";

    private final Materials materials = TestMaterials.real();

    @Test
    @DisplayName("两个 LLM 调用都抛异常：批次照常输出，14 单资金字段与干净运行完全一致")
    void totalLlmFailureDegradesTextButKeepsEveryVerdictField() {
        Map<String, Decision> clean = runWith(new StubLlmClient());
        Map<String, Decision> degraded = runWith(new FailingLlmClient(true, true));

        assertEquals(clean.keySet(), degraded.keySet(), "LLM 故障不应丢失任何一单的输出");
        degraded.forEach((orderId, got) -> {
            Decision expected = clean.get(orderId);
            assertEquals(expected.outcome(), got.outcome(), orderId + " 的 outcome 被 LLM 故障改变");
            assertEquals(expected.route(), got.route(), orderId + " 的 route 被 LLM 故障改变");
            assertEquals(expected.authorizedAmount(), got.authorizedAmount(),
                    orderId + " 的授权金额被 LLM 故障改变");
            assertEquals(expected.findings(), got.findings(), orderId + " 的 findings 被 LLM 故障改变");
            assertTrue(got.reason().contains(FAILURE_MARKER),
                    orderId + " 的 reason 应显式标注 LLM 失败: " + got.reason());
            assertTrue(got.reason().contains(FailingLlmClient.FAILURE_MESSAGE),
                    orderId + " 的 reason 应带出原始异常消息");
            assertTrue(got.signals().isEmpty(), orderId + " 的 signals 应置空");
        });
    }

    @Test
    @DisplayName("只有 classifyNote 抛异常：同样整体降级，reason 显式标注")
    void classifyOnlyFailureIsVisibleAndHarmless() {
        List<Decision> degraded = run(new FailingLlmClient(true, false));
        List<Decision> clean = run(new StubLlmClient());

        assertEquals(clean.size(), degraded.size());
        for (int i = 0; i < clean.size(); i++) {
            assertEquals(clean.get(i).outcome(), degraded.get(i).outcome());
            assertEquals(clean.get(i).authorizedAmount(), degraded.get(i).authorizedAmount());
            assertTrue(degraded.get(i).reason().contains(FAILURE_MARKER),
                    degraded.get(i).orderId() + " 的 reason 应标注失败");
            assertTrue(degraded.get(i).signals().isEmpty());
        }
    }

    @Test
    @DisplayName("只有 writeReason 抛异常：同样整体降级，reason 显式标注")
    void reasonOnlyFailureIsVisibleAndHarmless() {
        List<Decision> degraded = run(new FailingLlmClient(false, true));
        List<Decision> clean = run(new StubLlmClient());

        assertEquals(clean.size(), degraded.size());
        for (int i = 0; i < clean.size(); i++) {
            assertEquals(clean.get(i).outcome(), degraded.get(i).outcome());
            assertEquals(clean.get(i).authorizedAmount(), degraded.get(i).authorizedAmount());
            assertTrue(degraded.get(i).reason().contains(FAILURE_MARKER),
                    degraded.get(i).orderId() + " 的 reason 应标注失败");
            assertTrue(degraded.get(i).signals().isEmpty());
        }
    }

    @Test
    @DisplayName("降级后的 Decision 仍能正常序列化成 JSONL（输出契约不被破坏）")
    void degradedDecisionStillSerializesToJsonl() {
        Decision degraded = run(new FailingLlmClient(true, true)).get(0);
        assertDoesNotThrow(() -> new DecisionJson().toJsonLine(degraded));
    }

    private List<Decision> run(LlmClient llm) {
        return new TriageApplication(llm)
                .run(materials, TestMaterials.realQueue(), PolicyConstants.POLICY_NOW)
                .decisions();
    }

    private Map<String, Decision> runWith(LlmClient llm) {
        return run(llm).stream().collect(Collectors.toMap(Decision::orderId, Function.identity()));
    }
}
