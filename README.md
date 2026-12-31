# 九宫格输入法

离线九宫格拼音输入法（Android），为九键打字习惯而做。

## 特点

- 完全离线、仅震动权限、不记录输入、不接统计
- 九宫格拼音、英文、数字、符号四页，候选展开、简拼、手动置顶、本地剪贴板与常用语
- 侧边栏符号可在设置页自定义（每列上限 40、拖动排序、删除可撤销）；候选栏自动计算与日期候选
- 导入导出备份（可加密、剪贴板可选带）、常用语缩写触发、分类词库查看搜索
- 按键震动滑杆调节与系统按键音开关；删除键上滑删光标前全部、下滑撤回
- 长按按键弹滑动选择带：大写字母、数字、小写字母一滑选定
- 拼音引擎基于 librime 与 Rime 简体拼音词库，第三方组件许可见 [engine/LICENSES.md](engine/LICENSES.md)
- 包名 app.jiugong.ime，仅支持 arm64-v8a，系统字体

## 下载安装

最新版 0.1.57，在 [Releases](https://github.com/liu10291203-cpu/jiugongge/releases) 页面下载 APK，覆盖安装即可，数据保留。原输入法保留，可随时切回。

每个版本的更新说明见 [CHANGELOG.md](CHANGELOG.md)。

## 源码结构

- `app/` 输入法源码（原生 Java + JNI 薄封装）
- `engine/` 引擎接入、词库、第三方许可与溯源；预编译静态库随 Release 附件发布，不进源码历史
- `build/` 构建脚本（无 Gradle 依赖）
- `tests/` 可离线运行的测试，`bash tests/run.sh` 全量自查

构建方法见 [build/README.md](build/README.md)。

## 更新方式

每个版本验收通过后再更新本仓库：源码提交、更新说明、APK 发布到 Releases。
