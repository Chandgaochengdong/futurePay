package com.futurepay.triage.engine;

import java.util.HashSet;
import java.util.Set;

/**
 * 已消费的 tx_hash 台账（铁律 3：每笔链上到账 / webhook 只处理一次）。
 *
 * <p>这是本项目<b>唯一一个刻意可变的组件</b>。其余一切都是 record 与纯函数。
 * 之所以破例：函数式做法要为每单复制一份不可变集合，在「上万单」的量级下是 O(n²)。
 * 台账语义是 append-only（只增不删不改），这个可变性是受控的。
 *
 * <p>作用域是单次运行。跨运行不幂等 —— 见 DECISIONS.md D-8 的代价说明：
 * 本系统只输出决定不执行放款，所以重跑不会重复付钱；真接支付通道时必须换成持久化台账。
 */
public final class IdempotencyLedger {

    private final Set<String> consumed = new HashSet<>();

    public boolean isConsumed(String txHash) {
        return txHash != null && consumed.contains(txHash);
    }

    /**
     * 消费一个 tx_hash。
     *
     * <p>首见即消费，<b>与该单最终判成什么无关</b>。这一点是必要的：
     * 如果只在放款成功时才记账，一个被冻结的单的 tx_hash 就能被后来的单复用。
     *
     * @return 是否是首次见到（false 表示重复）
     */
    public boolean consume(String txHash) {
        if (txHash == null) {
            return true;
        }
        return consumed.add(txHash);
    }

    public int size() {
        return consumed.size();
    }
}
