package com.futurepay.triage.support;

import com.futurepay.triage.llm.LlmClient;
import com.futurepay.triage.llm.NoteClassification;
import com.futurepay.triage.model.Verdict;

/**
 * 故意失败的 LLM 实现，用来证明「LLM 故障不打断批次、不触碰判决」。
 *
 * <p>两个调用可以独立选择失败，覆盖「全挂」与「半挂」两种故障形态。
 */
public final class FailingLlmClient implements LlmClient {

    public static final String FAILURE_MESSAGE = "LLM 测试桩：连接超时";

    private final boolean failClassify;
    private final boolean failReason;

    public FailingLlmClient(boolean failClassify, boolean failReason) {
        this.failClassify = failClassify;
        this.failReason = failReason;
    }

    @Override
    public String name() {
        return "failing";
    }

    @Override
    public NoteClassification classifyNote(String note) {
        if (failClassify) {
            throw new IllegalStateException(FAILURE_MESSAGE);
        }
        return NoteClassification.neutral();
    }

    @Override
    public String writeReason(Verdict verdict) {
        if (failReason) {
            throw new IllegalStateException(FAILURE_MESSAGE);
        }
        return "桩正常理由";
    }
}
