# 保留词边界的数据源评估

本轮按词级联想目标检查了公开中文词级数据。结论是：UD 树库保留真实 token 边界，适合验证计数器和候选栏原型，但没有找到可直接作为 Aeix 通用简体词级预测模型的数据。此阶段不生成 APK，也不把评测集打包。

## 固定数据与规模

| 数据源 | 版本 / 分割 | 文本 | 授权 | 词 token | 唯一相邻词对 |
| --- | --- | --- | --- | ---: | ---: |
| [UD Chinese-CFL](https://github.com/UniversalDependencies/UD_Chinese-CFL/blob/9cb1724ff3f633efe8e5b59d8f577841cc12577d/README.md) | `9cb1724`，test | 简体中文学习者作文 | CC BY-SA 4.0 | 6,316 | 3,950 |
| [UD Chinese-GSD](https://github.com/UniversalDependencies/UD_Chinese-GSD/blob/d01c0c04c7de341c85212f30c184d9b16a516ccc/README.md) | `d01c0c0`，train | 繁体中文维基 | CC BY-SA 4.0 | 81,060 | 50,666 |
| [UD Chinese-PUD](https://github.com/UniversalDependencies/UD_Chinese-PUD/blob/21371e545b51464a9dd714f88efb03878cc8d111/README.md) | `21371e5`，test | 繁体新闻 / 维基翻译文本 | CC BY-SA 3.0 | 17,845 | 12,230 |
| [UD Chinese-HK](https://github.com/UniversalDependencies/UD_Chinese-HK/blob/a6b7e7dcc17f161694ec8fb9e27549490ba6e58f/README.md) | `a6b7e7d`，test | 繁体电影对白及香港立法会议 | CC BY-SA 4.0 | 8,108 | 4,544 |

词 token 数只计汉字词，不含标点；相邻关系在句内计数，标点会断开关系。精确 SHA-256 和下载地址在 [ud_sources.json](../../tools/prediction/ud_sources.json)。

简体 CFL 的例子是“我 → 的(36)、不(15)、在(14)”。真实边界可避免 Octagram 拆词产生的“你好 → 像/运/久”问题，但 CFL 总共只有 451 句、6,316 个汉字词 token，而且是测试分割和学习者作文，不能代表一般中文输入。其余三库不适合直接服务简体输入；繁简转换、来源域偏差和测试集用途都会带来额外问题。把四库计数直接相加只是混合诊断，不能据此声称覆盖足够。

因此这些库适合成为回归 fixture，用来测试边界解析、查询、点选和连续预测；不适合作为发行词库。PUD、CFL、HK 明确只有 test 数据。GSD 的 README 又区分标注和底层文本权利来源；分发衍生模型前必须核查原文权利和 CC BY-SA 义务。仓库最终许可证尚未确定，当前不打包任何这些数据。

## 字符级备选

[WeilJimmer/chinese-trigram-corpus-for-ime](https://github.com/WeilJimmer/chinese-trigram-corpus-for-ime/tree/f6e19fe6e2f536fc7f94a8f58b09d943979c3136) 是另一个单独方向：从 2025-06-01 中文维基文本统计字符 n-gram，不需要词边界。它与用户描述的“下一个字”可能更吻合，但它不是词级联想，也不能用来证明 `我` 后的词序列概率。上游 bigram 文件实际是两个汉字组成的字符对，trigram 文件是三个汉字组成的字符序列。

在固定版本的前 100,000 条字符二元组分片中，繁体统计有“我→們(86,103)、的(24,564)、不(6,590)”；前三元组分片中有“今天→的(5,270)”“天氣→預(1,162)”。这是原始局部样例，不是准确率评估。数据以 OpenCC 转为台湾繁体，转回简体可能存在一对多映射；上游 README 声明的 BSD-3-Clause 是处理脚本许可，不自动覆盖维基语料的 CC BY-SA 来源义务。数据转换流程也没有对原始 dump 给出哈希。因此在确认预测单位和许可前，不应直接采用这些分片。

样例可由以下固定文件复查：

- bigram：`bigram_output/output_000.txt`，SHA-256 `246ba997b79971d5783c0bbe5a4e9ba896961bd1f3a9616c477b3a5ade728d98`
- trigram：`trigram_output/output_000.txt`，SHA-256 `2e21f1002441d01480105930a4e0fef53b9c4ab28654ee399e84c2c0d086f272`
- 原数据统计和转换说明：[上游 README](https://github.com/WeilJimmer/chinese-trigram-corpus-for-ime/blob/f6e19fe6e2f536fc7f94a8f58b09d943979c3136/README.md)
- 字符 n-gram 生成脚本：[extract_chinese_trigrams.py](https://github.com/WeilJimmer/chinese-trigram-corpus-for-ime/blob/f6e19fe6e2f536fc7f94a8f58b09d943979c3136/extract_chinese_trigrams.py)

## 下一步方案

1. 词级与字级预测分开评估。词级优先寻找规模更大的、许可可用于衍生离线模型的简体中文已分词语料；UD 小库只作测试 fixture。
2. 如果目标确认是下一个汉字，可用有清楚来源与授权的简体文本独立生成字符二元组/三元组模型。先做固定验证集、样例审查、压缩体积及 Android 查表测量，再决定是否进入 APK。
3. 不混合两种模型的候选和分数；界面或数据库接入之前，先确定一条数据路线及其授权说明。

## 云端验证

[通过的 GitHub Actions 运行](https://github.com/Thanatophilia/Aeix-IME/actions/runs/48462806068)。脚本两次运行，固定输入 SHA-256 均匹配，生成的 JSON 与 Markdown 报告逐字节一致。原始结果在 [WORD-BOUNDARY-REPORT.md](WORD-BOUNDARY-REPORT.md) 和 [ud-results.json](ud-results.json)。
