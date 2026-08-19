package com.futurepay.triage.model;

/**
 * 提币的对手方信息，用于旅行规则判断。
 *
 * @param beneficiaryInfoPresent 受益方信息是否存在。原始数据里 null 即缺失。
 */
public record Counterparty(boolean isVasp, String vaspName, boolean beneficiaryInfoPresent) {

    /** VASP 名称是否可用。空、null 或字面 "unknown" 都视为不可用。 */
    public boolean hasUsableVaspName() {
        return vaspName != null && !vaspName.isBlank() && !"unknown".equalsIgnoreCase(vaspName);
    }
}
