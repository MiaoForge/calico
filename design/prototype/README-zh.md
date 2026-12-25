# 三花账本（Calico Ledger）交互式 UI 原型

本目录保存基于冻结视觉规范与 [design-tokens.json](../design-tokens.json) 构建的高保真交互原型，用于在 Jetpack Compose 落地阶段对照布局、配色、双币展示与交互动效。

## 预览方式

1. **本地开发服务器（推荐）**：在仓库根目录运行：
   ```bash
   python3 -m http.server 8080
   ```
   然后访问 `http://localhost:8080/design/prototype/`。
2. **直接打开**：直接在浏览器中打开 `design/prototype/index.html`（依赖外链 Tailwind/Chart.js/Lucide CDN）。

## 演示功能

- 四个单屏定高主 Tab（账单 / 小纸条 / 顺风耳 / 设置）与五槽底部导航栏
- 独立全屏滚动子页（月度 AI 深度报告）与自动捕获半屏确认浮层
- 右侧演示台支持模拟**微信支付、支付宝、港币/美元外币消费、跨渠道去重**
- 支持实时切换 **Light / Dark 模式** 与 **`personalFull` / `storeCompliant` 双 Flavor** 界面表现
