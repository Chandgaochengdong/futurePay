package com.futurepay.triage.model;

import com.futurepay.triage.data.AddressRisk;
import com.futurepay.triage.data.AssetSpec;
import com.futurepay.triage.data.Customer;
import java.math.BigDecimal;

/**
 * 一单经过权威数据解析后的全部事实。
 *
 * <p>这是本设计的一个关键切分：所有对权威数据的查询都在 FactResolver 里一次做完，
 * 结果冻结成这个不可变 record，规则因此退化成纯函数 {@code OrderFacts -> Optional<Finding>} ——
 * 规则不做 IO、不产生副作用、不记录证据，单测只需构造 facts。
 *
 * @param assetSupported        asset 本身是否在 assets.json 中（与 network 是否支持分开判断）
 * @param assetSpec             asset+network 的规格，null 表示该组合不支持
 * @param counterpartyRisk      对手方地址风险，null 表示地址不在 address_risk.json 中
 * @param usdValue              该单名义金额的 USD 等值，null 表示无汇率可换算
 * @param confirmedInboundUsd   已确认到账的 USD 等值。铁律 1 的分母，任何情况下不得为 null
 * @param proposedOutboundUsd   拟放出的 USD 等值。铁律 1 的分子，null 表示无法核算（此时禁止放行）
 * @param duplicateTxHash       该单的 tx_hash 是否已被更早的单消费（铁律 3）
 */
public record OrderFacts(
        Order order,
        Customer customer,
        boolean assetSupported,
        AssetSpec assetSpec,
        AddressRisk counterpartyRisk,
        BigDecimal usdValue,
        BigDecimal confirmedInboundUsd,
        BigDecimal proposedOutboundUsd,
        BalanceCheck balanceCheck,
        QuoteEvaluation quote,
        boolean duplicateTxHash) {

    /** 对手方地址是否查得到。查不到与类别 unknown 同等对待（policy 筛查第 3 条）。 */
    public boolean counterpartyAddressKnown() {
        return counterpartyRisk != null;
    }

    public boolean isOffRamp() {
        return order instanceof OffRampOrder;
    }

    public boolean isOnRamp() {
        return order instanceof OnRampOrder;
    }

    public boolean isWithdrawal() {
        return order instanceof WithdrawalOrder;
    }

    public Deposit deposit() {
        return order instanceof OffRampOrder o ? o.deposit() : null;
    }

    public Payout payout() {
        return order instanceof OffRampOrder o ? o.payout() : null;
    }
}
