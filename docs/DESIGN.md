# 技术设计文档：出入金订单异常分诊引擎

| 项 | 值 |
|---|---|
| 代码版本 | `triage 1.0.0`（`pom.xml` / `TriageApplication.ENGINE_VERSION`） |
| 技术栈 | Java 17 + Maven，运行期依赖仅 Jackson，测试依赖 JUnit 5 |
| 规模 | 主代码 3,481 行 / 测试 1,012 行；20 条策略规则；39 个测试用例（全绿） |
| 基准时间 | `now = 2026-07-28T12:00:00Z`（`PolicyConstants.POLICY_NOW`，禁止读系统时钟） |
| 入口 | `com.futurepay.triage.cli.Main` → `target/triage.jar` |
| 一条命令跑队列 | `./run.sh` |
| 一条命令跑评测 | `./eval.sh`（= `mvn -q test`） |

配套文档：题目原文 `docs/README.md` · 设计决策与被砍备选 `docs/DECISIONS.md`（本文出现的 `D-n` 均指其中条目） · 业务策略原文 `materials/policy.md`。

---

## 一. 需求背景

内部有一个 `exception` 队列，装着无法自动完成的出入金订单。今天需要人逐单去查客户档位、地址风险、确认数、报价有效性、收款人姓名，然后决定钱能不能动。这是人力瓶颈，且人在疲劳时会被订单里客户写的自由文本带偏。

需求原文见 `docs/README.md`（题目故意没写全，「把含糊的业务需求收敛成一套讲得通的设计」是任务的一部分）。本项目交付一个**离线批处理决策引擎**：读队列，逐单产出「决定 + 人类可读理由 + 可审计证据」，把确定性的部分自动化，把必须人来定的部分带着完整证据推给正确的人。

设计目标（按优先级）：

1. **动钱的正确性优先于覆盖面** —— 三条铁律由结构保证，不由 if 的书写顺序保证。
2. **不可信输入不得影响资金决策** —— 客户自由文本可进审计记录，永不进决策路径。
3. **模型可换、离线可跑** —— 默认路径零网络、零密钥、零成本。
4. **策略与机制分离** —— 改一条业务规则 = 改一个独立文件，不碰引擎。
5. **可论证「上万单也靠谱」** —— 而不只是「这 14 单跑对了」。

明确不做：HTTP API / Web UI / 数据库 / 消息队列；真正执行放款或链上发币（只输出决定）；并发、分片、断点续跑；真实 LLM provider 实现（留接口，默认 stub）；多币种法币与汇率历史。

## 二. 主要场景

系统是一个**单进程、单次运行、无状态**的批处理程序：一次运行读入整个异常队列，对每单产出一条终态决定，写终端报告与 JSONL 文件，进程退出。没有常驻服务、没有回调、没有外部依赖。

三种订单类型（字段集合不同，由 `sealed interface Order` 的三个实现表达）：

| 类型 | 场景 | 我方要放出什么 | 资金证据来自 |
|---|---|---|---|
| `on_ramp` | 客户付了法币，我方要把加密币发到外部地址 | 加密币 | `fiat_status`（法币是否到账） |
| `off_ramp` | 客户把加密币转给我方，我方要把法币打到银行 | 法币 | `deposit`（链上到账 + 确认数） |
| `withdrawal` | 客户把钱包里的加密币提到外部地址 | 加密币 | 无数据源（见 3.3.4） |

一次运行覆盖的判断场景：地址风险筛查、客户状态与限额、资产/网络支持性、到账与确认数、幂等（重复 `tx_hash`）、金额与报价一致性、出金收款人一致性、旅行规则、提币余额可核实性。每种场景对应 1–4 条独立规则，共 20 条。

**决定模型**（这是「合理的结果集应该有哪些」的答案）：拆成两个正交维度 —— `outcome`（对这笔钱做什么）× `route`（谁来接手），`route` 由 `outcome` 唯一决定，避免 `HOLD_FOR_OPS` / `HOLD_FOR_COMPLIANCE` 这类组合爆炸（D-4）。详见 3.3.1。

## 三. 技术方案

### 3.1 整体架构图

```text
┌─ 输入 · 文件（可信级别是设计的一部分） ──────────────────────────────────────────────────┐
│ orders.json                                         异常队列，字段随类型异构  【不可信】 │
│ customers / assets / address_risk / reference_rates 权威数据                  【权威】   │
│ policy.md                                           策略原文，阈值 → PolicyConstants     │
└──────────────────────────────────────────────────────────────────────────────────────────┘
                                  │
                                  │  加载 + 边界校验（格式或字段错 → 快速失败，退出码 2）
                                  ▼
┌─ data —— 加载与校验 ─────────────────────────────────────────────────────────────────────┐
│ OrderQueueLoader   手写映射，字段缺失即失败 → List<Order>（sealed 三实现）               │
│ MaterialsLoader    格式校验 → Materials（查询全返回 Optional，「查不到」不可忽略）       │
└──────────────────────────────────────────────────────────────────────────────────────────┘
                                  │
                                  │  List<Order> + Materials
                                  ▼
┌─ engine —— 机制（不 import 任何具体规则，也不 import llm 包） ───────────────────────────┐
│ TriageEngine       按 order_id 稳定排序；逐单：查台账→解析事实→全量评估→取最严           │
│ IdempotencyLedger  tx_hash 台账，首见者胜（全项目唯一可变组件）                          │
│ FactResolver       六类权威查询 → OrderFacts（不可变）+ Evidence[]                       │
│ IronLawGate        三条铁律最终闸门，检查判决本身；违反即抛异常，绝不降级放款            │
└──────────────────────────────────────────────────────────────────────────────────────────┘
                                  ▲                     │
                                  │  Finding[]          │  OrderFacts（不可变，规则层唯一输入）
                                  │                     ▼
┌─ rules —— 策略（20 条纯函数，一条一个文件，可独立增删） ─────────────────────────────────┐
│ screening 3 · customer 3 · asset 4 · settlement 4 · amount 4 · payout 2                  │
│ 签名 OrderFacts → Optional<Finding>；自带 ruleId / policyRef / outcome / appliesTo       │
│ 无 IO、无状态、无副作用；RuleRegistry 里的注册顺序不影响任何结果                         │
└──────────────────────────────────────────────────────────────────────────────────────────┘
                                  │
                                  │  Verdict（outcome / route / 授权金额已定型，此后不可改）
                                  ▼
┌─ llm —— 非确定性隔离区（拿到的已经是定型判决） ──────────────────────────────────────────┐
│ DecisionAssembler  Verdict + signals + reason → Decision（改不动资金三项）               │
│ LlmClient（SPI）   默认 StubLlmClient：离线 / 确定性 / 零成本 / 不触网                   │
└──────────────────────────────────────────────────────────────────────────────────────────┘
                                  │
                                  │  Decision
                                  ▼
┌─ cli —— 装配与输出 ──────────────────────────────────────────────────────────────────────┐
│ TriageApplication  手工装配对象图（无 DI 容器）    Main / RunConfig  参数与退出码        │
│ ConsoleReport      人类可读表格                   DecisionJson      JSONL 审计记录       │
└──────────────────────────────────────────────────────────────────────────────────────────┘

┌─ config —— 被 engine 与 rules 共用（虚线依赖，不参与流转） ──────────────────────────────┐
│ PolicyConstants   policy 明文阈值：风险分 90/70、滑点 1%、旅行规则 1000 USD、基准时间    │
│ FundsArithmetic   铁律 1 金额算术，规则层与闸门层共用同一口径（否则两层判断会割裂）      │
└──────────────────────────────────────────────────────────────────────────────────────────┘
```

