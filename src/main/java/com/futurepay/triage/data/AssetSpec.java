package com.futurepay.triage.data;

import java.math.BigDecimal;

/** assets.json 中一个 asset+network 组合的规格。 */
public record AssetSpec(String asset, String network, BigDecimal minAmount, int confirmationsRequired) {}
