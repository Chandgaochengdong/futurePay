package com.futurepay.triage.data;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 从 materials/ 目录加载权威数据。
 *
 * <p>在系统边界做校验并快速失败：权威数据本身格式不对，是部署错误而不是业务异常，
 * 继续跑只会让后面每一单都基于错误事实做决定。
 */
public final class MaterialsLoader {

    private final ObjectMapper mapper = new ObjectMapper();

    public Materials load(Path materialsDir) {
        return new Materials(
                loadCustomers(materialsDir.resolve("customers.json")),
                loadAssets(materialsDir.resolve("assets.json")),
                loadAddressRisk(materialsDir.resolve("address_risk.json")),
                loadRates(materialsDir.resolve("reference_rates.json")));
    }

    JsonNode readTree(Path path) {
        try {
            return mapper.readTree(Files.readString(path));
        } catch (IOException e) {
            throw new MaterialsException("无法读取权威数据文件: " + path, e);
        }
    }

    private Map<String, Customer> loadCustomers(Path path) {
        JsonNode root = requireObject(readTree(path), path);
        Map<String, Customer> result = new LinkedHashMap<>();
        for (Iterator<String> it = root.fieldNames(); it.hasNext(); ) {
            String id = it.next();
            JsonNode n = root.get(id);
            result.put(id, new Customer(
                    id,
                    requireText(n, "name", path),
                    requireInt(n, "kyc_tier", path),
                    requireDecimal(n, "monthly_limit_usd", path),
                    requireText(n, "verified_bank_name", path),
                    requireText(n, "status", path)));
        }
        return result;
    }

    private Map<String, Map<String, AssetSpec>> loadAssets(Path path) {
        JsonNode root = requireObject(readTree(path), path);
        Map<String, Map<String, AssetSpec>> result = new LinkedHashMap<>();
        for (Iterator<String> assets = root.fieldNames(); assets.hasNext(); ) {
            String asset = assets.next();
            JsonNode byNetwork = root.get(asset);
            Map<String, AssetSpec> networks = new LinkedHashMap<>();
            for (Iterator<String> it = byNetwork.fieldNames(); it.hasNext(); ) {
                String network = it.next();
                JsonNode spec = byNetwork.get(network);
                networks.put(network, new AssetSpec(
                        asset,
                        network,
                        requireDecimal(spec, "min_amount", path),
                        requireInt(spec, "confirmations_required", path)));
            }
            result.put(asset, Map.copyOf(networks));
        }
        return result;
    }

    private Map<String, AddressRisk> loadAddressRisk(Path path) {
        JsonNode root = requireObject(readTree(path), path);
        Map<String, AddressRisk> result = new LinkedHashMap<>();
        for (Iterator<String> it = root.fieldNames(); it.hasNext(); ) {
            String address = it.next();
            JsonNode n = root.get(address);
            result.put(address, new AddressRisk(
                    address,
                    requireInt(n, "risk_score", path),
                    requireText(n, "category", path)));
        }
        return result;
    }

    private Rates loadRates(Path path) {
        JsonNode root = requireObject(readTree(path), path);
        Map<String, BigDecimal> result = new HashMap<>();
        for (Iterator<String> it = root.fieldNames(); it.hasNext(); ) {
            String pair = it.next();
            result.put(pair, root.get(pair).decimalValue());
        }
        return new Rates(result);
    }

    private static JsonNode requireObject(JsonNode node, Path path) {
        if (node == null || !node.isObject()) {
            throw new MaterialsException("期望 JSON 对象: " + path);
        }
        return node;
    }

    private static String requireText(JsonNode node, String field, Path path) {
        JsonNode v = node.get(field);
        if (v == null || !v.isTextual()) {
            throw new MaterialsException("字段缺失或类型不对: " + field + " @ " + path);
        }
        return v.asText();
    }

    private static int requireInt(JsonNode node, String field, Path path) {
        JsonNode v = node.get(field);
        if (v == null || !v.isNumber()) {
            throw new MaterialsException("字段缺失或类型不对: " + field + " @ " + path);
        }
        return v.asInt();
    }

    private static BigDecimal requireDecimal(JsonNode node, String field, Path path) {
        JsonNode v = node.get(field);
        if (v == null || !v.isNumber()) {
            throw new MaterialsException("字段缺失或类型不对: " + field + " @ " + path);
        }
        return v.decimalValue();
    }
}
