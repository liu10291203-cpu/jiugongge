# 第一批引擎与数据清单

## 实际装包

本批自行编写 Java 输入法服务、C 接口薄封装、Rime 方案模板、拼写规则生成器和矢量图标。系统字体。未复制第三方输入法的界面、JNI 或配置体系。下表是最终应用使用的第三方代码或数据。许可原文在本目录的 licenses/，构建时复制至 APK 的 assets/licenses/，另附 NDK 的 NOTICE 和 NOTICE.toolchain。

|项目|版本与来源|采用的许可及用途|
|---|---|---|
|[librime](https://github.com/rime/librime/tree/de4700e9f6b75b109910613df907965e3cbe0567)|1.16.1，预构建来源见下文，含 Fcitx5 Android 构建补丁|BSD-3-Clause，拼写运算、分词、候选与排序|
|[rime-pinyin-simp](https://github.com/rime/rime-pinyin-simp/tree/615f87326eb3a03bc529c1e0c63b2f6bd30fa456)|上述提交的 pinyin_simp.dict.yaml，字典头版本 0.1，源自 AOSP PinyinIME|Apache-2.0（`licenses/pinyin_simp.txt`），以简体拼音词库原文为底校准二字词权重（α=0.60），再补入三字及以上简拼词条并调整部分已有词权重。保留词库头部的来源及变更声明，未引入该仓库的方案、stroke 或其他词库|
|[jieba](https://github.com/fxsjy/jieba)|炼制所用词频表 `sources/jieba-dict.txt`，Copyright (c) 2013 Sun Junyi|MIT（`licenses/jieba.txt`），离线校准二字词权重，重复词项按频次相加。简拼补词按词性和整词词频筛选、标定，包含经整词核验的 AI 提议词。成品随附派生词库和许可，无需在手机上运行 jieba|
|[Brotli 静态词典](https://www.rfc-editor.org/rfc/rfc7932#appendix-A)|Google Brotli，RFC 7932 附录 A 固定表，筛选英文词形，补充常用词形后生成 `data/english.tsv`|MIT（`licenses/brotli.txt`），只打包派生词表，不链接 Brotli|
|[chinese-xinhua](https://github.com/pwxcoo/chinese-xinhua)|成语数据，`engine/data/idiom-extra.tsv`（7126 条）|MIT，只取四字成语词条与拼音，经常用字过滤与去重后以 idiom-extra.tsv 形式追加打包|
|[glog](https://github.com/google/glog/tree/7b134a5c82c0c0b5698bb6bf7a835b230c5638e4)|0.7.1|BSD-3-Clause，librime 的编译依赖，日志级别设为 FATAL，目录设为空字符串以禁止日志文件|
|[LevelDB](https://github.com/google/leveldb/tree/99b3c03b3284f5886f9ef9a4ef703d57373e61be)|1.23|BSD-3-Clause，链接依赖，方案关闭用户词典|
|[marisa-trie](https://github.com/s-yata/marisa-trie/tree/3e87d53b78e15f2f43783d5e376561a8c9722051)|0.3.1|双许可中选 BSD-2-Clause，索引|
|[OpenCC](https://github.com/BYVoid/OpenCC/tree/907bfcbbd3aae86ff04bc8eaca67c8af03108ddf)|1.2.0|Apache-2.0，librime gears 的链接依赖，未启用转换，未打包 OpenCC 词典|
|[yaml-cpp](https://github.com/jbeder/yaml-cpp/tree/56e3bb550c91fd7005566f19c079cb7a503223cf)|0.9.0|MIT，方案读取|
|[Boost](https://github.com/boostorg/boost/tree/boost-1.90.0)|1.90.0，预编译时使用的头文件|BSL-1.0|
|[Android NDK](https://developer.android.com/ndk/downloads/revision_history)|r29，29.0.14206865，静态 C++ 运行时、libunwind 和编译器运行库|LLVM 的 Apache-2.0 with LLVM Exceptions 等，原文随 NDK NOTICE 分发|

## 预编译库溯源与复核

- [librime 1.19.0 官方发布](https://github.com/rime/librime/releases/tag/1.19.0)无 Android 二进制。检查 [Fcitx5 Android 0.1.3](https://github.com/fcitx5-android/fcitx5-android/tree/048f581c652367567b8ee5c28c5163b805288895) 的 Rime 插件 APK、.gitmodules 及 plugin/rime/src/main/cpp/CMakeLists.txt。插件 APK 的 SHA-256 为 2d8d27cd127647fc2e171297d220dd1a6ed6f295a82d047ebbcb882ddd37ca0c，与 GitHub Release 摘要一致。其共享库依赖 Fcitx 框架，未采用该 APK 的任何文件。
- 采用它锁定的 [fcitx5-android/prebuilt](https://github.com/fcitx5-android/prebuilt/tree/86ce2c95d42f1132746fbf60c278193aa1f4b758) 下各组件 arm64-v8a/lib/*.a 和 librime/arm64-v8a/include/rime_api.h。已逐项比对该提交的 Git blob，见 provenance/git-blobs.txt。头文件与上游 1.16.1 完全一致。已按插件的 licenses/libraries 元数据和 [prebuilder](https://github.com/fcitx5-android/prebuilder/tree/eb156443de3b387089e51f9bd19df4e3ddce1732) 子模块交叉核对版本和许可。provenance/ 保留上游预构建工具版本与 librime 补丁。补丁涉及构建路径、切换器及部署行为，未自行改写引擎。
- 原始 librime.a SHA-256 为 27c157d9080fabf5ab0261d3fdb40e02ba0c177c3db24196f7c5217e6be72db8。build/trim-rime.sh 对该固定版本在链接前移除开头 19 个 Lua、octagram、predict 对象，并比对余下清单，保留与插件重名的核心翻译器。项目提供裁剪后的 librime-core.a，SHA-256 为 5d72346e0b418325ee131c0b95c45f4a699ce2e3e5dc46498af738b23d487bcd。无 Lua 运行库、Fcitx 前端或 T9 插件。实际链接输入详见 SHA256SUMS 与 build/out/native.map。来源、摘要比对无法证明第三方预编译库与源码逐字节可复现。
- 词库 SHA-256 为 e341598343a0f0f2035bb1aafc34a7f3bb7887deeecb3f60796262aaa2983e6b。build/schema.py 从同一词库中取 415 种音节，按标准 2–9 键位生成 derive 别名及选音表。原拼写仍可用，故可送入 64、ni、mi 或 ni'426。Rime 的 script_translator 负责分词和候选。没有独立拼音引擎、下载九键方案或商业词库。

## 仅作比较的项目

- [Trime](https://github.com/osfans/trime/tree/ff80cc053dc88b41c561c92f0f12497bfdff618c)，GPL-3.0。核对 CMake 中源码依赖和共享 JNI 层，只参考接入方式。
- [Xime](https://github.com/ximeiorg/Xime/tree/1efde03d13250d774127904ab479919e017d26db)，GPL-3.0。其 CMake 构建 rime-t9-objs，JNI 包含 librime-t9 的头文件。该应用的插件路线无需带入本批。未复用其代码、插件或资源，若下一批改用它，按任务书将整个应用作为 GPL 项目处理。
- [语燕 YuyanIme](https://github.com/gurecn/YuyanIme-android/tree/master)，仓库说明将上层 BSD-3-Clause 与受包名、试用期或另行授权限制的闭源预编译库分开。未采用。
- Linux 主机测试使用 Debian 的 librime 1.13.1 和配套运行库，来源、版本、哈希在 tests/debian.lock，仅用于离线验证。Debian 包保留各自版权说明，未放入 APK。

## 九键英文候选

- [Brotli](https://github.com/google/brotli/blob/master/LICENSE) 静态词典原始字节数 122784，SHA-256 为 `20e42eb1b511c21806d4d227d07e5dd06877d8ce7b3a817f378f313653f35c70`。在有兼容 libbrotlicommon.so.1 的主机上，从项目根运行 `python3 -B build/english.py` 可再生成。常规构建直接校验并复制随项目保存的词表。
- 0.1.70 的 `provenance/english-case.txt` 是项目自编的 404 个常用英文写法，未引用外部词表。每行先写新增词的估计权重，再列出指定写法。生成时按小写归组，已有词保留原权重。随包 TSV 每组一行，前两列为指定写法与权重，仅新增词有第三列 `new`，供查询限制短前缀补全。
- 生成脚本按词长截取英文区间，筛出小写字母词，排除已知残片。项目自编的 `provenance/english-forms.txt` 补充短词、日常用词和屈折变化的原形。按词典组内次序与词长、补充表次序和词形规则估计相对排名，同词去重。每个名次取简体拼音词表中三字及以上词的对应名次总权重。这个值用于跨语言比较，不代表真实英文语料中的出现次数。词表生成不读取个人词库或用户输入。

## 0.1.82 全拼补充候选的派生数据

`build/beam_model.py` 读取同一份打包词典和音节表，生成反向音节索引、词内切分二元统计、词首尾偏好及本项目 SentencePaths 词类矩阵，合并为 `assets/beam.bin`。沿用上表的 rime-pinyin-simp / AOSP（Apache-2.0）、jieba（MIT）、chinese-xinhua（MIT）和项目补词来源。未增加外部语料。模型只含固定词典派生数据，不含用户学习记录或测试集。

## 0.1.83 拼装候选智能排序

- [chinese-ime-lm](https://github.com/metasequoiaime/chinese-ime-lm/blob/3192cb35054daf95585ea52e24f7fbd8671e7498/docs/format.md) format v1。C++17 实现只面向 [msime/pinyin-ime-reranker-4M](https://huggingface.co/msime/pinyin-ime-reranker-4M/tree/9b1234ccf92e1033ce4b77af0b96e04cfbbd53e7) int8 版。未采用训练代码。
- Copyright 2026 chinese-ime-lm contributors，Apache-2.0。原始 [LICENSE](../build/iter16/source/LICENSE) 和 [NOTICE](../build/iter16/source/NOTICE) 原样打包为 assets/licenses/chinese-ime-lm-LICENSE 和 chinese-ime-lm-NOTICE。训练语料 [C4 中文部分](https://huggingface.co/datasets/allenai/c4)（ODC-BY）与 [LCCC](https://github.com/thu-coai/CDial-GPT)（MIT）署名保留在 NOTICE 和模型元数据中。
- assets/sentence-model.safetensors 保持原文件，SHA-256 为 `86ac529510cb3b4968a5e6ade83ec8080f5b34a0a681e75c362accbbd387d1c1`。由其头部生成的张量偏移和词表索引编入应用随同分发。

## 0.1.85 真实对话搭配和领域补词

- 中文对话原文来自 THU-CoAI 的 [KdConv](https://github.com/thu-coai/KdConv/tree/653db76432de09a004ba708a68f8bbd5500e6bec) 和 [CrossWOZ](https://github.com/thu-coai/CrossWOZ/tree/df82c9fdff91b9b130f2d6b89110d3870ba6260e)，版权分别归两项目作者，均为 Apache-2.0。[随包归属和改动](licenses/dialogue.txt)与[完整许可证](licenses/pinyin_simp.txt)见 APK 的 assets/licenses。
- 使用 chinese-ime-lm 贡献者[按原许可再分发的分句抽样](https://github.com/metasequoiaime/chinese-ime-lm/tree/3192cb35054daf95585ea52e24f7fbd8671e7498/eval/sentences-ctx-v1)，[归属声明](../build/iter16/source/repo/eval/sentences-ctx-v1/README.md#来源与许可)与[原文件摘要](../build/iter16/source/repo/eval/sentences-ctx-v1/sources.json)。这些片段来自两个语料的原始测试子集，本项目不能再把这些子集作为独立基准。只使用上述来源的对话文本，不导入上游程序、词表、候选或拼音标注。快照 sampled.jsonl.gz 的 SHA-256 为 `00687bff34192338ea27a9fadb4f621ddab17ab1665b50da56bcaf0e68eeadda`。
- [离线训练](../build/dialogue.py)按会话分组，规范化、去重、过滤、分词，只把训练部分的相邻词频写入 [dialogue-bigrams.tsv](data/dialogue-bigrams.tsv)。[编译器](../build/beam_model.py)平滑后与原有词内先验融合，沿用原词典各项许可。应用只装合并后的 beam.bin。
- [phrase-extra.tsv](data/phrase-extra.tsv) 第 41–146 行为本项目本轮自编的通用词、读音和工程权重，题材取自用户指定网络词、第 15 轮六个缺词、第 18 轮长句与短句缺词建议以及常见 AI、社交和生活用语。没有引入外部词表或评测整句。按词长 2–5 字分配 1500、900、500、350，私信为 325 以保持既有漏码纠错顺序。这些是排序先验，不代表语料次数。