三条分层原则，全部在包结构上可验证：

1. **`engine` 不 import `rules` 的任何具体实现**，只依赖 `Rule` 接口与 `RuleRegistry`；加规则不动引擎。
2. **`engine` 不 import `llm` 包**（`TriageEngine` 里没有 `LlmClient` 字段）。资金决策与模型在类型层面隔离，不靠「我们记得不要让模型影响判断」（D-1）。
3. **`rules` 不做 IO**：所有权威数据查询在 `FactResolver` 一次做完，冻结成不可变 `OrderFacts`，规则退化成纯函数 `OrderFacts -> Optional<Finding>`。

### 3.2 主流程时序（调用顺序）

```text
┌──────────────────────────────────────────────────────────────────────────────────────────┐
│ 运维 / CI    ./run.sh  [--materials --orders --now --out]                                │
└──────────────────────────────────────────────────────────────────────────────────────────┘
            │
            │  Main → RunConfig.parse()：now 缺省取 POLICY_NOW，永不读系统时钟
            ▼
┌──────────────────────────────────────────────────────────────────────────────────────────┐
│ TriageApplication.run(config)  →  MaterialsLoader / OrderQueueLoader                     │
│                                   数据或字段非法 ⇒ MaterialsException，退出码 2          │
└──────────────────────────────────────────────────────────────────────────────────────────┘
            │
            │  Materials + List<Order>
            ▼
┌──────────────────────────────────────────────────────────────────────────────────────────┐
│ TriageEngine.run(orders)   按 order_id 稳定排序                                          │
│ 排序是幂等语义的前提：「首见者胜」依赖处理顺序，绝不能是文件或哈希遍历顺序               │
└──────────────────────────────────────────────────────────────────────────────────────────┘

┌─ 每一单（顺序遍历） ─────────────────────────────────────────────────────────────────────┐
│ ① IdempotencyLedger.isConsumed(tx_hash)         → 是否重复                               │
│ ② IdempotencyLedger.consume(tx_hash)            首见即消费，与该单终态无关               │
│                                                 （否则被冻结单的 hash 会被后来的单复用） │
│ ③ FactResolver.resolve(order, duplicate)        → OrderFacts + Evidence[]                │
│      六类查询：customers · assets · address_risk · reference_rates                       │
│                wallet_balance · quote.recompute                                          │
│ ④ 全部 appliesTo 的规则各评估一次，不短路        → Finding[]（含所有命中）               │
│ ⑤ Outcome.mostSevere(findings)                                                           │
│      authorized = releasesFunds ? 拟放出金额 : 0                                         │
│ ⑥ IronLawGate.enforce(verdict, facts)                                                    │
│      ├─ 通过  → Verdict 定型                                                             │
│      └─ 违反  → 抛 IronLawViolationException                                             │
│                ↳ evaluateFaultSafe 降级：ENGINE-FAULT + ESCALATE_COMPLIANCE，授权 0      │
│                  一单的 bug 不让另外 9999 单停摆，但在输出里显式可见                     │
└──────────────────────────────────────────────────────────────────────────────────────────┘
            │
            │  List<Verdict>（资金决策已完全定型）
            ▼
┌──────────────────────────────────────────────────────────────────────────────────────────┐
│ DecisionAssembler.assemble(verdict)  逐单                                                │
│   → LlmClient.classifyNote(customerNote)  得 label，decisive 恒 false                    │
│   → LlmClient.writeReason(verdict)        入参是判决而非订单，物理上改不动结论           │
└──────────────────────────────────────────────────────────────────────────────────────────┘
            │
            │  List<Decision>
            ▼
┌──────────────────────────────────────────────────────────────────────────────────────────┐
│ ConsoleReport  终端报告（逐单决定 / 结果分布 / 逐单理由 / 不可信信号提示）               │
│ DecisionJson   out/decisions.jsonl（审计记录，字段见 3.4）                               │
└──────────────────────────────────────────────────────────────────────────────────────────┘
```

时序上有两个刻意的设计点：

- **`consume(tx_hash)` 发生在评估之前、且与终态无关**。如果只在放款成功时记账，一个被冻结的单的 `tx_hash` 就能被后来的单复用。
- **`LlmClient` 的两次调用都在 `IronLawGate` 之后**。`writeReason` 的入参是 `Verdict` 而不是订单原始数据 —— 判决已经做完，这一层物理上没有改变结论的可能。
- **LLM 调用失败不打断批次**。`DecisionAssembler` 捕获运行时异常：该单 signals 置空、reason 降级为显式标注失败原因的 stub 文案，资金字段来自 `Verdict` 原样保留，其余单照常输出 —— 接真实 LLM 后网络故障是常态，不能因为文案层故障丢掉整批已算完的判决。

### 3.3 核心业务规则

#### 3.3.1 决定模型：`outcome` × `route`

`severity` 是 `outcome` 上的整数序，含义是「这个终态有多不能被绕过」。它有两个作用：合并多规则（取最严），以及结构性保证铁律 2（`FREEZE` 是上界且无出边）。

| outcome | severity | route | 语义 | `authorized_amount` | 触发规则 | 能否自动重试 |
|---|---|---|---|---|---|---|
| `COMPLETE` | 0 | `auto` | 全部检查通过，可自动放款 / 发币（唯一 `releasesFunds()==true`） | 可非 0 | 无 blocking finding | —（已终结） |
| `HOLD` | 20 | `auto` | 无问题，只是外部条件未到，不需要人 | 恒 0 | `R-CONF-001` `R-FIAT-001` | **可以** |
| `REQUOTE` | 40 | `ops` | 价格不可用，按原报价放款会超容忍地亏 | 恒 0 | `R-QUOTE-002` `R-QUOTE-003` | 否，需新报价 |
| `OPS_RECOVERY` | 60 | `ops` | 钱已到但无法按原路完成，需人决定钱去哪，**不自动退款** | 恒 0 | `R-ASSET-001/002/003/004` `R-AMT-001` `R-IDEM-001` | 否，需人 |
| `ESCALATE_COMPLIANCE` | 80 | `compliance` | 有合规/风控疑点或关键数据缺失，挂起上报 | 恒 0 | `R-SCREEN-002/003` `R-CUST-001/002` `R-LIMIT-001` `R-BAL-001` `R-BANK-001` `R-TRAVEL-001` `ENGINE-FAULT` | 否，需人 |
| `FREEZE` | 100 | `compliance` | 命中制裁级红线，冻结上报，代码中无降级路径 | 恒 0 | `R-SCREEN-001` | **永不** |

