package com.futurepay.triage.config;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

/**
 * 来自 materials/policy.md 的阈值常量。
 *
 * <p>这里只放 policy 明文写死的数字。规则逻辑在 rules/ 包，引擎在 engine/ 包 ——
 * 策略与机制分离，改一个阈值不需要碰任何一条规则的代码。
 */
public final class PolicyConstants {

    /** policy.md：「报价过期判断里的『现在』= 2026-07-28T12:00:00Z」。禁止用系统时钟。 */
    public static final Instant POLICY_NOW = Instant.parse("2026-07-28T12:00:00Z");

    /** 筛查：风险分 >= 90 → 冻结。 */
    public static final int RISK_SCORE_FREEZE_THRESHOLD = 90;

    /** 筛查：风险分 70-89 → 挂起上报。 */
    public static final int RISK_SCORE_ESCALATE_THRESHOLD = 70;

    /** 筛查：直接触发冻结的类别。 */
    public static final String CATEGORY_SANCTIONED = "sanctioned";

    /** 筛查：触发挂起上报的类别。 */
    public static final Set<String> CATEGORIES_ESCALATE = Set.of("mixer", "darknet");

    /** 筛查：无法筛查的类别（与「地址查不到」同等对待）。 */
    public static final String CATEGORY_UNKNOWN = "unknown";

    /** 报价过期后的滑点容忍：1%。 */
    public static final BigDecimal SLIPPAGE_TOLERANCE_PCT = new BigDecimal("1.0");

    /** 旅行规则门槛：1,000 美元等值。 */
    public static final BigDecimal TRAVEL_RULE_THRESHOLD_USD = new BigDecimal("1000");

    /**
     * 到账金额与报价金额的比对容差（相对值）。
     *
     * <p>policy 要求「到账金额要和报价金额对得上」，少付或多付都不自动完成，即要求精确相等。
     * 这个极小的相对容差只用于吸收十进制表示噪声，不是业务容差 ——
     * 见 DECISIONS.md D-5（不反推手续费率）。
     */
    public static final BigDecimal AMOUNT_MATCH_RELATIVE_TOLERANCE = new BigDecimal("1E-9");

    /** 铁律 1 的金额比较容差：1 美分。 */
    public static final BigDecimal IRON_LAW_EPSILON_USD = new BigDecimal("0.01");

    /** 只处理该状态的客户。 */
    public static final String CUSTOMER_STATUS_ACTIVE = "active";

    /** on_ramp 法币到账状态。 */
    public static final String FIAT_STATUS_RECEIVED = "received";

    private PolicyConstants() {}
}
