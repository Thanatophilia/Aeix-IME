# 技术验证、决策与风险

完整验证清单及风险登记见[路线书第 5、7、11、17、18、21 节及附录 A](../AeixIME_开源安卓输入法方案路线书_V1_3.md)。

## Phase 0 阻塞验证

- **IME 窗口与 Insets**：测量输入法窗口、系统导航区域和底部安全区；覆盖三键与手势导航及目标设备；确定 Insets 的唯一消费层。
- **Compose 宿主**：在真实 `InputMethodService` 中验证 Compose Owner、显示隐藏、切换、重建和生命周期。
- **Rime 单 ABI**：固定依赖版本并验证 Native 构建、最小 ProcessKey 状态/候选读取和目标设备架构。
- **JNI 端到端**：从按键事件到当前编辑器文字提交；验证 Session 隔离、重复事件和连接失效。
- **Native CI**：干净 GitHub Runner 分阶段构建依赖、JNI、APK 并提供运行时冒烟证据；清缓存后可复现。
- **许可证**：检查 librime、依赖、词库、模型及资源来源和许可。

## 重要决策记录

路线书建议至少维护：

- `docs/adr/ADR-001-keyboard-window-strategy.md`
- `docs/adr/ADR-002-engine-session-and-commit.md`
- `docs/adr/ADR-003-native-build-and-abi-policy.md`

创建正式 ADR 时记录背景、候选方案、证据、决定、后果和复查条件。以上 ADR 尚待 Phase 0 验证后形成。
