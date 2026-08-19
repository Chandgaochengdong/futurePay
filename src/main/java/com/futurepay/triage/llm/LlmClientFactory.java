package com.futurepay.triage.llm;

/**
 * 按环境变量选择 LLM 实现。
 *
 * <p>默认走 stub。真 provider 需要显式设置 {@code LLM_PROVIDER}，
 * 且本仓库<b>不包含任何 provider 实现</b>（约束 1 + DECISIONS「我故意没做什么」）：
 * 接入点就在这里，实现一个 {@link LlmClient} 并在下面加一个分支即可。
 *
 * <p>这样做的效果是：默认路径不可能触网、不可能需要 key、不可能产生费用，
 * 而这一点不依赖任何人记得别调线上模型。
 */
public final class LlmClientFactory {

    public static final String PROVIDER_ENV = "LLM_PROVIDER";
    public static final String STUB = "stub";

    private LlmClientFactory() {}

    public static LlmClient fromEnvironment() {
        return fromProvider(System.getenv(PROVIDER_ENV));
    }

    public static LlmClient fromProvider(String provider) {
        if (provider == null || provider.isBlank() || STUB.equalsIgnoreCase(provider)) {
            return new StubLlmClient();
        }
        throw new UnsupportedOperationException(
                "LLM_PROVIDER=" + provider + " 未实现。本仓库只提供离线 stub（默认路径）。"
                        + "接入真 provider：实现 com.futurepay.triage.llm.LlmClient "
                        + "并在 LlmClientFactory 中注册；provider 所需的 key 通过环境变量传入，"
                        + "不要提交进仓库。");
    }
}
