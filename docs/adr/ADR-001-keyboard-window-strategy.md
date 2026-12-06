# ADR-001：键盘窗口与 Insets 策略

- 状态：待 Phase 0 实测
- 日期：待填写

## 背景

Android 由系统管理 IME 窗口；应用窗口 Insets、系统导航区域、IME 窗口边界和键盘自身留白是不同概念。方案书禁止在实测前锁定最终布局策略，也禁止未经验证地叠加 `navigationBarsPadding()` 或 `imePadding()`。

## 待验证方案

1. 使用系统标准底部停靠窗口，并由系统给出可用边界。
2. 在 Compose IME 根容器中消费明确测量的 Insets。
3. 按设备/导航模式选择不同策略（仅在证据证明必要时考虑）。

## 证据要求

记录真实 `InputMethodService` 和 ComposeView 的 bounds、Insets 类型与数值、Android/ROM/设备、导航模式、横竖屏、显示隐藏和系统切换入口；附截图及生命周期结果。

## 决策

尚未决定。P0-A2 宿主原型完成后，在设备实测基础上更新本 ADR。当前原型不主动添加 Insets padding。
