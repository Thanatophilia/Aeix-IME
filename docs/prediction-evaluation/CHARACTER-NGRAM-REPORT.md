# Character n-gram candidate

Pinned sample inspection only; not a production data decision.

Source commit: f6e19fe6e2f536fc7f94a8f58b09d943979c3136

| N-gram | Rows inspected | Raw bytes | gzip bytes | Contexts represented | Median outputs per context |
| --- | ---: | ---: | ---: | ---: | ---: |
| bigram_output/output_000.txt | 100,000 | 1,174,471 | 552,345 | 3,518 | 5 |
| trigram_output/output_000.txt | 100,000 | 1,440,456 | 656,075 | 46,362 | 1 |

## bigram_output/output_000.txt
- 我 → 們（86103）、的（24564）、不（6590）、是（6070）、愛（3652）、想（3497）、在（3202）、認（3160）、國（2901）、要（2760）、一（2734）、就（2467）、也（2291）、會（2208）、最（2196）、和（1876）
- 你 → 的（8896）、們（8683）、專（7355）、是（2380）、不（2133）、可（1489）、劇（1436）、在（1217）、好（1204）、一（1153）、就（1151）、要（911）、想（871）、會（860）、有（748）、說（725）
- 他 → 們（325268）、的（248160）、在（110889）、曾（42143）、是（40061）、人（31015）、也（28828）、還（26232）、被（24646）、與（23513）、於（20560）、為（17608）、對（16617）、一（15918）、成（15012）、和（14938）
- 天 → 主（58538）、文（52152）、津（50344）、的（23913）、皇（21671）、體（20574）、然（20046）、下（18441）、使（18271）、堂（18178）、氣（15956）、空（10851）、後（10705）、府（10153）、王（9164）、橋（8376）
- 中 → 國（772123）、的（270269）、華（261785）、心（258277）、央（206812）、學（103692）、共（100692）、一（80458）、文（57073）、部（53405）、有（45525）、山（36030）、最（33286）、包（31830）、間（27747）、被（26942）
- 謝 → 爾（20130）、菲（1844）、拉（1689）、赫（1624）、謝（1149）、裡（1149）、長（1124）、耶（1119）、克（1096）、里（1094）、安（1091）、利（1037）、潑（1005）、夫（952）、訥（908）、罪（891）
- 好 → 的（44761）、友（15242）、評（13316）、萊（6821）、者（6545）、城（5202）、感（4772）、地（4065）、處（4052）、像（3632）、幾（3606）、奇（3448）、朋（3084）、好（2889）、了（2668）、成（2339）
- 一 → 個（959547）、種（210176）、些（170294）、次（152649）、部（136219）、名（127103）、位（115411）、般（114588）、直（98998）、起（96871）、座（91642）、年（84461）、樣（70832）、條（62016）、家（53686）、步（50327）

## trigram_output/output_000.txt
- 我想 → —
- 我們 → 的（12166）、可（3790）、不（2869）、在（2009）、是（1587）、將（1526）、所（1415）、有（1389）、對（1363）、都（1347）、一（1313）、要（1261）、就（1252）、也（1116）、必（1065）、能（999）
- 你好 → —
- 今天 → 的（5270）、仍（482）
- 天氣 → 預（1162）、系（890）、的（463）
- 中國 → 大（79738）、人（54362）、共（40229）、國（34269）、的（31230）、科（13597）、政（10523）、廣（9050）、民（8746）、古（8744）、足（8153）、內（8112）、電（7670）、鐵（7559）、文（7546）、工（7296）
- 手機 → 遊（1636）、的（1045）、應（779）、上（568）
- 世界 → 大（49472）、盃（30218）、上（21185）、的（16971）、各（13845）、第（7507）、遺（6775）、排（6111）、羽（5659）、最（5451）、中（5278）、紀（4979）、冠（4624）、巡（4243）、衛（4217）、觀（3987）

The two-character table predicts one following character from one-character context. The three-character table predicts one following character from the last two committed characters. This matches a next-character interaction and avoids word-boundary reconstruction.

Only the first globally ranked 100,000 records from each table are included in this check. The full reported corpus contains 4,790,668 bigrams and 52,780,764 trigrams. Prefix-shard size is not a complete APK-size estimate, and context coverage cannot be inferred without inspecting all shards.

The README states that the source is Chinese Wikipedia and that simplified text was converted to Taiwan Traditional Chinese. Conversion back to Simplified Chinese is lossy. The repository declares BSD 3-Clause for code, but that does not settle rights in the Wikipedia-derived counts. The original dump and intermediate preprocessing files are absent, and the checked-in extraction script only writes trigrams. Treat this as a quality/format reference; do not package it.

Next: source or regenerate a reproducible Simplified Chinese text corpus with documented CC BY-SA attribution, split it into train/validation text, count character bigrams/trigrams, then inspect top-k quality and Android size/latency before integration.

Exact source metadata and input hashes: character_sources.json. Source README: https://github.com/WeilJimmer/chinese-trigram-corpus-for-ime/blob/f6e19fe6e2f536fc7f94a8f58b09d943979c3136/README.md
