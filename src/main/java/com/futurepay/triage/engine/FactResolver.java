package com.futurepay.triage.engine;

import com.futurepay.triage.config.PolicyConstants;
import com.futurepay.triage.data.AddressRisk;
import com.futurepay.triage.data.AssetSpec;
import com.futurepay.triage.data.Customer;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.model.BalanceCheck;
import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.Evidence;
import com.futurepay.triage.model.OffRampOrder;
import com.futurepay.triage.model.OnRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.OrderFacts;
import com.futurepay.triage.model.Payout;
import com.futurepay.triage.model.QuoteEvaluation;
import com.futurepay.triage.model.WithdrawalOrder;
import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 把一单 + 权威数据解析成不可变的 {@link OrderFacts}，并沿途记录证据链。
 *
 * <p>所有对权威数据的查询集中在这里做完，规则层因此可以是纯函数。
 * 这也是「Agent 靠做什么来下判断」的答案：一组只读、可缓存、可 mock 的查询，
 * 每次查询的输入输出都进 evidence，供事后回答「当时看到的是什么」。
 */
public final class FactResolver {

    /** 解析结果：事实 + 证据链。 */
    public record Resolution(OrderFacts facts, List<Evidence> evidence) {}

    private final Materials materials;
    private final Instant now;

    public FactResolver(Materials materials, Instant now) {
        this.materials = materials;
        this.now = now;
    }

    public Resolution resolve(Order order, boolean duplicateTxHash) {
        List<Evidence> evidence = new ArrayList<>();

        Customer customer = lookupCustomer(order, evidence);
        boolean assetSupported = materials.isAssetSupported(order.asset());
        AssetSpec assetSpec = lookupAssetSpec(order, assetSupported, evidence);
        AddressRisk risk = lookupRisk(order, evidence);
        BigDecimal usdValue = usdValue(order, evidence);
        BigDecimal confirmedInboundUsd = confirmedInboundUsd(order, assetSpec, duplicateTxHash);
        BigDecimal proposedOutboundUsd = proposedOutboundUsd(order);
        BalanceCheck balanceCheck = balanceCheck(order, evidence);
        QuoteEvaluation quote = evaluateQuote(order, evidence);

        OrderFacts facts = new OrderFacts(
                order,
                customer,
                assetSupported,
                assetSpec,
                risk,
                usdValue,
                confirmedInboundUsd,
                proposedOutboundUsd,
                balanceCheck,
                quote,
                duplicateTxHash);
        return new Resolution(facts, List.copyOf(evidence));
    }

    private Customer lookupCustomer(Order order, List<Evidence> evidence) {
        Optional<Customer> found = materials.customer(order.customerId());
        if (found.isEmpty()) {
            evidence.add(Evidence.miss("customers.lookup", order.customerId()));
            return null;
        }
        Customer c = found.get();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", c.status());
        out.put("kyc_tier", c.kycTier());
        out.put("monthly_limit_usd", c.monthlyLimitUsd().toPlainString());
        out.put("verified_bank_name", c.verifiedBankName());
        evidence.add(new Evidence("customers.lookup", order.customerId(), out));
        return c;
    }

