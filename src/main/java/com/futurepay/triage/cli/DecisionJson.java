package com.futurepay.triage.cli;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.futurepay.triage.model.Decision;
import com.futurepay.triage.model.Evidence;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Signal;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 把 {@link Decision} 序列化成 JSONL。
 *
 * <p>手工构造 ObjectNode 而不是靠反射自动序列化：输出契约是给下游运维系统和审计用的，
 * 字段名和形状必须稳定，不应该因为改了个 record 字段名就悄悄变化。
 */
public final class DecisionJson {

    private final ObjectMapper mapper = new ObjectMapper();

    public String toJsonLine(Decision d) {
        ObjectNode root = mapper.createObjectNode();
        root.put("order_id", d.orderId());
        root.put("order_type", d.orderType());
        root.put("outcome", d.outcome().name());
        root.put("route", d.route().wireName());
        root.put("severity", d.outcome().severity());

        ObjectNode authorized = root.putObject("authorized_amount");
        authorized.put("unit", d.authorizedAmount().unit());
        authorized.put("amount", plain(d.authorizedAmount().amount()));

        ArrayNode findings = root.putArray("findings");
        for (Finding f : d.findings()) {
            ObjectNode n = findings.addObject();
            n.put("rule_id", f.ruleId());
            n.put("severity", f.severity());
            n.put("required_outcome", f.requiredOutcome().name());
            n.put("blocking", f.isBlocking());
            n.put("policy_ref", f.policyRef());
            n.put("message", f.message());
            putMap(n.putObject("observed"), f.observed());
        }

        ArrayNode signals = root.putArray("signals");
        for (Signal s : d.signals()) {
            ObjectNode n = signals.addObject();
            n.put("source", s.source());
            n.put("label", s.label());
            n.put("decisive", s.decisive());
        }

        ArrayNode evidence = root.putArray("evidence");
        for (Evidence e : d.evidence()) {
            ObjectNode n = evidence.addObject();
            n.put("tool", e.tool());
            n.put("input", e.input());
            putMap(n.putObject("output"), e.output());
        }

        root.put("reason", d.reason());
        root.put("engine_version", d.engineVersion());
        root.put("policy_now", d.policyNow().toString());
        return root.toString();
    }

    public void writeAll(Path target, List<Decision> decisions) {
        StringBuilder sb = new StringBuilder();
        for (Decision d : decisions) {
            sb.append(toJsonLine(d)).append(System.lineSeparator());
        }
        try {
            Path parent = target.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(target, sb.toString(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException("无法写出决定文件: " + target, e);
        }
    }

    private static void putMap(ObjectNode node, Map<String, Object> values) {
        values.forEach((k, v) -> {
            if (v == null) {
                node.putNull(k);
            } else if (v instanceof Integer i) {
                node.put(k, i);
            } else if (v instanceof Long l) {
                node.put(k, l);
            } else if (v instanceof Boolean b) {
                node.put(k, b);
            } else if (v instanceof BigDecimal bd) {
                node.put(k, bd.toPlainString());
            } else {
                node.put(k, String.valueOf(v));
            }
        });
    }

    private static String plain(BigDecimal value) {
        return value == null ? "0" : value.stripTrailingZeros().toPlainString();
    }
}
