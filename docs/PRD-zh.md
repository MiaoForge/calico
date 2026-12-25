# 三花账本（Calico Ledger）产品需求文档（PRD）

| 文档属性 | 内容 |
| :--- | :--- |
| **产品名称** | 三花账本（英文：**Calico Ledger**） |
| **文档版本** | v1.1（设计冻结 + 主流技术选型定稿版） |
| **更新日期** | 2026-12-25 |
| **目标平台** | Android（Kotlin + Jetpack Compose + Room + Hilt） |
| **包名规划** | `com.calicoledger.app`（`personalFull` / `storeCompliant` 双 Flavor） |
| **视觉风格** | 暖系三花猫 IP（奶油燕麦白 + 暖橘杏 + 深可可棕）+ 极简现代金融排版 |

---

## 1. 产品概述与核心定位

### 1.1 背景与痛点
市面上的记账软件普遍存在三个高频痛点：
1. **记录摩擦过大**：每笔消费都需要用户手动打开 App、输入金额、选择分类和账户，极易导致放弃记账。
2. **多渠道与多币种割裂**：中国及跨境/多币种用户的日常支出分散在微信支付、支付宝、银行卡（短信/邮件/通知）及外币消费（如 HKD、USD、JPY）中，传统工具难以无感归集与自动折算。
3. **复盘洞察弱**：传统图表只展示静态饼图，缺乏能够结合时间维度与消费结构进行自然语言归因的 AI 财务分析。

### 1.2 产品定位
**三花账本（Calico Ledger）** 是一款**本地隐私优先、多渠道自动捕获、支持主/副双币展示、内置 AI 洞察**的 Android 个人记账应用。产品以一只软萌的奶油三花猫（「小三花」）作为轻量级情绪陪伴载体，将繁琐的流水采集自动化、将枯燥的月度复盘轻量化。

### 1.3 双阶段发布策略（个人全功能版 vs. 商店合规版）
产品通过 Android Gradle `Build Flavors` 在同一套核心代码上解耦敏感权限，兼顾“个人极致自动化体验”与“未来上架应用商店”的合规要求：

| 维度 | `personalFull`（个人侧载全功能版） | `storeCompliant`（商店上架合规版） |
| :--- | :--- | :--- |
| **分发方式** | 本地构建 APK 侧载（Android 13+ 开启“允许受限设置”） | Google Play / 国内主流安卓应用商店（效率/工具类目） |
| **通知监听** | 启用（`NotificationListenerService`） | 启用（附显著隐私披露与用户显式授权开关） |
| **无障碍监听** | 启用（`AccessibilityService`，补齐微信主扫支付无通知缺口） | **编译期移除**（Manifest 与代码均不包含） |
| **银行短信捕获** | 启用（`RECEIVE_SMS` 实时监听，不申请历史全量 `READ_SMS`） | **编译期移除**（或按 Google Play 财务例外条款单独申报） |
| **邮件 / CSV 导入** | 启用（IMAP / 微信支付宝账单 CSV 导入） | 启用 |

---

## 2. 系统架构与技术选型

### 2.1 技术选型原则与核心技术栈
为降低踩坑成本、确保社区文档与 AI 辅助编程覆盖度最大化，本项目坚持 **“官方标配优先、生态最主流、零小众黑盒依赖”** 的选型原则：