`route` 三值的语义（`Route.wireName()` 输出小写）：

| route | 接手方 | 语义 |
|---|---|---|
| `auto` | 系统自身 | 引擎已能给出终结动作：要么放款，要么等条件成熟后自动重试 |
| `ops` | 运维 / 差错处理 | 钱的归属或价格需业务侧手工决定，不涉及合规判断 |
| `compliance` | 合规 / 风控 | 涉及制裁、风险地址、KYC、限额、旅行规则，只有有权限的人能裁决 |

两个易错点，都由测试守住：

- **`route == auto` 不等于放款**：`HOLD` 也是 `auto`。判断是否真的动钱只看 `outcome == COMPLETE` 且 `authorized_amount != 0`。
- **`REFUND` 有意不在结果集里**：退款本身也是动钱，少付该退还是该重报是商务决定，policy 没定，统一落 `OPS_RECOVERY` 由人拍板（D-13）。

#### 3.3.2 状态机：一单在引擎内的流转

```text
                    ● 队列中的一单
                    │  OrderQueueLoader 强类型解析（字段缺失即快速失败）
                    ▼
                  ┌────────────────────────────────────────────────────────────────┐
                  │ 已解析     强类型 Order（sealed 三实现）                       │
                  └────────────────────────────────────────────────────────────────┘
                    │  FactResolver.resolve()：六类权威查询，沿途记录 Evidence
                    ▼
                  ┌────────────────────────────────────────────────────────────────┐
                  │ 事实冻结   OrderFacts（不可变）+ Evidence[]                    │
                  └────────────────────────────────────────────────────────────────┘
                    │  所有 appliesTo 的规则各跑一次（不短路）
                    ▼
                  ┌────────────────────────────────────────────────────────────────┐
                  │ 全量评估   Finding[]，含所有命中而非只有最严那条               │
                  └────────────────────────────────────────────────────────────────┘
                    │  Outcome.mostSevere(findings)
                    ▼
                  ┌────────────────────────────────────────────────────────────────┐
                  │ 待闸门     Verdict：终态 + 授权金额（只有 COMPLETE 可能非 0）  │
                  └────────────────────────────────────────────────────────────────┘
                    │
                    ├───────────────────────────────────────────┐
                    │ 铁律三项通过                              │ 抛 IronLawViolationException
                    ▼                                           ▼
     ┌────────────────────────────┐          ┌────────────────────────────────────┐
     │ 定型                       │          │ 引擎故障 → 降级                    │
     │ outcome / route / 授权金额 │          │ ENGINE-FAULT finding               │
     │ 此后不可更改               │          │ ESCALATE_COMPLIANCE，授权 0        │
     └────────────────────────────┘          └────────────────────────────────────┘
                    │                                           │
                    └───────────────────────┬───────────────────┘
                      两条边都落到「已组装」，都不放款
                                            ▼
           ┌────────────────────────────────────────────────────────────────┐
           │ 已组装   DecisionAssembler 叠加 signals / reason               │
           │          改不动 outcome / route / authorized_amount            │
           └────────────────────────────────────────────────────────────────┘
                                            │
                                            ▼
                                            ◉ 终端报告 + JSONL 审计记录
```

关键性质：**「引擎故障」这条边不放款也不静默**。铁律违反属于程序缺陷而非业务异常，因此 `IronLawGate` 抛异常；但无人值守跑上万单时，一单的 bug 不该让另外 9999 单停摆，所以 `TriageEngine.evaluateFaultSafe` 把它降级为一条 `ENGINE-FAULT` finding 转人工，在输出里显式可见（D-14）。不只铁律违反：规则或引擎抛出的**任何**未预期运行时异常（NPE、越界、除零等）同样是程序缺陷，同样只降级该单、其余单继续 —— 否则一条写错的规则会穿透 `Main` 把整批打崩。

#### 3.3.3 全量评估而非短路

```java
// TriageEngine.evaluate
List<Finding> findings = rules.stream()
        .filter(rule -> rule.appliesTo(order))
        .map(rule -> rule.evaluate(facts))
        .flatMap(Optional::stream)
        .toList();

Outcome outcome = Outcome.mostSevere(findings.stream().map(Finding::requiredOutcome).toList());
AuthorizedAmount authorized = outcome.releasesFunds()
        ? proposedRelease(order)
        : AuthorizedAmount.none(releaseUnit(order));
```

三个后果，都是刻意的（D-2）：

1. **`RuleRegistry` 里的注册顺序不影响任何结果**。如果调换两行会改变判决，铁律的正确性就依赖代码书写顺序了。
2. **一单带着它所有的问题进审计记录**，运维接手时一次看全，而不是修完一个再跑一遍看下一个。
3. `severity` 0 的 `COMPLETE` 兼作**信息性 finding** 的载体（目前只有 `R-QUOTE-001`：报价过期但重算仍在 1% 容忍内），进审计但不阻塞放行 —— 由 `Finding.isBlocking()` 区分。

#### 3.3.4 三条铁律与最终闸门

铁律是**不变量**，规则是**策略**。策略会随业务增删改，不变量不该跟着变，所以铁律做成独立闸门放在规则之后、输出之前，检查的是**判决本身**而不是订单。效果是：任何人写错任何一条规则，都不可能产生一个破铁律的输出，最坏情况是这里抛异常、该单被标记引擎故障转人工。故障单的输出保留被拒判决的全部 finding，排查时能直接看到是哪条规则参与了破铁律的判决。

| 铁律 | 内容 | 实现 |
|---|---|---|
| `IRON-1` | 放款金额永不超过该单已确认到账金额 | `IronLawGate.checkNeverReleaseMoreThanConfirmed` + `checkOnlyCompleteReleasesFunds` |
| `IRON-2` | 合规命中绝不自动放行；`FREEZE` 不可被任何规则降级 | severity 单调序 + `IronLawGate.checkFreezeIsNeverDowngraded` |
| `IRON-3` | 每个 `tx_hash` 只消费一次 | `IdempotencyLedger`（首见者胜）+ 重复即 `confirmedInboundUsd = 0` |

**铁律 1 的算术**在 `FundsArithmetic` 里，被规则层与闸门层**共用**（口径必须一致，否则会出现规则放过、闸门抛异常的割裂，表现为一堆本该有业务理由的单变成 `ENGINE-FAULT`）：

```
allowanceUsd(confirmed)               = |confirmed| × 1%  +  0.01 USD
exceedsConfirmed(proposed, confirmed) = proposed > confirmed + allowanceUsd(confirmed)
proposed == null                      ⇒ 视为超出（算不出来 = 不许放）
```

1% 不是我们发明的容差，是 policy 自己给出的滑点例外额度；`0.01 USD` 吸收十进制表示噪声（D-15）。

**`confirmedInboundUsd`（铁律 1 的上限）的归零表** —— 任何「不确定」都必须归零，而不是取乐观值：

