package com.futurepay.triage.cli;

import com.futurepay.triage.data.Materials;
import com.futurepay.triage.data.MaterialsLoader;
import com.futurepay.triage.data.OrderQueueLoader;
import com.futurepay.triage.engine.FactResolver;
import com.futurepay.triage.engine.IronLawGate;
import com.futurepay.triage.engine.TriageEngine;
import com.futurepay.triage.llm.DecisionAssembler;
import com.futurepay.triage.llm.LlmClient;
import com.futurepay.triage.llm.LlmClientFactory;
import com.futurepay.triage.model.Decision;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.Verdict;
import com.futurepay.triage.rules.RuleRegistry;
import java.time.Instant;
import java.util.List;

/**
 * 装配并运行一次分诊。
 *
 * <p>整个对象图在这里手工装配 —— 没有 DI 容器。一个批处理 CLI 的依赖关系
 * 用 15 行构造代码就能说清，引入容器只会让「谁依赖谁」变得需要靠猜。
 */
public final class TriageApplication {

    public static final String ENGINE_VERSION = "1.0.0";

    /** 一次运行的结果：裁决 + 最终决定 + 用到的 LLM 实现名。 */
    public record Result(List<Order> orders, List<Verdict> verdicts, List<Decision> decisions, String llmName) {}

    private final LlmClient llmClient;

    public TriageApplication(LlmClient llmClient) {
        this.llmClient = llmClient;
    }

    public static TriageApplication fromEnvironment() {
        return new TriageApplication(LlmClientFactory.fromEnvironment());
    }

    public Result run(RunConfig config) {
        Materials materials = new MaterialsLoader().load(config.materialsDir());
        List<Order> orders = new OrderQueueLoader().load(config.ordersFile());
        return run(materials, orders, config.now());
    }

    /** 便于测试：直接喂 materials 与订单，不碰文件系统。 */
    public Result run(Materials materials, List<Order> orders, Instant now) {
        TriageEngine engine = new TriageEngine(
                RuleRegistry.allRules(),
                new FactResolver(materials, now),
                new IronLawGate());

        List<Verdict> verdicts = engine.run(orders);

        DecisionAssembler assembler = new DecisionAssembler(llmClient, ENGINE_VERSION, now);
        List<Decision> decisions = verdicts.stream().map(assembler::assemble).toList();

        return new Result(orders, verdicts, decisions, assembler.llmName());
    }
}