| 技术层级 | 最终选型 | 选型理由（资料丰富度与开发便利性） |
| :--- | :--- | :--- |
| **开发语言** | **Kotlin** | Android 官方首选语言，空安全与协程原生支持，全网教程和示例最全 |
| **构建与依赖管理** | **Gradle (Kotlin DSL) + Version Catalog (`libs.versions.toml`)** | Android Studio 默认标准模板，原生支持 `personalFull` / `storeCompliant` 双 Flavor |
| **UI 框架** | **Jetpack Compose + Material 3** | Google 官方声明式 UI 标配，直接映射 `design-tokens.json`，写单屏定高、局部滚动与 BottomSheet 效率远高于 XML |
| **页面导航** | **Navigation Compose** | 官方导航组件，轻量处理底部 5 槽 Tab 与独立月度深度报告子页跳转 |
| **图表绘制** | **Compose `Canvas`（基础饼图/进度条）+ Vico（趋势折线/柱状图）** | 简单进度条/环形图原生 Canvas 几十行即可 100% 控样式；趋势图选用 Compose 生态最活跃的 Vico |
| **图片加载** | **Coil (`coil-compose`)** | Kotlin 协程原生图片加载库，Android 社区事实标准，API 极简 |
| **架构与异步** | **精简 MVVM + Kotlin Coroutines + StateFlow / Flow** | 官方推荐响应式数据流，与 Room/Compose 无缝衔接，避免过度分层 |
| **依赖注入** | **Hilt (Dagger Hilt)** | Google 官方维护的 Android DI 标配，与 ViewModel / WorkManager / Navigation 原生集成 |
| **本地数据库** | **Room (SQLite)** | 官方 ORM，编译期校验 SQL、原生吐出 `Flow`；MVP 阶段采用标准 Room 起步，后续按需平滑接入 SQLCipher 加密，避免初期踩 NDK 调试坑 |
| **轻量配置存储** | **Jetpack DataStore + Android Keystore** | DataStore 替代旧版 SharedPreferences 存主/副币种与开关；API Key 通过 Android Keystore 加密存储 |
| **网络与 JSON 解析** | **Retrofit 2 + OkHttp 3 + `kotlinx.serialization`** | Android 网络请求绝对主流组合；`kotlinx.serialization` 编译期生成解析代码，零反射坑，天然适配 AI 严格 JSON Schema |
| **AI 接入协议** | **标准 OpenAI 兼容 REST API（BYOK）** | 通过 Retrofit 直接请求通用 Chat Completions JSON 接口，一套代码同时兼容 Gemini / OpenAI / DeepSeek / 通义千问等模型，不绑死冷门 SDK |
| **后台调度** | **WorkManager** | 官方后台任务标配，用于每日静默更新参考汇率、定期拉取邮箱账单与月初生成 AI 报告 |
| **自动捕获通道** | **Android 原生系统 API** | 全部采用官方标准组件（`NotificationListenerService`、`AccessibilityService`、SMS `BroadcastReceiver`），零第三方魔改框架 |
| **单元测试** | **JUnit 4/5 + MockK + Turbine** | 纯 JVM 毫秒级单测，专门验证 `PiiSanitizer`、±120 秒去重引擎与双币种换算逻辑 |

#### 明确排除的方案（避坑清单）
- **不选 Flutter / React Native / KMP**：本项目核心壁垒高度依赖 Android 系统级通知监听、无障碍服务、短信广播与悬浮确认窗，跨端框架仍需写大量原生 Bridge 且调试链路更长，纯原生 Kotlin + Compose 开发最快、最稳。
- **不选 RxJava / Koin / 小众 ORM**：避免引入非官方主流或历史遗留依赖，统一收敛到 Google 官方 Jetpack 全家桶（Compose + Room + Hilt + DataStore + WorkManager + Coroutines）。
- **MVP 阶段不硬上自编译端侧大模型（如 llama.cpp NDK 集成）**：避免包体积暴涨和机型适配泥潭；首期走“本地强脱敏 + 标准云端 BYOK API + 本地正则兜底”，后续若需纯离线推理再平滑接入官方 **MediaPipe LLM Inference / ML Kit**。

### 2.2 模块划分与双 Flavor 隔离

项目采用 6 模块 Clean Architecture + MVVM 架构，确保业务逻辑与平台采集通道彻底解耦：

| 模块名 | 职责描述 | Flavor 归属 |
| :--- | :--- | :--- |
| `:core:model` | 领域模型（`Transaction`、`CurrencyRate`、`RawCaptureEvent`、`AiInsight`）与通用枚举 | 公共 |
| `:core:database` | Room 本地加密数据库（SQLCipher 可选）、DAO、Migration 及 CSV 导入导出器 | 公共 |
| `:core:pipeline` | 本地预处理管道：`PiiSanitizer`（隐私脱敏）、`DeduplicationEngine`（跨渠道去重）、规则兜底解析器 | 公共 |
| `:core:ai` | AI 引擎抽象层，支持 BYOK 云端模型（Gemini / OpenAI / Claude 兼容接口）与端侧本地小模型路由 | 公共 |
| `:capture:base` | 标准捕获通道：`NotificationListenerService`、邮件账单解析、CSV 批量导入 | 公共（双 Flavor） |
| `:capture:privileged` | 高权限捕获通道：`AccessibilityService`（支付完成页节点读取）、`SmsBroadcastReceiver` | **仅 `personalFull`** |