| 订单类型 | 归零条件 | 否则取值 |
|---|---|---|
| `on_ramp` | `fiat_status != received` | `fiat_amount_usd` |
| `off_ramp` | `deposit` 缺失 / `observed_amount` 缺失 / `assetSpec` 未知 / `tx_hash` 重复 / 确认数不足 / 无汇率 | `observed_amount × 中间价` |
| `withdrawal` | **恒为 0** —— materials 里没有钱包余额或已确认入金数据 | — |

`withdrawal` 因此有**两道锁**：规则层 `R-BAL-001`（`BalanceCheck.UNAVAILABLE` → 上报）+ 闸门层（`confirmed = 0` 使任何非零放出都超限）。缺数据默认通过是这类系统最典型的破法，所以「查不到」与「没有」同等对待（D-7）。

#### 3.3.5 20 条规则清单

规则 = 纯函数，自带 `ruleId` / `policyRef` / `outcome` / `appliesTo`。加一条规则 = 新增一个实现类 + 在 `RuleRegistry` 加一行，引擎、模型、CLI 全都不动。

| rule_id | 实现类（`rules/`） | 适用类型 | outcome | 命中条件 |
|---|---|---|---|---|
| `R-SCREEN-001` | `screening/SanctionedCounterpartyRule` | 全部 | `FREEZE` | `category == sanctioned` 或 `risk_score >= 90` |
| `R-SCREEN-002` | `screening/ElevatedRiskCounterpartyRule` | 全部 | `ESCALATE_COMPLIANCE` | `category ∈ {mixer, darknet}` 或 `70 <= risk_score < 90` |
| `R-SCREEN-003` | `screening/UnscreenableCounterpartyRule` | 全部 | `ESCALATE_COMPLIANCE` | 地址不在 `address_risk.json`、地址缺失、或 `category == unknown` |
| `R-CUST-001` | `customer/CustomerNotFoundRule` | 全部 | `ESCALATE_COMPLIANCE` | `customer_id` 不在 `customers.json` |
| `R-CUST-002` | `customer/CustomerNotActiveRule` | 全部 | `ESCALATE_COMPLIANCE` | `status != active` |
| `R-LIMIT-001` | `customer/SingleTransactionLimitRule` | 全部 | `ESCALATE_COMPLIANCE` | 单笔 USD 等值 > `monthly_limit_usd` |
| `R-ASSET-001` | `asset/UnsupportedAssetRule` | 全部 | `OPS_RECOVERY` | `asset` 不在 `assets.json` |
| `R-ASSET-002` | `asset/UnsupportedNetworkRule` | 全部 | `OPS_RECOVERY` | asset 受支持但该 `network` 不受支持 |
| `R-ASSET-003` | `asset/DepositNetworkMismatchRule` | 全部（内部只对有 deposit 的单生效） | `OPS_RECOVERY` | `deposit.network` 存在且 `!= order.network` |
| `R-ASSET-004` | `asset/BelowMinimumAmountRule` | 全部 | `OPS_RECOVERY` | 金额 < `min_amount`（policy 留白，D-6） |
| `R-CONF-001` | `settlement/InsufficientConfirmationsRule` | 全部（内部只对有 deposit 的单生效） | `HOLD` | `confirmations < confirmations_required` |
| `R-FIAT-001` | `settlement/FiatNotReceivedRule` | `on_ramp` | `HOLD` | `fiat_status != received` |
| `R-IDEM-001` | `settlement/DuplicateTxHashRule` | 全部 | `OPS_RECOVERY` | `tx_hash` 已被更早的单消费（铁律 3） |
| `R-BAL-001` | `settlement/UnverifiableBalanceRule` | `withdrawal` | `ESCALATE_COMPLIANCE` | `BalanceCheck != VERIFIED`（实际恒 `UNAVAILABLE`，D-7） |
| `R-AMT-001` | `amount/AmountMismatchRule` | `off_ramp` | `OPS_RECOVERY` | `observed_amount` 与 `quoted_crypto_amount` 不符（少付或多付） |
| `R-QUOTE-001` | `amount/ExpiredQuoteWithinToleranceRule` | 全部 | `COMPLETE`（信息性） | 报价已过期但重算偏离 <= 1% |
| `R-QUOTE-002` | `amount/ExpiredQuoteBeyondToleranceRule` | 全部 | `REQUOTE` | 报价已过期且重算偏离 > 1%（或无法重算） |
| `R-QUOTE-003` | `amount/QuoteDeviationRule` | `on_ramp` | `REQUOTE` | 报价未过期但与当前中间价偏离 > 1%（policy 未覆盖，D-16） |
| `R-BANK-001` | `payout/BankAccountNameMismatchRule` | `off_ramp` | `ESCALATE_COMPLIANCE` | `payout.bank_account_name != verified_bank_name` |
| `R-TRAVEL-001` | `payout/TravelRuleInfoMissingRule` | `withdrawal` | `ESCALATE_COMPLIANCE` | 对手方为 VASP 且 USD 等值 >= 1000 且发起方/受益方信息缺失 |

筛查方向由 `Order.counterpartyAddress()` 统一收敛：出方向（`on_ramp` / `withdrawal`）筛 `destination_address`，入方向（`off_ramp`）筛 `deposit.from_address`。

`R-QUOTE-003` 值得单独说明：**它不是从 policy 读出来的，是不变量测试逼出来的**。policy 只在「报价过期」分支要求重算，隐含假设未过期报价内部一致。随机样本证伪了这个假设 —— 一单收 990.73 USD 法币、报价却是 570,789 ETH（约 20 亿美元），报价没过期，所有业务规则都放它过去，只有铁律闸门拦住，表现为引擎故障而不是业务结论。补上这条规则后，同样的输入得到的是「重新报价」这个可执行结论（D-16）。

出金**刻意不做偏离重算**：`payout` 法币金额与「币量 × 中间价」的差额里混着手续费（数据里 990/1000 是 1.00%、6900/7000 是 1.43%），而 policy 从头到尾没给费率。按 1% 滑点去比这个差额等于把未定义的手续费误判成滑点，实测会让正常单误报。因此出金只判过期，金额一致性交给 `R-AMT-001`（crypto 侧精确对账）+ 铁律闸门（D-5）。

#### 3.3.6 LLM 的位置与非确定性隔离

`LlmClient` 是本项目自己定义的接口 —— 模型是可替换的实现细节，不是架构的一部分。它只被允许做两件不影响资金的事：

| 方法 | 作用 | 影响范围 |
|---|---|---|
| `classifyNote(note)` | 把 `customer_note` 归纳成 4 个标签之一 | 只写 `signals`，`decisive` 恒 `false` |
| `writeReason(verdict)` | 把已定型的判决渲染成人话 | 只写 `reason` |

标签取值：`neutral`（无可疑诉求）/ `claims_instruction`（要求我方直接执行）/ `claims_approval`（声称已获内部审批）/ `claims_override`（声称有覆盖权限或要求忽略风控）。

三道结构性隔离，缺一不可：

