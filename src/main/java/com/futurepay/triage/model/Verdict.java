package com.futurepay.triage.model;

import java.util.List;

/**
 * 引擎对一单的裁决：终态 + 全部 finding + 授权金额 + 证据链。
 *
 * <p>刻意不含 reason 与 signals —— 那两项由 LLM 参与生成，见 DECISIONS.md D-1。
 * 资金决策（outcome / route / authorizedAmount）在这个类型里就已经完全定型，
 * LLM 在类型层面碰不到它。
 */
public record Verdict(
        Order order,
        Outcome outcome,
        List<Finding> findings,
        AuthorizedAmount authorizedAmount,
        List<Evidence> evidence) {

    public Verdict {
        findings = List.copyOf(findings);
        evidence = List.copyOf(evidence);
    }

    public Route route() {
        return outcome.route();
    }

    public List<Finding> blockingFindings() {
        return findings.stream().filter(Finding::isBlocking).toList();
    }
}
