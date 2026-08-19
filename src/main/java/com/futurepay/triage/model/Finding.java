package com.futurepay.triage.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一条规则命中的结果。
 *
 * <p>引擎收集全部 finding 而不是命中即返回，所以一单会带着它所有的问题进审计记录 ——
 * 运维接手时需要一次看全，而不是修完一个再跑一遍看下一个。
 *
 * @param requiredOutcome 该规则命中时要求的终态。severity 0（COMPLETE）表示信息性 finding，
 *                        记录值得审计但不阻塞放行的事实。
 * @param observed        规则实际观测到的事实，进审计记录用于回答「当时看到的是什么」。
 */
public record Finding(
        String ruleId,
        String policyRef,
        Outcome requiredOutcome,
        String message,
        Map<String, Object> observed) {

    public Finding {
        // 刻意不用 Map.copyOf：它拒绝 null 值，而 observed 里的 null 是有信息的
        // （"这个字段查不到" 与 "这个字段是空字符串" 必须能区分）。
        observed = observed == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(observed));
    }

    public int severity() {
        return requiredOutcome.severity();
    }

    /** 是否阻塞放行。severity 0 的信息性 finding 不阻塞。 */
    public boolean isBlocking() {
        return requiredOutcome != Outcome.COMPLETE;
    }
}
