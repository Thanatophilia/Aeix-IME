# ADR-003：Native 构建与 ABI 策略

- 状态：待 Phase 0 Native 构建验证
- 日期：待填写

## 约束

CI 必须区分 Native 依赖源码构建、JNI 桥、APK 集成和运行时冒烟；记录依赖版本、ABI、许可证与 SHA-256。缓存不得成为唯一产物来源。目标设备 ABI 和 CI 可运行测试的 ABI 分开声明和验证。

## 决策

librime 上游、固定版本、依赖获取方式、NDK/CMake 版本及首个设备 ABI 尚待调研，不以未经审查的预编译库冒充源码构建结果。
