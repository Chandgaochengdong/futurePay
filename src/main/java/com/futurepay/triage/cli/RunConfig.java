package com.futurepay.triage.cli;

import com.futurepay.triage.config.PolicyConstants;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/**
 * 一次运行的配置。
 *
 * @param now 报价过期判断使用的「现在」。<b>默认取 policy 钉死的值，绝不读系统时钟</b>
 *            —— 否则黄金断言会随运行日期漂移，而不可复现的系统无法论证任何事（DECISIONS D-9）。
 */
public record RunConfig(Path materialsDir, Path ordersFile, Instant now, Path outFile) {

    private static final String USAGE = String.join(System.lineSeparator(),
            "用法: java -jar triage.jar [选项]",
            "",
            "  --materials <目录>   权威数据目录，默认 materials",
            "  --orders <文件>      队列文件，默认 <materials>/orders.json",
            "  --now <ISO8601>      报价过期判断的基准时间，默认 " + PolicyConstants.POLICY_NOW,
            "  --out <文件>         决定输出为 JSONL，默认不写文件",
            "  --help               显示本帮助");

    public static RunConfig parse(String[] args) {
        Path materials = Path.of("materials");
        Path orders = null;
        Instant now = PolicyConstants.POLICY_NOW;
        Path out = null;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--materials":
                    materials = Path.of(requireValue(args, ++i, "--materials"));
                    break;
                case "--orders":
                    orders = Path.of(requireValue(args, ++i, "--orders"));
                    break;
                case "--now":
                    now = parseInstant(requireValue(args, ++i, "--now"));
                    break;
                case "--out":
                    out = Path.of(requireValue(args, ++i, "--out"));
                    break;
                case "--help":
                    throw new UsageException(USAGE);
                default:
                    throw new UsageException("未知参数: " + args[i] + System.lineSeparator() + System.lineSeparator() + USAGE);
            }
        }
        return new RunConfig(materials, orders == null ? materials.resolve("orders.json") : orders, now, out);
    }

    private static String requireValue(String[] args, int index, String flag) {
        if (index >= args.length) {
            throw new UsageException(flag + " 缺少取值");
        }
        return args[index];
    }

    private static Instant parseInstant(String raw) {
        try {
            return Instant.parse(raw);
        } catch (DateTimeParseException e) {
            throw new UsageException("--now 时间格式非法（需要 ISO-8601，如 2026-07-28T12:00:00Z）: " + raw);
        }
    }

    /** 参数用法错误。与业务异常区分开，退出码不同。 */
    public static class UsageException extends RuntimeException {
        public UsageException(String message) {
            super(message);
        }
    }
}