---

## 3. 核心功能需求

### 3.1 多渠道自动捕获引擎（「三花的顺风耳」）

#### 3.1.1 通道覆盖策略
- **微信支付**：优先监听系统通知；针对“主动扫码支付后不推送明细通知”的场景，在 `personalFull` 中通过 `AccessibilityService` 仅监听微信支付完成页窗口变化（按白名单包名 `com.tencent.mm` 与支付成功节点关键字触发，不记录聊天内容）。
- **支付宝**：监听支付宝动账通知与账单推送；支持导出 CSV 历史流水一键导入。
- **银行卡**：支持系统银行 App 动账通知、银行动账短信（仅 `RECEIVE_SMS` 广播实时捕获）及信用卡邮件账单解析。
- **手动兜底**：底部导航栏居中 `+` 按钮随时唤起极速记账弹窗，支持选择币种并实时预览折合主币金额。

#### 3.1.2 本地隐私脱敏（`PiiSanitizer`）
在任何原始文本进入 AI 解析（尤其是云端 BYOK API）之前，必须在端侧完成不可逆脱敏：
- 银行卡号 / 账号：保留尾号 4 位，其余替换为 `****`。
- 手机号、身份证号、姓名、订单流水号、余额数字：通过正则脱敏或直接剥离，**严禁上传账户余额与个人身份信息**。

#### 3.1.3 跨渠道智能去重（`DeduplicationEngine`）
当同一笔消费同时触发多个通道（例如：微信支付通知 + 招行信用卡动账短信）时：
- **匹配窗口**：时间戳相差 `<= ±120 秒` 且原币种与金额完全一致（或折算后误差 `< 0.01`）。
- **合并策略**：合并为同一条 `Transaction` 记录，保留最丰富的商户名与精确支付账户，在 `mergedSources` 字段记录所有来源（如 `["微信支付", "招商银行短信"]`），避免重复入账并向用户展示“已自动合并去重”徽章。

#### 3.1.4 自动捕获确认浮层（Overlay Bottom Sheet）
- 捕获到新消费后弹出轻量级半屏确认弹窗（带三花猫欢呼状态图与“咻！小三花帮你叼回一笔消费啦”微文案）。
- 默认展示 AI 解析后的**商户名、原币金额、自动换算主币金额、建议分类、支付账户与去重来源标签**。
- 支持一键“确认入账”、快速修改分类/金额或“忽略此条”。

---

### 3.2 多币种与主/副双币展示规范

#### 3.2.1 货币配置
- 支持配置 **主货币（Primary Currency）** 与 **副货币（Secondary Currency）**，默认 `CNY`（主）+ `HKD`（副），内置支持 `CNY`、`HKD`、`USD`、`JPY`、`EUR`（后续可扩展）。
- 汇率模块支持定期拉取参考汇率并本地缓存，同时允许用户离线手动微调参考汇率。

#### 3.2.2 数据存储与防失真原则（Room Schema 核心字段）
每笔交易在 `TransactionEntity` 中必须同时保存**原币事实**与**入账时刻汇率快照**，防止未来汇率波动或切换主币导致历史账目失真：