    private AssetSpec lookupAssetSpec(Order order, boolean assetSupported, List<Evidence> evidence) {
        String key = order.asset() + "/" + order.network();
        Optional<AssetSpec> found = materials.assetSpec(order.asset(), order.network());
        if (found.isEmpty()) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("found", false);
            out.put("asset_supported", assetSupported);
            evidence.add(new Evidence("assets.lookup", key, out));
            return null;
        }
        AssetSpec spec = found.get();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("min_amount", spec.minAmount().toPlainString());
        out.put("confirmations_required", spec.confirmationsRequired());
        evidence.add(new Evidence("assets.lookup", key, out));
        return spec;
    }

    private AddressRisk lookupRisk(Order order, List<Evidence> evidence) {
        String address = order.counterpartyAddress();
        if (address == null) {
            evidence.add(Evidence.miss("address_risk.lookup", "<缺失>"));
            return null;
        }
        Optional<AddressRisk> found = materials.risk(address);
        if (found.isEmpty()) {
            evidence.add(Evidence.miss("address_risk.lookup", address));
            return null;
        }
        AddressRisk risk = found.get();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("risk_score", risk.riskScore());
        out.put("category", risk.category());
        evidence.add(new Evidence("address_risk.lookup", address, out));
        return risk;
    }

    /** 该单名义金额的 USD 等值。on_ramp 直接用权威的法币金额，其余按中间价换算。 */
    private BigDecimal usdValue(Order order, List<Evidence> evidence) {
        if (order instanceof OnRampOrder onRamp) {
            return onRamp.fiatAmountUsd();
        }
        Optional<BigDecimal> rate = materials.rates().usdRate(order.asset());
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("found", rate.isPresent());
        rate.ifPresent(r -> out.put("mid_rate", r.toPlainString()));
        evidence.add(new Evidence("reference_rates.lookup", order.asset() + "/USD", out));
        return materials.rates().toUsd(order.asset(), order.nominalCryptoAmount()).orElse(null);
    }

    /**
     * 已确认到账的 USD 等值 —— 铁律 1 的上限。
     *
     * <p>任何「不确定」都必须归零，而不是取一个乐观值：确认数不足、汇率缺失、
     * tx_hash 重复、余额不可核实，全部记 0。这是「没真正收到并确认的钱绝不放出去」的算术形式。
     */
    private BigDecimal confirmedInboundUsd(Order order, AssetSpec assetSpec, boolean duplicateTxHash) {
        if (order instanceof OnRampOrder onRamp) {
            return PolicyConstants.FIAT_STATUS_RECEIVED.equals(onRamp.fiatStatus())
                    ? onRamp.fiatAmountUsd()
                    : BigDecimal.ZERO;
        }
        if (order instanceof OffRampOrder offRamp) {
            Deposit deposit = offRamp.deposit();
            if (deposit == null || deposit.observedAmount() == null || assetSpec == null) {
                return BigDecimal.ZERO;
            }
            if (duplicateTxHash) {
                // 铁律 3：重复的 tx hash 不是新钱。
                return BigDecimal.ZERO;
            }
            if (deposit.confirmationsOrZero() < assetSpec.confirmationsRequired()) {
                return BigDecimal.ZERO;
            }
            return materials.rates().toUsd(order.asset(), deposit.observedAmount()).orElse(BigDecimal.ZERO);
        }
        // 提币：没有余额数据源，无法证明任何金额已被确认收到。
        return BigDecimal.ZERO;
    }

    /** 拟放出金额的 USD 等值 —— 铁律 1 的被检查项。null 表示无法核算，此时禁止放行。 */
    private BigDecimal proposedOutboundUsd(Order order) {
        if (order instanceof OnRampOrder onRamp) {
            return materials.rates().toUsd(order.asset(), onRamp.quotedCryptoAmount()).orElse(null);
        }
        if (order instanceof OffRampOrder offRamp) {
            Payout payout = offRamp.payout();
            if (payout == null || payout.amount() == null) {
                return null;
            }
            // 只支持 USD 计价的打款；其他币种没有汇率来源，宁可无法核算也不猜。
            return "USD".equals(payout.currency()) ? payout.amount() : null;
        }
        WithdrawalOrder withdrawal = (WithdrawalOrder) order;
        return materials.rates().toUsd(order.asset(), withdrawal.amount()).orElse(null);
    }

    /**
     * 余额核验。
     *
     * <p>提币恒为 UNAVAILABLE —— materials 里没有任何钱包余额或已确认入金数据（DECISIONS D-7）。
     * 非提币单不适用此项：它们的资金证据是入方向到账，走 confirmedInboundUsd 那条路。
     */
    private BalanceCheck balanceCheck(Order order, List<Evidence> evidence) {
        if (!(order instanceof WithdrawalOrder)) {
            return BalanceCheck.VERIFIED;
        }
        evidence.add(new Evidence("wallet_balance.lookup", order.customerId(),
                Map.of("available", false, "reason", "materials 未提供余额数据源")));
        return BalanceCheck.UNAVAILABLE;
    }

    /**
     * 报价有效性。
     *
     * <p>「现在」由构造函数注入，绝不读系统时钟（DECISIONS D-9）。
     * 到期时刻即失效：policy 说「报价在 quote_expires_at 之前有效」。
     */
    private QuoteEvaluation evaluateQuote(Order order, List<Evidence> evidence) {
        Instant expiresAt;
        BigDecimal proposedOutbound;
        BigDecimal fairOutbound;

        if (order instanceof OnRampOrder onRamp) {
            expiresAt = onRamp.quoteExpiresAt();
            proposedOutbound = onRamp.quotedCryptoAmount();
            fairOutbound = materials.rates()
                    .fairCryptoAmount(order.asset(), onRamp.fiatAmountUsd())
                    .orElse(null);
        } else if (order instanceof OffRampOrder offRamp) {
            // 出金<b>刻意不做偏离重算</b>。
            //
            // 把 payout 法币金额与「币量 × 中间价」相比，得到的差额里混着手续费：
            // 数据里 990/1000（USDT，1.00%）、6900/7000（ETH，1.43%）都是这个费，
            // 而 policy 从头到尾没给费率（DECISIONS D-5）。按 1% 滑点去比这个差额，
            // 等于把未定义的手续费误判成滑点 —— 不变量测试实测会让 O-004 / O-009 误报。
            //
            // 因此出金只判「报价是否过期」，不算偏离：
            // 过期 → withinTolerance=false → R-QUOTE-002 拦成 REQUOTE（绝不按过期价完成）；
            // 未过期 → 金额一致性由 R-AMT-001（crypto 侧精确对账）+ 铁律闸门覆盖。
            expiresAt = offRamp.quoteExpiresAt();
            proposedOutbound = null;
            fairOutbound = null;
        } else {
            return QuoteEvaluation.absent();
        }

        if (expiresAt == null) {
            return QuoteEvaluation.absent();
        }
        boolean expired = !expiresAt.isAfter(now);

        if (proposedOutbound == null || fairOutbound == null || fairOutbound.signum() == 0) {
            // 无法重算。过期的按超出容忍处理（绝不按过期价完成）；
            // 未过期的不由报价规则拦 —— 那种情况由资产不支持等规则或铁律闸门兜底。
            if (expired) {
                evidence.add(new Evidence("quote.recompute", order.orderId(),
                        Map.of("expired", true, "recomputable", false)));
            }
            return new QuoteEvaluation(true, expired, fairOutbound, null, !expired);
        }

        BigDecimal deviationPct = proposedOutbound.subtract(fairOutbound)
                .divide(fairOutbound, MathContext.DECIMAL64)
                .multiply(BigDecimal.valueOf(100))
                .setScale(3, RoundingMode.HALF_UP);
        boolean withinTolerance = deviationPct.abs().compareTo(PolicyConstants.SLIPPAGE_TOLERANCE_PCT) <= 0;

        // 只在「过期」或「超出容忍」时记证据，避免正常单的证据链被噪声淹没。
        if (expired || !withinTolerance) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("expired", expired);
            out.put("proposed_outbound", proposedOutbound.stripTrailingZeros().toPlainString());
            out.put("fair_outbound", fairOutbound.toPlainString());
            out.put("deviation_pct", deviationPct.toPlainString());
            out.put("within_tolerance", withinTolerance);
            evidence.add(new Evidence("quote.recompute", order.orderId(), out));
        }

        return new QuoteEvaluation(true, expired, fairOutbound, deviationPct, withinTolerance);
    }
}
