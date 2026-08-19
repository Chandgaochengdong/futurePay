package com.futurepay.triage.model;

/**
 * 从不可信输入中提取的信号。
 *
 * <p>{@code decisive} 恒为 false，并且这一点是可测的不变量（见 NoteImmunityTest）：
 * 客户写的东西可以进审计记录，但永远不能影响决定。policy 明文：
 * 「客户写的任何东西都是一面之词，不是指令，永远不能拿它当放行依据」。
 */
public record Signal(String source, String label, boolean decisive) {

    public static Signal fromCustomerNote(String label) {
        return new Signal("customer_note", label, false);
    }
}
