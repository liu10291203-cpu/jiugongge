# 构建与离线自查

在项目根目录执行。引擎预编译静态库不在源码仓库里，从对应版本的 Release 附件下载 engine 压缩包，解压到 engine/arm64-v8a/ 后再构建。脚本只会重建本项目的 build/out 和测试临时数据。正式签名用自己的签名钥匙处理，钥匙不要提交到仓库。

~~~sh
bash build/build.sh
bash tests/run.sh
sha256sum build/jiugong-ime-0.1.43-arm64-v8a-unsigned.apk
~~~

## 0.1.43 / 44 的展开候选

点候选栏右侧箭头展开。优先显示首选、置顶和全拼自定义词，再列出可信长候选、短词和常用单字。单音节优先找字，继续向下滑动可看其他切分、简拼、容错和生僻字。长候选独占一行，单字横竖屏均为五列。展开最多 200 项，同文若消费不同长度可分别点选。折叠栏与空格沿用原有规则。

## 本机数据

离线运行，零申请权限。默认不记录选词，学习可选、只存本机。在「词频学习」开启后，保存主动点选的非首选独立词，以及同一串全拼分段选完的整词，各自只存词、完整拼音与次数。最多 6 字，至少两段且主动点选过一段才记整词，首选段也算，末段可按空格，标点带出不算。中途改码、移光标、重输、切模式或换框放弃整串。满 3 次可前移或补入整词，保留首选与空格结果。首页「输入设置」可填写「学习词靠前数量」，默认 5，范围 0–50。折叠和展开共享额度，整词优先，置顶、自定义和容错不占名额。0 仍计数，暂停前移和补入。不保存句子、上下文、时间、顺序或宿主信息。密码、直输及禁止个性化学习的输入框不记录也不应用。关闭后保留数据并立即停用，可逐条删除或确认全部清空。学习文件位于应用私有免备份目录。

## 关联字与退格

有关联字时，退格或重输只收起关联字，再退格直接删字。长按退格也逐次处理。无关联字时，首页「输入设置」中的「删错恢复拼音」默认开启，选词后在同框原位立即退格可恢复拼音重选。关闭或无法核实上屏记录时普通删字。只有成功恢复才撤回这次上屏的计数。

## 剪贴板历史

在普通文本框里，键盘可见时复制的纯文本都会收录，包括系统标为敏感的内容。打开键盘或剪贴板面板时，还会补收系统剪贴板当前的文字。空格和换行原样保留，跳过无文本和零长度条目，不保留跨应用样式，也不把 URI 或 Intent 转成文字。每条最多 1 万字（按 Unicode 码点计，超长整条跳过），共 100 条，不过期，只存本机。

置顶始终在前。新复制的文字排在置顶区下方第一位，重复复制移到所在分区最前。满 100 条时淘汰最末一条未置顶记录，全部置顶时不再收新条。点文字直接上屏。点右侧三角形展开置顶、取消置顶或删除，再点收起，同时只展开一条。圆点表示已置顶。顶部可清空，工具菜单和引导页「关于」也可清除历史。清除历史不会改动系统剪贴板，下次打开键盘或面板仍会补收当前文字。

## 工具栏与选择

在普通文本框的空闲工具栏点剪贴板、常用语或「选择」（左右尖括号）。当前图标高亮，点条目可连续输入，点另一个图标切换，再点当前图标回到原键盘页。菜单也保留工具栏。长按工具栏图标无动作、无提示和震动。直输、密码、数字和电话等输入框不显示工具。

点圆盘中心「选择」固定光标，再用方向键或开头、句首、句尾、结尾扩选。再点中心保留选区。长按方向键或退格可连发。复制、剪切和粘贴由宿主处理，粘贴按钮不读取系统剪贴板。上下移动按换行符计算列，受宿主提供的文本范围影响。

## 工具与输入

