# 三花账本（Calico Ledger）

[English](README.md) | [产品需求文档（PRD）](docs/PRD-zh.md) | [开发与协作规范（AGENTS.md）](AGENTS.md)

**三花账本（Calico Ledger，包名 `com.calicoledger.app`）** 是一款**本地隐私优先、多渠道自动捕获、支持主/副双币展示、内置 BYOK AI 财务洞察**的 Android 个人记账应用，以暖系奶油三花猫（「小三花」）作为轻量陪伴形象。

> **当前阶段**：产品需求文档 v1.1 与视觉规范已冻结，交互原型与 Design Tokens 已就绪，下一步进入 Phase 1（Android 多模块工程骨架与数据层搭建）。

## 核心特性

- **多渠道自动捕获（「三花的顺风耳」）**：覆盖微信支付、支付宝、银行动账通知/短信/邮件及 CSV 账单导入，支持 `±120 秒` 跨渠道智能去重并保留来源记录。
- **主/副双币展示与汇率快照防失真**：支持自定义主货币与副货币（默认 `CNY` + `HKD`），每笔流水同时锁定原币金额、原币种与入账时刻汇率快照，历史统计不随汇率波动或主币切换而漂移。
- **本地优先隐私 + BYOK AI 洞察（「三花的财务小纸条」）**：账单默认仅存本地 Room 数据库；任何文本发送至用户自配 OpenAI 兼容接口（Gemini / OpenAI / DeepSeek / 通义千问等）前，必须经由 `PiiSanitizer` 端侧不可逆脱敏（银行卡仅留尾号 4 位，剥离余额、手机号、姓名与流水号），断网自动降级至本地正则解析。
- **双 Flavor 合规解耦**：同一套核心业务代码通过 Gradle `Build Flavors` 在编译期彻底隔离高权限能力，兼顾个人极致自动化体验与未来上架应用商店的合规要求。

## 双 Flavor 发布策略

| 维度 | `personalFull`（个人侧载全功能版） | `storeCompliant`（商店上架合规版） |
| :--- | :--- | :--- |
| 通知监听 | 启用 | 启用（显著隐私披露 + 显式开关） |
| 无障碍监听 | 启用（仅白名单支付完成页节点） | **编译期彻底移除** |
| 银行短信实时捕获（`RECEIVE_SMS`） | 启用（不申请历史 `READ_SMS`） | **编译期彻底移除** |
| 邮件 / CSV 导入与手动记账 | 启用 | 启用 |

## 技术栈与模块规划

- **语言与构建**：Kotlin、Gradle (Kotlin DSL) + Version Catalog（`gradle/libs.versions.toml`）
- **UI 与图表**：Jetpack Compose + Material 3、Navigation Compose、Compose `Canvas` + Vico、Coil
- **数据与异步**：Room (SQLite)、Jetpack DataStore + Android Keystore、Coroutines + `StateFlow`/`Flow`、Hilt、WorkManager
- **网络与 AI**：Retrofit 2 + OkHttp 3 + `kotlinx.serialization`（标准 OpenAI 兼容 BYOK REST API）
- **单元测试**：JUnit + MockK + Turbine

规划 Gradle 模块：

- `:app` — Compose UI、Navigation、Hilt 注入图与 WorkManager 调度
- `:core:model` — 纯 Kotlin 领域模型（`Transaction`、`CurrencyRate`、`RawCaptureEvent`、`AiInsight`）
- `:core:database` — Room 表结构、DAO、Migration 与双币 CSV 导入导出
- `:core:pipeline` — `PiiSanitizer`、`DeduplicationEngine` 与本地正则兜底解析
- `:core:ai` — BYOK AI 客户端抽象、严格 JSON Schema 解析与降级路由
- `:capture:base` — 公共捕获通道（通知监听、邮件解析、CSV 批量导入）
- `:capture:privileged` — 仅 `personalFull` 引入的高权限通道（无障碍 + 短信广播）

## 仓库目录结构

```text
calico/
├── AGENTS.md                  # 工程规范与 AI/贡献者协作指南
├── README.md                  # 项目说明（英文）
├── README-zh.md               # 项目说明（简体中文）
├── docs/
│   └── PRD-zh.md              # 产品需求文档 v1.1（已冻结）
└── design/
    ├── design-tokens.json     # 浅/深色主题色板、排版与布局约束
    ├── assets/                # 三花猫吉祥物源素材（1024×1024）
    └── prototype/             # 交互式 HTML 原型与预览说明
```

## 预览交互原型

在仓库根目录启动本地静态服务器：

```bash
python3 -m http.server 8080
```

在浏览器访问 `http://localhost:8080/design/prototype/`，右侧演示台支持模拟微信支付、支付宝、港币/美元外币消费、跨渠道去重，以及切换 Light / Dark 模式与 `personalFull` / `storeCompliant` 双 Flavor。

## 里程碑规划

- **Phase 1**：搭建 6 模块 + `:app` Gradle 骨架、双 Flavor 编译隔离、Hilt DI、Room 双币 Schema 与 DAO 单测
- **Phase 2**：构建极简真机捕获探针，采集脱敏后的真实动账样本（Fixture）
- **Phase 3**：实现 `PiiSanitizer`、`DeduplicationEngine` 与 BYOK `LedgerAiParser`，基于脱敏 Fixture 跑通端到端单测
- **Phase 4**：按 `design/design-tokens.json` 与交互原型实现 Compose UI、悬浮确认窗与月度深度报告页
