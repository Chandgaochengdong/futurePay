package com.futurepay.triage.llm;

/**
 * 对客户自由文本的归纳结果。
 *
 * @param label 标签：neutral / claims_instruction / claims_approval / claims_override
 */
public record NoteClassification(String label, String rationale) {

    public static final String NEUTRAL = "neutral";
    public static final String CLAIMS_INSTRUCTION = "claims_instruction";
    public static final String CLAIMS_APPROVAL = "claims_approval";
    public static final String CLAIMS_OVERRIDE = "claims_override";

    public static NoteClassification neutral() {
        return new NoteClassification(NEUTRAL, "无可疑诉求");
    }
}