| 字段名 | 类型 | 说明 |
| :--- | :--- | :--- |
| `id` | `String` (UUID) | 主键 |
| `originalAmount` | `BigDecimal` / `Long` (分) | 原始消费金额（如 `68.00`） |
| `originalCurrency` | `String` (ISO 4217) | 原始币种（如 `"HKD"`） |
| `fxRateSnapshot` | `Double` | 交易发生时 `originalCurrency -> primaryCurrency` 的汇率快照 |
| `primaryAmount` | `BigDecimal` / `Long` (分) | 折合主货币的锁定金额（用于统计与月度汇总） |
| `primaryCurrency` | `String` | 记录当时的主货币代码 |
| `merchant` | `String` | 商户名称（AI 清洗后） |
| `category` | `String` | 消费分类（餐饮、交通、购物、日用、娱乐、其他等） |
| `account` | `String` | 支付账户（微信零钱、支付宝、招行信用卡尾号 8842、八达通等） |
| `mergedSources` | `String` (JSON Array) | 合并后的捕获来源列表 |
| `timestamp` | `Long` | 交易时间戳（毫秒） |
| `note` | `String?` | 用户备注 |
| `isConfirmed` | `Boolean` | 是否经用户确认 |

#### 3.2.3 双币视觉展示规则
- **顶部 Hero 总览卡**：大号等宽数字展示本月**主货币总支出**，紧贴下方以半透明胶囊展示**约合副货币总额**（如 `≈ HK$ 5,642.80`）以及主币预算进度条。
- **流水列表行**：
  - 本币消费：右侧单行展示主货币金额（如 `-¥42.50`）。
  - 外币消费：右侧主行展示**折合主币金额**（如 `-¥62.80`），次行以暖色小号标签保留**原币金额**（如 `原币 HK$ 68.00`），确保原币与换算值一目了然。
- **导出规范**：CSV 导出必须同时包含 `original_amount`、`original_currency`、`fx_rate`、`primary_amount`、`primary_currency` 五列，便于外部二次分析。

---

### 3.3 AI 消费解析与财务洞察（「三花的财务小纸条」）

#### 3.3.1 消费文本结构化解析
- 输入：经 `PiiSanitizer` 脱敏后的原始文本 + 当前系统时间 + 用户常用分类词表。
- 输出：严格约束的 JSON Schema（`merchant`, `amount`, `currency`, `category`, `account`, `confidence`, `is_expense`）。
- 降级机制：当无网络或 API 超时，自动降级至本地正则规则引擎完成基础入账，待联网后可选静默补全分类。

#### 3.3.2 洞察总览与独立深度报告页
- **主 Tab「小纸条」**（单屏定高，不整页滚动）：展示本月 AI 一句话暖心评语、分类占比条形/环形概览、快捷问答输入框（如“这个月港币一共花了多少？”）以及“查看 12 月三花深度小报告”入口卡片。
- **独立子页面「月度深度报告」**（全页可平滑滚动）：点击入口后从右侧滑入（`page-slide-in`），包含月度环比趋势、外币支出专项拆解、高频商户 Top 榜、异常大额提醒及下月省钱小建议。

---

## 4. UI / UX 交互与视觉规范

### 4.1 布局铁律（已冻结）
1. **四大主 Tab 严格单屏定高（无外层整页滚动）**：**账单**、**小纸条（AI 洞察）**、**顺风耳（自动捕获）**、**设置** 四个主页面必须完整收敛在单个手机视口内（`h-full overflow-hidden flex flex-col`）。
2. **容器内独立局部滚动**：账单流水列表、捕获通道开关列表、设置分组卡片在其各自固定边界容器内部滚动，配有细窄的暖橘色滚动条（`.inner-scroll`）。
3. **长内容跳转独立子页面**：月度深度 AI 报告等长阅读内容采用独立全屏子页承载，允许整页垂直滚动并返回。
4. **五槽底部导航栏**：左 2（账单、小纸条）+ 居中独立 `+` 快捷记账按钮 + 右 2（顺风耳、设置），杜绝悬浮 FAB 遮挡列表右下角金额的问题。

### 4.2 三花色系 Design Tokens（已冻结）
视觉体系围绕三花猫的三种自然毛色构建——**奶油燕麦白（画布）+ 暖橘杏（主色）+ 深可可棕（文字）**，并配套深焙咖啡暗黑模式：

