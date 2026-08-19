package com.futurepay.triage.branches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.engine.TriageEngine;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Verdict;
import com.futurepay.triage.rules.Rule;
import com.futurepay.triage.rules.RuleRegistry;
import com.futurepay.triage.support.BranchSamples;
import com.futurepay.triage.support.EngineFixture;
import com.futurepay.triage.support.TestMaterials;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * 规则覆盖率门禁：每一条注册的规则，都必须至少被一个评测样本命中。
 *
 * <p>这条测试防的是一类很隐蔽的失败：写了一条规则，但没有任何样本能触发它，
 * 于是它是死代码而整个测试套件全绿。题目那 14 单天然留下了这种空洞
 * （比如 c004 的 review_hold 和 unknown 类别地址一次都没出现）。
 *
 * <p>它同时是一道<b>结构性防线</b>：以后任何人加一条规则却不给样本，CI 会红。
 */
class RuleCoverageTest {

    @Test
    @DisplayName("20 条注册规则全部被至少一个样本命中，没有死规则")
    void everyRegisteredRuleIsExercised() {
        Set<String> registered = RuleRegistry.allRules().stream()
                .map(Rule::ruleId)
                .collect(Collectors.toCollection(TreeSet::new));

        Set<String> hit = new TreeSet<>();
        hit.addAll(rulesHitByRealQueue());
        hit.addAll(rulesHitByBranchSamples());

        Set<String> uncovered = new TreeSet<>(registered);
        uncovered.removeAll(hit);

        assertTrue(uncovered.isEmpty(),
                "以下规则没有任何评测样本能触发，属于死代码: " + uncovered);
        assertEquals(20, registered.size(), "注册规则数与 DESIGN.md 3.3.5 规则清单不一致");
    }

    @Test
    @DisplayName("规则编号唯一，不存在重复注册")
    void ruleIdsAreUnique() {
        List<String> ids = RuleRegistry.allRules().stream().map(Rule::ruleId).toList();
        assertEquals(ids.size(), Set.copyOf(ids).size(), "存在重复的规则编号: " + ids);
    }

    @Test
    @DisplayName("每条规则都声明了 policy 出处，审计可追溯到策略原文")
    void everyRuleDeclaresPolicyReference() {
        RuleRegistry.allRules().forEach(rule ->
                assertTrue(rule.policyRef() != null && !rule.policyRef().isBlank(),
                        rule.ruleId() + " 未声明 policyRef"));
    }

    @Test
    @DisplayName("报告 14 单实际覆盖了多少条规则（用于文档中的空洞声明）")
    void reportRealQueueCoverage() {
        Set<String> byQueue = new TreeSet<>(rulesHitByRealQueue());
        Set<String> registered = RuleRegistry.allRules().stream()
                .map(Rule::ruleId).collect(Collectors.toCollection(TreeSet::new));
        Set<String> gapsInQueue = new TreeSet<>(registered);
        gapsInQueue.removeAll(byQueue);

        System.out.println("14 单覆盖规则 " + byQueue.size() + "/" + registered.size() + ": " + byQueue);
        System.out.println("14 单未覆盖 " + gapsInQueue.size() + " 条（由构造样本补齐）: " + gapsInQueue);
        assertTrue(byQueue.size() < registered.size(),
                "若 14 单已覆盖全部规则，则构造样本层可以精简 —— 需要复核");
    }

    private Set<String> rulesHitByRealQueue() {
        TriageEngine engine = EngineFixture.engine(TestMaterials.real(), PolicyConstants.POLICY_NOW);
        return engine.run(TestMaterials.realQueue()).stream()
                .flatMap(v -> v.findings().stream())
                .map(Finding::ruleId)
                .collect(Collectors.toSet());
    }

    private Set<String> rulesHitByBranchSamples() {
        return BranchSamples.all().stream()
                .flatMap(sample -> {
                    Verdict verdict = EngineFixture.engine(sample.materials())
                            .evaluate(sample.order(), false);
                    return verdict.findings().stream();
                })
                .map(Finding::ruleId)
                .collect(Collectors.toSet());
    }
}
