package com.futurepay.triage.rules;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import java.util.Map;
import java.util.Optional;

/**
 * 一条策略规则。
 *
 * <p>设计约束（这是「下周改一条规则麻不麻烦」的答案）：
 * <ul>
 *   <li>纯函数：只读 {@link OrderFacts}，不做 IO、不持有状态、不产生副作用。
 *   <li>自描述：自带 ruleId / policyRef / outcome，引擎不需要知道任何具体规则。
 *   <li>单一职责：一条规则只回答一个问题，命中就返回一条 finding。
 * </ul>
 *
 * <p>加一条规则 = 新增一个实现类 + 在 {@link RuleRegistry} 注册一行。引擎代码不动。
 */
public interface Rule {

    /** 规则编号，与 DESIGN.md 3.3.5 规则清单一一对应。 */
    String ruleId();

    /** 对应 policy.md 的哪一节。审计记录里要能追溯到策略原文。 */
    String policyRef();

    /** 该规则命中时要求的终态。 */
    Outcome outcome();

    /** 该规则是否适用于这类订单。默认适用于全部。 */
    default boolean appliesTo(Order order) {
        return true;
    }

    /** 命中则返回 finding，否则返回空。 */
    Optional<Finding> evaluate(OrderFacts facts);

    default Finding hit(String message, Map<String, Object> observed) {
        return new Finding(ruleId(), policyRef(), outcome(), message, observed);
    }
}