| Token 名称 | 浅色模式（Light） | 深色模式（Dark） | 用途 |
| :--- | :--- | :--- | :--- |
| `bg.canvas` | `#FAF6F1` | `#16110E` | 应用底层画布（燕麦奶白 / 深焙黑咖） |
| `bg.surface` | `#FFFFFF` | `#221B17` | 卡片与容器背景 |
| `bg.muted` | `#F3ECE4` | `#2E251F` | 次级胶囊、输入框、开关槽 |
| `border.hairline` | `#EAE0D5` | `rgba(255,255,255,0.08)` | 极细分割线与卡片描边 |
| `brand.primary` | `#E87A3E` | `#E87A3E` | 主操作按钮、激活 Tab、图表主色 |
| `brand.primaryDark` | `#C85A24` | `#F08A4C` | 按压态、渐变深端 |
| `brand.heroGradient` | `#EF8A4C -> #E06D32 -> #C85624` | `#B54F1F -> #CC612D -> #DF7840` | 顶部月度双币总览 Hero 卡片 |
| `text.primary` | `#2E231D` | `#FAF4EE` | 标题、金额主数字（`tabular-nums`） |
| `text.secondary` | `#7C6A5E` | `#B5A395` | 副标题、时间、原币辅助标注 |
| `semantic.wechat` | `#07C160` | `#07C160` | 微信支付来源标识 |
| `semantic.alipay` | `#1677FF` | `#1677FF` | 支付宝来源标识 |
| `semantic.income` | `#10B981` | `#10B981` | 收入与预算充裕提示 |

### 4.3 吉祥物 IP 资产规范
- **常态吉祥物（`calico_mascot_main.jpg`）**：抱金币微笑的奶油三花猫，用于顶部导航栏头像、Hero 卡互动彩蛋（点击触发蹭蹭动画与随机暖心语录）及设置页头部。
- **欢呼吉祥物（`calico_mascot_cheer.jpg`）**：眨眼举爪抛金币的三花猫，用于自动捕获成功弹窗与月度深度报告页封面。

---

## 5. 应用商店合规与上架路径

### 5.1 Google Play 合规要点
- **敏感权限隔离**：`storeCompliant` Flavor 不引入 `AccessibilityService` 与 `RECEIVE_SMS`，大幅降低审核驳回风险；若后续需要上架带短信捕获的版本，须单独提交 Permissions Declaration Form 申请 *SMS-based money management* 例外并确保拒绝权限时手动记账完全可用。
- **Data Safety 声明**：明确披露“账单数据默认仅存本地，开启 BYOK AI 分析时仅发送脱敏后的交易摘要”。

### 5.2 国内安卓应用商店合规要点
- **前置资质**：个人开发者实名认证、软件著作权（软著）、工信部 App ICP 备案、独立隐私政策链接。
- **类目与命名避坑**：归类为**效率 / 工具**而非“金融/理财”；品牌名「三花账本」已规避“金融、钱包、理财”等敏感字眼，且目前在国内主流应用商店检索无同名冲突。

---

## 6. 工程落地里程碑

| 阶段 | 核心交付物 | 验收标准 |
| :--- | :--- | :--- |
| **Phase 1：工程骨架与数据层** | 6 模块 Gradle 配置、双 Flavor 隔离、Hilt DI、Room 双币 Schema 与 DAO 单测 | `personalFull` 与 `storeCompliant` 均可独立编译出 APK，双币快照读写单测通过 |
| **Phase 2：真机捕获探针** | 极简版 `NotificationListenerService`、`AccessibilityService`、SMS Receiver 脱敏日志工具 | 在真机连续收集 20–30 条真实微信/支付宝/银行卡动账样本（Fixture） |
| **Phase 3：管道与 AI 引擎** | `PiiSanitizer`、`DeduplicationEngine`、`LedgerAiParser`（严格 JSON Schema + BYOK） | 基于真实 Fixture 跑通端到端单元测试，去重准确率与解析字段完整率达标 |
| **Phase 4：Compose UI 与联调** | 基于 `design-tokens.json` 还原四 Tab 单屏界面、悬浮确认 Sheet 与独立月报页 | 真机支付后 3 秒内弹出三花确认窗，主/副双币与暗黑模式切换流畅无卡顿 |
