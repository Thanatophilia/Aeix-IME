# AeixIME

AeixIME 是一款面向 Android 的开源输入法项目，目标是基于 Rime/librime 构建完整、可维护、可扩展的输入体验。项目自主实现 Android 输入法前端、键盘界面、输入事件处理、候选词展示、文字提交与配置管理，不把现成输入法前端作为核心。

> 当前状态：项目方案基线，仍处于 Phase 0 技术调研与验证阶段。文档中的能力和路线代表目标，不表示功能已经实现或通过验收。

## 项目目标

- 使用 Kotlin、Jetpack Compose 和 Android `InputMethodService` 实现输入法前端。
- 通过 JNI/C++ 接入 Rime/librime，优先验证中文全拼及至少一种双拼方案。
- 完成输入、候选选择、文字上屏、编辑操作和中英文/标点/全半角模式切换。
- 验证键盘窗口、系统导航区域、Insets 与不同导航模式下的兼容行为。
- 让 GitHub Actions 从干净环境构建 Native 依赖、JNI 桥和 Android 包，并保留可追溯证据。
- 核心输入稳定后，再推进主题、布局、按键自定义和插件；离线语音、翻译等能力属于后续阶段。

## 设计原则

- 先用原型和设备实测确认输入法窗口、Compose 宿主与 Insets 行为，再确定架构。
- 先完成稳定的输入闭环，再扩展自定义与插件能力。
- UI、输入控制器和 Rime 引擎分层；Native 资源与 Session 生命周期明确管理。
- 输入内容默认不上传网络；密码及不个性化学习的编辑器按隐私要求处理。
- 代码、依赖、词库、模型和资源分别审查授权；未完成许可证审查前不打包第三方资源。
- 每个阶段以可重复的测试和验收证据作为退出条件。

## 技术方向

| 层 | 目标技术/职责 |
|---|---|
| Android 应用与设置 | Kotlin、Android SDK |
| 键盘 UI | Jetpack Compose |
| 系统输入法接入 | `InputMethodService`、`InputConnection` |
| 输入引擎 | Rime/librime |
| Native 桥接 | JNI、C/C++、Android NDK |
| 构建与质量 | Gradle、CMake、GitHub Actions |

版本、ABI、工具链和依赖来源仍需在 Phase 0 验证并通过 ADR 固定。

## 开发路线

| 阶段 | 重点 | 主要验收结果 |
|---|---|---|
| Phase 0 | IME 窗口/Insets、Compose 宿主、librime/JNI、Native CI、许可证调研 | 原型、决策记录、构建与测试证据通过 |
| Phase 1 | 工程初始化与云端构建 | 干净 Runner 构建成功且产物可追溯 |
| Phase 2 | Android IME 前端与窗口 | 显示、隐藏、切换、重建及导航模式验证通过 |
| Phase 3 | Rime/JNI 接入 | Rime 到当前 `InputConnection` 的端到端输入闭环通过 |
| Phase 4 | 基础输入与稳定性 | 全拼、双拼、英文、编辑操作和设备矩阵通过 |
| Phase 5 | 自定义键盘 | 主题、按键和布局配置经校验、迁移与恢复测试 |
| Phase 6 | 插件系统 | 权限边界清晰，插件故障不影响核心输入 |
| Phase 7 | 离线 AI 插件 | 离线推理、资源管理、失败回退和许可证审查通过 |
| Phase 8 | 发布与维护 | 发布、升级、回滚及材料可追溯 |

具体优先级、准入/退出条件和证据要求以完整路线书为准。

## 文档导航

- [V1.3 完整方案路线书](AeixIME_开源安卓输入法方案路线书_V1_3.md)：产品范围、架构、IME/Insets 专项、Rime/JNI、隐私、许可证、测试矩阵、Phase 0–8 路线及验收证据。
- [架构与模块边界](docs/architecture.md)
- [MVP 范围与验收](docs/mvp-and-acceptance.md)
- [开发阶段与交付物](docs/roadmap.md)
- [技术验证与风险](docs/technical-validation.md)
- [隐私与许可证原则](docs/privacy-and-licensing.md)

## 仓库状态

本仓库当前以项目路线和决策材料为主，尚未包含可安装的 Android 输入法实现。Phase 0 完成后，按路线书中的结构逐步添加应用、Native 引擎、自动化构建和测试。

## 许可证

方案书提出 GPL-3.0 作为项目目标许可证。仓库尚未添加许可证文件；项目代码、依赖、词库和模型的许可范围需经审查后确定。请勿将目标描述视为当前已授予的许可。

## 当前开发工作

Phase 0 正在进行。当前新增的 `ime-window-lab/` 是由 Android 系统实际调用的最小 Compose 输入法宿主，用来验证 Owner、生命周期和窗口边界；它不是已经验收的正式键盘。Insets padding 暂不预设，等设备证据出来后再记录到 ADR。

- [Phase 0 状态与阻塞项](docs/research/phase-0-status.md)
- [ADR-001：窗口与 Insets](docs/adr/ADR-001-keyboard-window-strategy.md)
- [ADR-002：引擎 Session 与提交](docs/adr/ADR-002-engine-session-and-commit.md)
- [ADR-003：Native 构建与 ABI](docs/adr/ADR-003-native-build-and-abi-policy.md)
- [设备验证记录目录](docs/evidence/device/README.md)

当前容器没有 Java、Gradle、Android SDK 或 adb；原型需要通过云端构建，并在真实设备/模拟器完成生命周期和 Insets 实测后才能判定 P0-A2/A1 通过。
