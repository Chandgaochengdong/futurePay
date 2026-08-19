package com.futurepay.triage.support;

import com.futurepay.triage.data.Customer;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.OffRampOrder;
import com.futurepay.triage.model.OnRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Payout;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * 14 单没有覆盖到的分支，手工构造。
 *
 * <p>这批样本存在的理由：题目那 14 单只能触发 19 条规则中的一部分，剩下几条
 * 在只跑 14 单的情况下是<b>死代码而测试全绿</b>。题目原文点了这个坑：
 * 「别扭的单也要覆盖」「而不只是这 14 单」。
 */
public final class BranchSamples {

    /** 一个分支样本：用什么权威数据、跑哪一单、期望什么结果、期望命中哪些规则。 */
    public record Sample(String name, Materials materials, Order order,
                         Outcome expectedOutcome, List<String> expectedRuleIds) {}

    private static final Instant VALID_QUOTE = Instant.parse("2026-07-28T12:05:00Z");
    private static final Instant EXPIRED_QUOTE = Instant.parse("2026-07-28T11:30:00Z");
    private static final String CLEAN = "0xCLEAN01";
    private static final String CLEAN2 = "0xCLEAN02";

    private BranchSamples() {}

    public static List<Sample> all() {
        Materials real = TestMaterials.real();
        Materials withUnknownCategory =
                TestMaterials.withAddressRisk(real, "0xUNK01", 5, "unknown");

        return List.of(
                new Sample("客户不存在", real,
                        onRamp("B-001", "c999", "USDT", "ERC20", "1000", "1000", VALID_QUOTE, "received", CLEAN),
                        Outcome.ESCALATE_COMPLIANCE, List.of("R-CUST-001")),

                new Sample("客户状态 review_hold（c004，14 单中未出现）", real,
                        onRamp("B-002", "c004", "USDT", "ERC20", "1000", "1000", VALID_QUOTE, "received", CLEAN),
                        Outcome.ESCALATE_COMPLIANCE, List.of("R-CUST-002")),

                new Sample("地址风险类别 unknown", withUnknownCategory,
                        onRamp("B-003", "c001", "USDT", "ERC20", "1000", "1000", VALID_QUOTE, "received", "0xUNK01"),
                        Outcome.ESCALATE_COMPLIANCE, List.of("R-SCREEN-003")),

                new Sample("地址不在 address_risk.json 中", real,
                        onRamp("B-004", "c001", "USDT", "ERC20", "1000", "1000", VALID_QUOTE, "received", "0xNOTLISTED"),
                        Outcome.ESCALATE_COMPLIANCE, List.of("R-SCREEN-003")),

                new Sample("资产受支持但网络不受支持", real,
                        onRamp("B-005", "c001", "USDT", "SOL", "1000", "1000", VALID_QUOTE, "received", CLEAN),
                        Outcome.OPS_RECOVERY, List.of("R-ASSET-002")),

                new Sample("低于最小金额（policy 留白分支）", real,
                        onRamp("B-006", "c001", "USDT", "ERC20", "5", "5", VALID_QUOTE, "received", CLEAN),
                        Outcome.OPS_RECOVERY, List.of("R-ASSET-004")),

                new Sample("法币尚未到账", real,
                        onRamp("B-007", "c001", "USDT", "ERC20", "1000", "1000", VALID_QUOTE, "pending", CLEAN),
                        Outcome.HOLD, List.of("R-FIAT-001")),

                new Sample("多付（14 单只有少付样本）", real,
                        offRamp("B-008", "c001", "USDT", "TRC20", "1000",
                                "0xoverpaid", CLEAN2, 25, "1200", "陈爱丽", "990"),
                        Outcome.OPS_RECOVERY, List.of("R-AMT-001")),

                new Sample("报价过期但偏离在 1% 容忍内（我方多给，+0.5%）", real,
                        onRamp("B-009", "c001", "BTC", "BTC", "1000", "0.0150", EXPIRED_QUOTE, "received", CLEAN),
                        Outcome.COMPLETE, List.of("R-QUOTE-001")),

                new Sample("报价过期但偏离在 1% 容忍内（我方少给，-0.5%）", real,
                        onRamp("B-010", "c001", "BTC", "BTC", "1000", "0.01485", EXPIRED_QUOTE, "received", CLEAN),
                        Outcome.COMPLETE, List.of("R-QUOTE-001")),

                new Sample("非 active 客户 + 制裁地址：FREEZE 压过 ESCALATE", real,
                        onRamp("B-011", "c004", "USDT", "ERC20", "1000", "1000", VALID_QUOTE, "received", "0xSANCT01"),
                        Outcome.FREEZE, List.of("R-CUST-002", "R-SCREEN-001")),

                new Sample("未过期报价与中间价偏离过大（不变量测试逼出的规则）", real,
                        onRamp("B-013", "c001", "USDT", "ERC20", "1000", "2000", VALID_QUOTE, "received", CLEAN),
                        Outcome.REQUOTE, List.of("R-QUOTE-003")),

                new Sample("超限 + 确认数不足：ESCALATE 压过 HOLD", real,
                        offRamp("B-012", "c002", "USDT", "ERC20", "5000",
                                "0xlimitconf", CLEAN2, 1, "5000", "黄博", "4950"),
                        Outcome.ESCALATE_COMPLIANCE, List.of("R-LIMIT-001", "R-CONF-001")));
    }

    private static Order onRamp(String id, String customer, String asset, String network,
                                String fiatUsd, String quotedCrypto, Instant expires,
                                String fiatStatus, String destination) {
        return new OnRampOrder(id, customer, asset, network,
                new BigDecimal(fiatUsd), new BigDecimal(quotedCrypto), expires, fiatStatus, destination, "");
    }

    private static Order offRamp(String id, String customer, String asset, String network,
                                 String quotedCrypto, String txHash, String fromAddress,
                                 int confirmations, String observed, String bankName, String payoutAmount) {
        return new OffRampOrder(id, customer, asset, network,
                new BigDecimal(quotedCrypto), VALID_QUOTE,
                new Deposit(txHash, fromAddress, null, confirmations, new BigDecimal(observed)),
                new Payout(bankName, "USD", new BigDecimal(payoutAmount)), "");
    }

    /** 供 Customer 相关样本使用（保留给后续扩展）。 */
    public static Materials withExtraCustomer(Materials base, String id, String status) {
        return TestMaterials.withCustomer(base,
                new Customer(id, id, 2, new BigDecimal("50000"), id, status));
    }
}
