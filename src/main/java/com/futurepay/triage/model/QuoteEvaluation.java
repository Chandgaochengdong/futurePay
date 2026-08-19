package com.futurepay.triage.model;

import java.math.BigDecimal;

/**
 * 报价有效性的评估结果。
 *
 * <p>「偏离」统一定义为：拟放出金额相对当前中间价下应放出金额的偏离，以后者为基。
 * 正数表示按原报价我方要多放出，对我方不利。这个定义对三种订单类型一致：
 * on_ramp 放出的是加密币，off_ramp 放出的是法币。
 *
 * @param fairOutboundAmount 按当前中间价重算后应放出的金额（单位随订单类型）
 * @param deviationPct       偏离百分比
 * @param withinTolerance    是否在 1% 滑点容忍内。未过期或无报价时恒为 true
 */
public record QuoteEvaluation(
        boolean present,
        boolean expired,
        BigDecimal fairOutboundAmount,
        BigDecimal deviationPct,
        boolean withinTolerance) {

    public static QuoteEvaluation absent() {
        return new QuoteEvaluation(false, false, null, null, true);
    }

    public static QuoteEvaluation valid() {
        return new QuoteEvaluation(true, false, null, null, true);
    }
}
