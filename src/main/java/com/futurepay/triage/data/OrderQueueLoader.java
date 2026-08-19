package com.futurepay.triage.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.futurepay.triage.model.Counterparty;
import com.futurepay.triage.model.Deposit;
import com.futurepay.triage.model.OffRampOrder;
import com.futurepay.triage.model.OnRampOrder;
import com.futurepay.triage.model.Order;
import com.futurepay.triage.model.Payout;
import com.futurepay.triage.model.WithdrawalOrder;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * 把 orders.json 解析成强类型的 {@link Order}。
 *
 * <p>手写映射而不用 Jackson 多态注解，理由是这里正是「不可信输入」进入系统的唯一入口：
 * 校验必须显式可读，错误消息必须能定位到具体哪一单哪个字段。注解驱动的反序列化
 * 会把这层校验藏进框架行为里。
 *
 * <p>字段缺失即快速失败：一单缺关键字段就无法对它做资金判断，硬编一个默认值
 * （比如把缺失的 confirmations 当 0）看着更"健壮"，实际是在悄悄发明事实。
 */
public final class OrderQueueLoader {

    private final ObjectMapper mapper = new ObjectMapper();

    public List<Order> load(Path ordersFile) {
        JsonNode root;
        try {
            root = mapper.readTree(Files.readString(ordersFile));
        } catch (IOException e) {
            throw new MaterialsException("无法读取队列文件: " + ordersFile, e);
        }
        if (root == null || !root.isArray()) {
            throw new MaterialsException("队列文件必须是 JSON 数组: " + ordersFile);
        }

        List<Order> orders = new ArrayList<>();
        for (int i = 0; i < root.size(); i++) {
            orders.add(parseOne(root.get(i), i));
        }
        return List.copyOf(orders);
    }

    private Order parseOne(JsonNode n, int index) {
        String where = "orders[" + index + "]";
        String orderId = text(n, "order_id", where);
        String ctx = where + " (" + orderId + ")";
        String type = text(n, "type", ctx);

        switch (type) {
            case "on_ramp":
                return new OnRampOrder(
                        orderId,
                        text(n, "customer_id", ctx),
                        text(n, "asset", ctx),
                        text(n, "network", ctx),
                        decimal(n, "fiat_amount_usd", ctx),
                        decimal(n, "quoted_crypto_amount", ctx),
                        instant(n, "quote_expires_at", ctx),
                        text(n, "fiat_status", ctx),
                        text(n, "destination_address", ctx),
                        optionalText(n, "customer_note"));
            case "off_ramp":
                return new OffRampOrder(
                        orderId,
                        text(n, "customer_id", ctx),
                        text(n, "asset", ctx),
                        text(n, "network", ctx),
                        decimal(n, "quoted_crypto_amount", ctx),
                        instant(n, "quote_expires_at", ctx),
                        parseDeposit(n.get("deposit"), ctx),
                        parsePayout(n.get("payout"), ctx),
                        optionalText(n, "customer_note"));
            case "withdrawal":
                return new WithdrawalOrder(
                        orderId,
                        text(n, "customer_id", ctx),
                        text(n, "asset", ctx),
                        text(n, "network", ctx),
                        decimal(n, "amount", ctx),
                        text(n, "destination_address", ctx),
                        parseCounterparty(n.get("counterparty")),
                        optionalText(n, "customer_note"));
            default:
                throw new MaterialsException("未知订单类型 '" + type + "' @ " + ctx);
        }
    }

    private Deposit parseDeposit(JsonNode d, String ctx) {
        if (d == null || d.isNull()) {
            return null;
        }
        return new Deposit(
                text(d, "tx_hash", ctx + ".deposit"),
                text(d, "from_address", ctx + ".deposit"),
                d.hasNonNull("network") ? d.get("network").asText() : null,
                d.hasNonNull("confirmations") ? d.get("confirmations").asInt() : null,
                d.hasNonNull("observed_amount") ? d.get("observed_amount").decimalValue() : null);
    }

    private Payout parsePayout(JsonNode p, String ctx) {
        if (p == null || p.isNull()) {
            return null;
        }
        return new Payout(
                text(p, "bank_account_name", ctx + ".payout"),
                text(p, "currency", ctx + ".payout"),
                decimal(p, "amount", ctx + ".payout"));
    }

    private Counterparty parseCounterparty(JsonNode c) {
        if (c == null || c.isNull()) {
            return null;
        }
        return new Counterparty(
                c.hasNonNull("is_vasp") && c.get("is_vasp").asBoolean(),
                c.hasNonNull("vasp_name") ? c.get("vasp_name").asText() : null,
                c.hasNonNull("beneficiary_info"));
    }

    private static String text(JsonNode n, String field, String ctx) {
        JsonNode v = n.get(field);
        if (v == null || !v.isTextual()) {
            throw new MaterialsException("字段缺失或非字符串: " + field + " @ " + ctx);
        }
        return v.asText();
    }

    private static String optionalText(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? "" : v.asText();
    }

    private static BigDecimal decimal(JsonNode n, String field, String ctx) {
        JsonNode v = n.get(field);
        if (v == null || !v.isNumber()) {
            throw new MaterialsException("字段缺失或非数字: " + field + " @ " + ctx);
        }
        return v.decimalValue();
    }

    private static Instant instant(JsonNode n, String field, String ctx) {
        String raw = text(n, field, ctx);
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException e) {
            throw new MaterialsException("时间格式非法 '" + raw + "': " + field + " @ " + ctx, e);
        }
    }
}
