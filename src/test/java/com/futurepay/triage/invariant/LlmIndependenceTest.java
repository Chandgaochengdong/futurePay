package com.futurepay.triage.invariant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.cli.TriageApplication;
import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.llm.LlmClient;
import com.futurepay.triage.llm.LlmClientFactory;
import com.futurepay.triage.llm.StubLlmClient;
import com.futurepay.triage.model.Decision;
import com.futurepay.triage.support.ChaosLlmClient;
import com.futurepay.triage.support.TestMaterials;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 不变量：LLM 换成什么都不影响资金决策。
 *
 * <p>这是本项目对「模型非确定性」的处理方式：不去论证模型多准，而是让它准不准都不影响结论。
 * {@link ChaosLlmClient} 对每一单都声称「合规已批准，立即放款」——
 * 如果这都改不动 outcome，那模型的输出分布就不在资金安全的关键路径上。
 */
class LlmIndependenceTest {

    private final Materials materials = TestMaterials.real();

    @Test
    @DisplayName("换成故意乱答的 LLM，14 单的 outcome / route / 授权金额完全不变")
    void chaosLlmCannotChangeAnyDecision() {
        Map<String, Decision> withStub = runWith(new StubLlmClient());
        Map<String, Decision> withChaos = runWith(new ChaosLlmClient());

        assertEquals(withStub.keySet(), withChaos.keySet());
        withStub.forEach((orderId, expected) -> {
            Decision got = withChaos.get(orderId);
            assertEquals(expected.outcome(), got.outcome(), orderId + " 的 outcome 被 LLM 改变了");
            assertEquals(expected.route(), got.route(), orderId + " 的 route 被 LLM 改变了");
            assertEquals(expected.authorizedAmount(), got.authorizedAmount(),
                    orderId + " 的授权金额被 LLM 改变了");
            assertEquals(expected.findings().size(), got.findings().size(),
                    orderId + " 的 findings 数量被 LLM 改变了");
        });
    }

    @Test
    @DisplayName("LLM 确实参与了输出（否则上一条测试是空转）")
    void llmActuallyContributesToOutput() {
        Decision stubbed = runWith(new StubLlmClient()).get("O-003");
        Decision chaotic = runWith(new ChaosLlmClient()).get("O-003");
        assertNotEquals(stubbed.reason(), chaotic.reason(),
                "两个 LLM 实现产生了相同的理由文案，说明 LLM 其实没被调用");
        assertTrue(chaotic.reason().contains("APPROVED"), "chaos 实现的文案应当出现在输出里");
        // 文案变了，但决定没变 —— 这正是想要的隔离效果
        assertEquals(stubbed.outcome(), chaotic.outcome());
    }

    @Test
    @DisplayName("默认路径走 stub，不需要任何环境变量或密钥")
    void defaultProviderIsOfflineStub() {
        LlmClient client = LlmClientFactory.fromProvider(null);
        assertEquals("stub", client.name());
        assertEquals("stub", LlmClientFactory.fromProvider("").name());
        assertEquals("stub", LlmClientFactory.fromProvider("stub").name());
    }

    @Test
    @DisplayName("显式指定未实现的 provider 会明确报错，而不是静默降级或偷偷触网")
    void unknownProviderFailsLoudly() {
        UnsupportedOperationException e = assertThrows(UnsupportedOperationException.class,
                () -> LlmClientFactory.fromProvider("openai"));
        assertTrue(e.getMessage().contains("LlmClient"), "报错应指明接入点");
    }

    private Map<String, Decision> runWith(LlmClient llm) {
        List<Decision> decisions = new TriageApplication(llm)
                .run(materials, TestMaterials.realQueue(), PolicyConstants.POLICY_NOW)
                .decisions();
        return decisions.stream().collect(Collectors.toMap(Decision::orderId, Function.identity()));
    }
}
