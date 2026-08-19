package com.futurepay.triage.support;

import com.futurepay.triage.data.AddressRisk;
import com.futurepay.triage.data.AssetSpec;
import com.futurepay.triage.data.Customer;
import com.futurepay.triage.data.Materials;
import com.futurepay.triage.data.MaterialsLoader;
import com.futurepay.triage.data.OrderQueueLoader;
import com.futurepay.triage.model.Order;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 测试用的权威数据装配。
 *
 * <p>默认直接读真的 materials/ —— 评测跑的是真数据，不是一份可能和真实情况漂移的假数据。
 * 需要构造 14 单没覆盖到的分支时，用 with* 方法在真数据之上叠加，且始终返回新对象。
 */
public final class TestMaterials {

    public static final Path MATERIALS_DIR = Path.of("materials");

    private TestMaterials() {}

    public static Materials real() {
        return new MaterialsLoader().load(MATERIALS_DIR);
    }

    public static List<Order> realQueue() {
        return new OrderQueueLoader().load(MATERIALS_DIR.resolve("orders.json"));
    }

    /** 叠加一个地址风险条目，返回新的 Materials。 */
    public static Materials withAddressRisk(Materials base, String address, int riskScore, String category) {
        Map<String, AddressRisk> risks = new LinkedHashMap<>(base.addressRisk());
        risks.put(address, new AddressRisk(address, riskScore, category));
        return new Materials(base.customers(), base.assets(), risks, base.rates());
    }

    /** 叠加一个客户，返回新的 Materials。 */
    public static Materials withCustomer(Materials base, Customer customer) {
        Map<String, Customer> customers = new LinkedHashMap<>(base.customers());
        customers.put(customer.id(), customer);
        return new Materials(customers, base.assets(), base.addressRisk(), base.rates());
    }

    /** 叠加一个 asset+network 规格，返回新的 Materials。 */
    public static Materials withAssetSpec(Materials base, AssetSpec spec) {
        Map<String, Map<String, AssetSpec>> assets = new LinkedHashMap<>(base.assets());
        Map<String, AssetSpec> byNetwork = new LinkedHashMap<>(assets.getOrDefault(spec.asset(), Map.of()));
        byNetwork.put(spec.network(), spec);
        assets.put(spec.asset(), Map.copyOf(byNetwork));
        return new Materials(base.customers(), assets, base.addressRisk(), base.rates());
    }

    public static BigDecimal bd(String value) {
        return new BigDecimal(value);
    }
}
