# Phase 0 状态记录

最后更新：2026-12-07

| 项目 | 状态 | 证据/后续 |
|---|---|---|
| P0-A1 IME Window / Insets | 未验证 | 需要在真实 Android 设备/模拟器运行 ime-window-lab，记录 bounds、Insets、导航模式与截图 |
| P0-A2 Compose IME 宿主 | 原型源代码已写，待编译和实机运行 | 需安装并启用 IME，完成路线书 21.3 生命周期序列；Compose Owner 设置按原型假设实现，尚未验证 |
| P0-A3 librime 单 ABI | 未开始 | 确认上游源码、依赖许可、构建方式和设备 ABI |
| P0-B1 JNI 到 InputConnection | 未开始 | A3 通过后实现 Native Adapter 与提交闭环 |
| P0-B2 Native 源码级 CI | 未开始 | 当前 CI 仅计划构建宿主 APK；固定依赖和 NDK/CMake 后建立独立 Native workflow |
| P0-B3 许可证审查 | 未开始 | 建立依赖清单并逐项审查 |
| P0-C 预研 | 未开始 | 汇总 OEM、双拼、自定义键盘与插件结论 |

当前执行环境未安装 Java、Gradle、Android SDK 或 adb，因此本机无法编译或运行设备原型。不得把静态代码编写标记为宿主/Insets 验收通过。
