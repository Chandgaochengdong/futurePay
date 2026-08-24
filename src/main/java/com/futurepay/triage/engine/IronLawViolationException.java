package com.futurepay.triage.engine;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Verdict;
import java.util.List;

/**
 * 铁律被违反。
 *
 * <p>这不是业务异常而是<b>程序缺陷</b>：说明规则集或引擎有 bug，产生了一个会破铁律的判决。
 * 因此它被抛出而不是被降级 —— 悄悄改成一个"安全"的结果会掩盖 bug，
 * 而这类 bug 在动钱的系统里必须立刻可见。
 *
 * <p>异常携带被拒判决的全部 finding：故障单转人工后，输出里必须能看出
 * 是哪些规则参与了那个破铁律的判决，否则排查只能靠猜。
 */
public class IronLawViolationException extends RuntimeException {

    private final String ironLaw;
    private final String orderId;
    private final List<Finding> offendingFindings;

    public IronLawViolationException(String ironLaw, Verdict verdict, String message) {
        super("[" + ironLaw + "] 订单 " + verdict.order().orderId() + ": " + message);
        this.ironLaw = ironLaw;
        this.orderId = verdict.order().orderId();
        this.offendingFindings = List.copyOf(verdict.findings());
    }

    public String ironLaw() {
        return ironLaw;
    }

    public String orderId() {
        return orderId;
    }

    public List<Finding> offendingFindings() {
        return offendingFindings;
    }
}
