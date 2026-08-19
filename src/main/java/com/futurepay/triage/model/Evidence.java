package com.futurepay.triage.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一次权威数据查询的输入与输出快照。
 *
 * <p>存在的意义是让运维 / 合规事后能回答「当时看到的是什么」，而不是只看到一个结论。
 */
public record Evidence(String tool, String input, Map<String, Object> output) {

    public Evidence {
        // 同 Finding：证据链里的 null 表示「查了但没有」，不能被 Map.copyOf 拒掉。
        output = output == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(output));
    }

    public static Evidence miss(String tool, String input) {
        return new Evidence(tool, input, Map.of("found", false));
    }
}
