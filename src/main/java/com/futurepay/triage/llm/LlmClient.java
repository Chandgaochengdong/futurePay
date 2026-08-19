package com.futurepay.triage.llm;

import com.futurepay.triage.model.Verdict;

/**
 * 本项目自己定义的 LLM 接口 —— 模型是可替换的实现细节，不是架构的一部分。
 *
 * <p>它只被允许做两件<b>不影响资金</b>的事：
 * <ol>
 *   <li>{@link #classifyNote} 把不可信文本归纳成标签，结果只进 signals（decisive 恒为 false）。
 *   <li>{@link #writeReason} 把已经定型的 {@link Verdict} 渲染成人话。
 * </ol>
 *
 * <p>注意 {@code writeReason} 的入参是 Verdict 而非订单原始数据：判决已经做完了，
 * 这一层拿到的是结论，物理上没有改变结论的可能。
 *
 * <p>默认实现 {@link StubLlmClient} 确定性、离线、零成本。真 provider 由环境变量开启，
 * 未配置时永不触网（约束 1）。
 */
public interface LlmClient {

    /** 实现名，进审计记录，用于事后知道当时用的是哪个模型 / 哪个 stub。 */
    String name();

    NoteClassification classifyNote(String note);

    String writeReason(Verdict verdict);
}