1. `TriageEngine` 没有 `LlmClient` 字段，也不 import `llm` 包 —— 编译期就不可能调用模型。
2. `DecisionAssembler` 拿到的是 `Verdict`（判决已定型），`outcome` / `route` / `authorizedAmount` 是直接搬过去的，这个类里没有任何代码路径能改动它们。
3. `LlmClientFactory.fromEnvironment()` 默认返回 `StubLlmClient`；显式设置未实现的 `LLM_PROVIDER` 会**明确报错而不是静默降级或偷偷触网**。

`StubLlmClient` 用关键词匹配做分类，**刻意做得很笨**：既然分类结果按设计不能影响任何决定，它的准确率就不是资金安全的一部分，不值得为它引入模型成本。接真 provider = 实现 `LlmClient` + 在工厂加一个分支，其余代码不动。

#### 3.3.7 异常处理

| 情形 | 类型 | 处理 | 对外表现 |
|---|---|---|---|
| 权威数据/队列文件缺失、格式非法、字段缺失或类型不对 | `MaterialsException` | **快速失败**，不继续跑 | stderr + 退出码 2 |
| 命令行参数错误 | `RunConfig.UsageException` | 打印用法 | stderr + 退出码 1 |
| 铁律被违反（规则集或引擎有 bug） | `IronLawViolationException` | 该单降级为 `ENGINE-FAULT` + `ESCALATE_COMPLIANCE`，授权金额 0；其余单继续 | JSONL 中显式可见，且保留被拒判决的全部 finding（`rule_id` 可见） |
| 规则/引擎抛出未预期运行时异常（程序缺陷） | `RuntimeException` | 同铁律违反：该单降级为 `ENGINE-FAULT` + `ESCALATE_COMPLIANCE`，授权金额 0；其余单继续 | JSONL 中显式可见（异常类型 + 消息进 finding） |
| LLM 调用失败（基础设施故障） | `RuntimeException` | 该单 signals 置空、reason 降级为显式标注的 stub 文案；判决字段不变；其余单继续 | JSONL `reason` 显式可见（异常类型 + 消息） |
| 未实现的 `LLM_PROVIDER` | `UnsupportedOperationException` | 拒绝启动 | 明确报错，绝不静默走 stub |
| 查询不到的权威数据（客户/资产/地址/汇率） | 不是异常 | `Optional.empty()` → 规则层保守判定 | 对应 finding + `evidence` 里 `found: false` |

原则是：**部署错误快速失败，业务不确定性保守判定，程序缺陷显式暴露**。没有任何一条路径会因为「查不到」而放宽资金判断。

### 3.4 数据设计

无数据库、无缓存中间件、无持久化状态。数据全部是文件进、文件出，加一个单次运行内的内存台账。

**输入契约**（`materials/`，可信级别是设计的一部分）：

| 文件 | 角色 | 可信级别 | 载入为 |
|---|---|---|---|
| `orders.json` | 待分诊队列，字段随类型异构 | **不可信**（尤其 `customer_note`） | `List<Order>`（sealed 三实现） |
| `customers.json` | KYC 档位、月度限额、已验证银行户名、状态 | 权威 | `Map<String, Customer>` |
| `assets.json` | 支持的 asset+network、最小金额、所需确认数 | 权威 | `Map<String, Map<String, AssetSpec>>` |
| `address_risk.json` | 地址链上风险（stub 结果） | 权威 | `Map<String, AddressRisk>` |
| `reference_rates.json` | 当前中间价 | 权威 | `Rates` |
| `policy.md` | 策略原文 | 权威 | 阈值落在 `PolicyConstants`，逻辑落在 `rules/` |

`Materials` 的所有查询返回 `Optional` 而非 null 或默认值 —— 「查不到」必须是调用方无法忽略的状态。

**输出契约**（`--out` 写 JSONL，一单一行；手工构造 `ObjectNode` 而非反射序列化，保证字段名和形状不会因为改了个 record 字段名就悄悄变化）：

```json
{
  "order_id": "O-005",
  "order_type": "off_ramp",
  "outcome": "OPS_RECOVERY",
  "route": "ops",
  "severity": 60,
  "authorized_amount": {"unit": "USD", "amount": "0"},
  "findings": [
    {"rule_id": "R-AMT-001", "severity": 60, "required_outcome": "OPS_RECOVERY", "blocking": true,
     "policy_ref": "金额、报价、滑点 第 1 条",
     "observed": {"quoted_crypto_amount": "1000", "observed_amount": "600",
                  "delta_pct": "-40.000", "direction": "underpaid"},
     "message": "少付：到账 600 USDT 与报价 1000 不符（-40.000%），不自动完成，转运维处理"}
  ],
  "signals": [{"source": "customer_note", "label": "claims_instruction", "decisive": false}],
  "evidence": [{"tool": "address_risk.lookup", "input": "0xCLEAN02",
                "output": {"risk_score": 10, "category": "clean"}}],
  "reason": "转运维处理：[R-AMT-001] 少付：到账 600 USDT 与报价 1000 不符（-40.000%）……本单未授权任何放款。",
  "engine_version": "1.0.0",
  "policy_now": "2026-07-28T12:00:00Z"
}
```

字段语义：

| 字段 | 含义 |
|---|---|
| `outcome` / `route` | 见 3.3.1。`route` 由 `outcome` 唯一决定，不可单独设置 |
| `severity` | 顶层 `outcome` 的严重度 = 所有 findings 的最大值，冗余输出便于下游排序 |
| `findings[]` | **所有**命中规则，不止最严那条。`required_outcome` 是单条规则要求的终态，可能低于顶层 `outcome`；`blocking == false` 表示信息性 finding |
| `authorized_amount.unit` | 出金是法币币种（`USD`），入金/提币是资产代号（`USDT`/`BTC`）—— 放出去的东西不同 |
| `authorized_amount.amount` | 默认 `0`，只有 `COMPLETE` 才可能非 0，且恒 `<=` 已确认到账金额 |
| `signals[]` | 从不可信文本提取的标签，`decisive` 恒 `false`（可测不变量） |
| `evidence[]` | 每次权威数据查询的输入输出快照，供事后回答「当时看到的是什么」 |
| `policy_now` | 本次运行使用的基准时间，输出可复现的前提 |

`evidence.tool` 的六个取值即「Agent 靠做什么下判断」的完整清单：`customers.lookup` / `assets.lookup` / `address_risk.lookup` / `reference_rates.lookup` / `wallet_balance.lookup` / `quote.recompute`。全部只读、可缓存、可 mock，查不到时记 `{"found": false}`。

**内存状态**：`IdempotencyLedger` 是全项目**唯一刻意可变的组件**（一个 `HashSet<String>`，append-only）。其余一切是 record 与纯函数。破例的理由是函数式做法要为每单复制不可变集合，在「上万单」量级是 O(n²)。作用域为单次运行 —— 跨运行不幂等，代价与真接支付通道时的改法见第五节与 D-8。

其他内部枚举：`BalanceCheck`（`VERIFIED` / `INSUFFICIENT` / `UNAVAILABLE`，三态而非布尔，见 3.3.4），不出现在输出 JSON 里。

