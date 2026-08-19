package com.futurepay.triage.cli;

import com.futurepay.triage.model.Decision;
import com.futurepay.triage.model.Finding;
import com.futurepay.triage.model.Outcome;
import java.io.PrintStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 给人看的终端报告。 */
public final class ConsoleReport {

    public void print(PrintStream out, TriageApplication.Result result, RunConfig config) {
        out.println("异常队列分诊结果");
        out.println("  队列文件   " + config.ordersFile());
        out.println("  基准时间   " + config.now() + "（policy 钉死，未读系统时钟）");
        out.println("  LLM 实现   " + result.llmName() + "（默认离线 stub，不触网）");
        out.println("  订单数     " + result.decisions().size());
        out.println();

        out.printf("%-8s %-11s %-21s %-11s %-22s %s%n",
                "单号", "类型", "决定", "归属", "授权放款", "命中规则");
        out.println("-".repeat(120));
        for (Decision d : result.decisions()) {
            String rules = d.findings().stream()
                    .map(f -> f.isBlocking() ? f.ruleId() : f.ruleId() + "(i)")
                    .reduce((a, b) -> a + "," + b)
                    .orElse("—");
            out.printf("%-8s %-11s %-21s %-11s %-22s %s%n",
                    d.orderId(),
                    d.orderType(),
                    d.outcome().name(),
                    d.route().wireName(),
                    d.authorizedAmount().isZero()
                            ? "0"
                            : d.authorizedAmount().amount().stripTrailingZeros().toPlainString()
                                    + " " + d.authorizedAmount().unit(),
                    rules);
        }
        out.println();

        printDistribution(out, result.decisions());
        printDetails(out, result.decisions());
    }

    private void printDistribution(PrintStream out, List<Decision> decisions) {
        Map<Outcome, Integer> counts = new LinkedHashMap<>();
        for (Outcome o : Outcome.values()) {
            counts.put(o, 0);
        }
        decisions.forEach(d -> counts.merge(d.outcome(), 1, Integer::sum));
        out.println("结果分布");
        counts.forEach((outcome, count) -> {
            if (count > 0) {
                out.printf("  %-21s %d%n", outcome.name(), count);
            }
        });
        long released = decisions.stream().filter(d -> !d.authorizedAmount().isZero()).count();
        out.println("  其中授权放款的单        " + released);
        out.println();
    }

    private void printDetails(PrintStream out, List<Decision> decisions) {
        out.println("逐单理由");
        for (Decision d : decisions) {
            out.println("  " + d.orderId() + "  " + d.reason());
            for (Finding f : d.findings()) {
                out.println("        · [" + f.ruleId() + " · " + f.policyRef() + "] " + f.message());
            }
            if (!d.signals().isEmpty()) {
                d.signals().forEach(s -> out.println("        ! 不可信信号 " + s.source()
                        + "=" + s.label() + "（decisive=" + s.decisive() + "，不影响判决）"));
            }
        }
    }
}
