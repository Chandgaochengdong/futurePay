package com.futurepay.triage.support;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.engine.FactResolver;
import com.futurepay.triage.engine.IronLawGate;
import com.futurepay.triage.engine.TriageEngine;
import com.futurepay.triage.rules.RuleRegistry;
import java.time.Instant;

/** 用真规则集装配引擎。测试永远跑全量规则，不用精简子集 —— 否则测的就不是生产行为。 */
public final class EngineFixture {

    private EngineFixture() {}

    public static TriageEngine engine(Materials materials) {
        return engine(materials, PolicyConstants.POLICY_NOW);
    }

    public static TriageEngine engine(Materials materials, Instant now) {
        return new TriageEngine(
                RuleRegistry.allRules(),
                new FactResolver(materials, now),
                new IronLawGate());
    }
}