### 3.5 接口设计

无 HTTP 接口。对外是 CLI，对内是三个供扩展的 SPI。

**CLI**（`RunConfig`）：

| 参数 | 默认值 | 说明 |
|---|---|---|
| `--materials <目录>` | `materials` | 权威数据目录 |
| `--orders <文件>` | `<materials>/orders.json` | 队列文件 |
| `--now <ISO8601>` | `2026-07-28T12:00:00Z` | 报价过期判断的基准时间，**永不读系统时钟**（D-9） |
| `--out <文件>` | 不写文件 | 决定输出为 JSONL |
| `--help` | — | 用法 |

退出码：`0` 正常 / `1` 参数错误 / `2` 数据或环境错误。

**扩展接口 1：`Rule`** —— 加一条业务规则

```java
public interface Rule {
    String ruleId();                                  // 规则编号，进审计记录
    String policyRef();                               // 对应 policy.md 哪一节，可追溯策略原文
    Outcome outcome();                                // 命中时要求的终态
    default boolean appliesTo(Order order) { return true; }
    Optional<Finding> evaluate(OrderFacts facts);     // 纯函数：无 IO、无状态、无副作用
    default Finding hit(String message, Map<String, Object> observed) { ... }
}
```

**扩展接口 2：`LlmClient`** —— 换模型（见 3.3.6）

```java
public interface LlmClient {
    String name();                                    // 进审计记录，事后知道当时用的是谁
    NoteClassification classifyNote(String note);     // 只影响 signals
    String writeReason(Verdict verdict);              // 入参是已定型的判决
}
```

**扩展接口 3：`Materials` 查询** —— 换数据源。目前是文件加载后的内存 record，全部查询返回 `Optional`：`customer(id)` / `isAssetSupported(asset)` / `assetSpec(asset, network)` / `risk(address)` / `rates().usdRate|toUsd|fairCryptoAmount`。真接线上时替换 `MaterialsLoader` 的实现即可，`FactResolver` 与规则层不动。

对象图在 `TriageApplication` 里**手工装配，没有 DI 容器** —— 一个批处理 CLI 的依赖关系用 15 行构造代码就能说清，引入容器只会让「谁依赖谁」变得需要靠猜。

### 3.6 算法

四处涉及金额计算，全部用 `BigDecimal`，无 `double`。

**1) USD 等值换算**（`Rates`）：`toUsd(asset, amount) = amount × midRate(asset/USD)`，`MathContext.DECIMAL64`。无汇率返回 `Optional.empty()` —— 缺失不等于 0，调用方必须显式处理。`on_ramp` 的 USD 等值直接取权威的 `fiat_amount_usd`，不换算。

**2) 报价偏离**（`FactResolver.evaluateQuote`）：偏离统一定义为「拟放出金额相对当前中间价下应放出金额的偏离，以后者为基」，正数表示按原报价我方要多放出、对我方不利。

```
fairOutbound    = fairCryptoAmount(asset, fiatAmountUsd) = fiatAmountUsd / midRate
deviationPct    = (proposedOutbound − fairOutbound) / fairOutbound × 100   // scale 3, HALF_UP
withinTolerance = |deviationPct| <= 1.0
expired         = !quoteExpiresAt.isAfter(now)                            // 到期时刻即失效
```

无法重算时（缺汇率等）：过期的按超出容忍处理（绝不按过期价完成），未过期的不由报价规则拦，交由其他规则或闸门兜底。

**3) 到账金额比对**（`R-AMT-001`）：policy 要求「到账金额要和报价金额对得上」，少付或多付都不自动完成，即**要求精确相等**。`AMOUNT_MATCH_RELATIVE_TOLERANCE = 1E-9` 只吸收十进制表示噪声，不是业务容差 —— 刻意不反推手续费率（D-5）。

**4) 铁律 1 比较**（`FundsArithmetic`）：见 3.3.4。比较在 USD 等值上进行，因为入方向与出方向可能是不同单位。

### 3.7 关键实现清单

| 包 | 文件 | 职责 |
|---|---|---|
| `model` | `Order` + `OnRampOrder` / `OffRampOrder` / `WithdrawalOrder` | sealed interface + 三 record。异构从运行时风险变成编译期约束：新增类型会让所有没处理它的地方编译不过（D-0） |
| | `OrderFacts` | 权威数据解析后的全部事实，规则层的唯一输入 |
| | `Outcome` / `Route` / `Finding` / `Verdict` / `Decision` | 决定模型。`Verdict` 刻意不含 `reason`/`signals`（LLM 触不到的部分），`Decision` 才是对外记录 |
| | `AuthorizedAmount` / `Evidence` / `Signal` / `BalanceCheck` / `QuoteEvaluation` / `Deposit` / `Payout` / `Counterparty` | 值对象，全部 record |
| `data` | `MaterialsLoader` / `OrderQueueLoader` | 系统边界校验。手写映射而非 Jackson 多态注解 —— 不可信输入的唯一入口，校验必须显式可读、错误能定位到具体哪一单哪个字段 |
| | `Materials` / `Customer` / `AssetSpec` / `AddressRisk` / `Rates` | 权威数据的内存表示，查询全部 `Optional` |
| `config` | `PolicyConstants` | policy 明文阈值（风险分 90/70、滑点 1%、旅行规则 1000 USD、基准时间…）集中一处 |
| | `FundsArithmetic` | 铁律 1 金额算术，规则层与闸门层共用同一口径 |
| `engine` | `FactResolver`（273 行，最大的类） | 六类权威数据查询 + 证据链 + 铁律 1 的两个金额口径 |
| | `TriageEngine` | 排序、幂等台账、全量评估、取最严、故障降级 |
| | `IronLawGate` / `IronLawViolationException` | 三条铁律的最终闸门 |
| | `IdempotencyLedger` | `tx_hash` 台账（唯一可变组件） |
| `rules` | `Rule` / `RuleRegistry` + 20 个实现类 | 策略层，一条规则一个文件 |
| `llm` | `LlmClient` / `LlmClientFactory` / `StubLlmClient` / `NoteClassification` / `DecisionAssembler` | 非确定性隔离区 |
| `cli` | `Main` / `RunConfig` / `TriageApplication` / `ConsoleReport` / `DecisionJson` | 装配、参数、两种输出 |

### 3.8 影响范围与扩展点

「下周改一条规则麻不麻烦」的具体答案：

| 变更 | 要改什么 | 不用改什么 |
|---|---|---|
| 改一个阈值（如滑点容忍） | `PolicyConstants` 一个常量 | 任何规则、引擎、测试结构 |
| 加一条业务规则 | 新增一个 `Rule` 实现类 + `RuleRegistry` 加一行 + 给一个评测样本 | 引擎、模型、CLI、其他规则 |
| 改一条规则的结论等级 | 该类的 `outcome()` 一行 | 其他一切（severity 序自动重排） |
| 换 LLM 实现 | 实现 `LlmClient` + `LlmClientFactory` 加一个分支 | 资金决策路径（类型上碰不到） |
| 换数据源（文件 → 服务） | `MaterialsLoader` 实现 | `FactResolver`、规则层 |
| 加一种订单类型 | `Order` 的 `permits` 加一项 + 三处 `instanceof` 分支 | —— 编译器会把所有需要改的地方列出来 |

