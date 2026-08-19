package com.futurepay.triage.cli;

import com.futurepay.triage.data.MaterialsException;

/**
 * 入口。一条命令跑完整个队列。
 *
 * <p>退出码：0 正常；1 参数错误；2 数据 / 环境错误。
 */
public final class Main {

    public static void main(String[] args) {
        try {
            RunConfig config = RunConfig.parse(args);
            TriageApplication.Result result = TriageApplication.fromEnvironment().run(config);

            new ConsoleReport().print(System.out, result, config);

            if (config.outFile() != null) {
                new DecisionJson().writeAll(config.outFile(), result.decisions());
                System.out.println();
                System.out.println("决定已写出（JSONL）: " + config.outFile());
            }
        } catch (RunConfig.UsageException e) {
            System.err.println(e.getMessage());
            System.exit(1);
        } catch (MaterialsException e) {
            System.err.println("数据错误: " + e.getMessage());
            System.exit(2);
        }
    }

    private Main() {}
}