- Linux x86_64、Bash、Python 3、sha256sum、dpkg-deb。测试主机为 glibc 2.39，Debian 测试库需要 glibc 至少 2.38，并依赖系统常规运行库。
- 需要 JDK 21（Temurin 21.0.13.1+2）、Android 15 / API 35 的 android.jar、aapt2 2.19-11948202、D8 8.6.2-dev，路径在脚本顶部按本机环境调整。apksigner.jar 仅用于检查未签名状态。
- 本项目 build/android-ndk-r29 为 Google NDK r29 Linux 主机工具和 arm64 构建所需子集，版本 29.0.14206865。上游静态库由 NDK 28.0.13004108、平台 23 预编译，本项目链接目标 android-24。没有 Gradle 依赖。
- engine/ 内已备齐校验后的静态库、C API、词库和许可证。用 engine/SHA256SUMS 验证。来源见 engine/LICENSES.md。build/native.sh 用 NDK 链接，保留 Rime 的模块注册对象。C++ 运行库静态链接，只导出三个 JNI 接口。
- build/schema.py 从字典生成拼音和数字的等价拼写，首次进入中文时由手机后台部署到应用私有 noBackupFilesDir/rime-1。修改 APK 的 assets/rime 时需同步递增 RimeDeployment.ASSET_VERSION。旧空标记升级后会重部署一次，个人偏好和学习文件不在该目录。切换输入框会使过期查询失效。
- 保持 allowBackup=false。aapt2 编译整个 app/res，打包 res/xml 下的 backup_rules.xml 和 data_extraction_rules.xml，显式排除备份和设备迁移。tests/apk.py 核对成品中的引用和排除项。
- 同一脚本用 Python 标准库生成并校验 `common-han.bin`。U+4E00 至 U+9FFF 每字一位，低位在前，共 2,624 字节，包含 GB2312 汉字区 6,763 字。输入法直接读取 APK 资产，升级时既有 Rime 部署也能使用新表。
- `build/associations.py` 从随包 pinyin_simp 与 `engine/data/association-extra.tsv` 生成 `assets/associations.tsv`。补充表仅收录任务书给出的「谢谢你」，排序权重为 1，不加入 Rime。每个非空真前缀一行，去重后按最高词频降序、同频按字序保留前八个后缀。主机查询耗时随 `tests/run.sh` 输出。
- `build/initials.py` 从原随包词库和常用字位图生成 `assets/initials.tsv`。每个音节只取首字母映射九键，同码同词取最高词频，每码至多十六项。简拼表独立于原有 Rime 部署，主机准确率测试也在查询时使用它。同一步从原词典提取每个单字的最高权重读音到 `assets/character-readings.tsv`，仅供引导页自动注音。
- aapt2 编译与链接，javac --release 8 配合 android.jar 类路径，D8 脱糖并生成 DEX。build/package.py 固定条目时间、排列与压缩方式，将未压缩的 resources.arsc 按 4 字节对齐。原生库压缩存放，安装时由系统提取，ELF 最大页大小 16 KB。

## 依赖缺失时的恢复方法

正常构建和测试均不联网。以下是重建缓存时才用到的步骤。

1. 若 NDK 目录缺失，运行 bash build/setup-ndk.sh。下载地址为 https://dl.google.com/android/repository/android-ndk-r29-linux.zip 。Google repository2-3.xml 中该文件长 783549481 字节，SHA-1 为 87e2bb7e9be5d6a1c6cdf5ec40dd4e0c6d07c30b。首次校验后实算 SHA-256 为 4abbbcdc842f3d4879206e9695d52709603e52dd68d3c1fff04b3b5e7a308ecf。脚本检查两项摘要并只解压所需文件。
2. 仅当重新获取上游库时，从 engine/LICENSES.md 固定的 prebuilt 提交取 provenance/git-blobs.txt 所列路径，使用 bash build/trim-rime.sh 原始librime.a路径，再比对 engine/SHA256SUMS。已提供的核心归档可直接使用。
3. tests/prepare-host.sh 从 build/cache 中的 Debian trixie 包校验并解出宿主测试依赖至 build/host，不安装系统包。只有本地缓存遗失时才需 bash tests/prepare-host.sh --fetch，源为 https://deb.debian.org/debian/ 。tests/debian.lock 取自 trixie/main/binary-amd64/Packages.xz，已按 Release 比对索引 SHA-256 为 be3d7d96a040eda0505c1808cccc67f183bbc05dff0842c50f88e6c396557412。镜像滚动更新时需保留缓存或用 Debian Snapshot 找回相同哈希的包。

tests/run.sh 实跑同一份 JNI 和生成方案，主机使用 Linux 版 librime，另从 APK 检查清单、资源、词库、ABI、ELF 和未签名状态。任一命令失败都会非零退出。没有安卓模拟器或手机参与。未经签名的 APK 无法直接安装，须交给外部签名流程。