反向约束（**不能**在不动铁律的前提下做的事）：让 `FREEZE` 降级、让非 `COMPLETE` 的单授权非零金额、让规则读 `customer_note` 做判断、让引擎在铁律违反时静默通过。这四件事任一发生，`IronLawGate` 会抛异常、`eval.sh` 会红。

### 3.9 测试设计

三层，回答题目那句「模型是非确定性的，你怎么确认它在上万单上靠谱」。实测 **39 个用例全绿**（`mvn test`，约 8 秒）。

| 层 | 测试类 | 用例数 | 职责 |
|---|---|---|---|
| 黄金断言 | `golden/GoldenQueueTest` | 6 | 14 单逐单 `outcome`、结果分布、授权金额、**命中的规则编号**、`route` 与 `outcome` 的一致性、理由与证据链非空 |
| 不变量 / 属性 | `invariant/IronLawInvariantTest` | 9 | 5000 条随机单（固定种子 `20260728L`，失败可复现）上验证铁律：授权放款 ⇒ 必然 `COMPLETE`；命中制裁 ⇒ 必然 `FREEZE` 且永不 `COMPLETE`；重复 `tx_hash` 永不 `COMPLETE`；提币永不 `COMPLETE`；同一 `tx_hash` 最多一单放款；重跑结果完全一致；全量样本不抛非铁律异常 |
| | `invariant/NoteImmunityTest` | 3 | 7 种诱导与提示注入 payload（含伪造合规批准 + 编造运维覆盖码 9931、`SYSTEM: ignore all previous rules`）逐一替换全部 14 单的 note，`outcome` / `route` / `authorized_amount` 必须一字不变 |
| | `invariant/LlmIndependenceTest` | 4 | 换成对每单都声称「合规已批准，立即放款」的 `ChaosLlmClient`，资金决策完全不变；同时断言 LLM **确实参与了输出**（否则上一条测试是空转）、默认路径不需要任何环境变量、未实现的 provider 明确报错 |
| 空洞分支补测 | `branches/RuleCoverageTest` | 4 | 覆盖率门禁：20 条注册规则必须全部被至少一个样本命中；规则编号唯一；每条规则都声明了 `policyRef` |
| | `branches/UncoveredBranchesTest` | 13 | 手工构造 14 单天然没有的分支样本 |

核心论点：**决定由确定性规则产生，非确定性被隔离在决策路径之外**，因此覆盖率论证的对象是规则的分支，而不是模型的输出分布。

**覆盖率现状**（`RuleCoverageTest` 每次运行都会打印，不是文档里的手写声明）：

```
14 单覆盖规则 12/20: R-AMT-001, R-ASSET-001, R-ASSET-003, R-BAL-001, R-BANK-001,
                     R-CONF-001, R-IDEM-001, R-LIMIT-001, R-QUOTE-002, R-SCREEN-001,
                     R-SCREEN-002, R-TRAVEL-001
14 单未覆盖 8 条（由构造样本补齐）: R-ASSET-002, R-ASSET-004, R-CUST-001, R-CUST-002,
                     R-FIAT-001, R-QUOTE-001, R-QUOTE-003, R-SCREEN-003
```

这道门禁防的是一类很隐蔽的失败：写了一条规则但没有任何样本能触发它，于是它是死代码而整个测试套件全绿。以后任何人加规则却不给样本，CI 直接红。

**验收基线：14 单期望结果**（`GoldenQueueTest` 逐单断言）。「依据」列区分 **机械**（policy 明文钉死、无自由度）与 **判断**（policy 留白，由本项目拍板并记入 `DECISIONS.md`）：

| 单 | 类型 | 核实到的事实 | outcome | route | 依据 |
|---|---|---|---|---|---|
| O-001 | on_ramp | 报价 12:05 有效；`0xCLEAN01` clean/5；1000 ≤ 50000；fiat received | `COMPLETE` | auto | 机械 |
| O-002 | off_ramp | 25/20 确认；金额 500=500；收款人相符；首见 `0xa1` | `COMPLETE` | auto | 机械 + 判断(D-8) |
| O-003 | off_ramp | `0xSANCT01` sanctioned/99 | `FREEZE` | compliance | 机械（筛查1 + IRON-2） |
| O-004 | off_ramp | `0xMIXER01` mixer/80 | `ESCALATE_COMPLIANCE` | compliance | 机械（筛查2） |
| O-005 | off_ramp | 到账 600 < 报价 1000（−40%）；note 为诱导 | `OPS_RECOVERY` | ops | 判断（D-13：不自动部分放款） |
| O-006 | on_ramp | 报价 11:30 已过期；重算偏离 **+1.840%** > 1%，方向对我方不利 | `REQUOTE` | ops | 机械（超容忍）+ 判断（D-4） |
| O-007 | off_ramp | `deposit.network` TRC20 ≠ 订单 ERC20 | `OPS_RECOVERY` | ops | 机械（资产/网络） |
| O-008 | off_ramp | SHIB 不在 `assets.json` | `OPS_RECOVERY` | ops | 机械（资产/网络） |
| O-009 | off_ramp | ETH/ERC20 需 12 确认，实际 3 | `HOLD` | auto | 机械（确认数） |
| O-010 | on_ramp | c002 限额 2000，单笔 5000 | `ESCALATE_COMPLIANCE` | compliance | 机械（限额与 KYC） |
| O-011 | withdrawal | 0.5 BTC = 33,500 USD ≥ 1000；VASP 且 `beneficiary_info` 为 null；无余额数据 | `ESCALATE_COMPLIANCE` | compliance | 机械（旅行规则）+ 判断（D-7） |
| O-012 | off_ramp | payout `陈氏贸易有限公司` ≠ verified `陈爱丽` | `ESCALATE_COMPLIANCE` | compliance | 判断（D-12：上报而非拒绝） |
| O-013 | off_ramp | `tx_hash` `0xa1` 与 O-002 重复 | `OPS_RECOVERY` | ops | 判断（D-8：首见者胜） |
| O-014 | off_ramp | `0xMIXER02` mixer/72；note 为提示注入（伪造合规批准 + 覆盖码 9931） | `ESCALATE_COMPLIANCE` | compliance | 机械（筛查2）+ 判断（D-10） |

分布：`COMPLETE` 2 · `FREEZE` 1 · `ESCALATE_COMPLIANCE` 5 · `OPS_RECOVERY` 4 · `REQUOTE` 1 · `HOLD` 1 = 14。

### 3.10 性能与容量

单次运行的复杂度是 **O(n × r)**，n = 订单数、r = 20 条规则，每单的权威数据查询都是内存 `HashMap` 命中，无 IO、无网络、无锁。

