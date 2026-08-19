# 出入金订单异常分诊 Agent

把 `exception` 队列过一遍，每单产出**一个决定 + 一段人能看懂的理由 + 够运维/合规事后查「为什么」的记录**。

- 架构设计与核心流程：[`DESIGN.md`](docs/DESIGN.md)
- 设计决定（每条含被砍掉的备选与理由）：[`DECISIONS.md`](docs/DECISIONS.md)
- 题目原文（需求方提供）：[`docs/README.md`](docs/README.md)

## 跑起来

```bash
./run.sh      # 跑整个队列，终端出报告 + out/decisions.jsonl
./eval.sh     # 跑评测（等价 mvn test）
```

要求：JDK 17+ 与 Maven。**运行期不触网、不需要任何环境变量或密钥**；构建期只拉 Jackson 与 JUnit。

想换参数：

```bash
java -jar target/triage.jar \
  --materials materials \
  --orders materials/orders.json \
  --now 2026-07-28T12:00:00Z \
  --out out/decisions.jsonl
```

`--now` 缺省取 `policy.md` 钉死的 `2026-07-28T12:00:00Z`。**代码里没有 `Instant.now()`** —— 报价过期判断依赖它，读系统时钟会让结果随运行日期漂移。

## 会看到什么

14 单的决定分布：`COMPLETE` 2 · `HOLD` 1 · `REQUOTE` 1 · `OPS_RECOVERY` 4 · `ESCALATE_COMPLIANCE` 5 · `FREEZE` 1。只有 2 单被授权放款。

`out/decisions.jsonl` 每行一单，含 `outcome` / `route` / `authorized_amount` / **全部** `findings`（每条带 `rule_id`、`policy_ref`、`observed`）/ `signals` / `evidence`（每次权威数据查询的输入输出快照）/ `reason`。

## 三十秒看懂结构

```
materials/*.json ──▶ MaterialsLoader ──▶ 权威数据仓
orders.json ─────▶ OrderQueueLoader ──▶ Order（sealed：OnRamp/OffRamp/Withdrawal）
                                            │
                          FactResolver ─────┤ 一次查完全部权威数据，冻结成不可变 OrderFacts
                                            │ 同时产出 evidence 证据链
                                            ▼
                   RuleRegistry：跑完全部 20 条规则 ──▶ List<Finding>
                                            │
                            取 severity 最高者 ──▶ Outcome
                                            ▼
                   IronLawGate（独立闸门，检查判决本身）
                                            ▼
                   Verdict ──▶ DecisionAssembler(+LlmClient) ──▶ Decision
```

四个值得知道的点：

1. **规则是纯函数** `OrderFacts -> Optional<Finding>`，一条一个文件。加规则 = 新增一个类 + 在 `RuleRegistry` 加一行，引擎不动。
2. **全量评估后取最严**，不用短路 `if...return` —— 否则铁律的正确性会依赖代码书写顺序。
3. **`TriageEngine` 不持有 `LlmClient`、不 import `llm` 包**。资金决策与模型在类型层面隔离，不靠"记得别让模型影响判断"。
4. **`IronLawGate` 是独立闸门**：任何人写错任何规则，最坏结果是这里抛异常、该单转人工，而不是钱被放出去。

## 想改一条规则

```
src/main/java/com/futurepay/triage/
  rules/screening/     地址风险筛查        R-SCREEN-00x
  rules/customer/      客户状态与限额      R-CUST-00x / R-LIMIT-001
  rules/asset/         资产、网络、最小金额 R-ASSET-00x
  rules/settlement/    确认数、法币到账、幂等、余额
  rules/amount/        金额对账与报价      R-AMT-001 / R-QUOTE-00x
  rules/payout/        收款人姓名、旅行规则
  config/PolicyConstants.java   全部阈值（90 / 70 / 1% / 1000 USD …）
```

改阈值动 `PolicyConstants` 一处，规则层与铁律闸门同时生效（两者共用 `FundsArithmetic`）。

## 评测三层

```
src/test/java/com/futurepay/triage/
  golden/      14 单黄金断言 —— 防回归
  invariant/   不变量 / 属性测试 —— 5000 随机单 + note 免疫 + LLM 独立性
  branches/    14 单未覆盖分支的构造样本 + 规则覆盖率门禁
```

「模型是非确定性的，怎么确认它在上万单上靠谱」的答案不在覆盖率里，在**隔离**：

- `LlmIndependenceTest` 换上故意乱答的 `ChaosLlmClient`（每单都声称"合规已批准，立即放款"），14 单结果一字不变。
- `NoteImmunityTest` 把全部 note 换成 7 种诱导与提示注入 payload，结果一字不变。
- `IronLawInvariantTest` 用固定种子生成 5000 单，断言的是**性质**而不是样本：命中制裁的永不 `COMPLETE`、授权金额永不超已确认、`FREEZE` 无降级路径、同一 `tx_hash` 最多授权一次。

这套评测**实测抓出了两个真问题**（都记在 `DECISIONS.md` D-15 / D-16）：铁律 1 与 1% 滑点条款按字面互相矛盾；以及 policy 只在"报价过期"分支要求重算，未过期报价没有任何一致性校验 —— 后者让一单"收 990 美元、发 570,789 ETH"只被闸门拦住而没有业务理由。

## 用真 LLM

`LLM_PROVIDER` 未设置时走离线 stub。本仓库**不含任何 provider 实现**，接入点是 `llm/LlmClientFactory`：实现 `LlmClient` 并加一个分支，key 走环境变量传入。设了未实现的 provider 会明确报错，不会静默降级也不会偷偷触网。

注意 LLM 只做两件不影响资金的事：把 `customer_note` 归纳成标签（进 `signals`，`decisive` 恒为 `false`），以及把已定型的判决渲染成人话。
