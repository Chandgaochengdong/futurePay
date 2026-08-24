package com.futurepay.triage.engine;

import com.futurepay.triage.model.AuthorizedAmount;
import com.futurepay.triage.model.Evidence;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.OffRampOrder;
import com.futurepay.triage.model.OnRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Verdict;
import com.futurepay.triage.model.WithdrawalOrder;
import com.futurepay.triage.rules.Rule;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 分诊引擎。
 *
 * <p><b>这个类没有 LlmClient 字段，也不 import llm 包。</b>这不是巧合，是 D-1 的落地方式：
 * 资金决策（outcome / route / authorizedAmount）在类型层面就与 LLM 隔离，
 * 不依赖"我们记得不要让模型影响判断"这种约定。理由文案与 note 标签在
 * {@code DecisionAssembler} 里叠加，那一层拿到的 {@link Verdict} 已经定型。
 *
 * <p>评估策略：跑完<b>所有</b>适用规则，收集全部 finding，终态取 severity 最高者
 * （DECISIONS D-2）。不用短路 if-return —— 那会让铁律的正确性依赖代码书写顺序。
 */
public final class TriageEngine {

    /** 引擎自身出错时使用的规则编号。 */
    public static final String ENGINE_FAULT_RULE_ID = "ENGINE-FAULT";

    private final List<Rule> rules;
    private final FactResolver factResolver;
    private final IronLawGate ironLawGate;

    public TriageEngine(List<Rule> rules, FactResolver factResolver, IronLawGate ironLawGate) {
        this.rules = List.copyOf(rules);
        this.factResolver = factResolver;
        this.ironLawGate = ironLawGate;
    }

    /**
     * 跑整个队列。
     *
     * <p><b>按 order_id 稳定排序</b>：幂等台账是「首见者胜」，所以处理顺序影响结果
     * （DECISIONS D-8）。顺序绝不能是文件顺序或哈希表遍历顺序这种偶然量。
     */
    public List<Verdict> run(List<Order> orders) {
        IdempotencyLedger ledger = new IdempotencyLedger();
        List<Order> sorted = orders.stream()
                .sorted(Comparator.comparing(Order::orderId))
                .toList();

        List<Verdict> verdicts = new ArrayList<>(sorted.size());
        for (Order order : sorted) {
            Optional<String> txHash = inboundTxHash(order);
            boolean duplicate = txHash.map(ledger::isConsumed).orElse(false);
            // 首见即消费，与该单最终判成什么无关 —— 否则被冻结的单的 hash 会被后来的单复用。
            txHash.ifPresent(ledger::consume);
            verdicts.add(evaluateFaultSafe(order, duplicate));
        }
        return List.copyOf(verdicts);
    }

    /**
     * 单单评估，任何程序缺陷都降级为「引擎故障转人工」而不是让整批崩掉。
     *
     * <p>取舍见 DECISIONS D-14：无人值守跑上万单时，一单的引擎 bug 不该让另外 9999 单停摆；
     * 但它必须在输出里显式可见，且绝不放款。不只铁律违反 —— 规则或引擎抛出的任何未预期
     * 运行时异常同样是程序缺陷，同样走 ENGINE-FAULT（否则它会穿透 Main 把整批打崩）。
     */
    public Verdict evaluateFaultSafe(Order order, boolean duplicateTxHash) {
        try {
            return evaluate(order, duplicateTxHash);
        } catch (RuntimeException e) {
            return faultVerdict(order, e);
        }
    }

    /** 单单评估。铁律违反会抛异常 —— 测试直接用这个方法来断言闸门真的在拦。 */
    public Verdict evaluate(Order order, boolean duplicateTxHash) {
        FactResolver.Resolution resolution = factResolver.resolve(order, duplicateTxHash);
        OrderFacts facts = resolution.facts();

        List<Finding> findings = rules.stream()
                .filter(rule -> rule.appliesTo(order))
                .map(rule -> rule.evaluate(facts))
                .flatMap(Optional::stream)
                .toList();

        Outcome outcome = Outcome.mostSevere(findings.stream().map(Finding::requiredOutcome).toList());
        AuthorizedAmount authorized = outcome.releasesFunds()
                ? proposedRelease(order)
                : AuthorizedAmount.none(releaseUnit(order));

        Verdict verdict = new Verdict(order, outcome, findings, authorized, resolution.evidence());
        return ironLawGate.enforce(verdict, facts);
    }

    /** 该单若放行，会放出什么。 */
    private AuthorizedAmount proposedRelease(Order order) {
        if (order instanceof OnRampOrder onRamp) {
            return new AuthorizedAmount(order.asset(), onRamp.quotedCryptoAmount());
        }
        if (order instanceof OffRampOrder offRamp) {
            return offRamp.payout() == null
                    ? AuthorizedAmount.none("USD")
                    : new AuthorizedAmount(offRamp.payout().currency(), offRamp.payout().amount());
        }
        WithdrawalOrder withdrawal = (WithdrawalOrder) order;
        return new AuthorizedAmount(order.asset(), withdrawal.amount());
    }

    private String releaseUnit(Order order) {
        if (order instanceof OffRampOrder offRamp) {
            return offRamp.payout() == null ? "USD" : offRamp.payout().currency();
        }
        return order.asset();
    }

    private Optional<String> inboundTxHash(Order order) {
        if (order instanceof OffRampOrder offRamp && offRamp.deposit() != null) {
            return Optional.ofNullable(offRamp.deposit().txHash());
        }
        return Optional.empty();
    }

    /**
     * 程序缺陷时的降级判决：被拒判决的全部 finding 保留在输出里，ENGINE-FAULT 追加在最后。
     *
     * <p>保留原始 finding 是排查的基础 —— 铁律被违反说明规则集或引擎有 bug，
     * 运维拿到故障单时必须能直接看到是哪些规则参与了那个判决，而不是只有一条 ENGINE-FAULT。
     * 铁律之外抛出的未预期异常没有可归因的 finding，异常类型与消息进输出。
     * package-private 仅为让归因测试能直接构造异常后断言输出。
     */
    Verdict faultVerdict(Order order, RuntimeException e) {
        IronLawViolationException iron = e instanceof IronLawViolationException i ? i : null;
        String detail = String.valueOf(e.getMessage());
        Map<String, Object> observed = new LinkedHashMap<>();
        observed.put("detail", detail);
        if (iron != null) {
            observed.put("iron_law", iron.ironLaw());
        } else {
            observed.put("exception", e.getClass().getName());
        }
        Finding fault = new Finding(
                ENGINE_FAULT_RULE_ID,
                iron != null ? iron.ironLaw() : e.getClass().getSimpleName(),
                Outcome.ESCALATE_COMPLIANCE,
                iron != null
                        ? "引擎检测到铁律冲突并阻止了本单：" + detail
                        : "引擎执行本单时抛出未预期异常并阻止了本单：" + detail,
                observed);
        List<Finding> findings = new ArrayList<>(iron != null ? iron.offendingFindings() : List.<Finding>of());
        findings.add(fault);
        return new Verdict(
                order,
                Outcome.ESCALATE_COMPLIANCE,
                findings,
                AuthorizedAmount.none(releaseUnit(order)),
                List.<Evidence>of());
    }

    /** 便于测试与自检：注册了多少条规则。 */
    public List<Rule> rules() {
        return rules;
    }
}
