package com.futurepay.triage.data;

import java.util.Map;
import java.util.Optional;

/**
 * 全部权威数据。policy.md 明文：这些是权威来源，别去推断里面没有的信息。
 *
 * <p>所有查询返回 Optional 而非 null 或默认值 —— 「查不到」必须是调用方无法忽略的状态，
 * 这是铁律 1 在数据层的体现。
 */
public record Materials(
        Map<String, Customer> customers,
        Map<String, Map<String, AssetSpec>> assets,
        Map<String, AddressRisk> addressRisk,
        Rates rates) {

    public Materials {
        customers = Map.copyOf(customers);
        assets = Map.copyOf(assets);
        addressRisk = Map.copyOf(addressRisk);
    }

    public Optional<Customer> customer(String customerId) {
        return customerId == null ? Optional.empty() : Optional.ofNullable(customers.get(customerId));
    }

    /** asset 本身是否被支持（不看 network）。 */
    public boolean isAssetSupported(String asset) {
        return asset != null && assets.containsKey(asset);
    }

    public Optional<AssetSpec> assetSpec(String asset, String network) {
        if (asset == null || network == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(assets.get(asset)).map(byNetwork -> byNetwork.get(network));
    }

    public Optional<AddressRisk> risk(String address) {
        return address == null ? Optional.empty() : Optional.ofNullable(addressRisk.get(address));
    }
}
