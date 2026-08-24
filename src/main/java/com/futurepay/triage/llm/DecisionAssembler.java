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

    /** LLM 故障时生成确定性理由的兜底实现 —— 离线 stub，永不失败。 */
    private static final LlmClient FALLBACK_REASON_WRITER = new StubLlmClient();

    private final LlmClient llm;
    private final String engineVersion;
    private final Instant policyNow;

    public DecisionAssembler(LlmClient llm, String engineVersion, Instant policyNow) {
        this.llm = llm;
        this.engineVersion = engineVersion;
        this.policyNow = policyNow;
    }

    /**
     * 组装一单的最终输出。
     *
     * <p>LLM 调用失败不打断批次：该单 signals 置空、reason 降级为显式标注的 stub 理由，
     * 资金字段来自 {@link Verdict} 原样保留 —— 故障只影响文案，不影响判决（D-1 的运行时那一半）。
     * 任一调用失败即整体降级，两条失败路径共用同一个失败标记，不存在静默丢失。
     */
    public Decision assemble(Verdict verdict) {
        List<Signal> signals;
        String reason;
        try {
            NoteClassification classification = llm.classifyNote(verdict.order().customerNote());
            signals = classification.label().equals(NoteClassification.NEUTRAL)
                    ? List.of()
                    : List.of(Signal.fromCustomerNote(classification.label()));
            reason = llm.writeReason(verdict);
        } catch (RuntimeException e) {
            signals = List.of();
            reason = "（LLM 调用失败：" + e.getClass().getName() + "：" + String.valueOf(e.getMessage())
                    + "。以下理由由离线 stub 生成，判决不受影响。）"
                    + FALLBACK_REASON_WRITER.writeReason(verdict);
        }

        return new Decision(
                verdict.order().orderId(),
                verdict.order().typeName(),
                verdict.outcome(),
                verdict.route(),
                verdict.authorizedAmount(),
                verdict.findings(),
                signals,
                verdict.evidence(),
                reason,
                engineVersion,
                policyNow);
    }

    public String llmName() {
        return llm.name();
    }
}
