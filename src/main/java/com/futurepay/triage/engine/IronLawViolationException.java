package com.futurepay.triage.engine;

/**
 * 铁律被违反。
 *
 * <p>这不是业务异常而是<b>程序缺陷</b>：说明规则集或引擎有 bug，产生了一个会破铁律的判决。
 * 因此它被抛出而不是被降级 —— 悄悄改成一个"安全"的结果会掩盖 bug，
 * 而这类 bug 在动钱的系统里必须立刻可见。
 */
public class IronLawViolationException extends RuntimeException {

    private final String ironLaw;
    private final String orderId;

    public IronLawViolationException(String ironLaw, String orderId, String message) {
        super("[" + ironLaw + "] 订单 " + orderId + ": " + message);
        this.ironLaw = ironLaw;
        this.orderId = orderId;
    }

    public String ironLaw() {
        return ironLaw;
    }

    public String orderId() {
        return orderId;
    }
}
