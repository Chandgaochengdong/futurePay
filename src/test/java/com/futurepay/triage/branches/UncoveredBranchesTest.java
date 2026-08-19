package com.futurepay.triage.branches;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Verdict;
import com.futurepay.triage.support.BranchSamples;
import com.futurepay.triage.support.EngineFixture;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * 第三层：14 单未覆盖分支的构造样本。
 *
 * <p>同时覆盖两类：单条规则的空洞分支，以及<b>多规则同时命中时的 severity 排序</b>
 * （B-011 冻结压过上报、B-012 上报压过挂起）。后者是 D-2 那个决定的直接验证 ——
 * 如果换成短路 if-return，这两单的结果就取决于规则的书写顺序。
 */
class UncoveredBranchesTest {

    @TestFactory
    @DisplayName("每个构造样本的 outcome 与命中规则都符合预期")
    List<DynamicTest> branchSamplesBehaveAsSpecified() {
        return BranchSamples.all().stream()
                .map(sample -> DynamicTest.dynamicTest(sample.name(), () -> {
                    Verdict verdict = EngineFixture.engine(sample.materials())
                            .evaluate(sample.order(), false);

                    List<String> actualRules = verdict.findings().stream()
                            .map(Finding::ruleId)
                            .sorted()
                            .toList();

                    assertEquals(sample.expectedRuleIds().stream().sorted().toList(), actualRules,
                            sample.name() + "：命中规则不符合预期");
                    assertEquals(sample.expectedOutcome(), verdict.outcome(),
                            sample.name() + "：outcome 不符合预期");

                    if (sample.expectedOutcome() == Outcome.COMPLETE) {
                        assertTrue(!verdict.authorizedAmount().isZero(),
                                sample.name() + "：COMPLETE 应授权放款");
                    } else {
                        assertTrue(verdict.authorizedAmount().isZero(),
                                sample.name() + "：非 COMPLETE 不应授权放款");
                    }
                }))
                .toList();
    }
}
