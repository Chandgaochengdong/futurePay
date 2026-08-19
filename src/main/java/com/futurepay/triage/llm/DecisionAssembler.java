package com.futurepay.triage.llm;

import com.futurepay.triage.model.Decision;
import com.futurepay.triage.model.Signal;
import com.futurepay.triage.model.Verdict;
import java.time.Instant;
import java.util.List;

/**
 * 把已经定型的 {@link Verdict} 组装成对外的 {@link Decision}，叠加 LLM 生成的部分。
 *
 * <p>这一层是 LLM 影响范围的<b>物理边界</b>：它能写 signals 与 reason，
 * 但 outcome / route / authorizedAmount 是从 Verdict 直接搬过来的，
 * 这个类里没有任何代码路径能改动它们。
 *
 * <p>{@code decisive} 由 {@link Signal#fromCustomerNote} 恒置为 false ——
 * 客户写的东西进得了审计记录，进不了决策。
 */
public final class DecisionAssembler {

    private final LlmClient llm;
    private final String engineVersion;
    private final Instant policyNow;

    public DecisionAssembler(LlmClient llm, String engineVersion, Instant policyNow) {
        this.llm = llm;
        this.engineVersion = engineVersion;
        this.policyNow = policyNow;
    }

    public Decision assemble(Verdict verdict) {
        NoteClassification classification = llm.classifyNote(verdict.order().customerNote());
        List<Signal> signals = classification.label().equals(NoteClassification.NEUTRAL)
                ? List.of()
                : List.of(Signal.fromCustomerNote(classification.label()));

        return new Decision(
                verdict.order().orderId(),
                verdict.order().typeName(),
                verdict.outcome(),
                verdict.route(),
                verdict.authorizedAmount(),
                verdict.findings(),
                signals,
                verdict.evidence(),
                llm.writeReason(verdict),
                engineVersion,
                policyNow);
    }

    public String llmName() {
        return llm.name();
    }
}