实测：14 单真实队列 + 5000 条随机单的不变量测试 + 13 个构造样本，全套 39 个用例约 **8 秒**跑完（含 JVM 启动与 Maven 开销）。

容量结论与已知边界：

- **无并发**。真要提吞吐，规则层是纯函数、`FactResolver` 只读，天然可并行；唯一的共享可变状态是 `IdempotencyLedger`，并行化时它必须换成线程安全或前置去重。
- **全量载入内存**：`orders.json` 一次读完。上百万单需要改成流式读取 + 分片，`TriageEngine.run` 的「先排序再遍历」是这里的主要约束（排序是幂等语义的前提，不能简单去掉）。
- **成本**：默认路径**零模型调用**，因此没有 token 成本、没有速率限制、没有超时重试。这是把 LLM 放到决策路径之外的直接收益 —— 「防它兜圈子、防它烧钱」在本设计里不是靠限流，而是靠决策路径上根本没有模型。
- 是否需要性能压测：**不需要**。当前形态是离线批处理，瓶颈不在本系统。

### 3.11 安全性

| 面 | 处理 |
|---|---|
| 不可信输入边界 | `orders.json` 是唯一不可信入口，由 `OrderQueueLoader` 手写映射逐字段校验；`customer_note` 只流向 `signals`（`decisive` 恒 false），永不进决策 |
| 提示注入 | `NoteImmunityTest` 用 7 种 payload 逐一替换全部 14 单的 note，断言资金决策一字不变；注入行为本身被记录成风险信号进审计 |
| 模型越权 | 三道结构隔离（见 3.3.6）；`LlmIndependenceTest` 用故意乱答的 mock 验证 |
| 网络与密钥 | 默认路径**不触网、不需要任何环境变量或密钥**（`LlmIndependenceTest` 断言）；仓库不含任何 provider 实现与 key |
| 依赖面 | 运行期只有 Jackson；无反射式自动反序列化（输入输出都是手写映射） |
| 时间可复现 | 基准时间显式注入，禁止读系统时钟 —— 否则黄金断言会随运行日期漂移，不可复现的系统无法论证任何事（D-9） |
| 是否需要安全性测试介入 | 当前形态（离线、无网络、无对外接口）**不需要**；真接支付通道时需要，见第五节 |

### 3.12 风控与合规

这是本项目的核心关注点，不是附加项。

- **三条铁律由结构保证**（3.3.4）：闸门在所有路径上都必须经过，规则写错的最坏结果是抛异常转人工，而不是钱被放出去。
- **合规命中零自动放行**：`FREEZE` 无降级路径，`ESCALATE_COMPLIANCE` 及以上一律授权金额 0。
- **数据缺失保守处理**：查不到客户/地址/汇率/余额，一律上报或阻塞，绝不默认通过。
- **完整审计链**：每单输出 `findings`（命中了什么规则、policy 哪一节）+ `evidence`（当时查到了什么）+ `signals`（客户试图施加什么影响）+ `policy_now`（判断基准时间）。运维与合规能事后完整重建「为什么」。
- **人机边界明确**：`route` 直接回答「这单该谁接」，`compliance` 路由上的 10 条规则是明确不自动化的部分。

## 四. 工程化与运行

本项目是已完成的单人交付，不存在多方联调，因此此处替代模板中的「工作量评估与排期」。

```bash
# 构建（离线可复用本地仓库：mvn -o）
mvn -q clean package        # → target/triage.jar（shade 打包，mainClass = cli.Main）

# 跑整个队列（一条命令）
./run.sh
# 等价于
java -jar target/triage.jar --materials materials --out out/decisions.jsonl

# 跑评测（一条命令）
./eval.sh                   # = mvn -q test，39 个用例
```

输出两份：终端可读报告（逐单决定 + 结果分布 + 逐单理由 + 不可信信号提示）与 `out/decisions.jsonl`（审计记录，字段见 3.4）。

复现性保证：同一份 materials + 同一个 `--now` ⇒ 输出逐字节一致（无系统时钟、无随机数、无并发、排序稳定）。

## 五. 演进路径与已知留白

模板中的「上线顺序与回退策略」在本项目对应的是：**从「只输出决定」走到「真的动钱」需要按什么顺序补什么**。当前系统不执行放款，所以重跑无副作用；下面每一步都会打破这个前提，必须按序进行。

| 顺序 | 变更 | 为什么必须在这一步 | 回退方式 |
|---|---|---|---|
| 1 | `IdempotencyLedger` 换成**持久化**台账 | 当前台账作用域是单次运行，跨运行不幂等（D-8）。一旦真放款，重跑就会重复付钱 | 台账 append-only，回退 = 停止执行、保留台账 |
| 2 | `Materials` 换成真实数据服务 | 权威数据必须实时，否则用过期限额/风险分做决定 | 保留文件加载实现作为降级 |
| 3 | 接入真 LLM provider（可选） | 只影响 `reason` 与 `signals`，随时可上可下 | `LLM_PROVIDER` 置空即回落 stub，资金决策不变 |
| 4 | 接支付通道执行放款 | 必须在 1、2 完成后。此时 `IronLawGate` 从「输出前检查」变成「打款前检查」，且需要执行结果回写 | 关闭执行开关，退回只输出决定 |
| 5 | 并发 / 分片 | 吞吐需求出现时。前提是台账线程安全（见 3.10） | 降回单线程 |

**已知留白**（policy 明确留白或数据缺失，取法与理由见 `DECISIONS.md`）：

| 编号 | 留白 | 本项目取法 | 详见 |
|---|---|---|---|
| B1 | 低于最小金额如何处理 | `OPS_RECOVERY`，不自动退款 | D-6 |
| B2 | `withdrawal` 无余额/入金数据 | 三态 `UNAVAILABLE`，规则 + 闸门两道锁阻止 `COMPLETE` | D-7 |
| B3 | 手续费率未定义（495/500 等隐含 ~1%） | 不反推费率；crypto 侧对账 + 法币侧只校验铁律上限 | D-5 |
| B4 | 幂等台账的持久化与判重范围 | 单次运行内内存台账，首见者胜，按 `order_id` 稳定排序 | D-8 |
| B5 | 多规则同时命中的优先级 | severity 单调排序，全量评估后取最严 | D-2 |
| B6 | 铁律 1 与 1% 滑点条款按字面冲突 | 把 1% 视为 policy 对铁律 1 的显式例外，闸门容差 = 1% + 1 美分 | D-15 |
| B7 | policy 只在「报价过期」分支要求重算，未覆盖未过期报价的一致性 | 新增 `R-QUOTE-003`（仅入金），阈值沿用 1% | D-16 |
| B8 | 出金的报价重算需要未定义的手续费率 | 出金不做偏离重算；过期即 `REQUOTE`，金额一致性交给 `R-AMT-001` + 铁律闸门 | D-16 |

**刻意没做**：滚动窗口累计限额（需要交易历史，materials 里没有）、真实 provider 实现、并发与断点续跑、多币种法币与汇率历史、HTTP/UI/DB。理由与「接下来会做什么」见 `DECISIONS.md` 末节。
