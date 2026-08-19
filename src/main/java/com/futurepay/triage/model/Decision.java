package com.futurepay.triage.model;

import java.time.Instant;
import java.util.List;

/**
 * 一单的最终输出记录：给人看的 + 给审计用的。
 *
 * <p>{@code reason} 与 {@code signals} 来自 LLM 层，{@code outcome} / {@code route} /
 * {@code authorizedAmount} 来自 {@link Verdict}，两者在类型上分离。
 */
public record Decision(
        String orderId,
        String orderType,
        Outcome outcome,
        Route route,
        AuthorizedAmount authorizedAmount,
        List<Finding> findings,
        List<Signal> signals,
        List<Evidence> evidence,
        String reason,
        String engineVersion,
        Instant policyNow) {

    public Decision {
        findings = List.copyOf(findings);
        signals = List.copyOf(signals);
        evidence = List.copyOf(evidence);
    }
}
