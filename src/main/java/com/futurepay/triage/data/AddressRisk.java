package com.futurepay.triage.data;

import com.futurepay.triage.config.PolicyConstants;

/** address_risk.json 的一条链上分析结果。 */
public record AddressRisk(String address, int riskScore, String category) {

    public boolean isSanctioned() {
        return PolicyConstants.CATEGORY_SANCTIONED.equalsIgnoreCase(category);
    }

    public boolean isElevatedCategory() {
        return category != null && PolicyConstants.CATEGORIES_ESCALATE.contains(category.toLowerCase());
    }

    public boolean isUnknownCategory() {
        return category == null || PolicyConstants.CATEGORY_UNKNOWN.equalsIgnoreCase(category);
    }
}
