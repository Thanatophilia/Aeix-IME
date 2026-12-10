# Android 字符联想索引验证

本轮测试使用[全局合并评估](WIKIMEDIA-MERGED-REPORT.md)的两份 gzip JSON 索引，SHA-256 在工作流中固定校验。工作流校验后把文件改名为 .bin，避免 Android 构建工具根据 .gz 后缀自动展开文件。模型只注入 instrumentation 测试 APK 的 assets；普通应用 APK 不包含模型，也没有新增设置或候选栏交互。

## 测量方法

- 在 Android 35 x86_64 模拟器上，关闭网络，依次运行 SQLite 基准与正式 AIXPRED1 读取器基准。
- SQLite 路径用 GZIPInputStream 和 JsonReader 逐项读取，以事务写入 SQLite WITHOUT ROWID 表；不把约 129 万条记录整体放入 Java Map。
- 固定二进制路径先在构建机上把 Unicode 标量映射为 16-bit ID，再写入固定长度、按上下文排序的记录。Python 构建步骤逐条校验全部记录及每个索引 4,096 个查询样本的候选顺序。
- Android 测试 APK 将 .aixp 文件作为不压缩资源，通过 AssetFileDescriptor 内存映射只读查询；普通应用 APK 不包含这些文件。
- 分别记录 SQLite 导入/重开和二进制映射时间、文件大小、进程 PSS、Java 堆采样值及查询延迟。
- 两种查询都在各自模型文件中抽取 4,096 个 bigram 和 4,096 个 trigram 上下文，各执行两轮。报告中位数、p95 和最大耗时。
- SQLite 另测 8,192 次不存在的键查询。字符联想查询先查最后两个连续汉字，缺失时回退到最后一个汉字；候选顺序必须与原始模型一致。
- 检查“我”“你好”的候选、二字到一字回退、标点清空、空上下文，以及汉字扩展区字符不会被 UTF-16 拆开。

计时的查询包含 SQLite 游标读取、字符串拆分和上下文处理。基准测试没有测候选栏 UI、异步调度、Rime 并发，也没有在 realme GT Neo6 上运行。重开数据库前系统页缓存仍可能热，第一轮查询不称作冷启动或冷缓存性能。PSS 包含 instrumentation 和运行时开销，不能直接当作正式 IME 新增内存。

## 复现

在 GitHub Actions 手动运行 Android prediction index benchmark 工作流。它下载合并评估运行 48497988263 的固定产物，先校验两份 gzip 模型 SHA-256，再生成二进制文件及查询样本，最后在模拟器中执行 ci/prediction-benchmark.sh。

结果产物 android-prediction-benchmark 保存机器可读测量、原始模型来源报告、instrumentation 输出和运行日志。普通 Android CI 没有注入该模型时会跳过此项可选测试。上游 Actions 研究产物有保留期限；过期后须重新生成并核对固定索引哈希。

## 当前状态

SQLite 基准和正式 AIXPRED1 读取器的完整模型测试均已完成。数值见[实测结果](ANDROID-BENCHMARK-RESULT.md)，格式选择与边界见[Android 索引对比](ANDROID-INDEX-COMPARISON.md)。Android 23 兼容的正式只读读取器已实现并用完整模型验证。下一步将读取器接入上屏后候选状态，同时保留语料来源与许可信息，并验证实际输入中的候选质量。
