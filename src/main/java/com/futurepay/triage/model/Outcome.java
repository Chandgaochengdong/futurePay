package com.futurepay.triage.model;

import java.util.Collection;
import java.util.Comparator;

/**
 * 终态决定。
 *
 * <p>severity 是这套设计的核心：终态 = 所有命中 finding 中 severity 最高者所要求的 outcome。
 * 见 DECISIONS.md D-2 —— 不用短路 if-return，因为那会让铁律的正确性依赖代码书写顺序。
 *
 * <p>severity 0 的 {@link #COMPLETE} 兼作「信息性 finding」的载体：这类 finding 记录
 * 值得审计但不阻塞放行的事实（如报价过期但在滑点容忍内）。
 */
public enum Outcome {

    /** 全部检查通过，可自动放款 / 发币。 */
    COMPLETE(0, Route.AUTO),

    /** 等外部条件变化（确认数、法币到账），可自动重试，无需人介入。 */
    HOLD(20, Route.AUTO),

    /** 报价失效且超滑点容忍，需重新报价。 */
    REQUOTE(40, Route.OPS),

    /** 钱已到但无法按原路完成，运维手工介入，不自动退款。 */
    OPS_RECOVERY(60, Route.OPS),

    /** 挂起并上报，需合规 / 风控裁决。 */
    ESCALATE_COMPLIANCE(80, Route.COMPLIANCE),

    /** 冻结上报。代码中不存在任何降级路径，只能由合规的人解除（铁律 2）。 */
    FREEZE(100, Route.COMPLIANCE);

    private final int severity;
    private final Route route;

    Outcome(int severity, Route route) {
        this.severity = severity;
        this.route = route;
    }

    public int severity() {
        return severity;
    }

    public Route route() {
        return route;
    }

    /** 是否会真的把钱放出去。只有 COMPLETE 会。 */
    public boolean releasesFunds() {
        return this == COMPLETE;
    }

    /** 取最严的 outcome；空集合意味着没有任何规则命中，即 COMPLETE。 */
    public static Outcome mostSevere(Collection<Outcome> outcomes) {
        return outcomes.stream().max(Comparator.comparingInt(Outcome::severity)).orElse(COMPLETE);
    }
}
