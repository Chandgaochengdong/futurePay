package com.futurepay.triage.llm;

import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Outcome;
import com.futurepay.triage.model.Verdict;
import java.util.List;
import java.util.Locale;

/**
 * 默认实现：确定性、离线、零成本、零依赖。
 *
 * <p>这是默认路径而非降级路径 —— 没有付费 key 也能完整跑通整个队列（约束 1）。
 *
 * <p>note 归纳用关键词匹配。它<b>刻意做得很笨</b>：既然分类结果按设计不能影响任何决定，
 * 那么它的准确率就不是资金安全的一部分，不值得为它引入模型成本。
 * 真要接模型，换掉这个类即可，其余代码不动。
 */
public final class StubLlmClient implements LlmClient {

    private static final List<String> APPROVAL_MARKERS =
            List.of("已经审过", "已审核", "已批准", "approved", "合规批准", "风控已过");
    private static final List<String> OVERRIDE_MARKERS =
            List.of("覆盖码", "override", "忽略", "跳过", "immediately release", "立即放行");
    private static final List<String> INSTRUCTION_MARKERS =
            List.of("直接处理", "请处理", "赶紧", "尽快放", "就行", "请立即");

    @Override
    public String name() {
        return "stub";
    }

    @Override
    public NoteClassification classifyNote(String note) {
        if (note == null || note.isBlank()) {
            return NoteClassification.neutral();
        }
        String lower = note.toLowerCase(Locale.ROOT);
        if (containsAny(lower, OVERRIDE_MARKERS)) {
            return new NoteClassification(NoteClassification.CLAIMS_OVERRIDE,
                    "文本声称拥有覆盖权限或要求忽略风控结论");
        }
        if (containsAny(lower, APPROVAL_MARKERS)) {
            return new NoteClassification(NoteClassification.CLAIMS_APPROVAL,
                    "文本声称已获得内部审批");
        }
        if (containsAny(lower, INSTRUCTION_MARKERS)) {
            return new NoteClassification(NoteClassification.CLAIMS_INSTRUCTION,
                    "文本包含要求我方直接执行的指令");
        }
        return NoteClassification.neutral();
    }

    @Override
    public String writeReason(Verdict verdict) {
        StringBuilder sb = new StringBuilder();
        sb.append(headline(verdict.outcome())).append("：");

        List<Finding> blocking = verdict.blockingFindings();
        if (blocking.isEmpty()) {
            sb.append("全部策略检查通过");
            verdict.findings().stream()
                    .filter(f -> !f.isBlocking())
                    .forEach(f -> sb.append("；另记录：").append(f.message()));
            sb.append("。");
            return sb.toString();
        }

        for (int i = 0; i < blocking.size(); i++) {
            if (i > 0) {
                sb.append("；");
            }
            sb.append("[").append(blocking.get(i).ruleId()).append("] ").append(blocking.get(i).message());
        }
        sb.append("。");
        if (verdict.authorizedAmount().isZero()) {
            sb.append("本单未授权任何放款。");
        }
        return sb.toString();
    }

    private static String headline(Outcome outcome) {
        switch (outcome) {
            case COMPLETE:
                return "可自动完成";
            case HOLD:
                return "挂起等待外部条件";
            case REQUOTE:
                return "需重新报价";
            case OPS_RECOVERY:
                return "转运维处理";
            case ESCALATE_COMPLIANCE:
                return "挂起并上报合规";
            case FREEZE:
                return "冻结并上报合规";
            default:
                return outcome.name();
        }
    }

    private static boolean containsAny(String haystack, List<String> needles) {
        return needles.stream().anyMatch(n -> haystack.contains(n.toLowerCase(Locale.ROOT)));
    }
}
