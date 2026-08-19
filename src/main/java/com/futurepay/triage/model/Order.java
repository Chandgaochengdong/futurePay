package com.futurepay.triage.model;

import java.math.BigDecimal;

/**
 * 异常队列中的一单。
 *
 * <p>sealed interface 是这题「字段异构」的答案：三种订单类型的字段集合不同，
 * 用 permits 把类型集合封死后，新增一种订单类型会让所有没处理它的地方编译不过 ——
 * 异构从运行时风险变成编译期约束。见 DECISIONS.md D-0。
 *
 * <p>所有实现都是 record，天然不可变。
 */
public sealed interface Order permits OnRampOrder, OffRampOrder, WithdrawalOrder {

    String orderId();

    String customerId();

    String asset();

    String network();

    /** 客户写的自由文本。不可信，永远不能作为放行依据（policy「说明」+ DECISIONS D-10）。 */
    String customerNote();

    /**
     * 需要筛查的对手方地址：出方向筛目标地址，入方向筛来源地址。
     *
     * <p>可能为 null（缺 deposit 的 off_ramp），此时按「地址查不到」保守处理。
     */
    String counterpartyAddress();

    /** 该单 crypto 侧的名义金额，用于最小金额校验与 USD 等值换算。 */
    BigDecimal nominalCryptoAmount();

    /** 订单类型的线上名称，用于输出与日志。 */
    String typeName();
}
