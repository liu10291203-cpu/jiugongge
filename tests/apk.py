"""Inspect the packaged artifact, not just source files."""
import hashlib
import math
import xml.etree.ElementTree as ET
import os
from pathlib import Path
import re
import struct
import subprocess
import sys
import tempfile
import zipfile
import zlib

src = Path("app/src/app/jiugong/ime")
apk = Path("build/jiugong-ime-0.1.89-arm64-v8a-unsigned.apk")
tools = Path.home() / "workspace/tools/android-toolchain"
llvm = Path("build/android-ndk-r29/toolchains/llvm/prebuilt/linux-x86_64/bin")
count = 0

def check(condition, what):
    global count
    if not condition:
        raise AssertionError(what)
    count += 1
    print("PASS", what)

def dump(*args):
    return subprocess.check_output([tools/"aapt2", "dump", *args, apk], text=True)

with tempfile.TemporaryDirectory(dir="build/tmp") as fixture:
    data = Path(fixture) / "engine/data"
    data.mkdir(parents=True)
    for name in ("default.yaml", "jiugong.schema.in", "data/pinyin_simp.dict.yaml"):
        (data.parent / name).symlink_to((Path("engine") / name).resolve())
    for invalid, reason in [("阿猫阿狗\ta mao a gou", "少一段"), ("阿猫阿狗\ta Mao a gou\t1", "大写"),
                            ("阿猫阿狗\ta māo a gou\t1", "非 ASCII"), ("阿猫阿狗\ta mao a gou\t1.5", "非整数权重")]:
        (data / "idiom-extra.tsv").write_text("阿猫阿狗\ta mao a gou\t164\n" + invalid + "\n", encoding="utf8")
        result = subprocess.run([sys.executable, Path("build/schema.py").resolve(), "out"],
                                cwd=fixture, capture_output=True, text=True)
        check(result.returncode != 0 and "idiom-extra.tsv:2" in result.stderr, "成语构建拒绝并定位：" + reason)

badging = dump("badging")
manifest = dump("xmltree", "--file", "AndroidManifest.xml")
check("package: name='app.jiugong.ime' versionCode='90' versionName='0.1.89'" in badging, "包名和版本")
check(all(apk.name in Path(name).read_text() for name in ('build/build.sh', 'build/package.py', 'build/README.md'))
      and '（0.1.89 / 90）' in Path('build/README.md').read_text(), "构建、打包、成品核对和 README 使用同一版本及文件名")
check(re.search(r"android:allowBackup\([^)]+\)=false", manifest), "成品明确禁止应用备份")
check("application-label:'九宫格输入法'" in badging, "应用名")
check("minSdkVersion:'24'" in badging and "targetSdkVersion:'35'" in badging, "最低与目标 SDK")

def packaged_tree(tree):
    # Preserve AAPT2 nesting for both manifest attributes and plain rule XML.
    stack = []
    root = ET.Element("document")
    for line in tree.splitlines():
        match = re.match(r'^( *)E: ([\w-]+)', line)
        if match:
            depth = len(match[1])
            while stack and stack[-1][0] >= depth:
                stack.pop()
            node = ET.SubElement(stack[-1][1] if stack else root, match[2])
            stack.append((depth, node))
        attr = re.search(r'A: (?:.*android:)?(\w+)(?:\([^)]+\))?=("[^"]*"|\S+)', line)
        if attr and stack:
            stack[-1][1].set(attr[1], attr[2].strip('"'))
    return root

manifest_tree = packaged_tree(manifest)
permissions = [node.get('name') for node in manifest_tree.iter() if node.tag.startswith('uses-permission')]
check(permissions == ['android.permission.VIBRATE'] and 'android.permission.INTERNET' not in manifest,
      '成品仅震动权限，无网络权限')
check(manifest_tree.find('.//uses-feature') is None, '成品不声明马达等硬件要求')

def packaged_service(tree, xml_id):
    root = packaged_tree(tree)
    services = root.findall(".//application/service[@name='.JiugongService']")
    if len(services) != 1:
        return False
    service = services[0]
    return (service.get("permission") == "android.permission.BIND_INPUT_METHOD"
            and service.get("exported") == "true"
            and service.find("intent-filter/action[@name='android.view.InputMethod']") is not None
            and service.find(f"meta-data[@name='android.view.im'][@resource='@{xml_id}']") is not None)


resources = dump("resources")
application = packaged_tree(manifest).find("manifest/application")
backup_activity = application.find("activity[@name='.BackupActivity']")
backup_provider = application.find("provider[@name='.BackupFileProvider']")
check(application.get("name") == ".BackupApplication" and backup_activity is not None
      and backup_activity.get("exported") == "false" and backup_provider is not None
      and backup_provider.get("authorities") == "app.jiugong.ime.backup"
      and backup_provider.get("exported") == "false" and backup_provider.get("grantUriPermissions") == "true",
      "启动恢复已注册，备份页和分享提供方均不对外开放，仅授权 URI")
log_provider = application.find("provider[@name='.LogFileProvider']")
check(log_provider is not None and log_provider.get("authorities") == "app.jiugong.ime.logs"
      and log_provider.get("exported") == "false" and log_provider.get("grantUriPermissions") == "true"
      and application.get("allowBackup") == "false", "日志仅 URI 授权且系统备份禁用")
domains = {"root", "file", "database", "sharedpref", "external"}
for attr, name, paths in [
        ("fullBackupContent", "backup_rules", ["full-backup-content"]),
        ("dataExtractionRules", "data_extraction_rules",
         ["data-extraction-rules/cloud-backup", "data-extraction-rules/device-transfer"])]:
    rule_id = re.search(rf"resource (0x\w+) xml/{name}\b", resources)[1]
    check(application.get(attr) == "@" + rule_id, "成品 application 引用 " + name)
    tree = packaged_tree(dump("xmltree", "--file", f"res/xml/{name}.xml"))
    for path in paths:
        sections = tree.findall(path)
        check(len(sections) == 1 and len(sections[0]) >= len(domains)
              and {e.get("domain") for e in sections[0] if e.tag == "exclude" and e.get("path") == "."} == domains
              and any(e.get("path") == "no_backup/logs" for e in sections[0]),
              path + " 整域排除五类数据")

xml_id = re.search(r"resource (0x\w+) xml/input_method\b", resources)[1]
check(packaged_service(manifest, xml_id), "指定输入服务自身受绑定权限保护且动作和输入法资源归属正确")
decoy = manifest.replace(".JiugongService", ".OtherService")
for token in ("android.permission.BIND_INPUT_METHOD", "android.view.InputMethod", "android.view.im", "@" + xml_id):
    check(not packaged_service(manifest.replace(token, "missing") + "\n" + decoy, xml_id),
          "其他服务不能代替目标节点提供 " + token)
check("zh_CN" in dump("xmltree", "--file", "res/xml/input_method.xml"), "中文子类型")
check("native-code: 'arm64-v8a'" in badging, "aapt2 确认 ABI")
keyboard_source = Path("app/src/app/jiugong/ime/Keyboard.java").read_text()
service_source = Path("app/src/app/jiugong/ime/JiugongService.java").read_text()
check('InputSettings.CANDIDATE_HEIGHT.key.equals(key)' in service_source
      and 'InputSettings.CANDIDATE_HEIGHT.read(settings)' in service_source,
      '候选栏高度保存、恢复后通知正在显示的键盘并重读高度')
monitor_callback = service_source.split("new ClipboardMonitor(", 1)[1].split("});", 1)[0]
check("if (windowVisible && viewActive && panel != null && panel.clipboard) openPanel(true);" in monitor_callback,
      "剪贴板回调仅在可见活动视图的剪贴板面板上刷新")
bridge = Path("app/jni/bridge.c").read_text()
check("static char root[4096], user[4096];" in bridge
      and "traits.shared_data_dir = root;" in bridge and "traits.user_data_dir = user;" in bridge
      and bridge.index("memcpy(root, path, len + 1)") < bridge.index("snprintf(user,") <
          bridge.rindex("ReleaseStringUTFChars(env, folder, path)") < bridge.index("api->initialize(&traits)"),
      "JNI 长期持有两份路径，复制后释放临时字符串再初始化 Rime")
style_source = Path("app/src/app/jiugong/ime/Style.java").read_text()
theme_source = Path("app/src/app/jiugong/ime/ThemeColors.java").read_text()
guide_source = Path("app/src/app/jiugong/ime/GuideActivity.java").read_text()
sizes = dict(re.findall(r'private static final int (\w+_SP) = (\d+);', guide_source))
check(sizes == {'TITLE_SP': '20', 'HEADING_SP': '17', 'BODY_SP': '16', 'SECONDARY_SP': '14'},
      '设置页标题、小节与菜单、正文、次要文字只有四档命名字号')
def named_sizes_only(source):
    calls = re.findall(r'(?<![.\w])(?:text|left)\s*\((?!String )[^;]+;', source)
    setters = re.findall(r'\.setTextSize\s*\(([^;]+?)\)\s*;', source)
    return (all(re.search(r',\s*(?:TITLE|HEADING|BODY|SECONDARY)_SP\s*,', call)
                or call == 'text(label, size, color);' for call in calls)
            and len(re.findall(r'\bs\.text\s*\(', source)) == 1 and 's.text(label, size, color)' in source
            and all(argument.strip() in sizes for argument in setters))

check(named_sizes_only(guide_source)
      and 'input.setTextSize(BODY_SP)' in guide_source and 'field.setTextSize(BODY_SP)' in guide_source,
      '所有设置页和输入控件只通过命名常量指定字号，无数字散写')
check(all(not named_sizes_only(guide_source + call) for call in (
          'label.setTextSize (17);', 'label.setTextSize(2, 16);', 'left (label, 14, color);',
          'text(label, 16, color);', 's.text(label, 20, color);')),
      '字号检查能拦截直接调用、双参数、带空格调用和绕过封装的数字字号')
check('left(current.title, TITLE_SP,' in guide_source and 'left(label, HEADING_SP,' in guide_source
      and 'name, HEADING_SP,' in guide_source and 'control.setTextSize(HEADING_SP)' in guide_source
      and 'left(text, BODY_SP,' in guide_source and 'left(message, SECONDARY_SP,' in guide_source,
      '页面标题、菜单与开关、列表和次要提示实际使用对应档位')
check('view.setIncludeFontPadding(true)' in guide_source and 'fontScale > 1.3f' in guide_source
      and 'screenWidthDp < 320' in guide_source and 'labels.setOrientation(LinearLayout.VERTICAL)' in guide_source
      and all('labels.addView(' + name + ', MATCH_PARENT, WRAP_CONTENT)' in guide_source for name in ('title', 'value'))
      and 'setHeight(' not in guide_source and 'setLines(' not in guide_source
      and 'setCustomTitle(' in guide_source and 'button.setTextSize(BODY_SP)' in guide_source,
      '窄屏和系统大字体时菜单名称与状态上下排，文字留字体边距，弹窗标题和操作也按档位排版')
check('搜索已学词' in guide_source and 'addTextChangedListener(new TextWatcher()' in guide_source
      and 'afterTextChanged(Editable' in guide_source and 'showPage(0)' in guide_source
      and 'new LearnedPage(entries, search.getText().toString(),' in guide_source
      and 'EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING' in guide_source
      and 'input.setSaveEnabled(false)' in guide_source and 'IMPORTANT_FOR_AUTOFILL_NO' in guide_source,
      '搜索框逐字刷新并回首页，不保存控件状态、不自动填充、禁止个性化学习')
learning_panel = guide_source.split('private final class LearningPanel {', 1)[1].split('\n    }', 1)[0]
check('learningPanel = null;' in guide_source and 'case LEARNING: learningPanel = new LearningPanel()' in guide_source
      and 'learningPanel.refresh()' in guide_source and 'entries = data.entries();' in guide_source
      and re.search(r'entries = data.entries\(\);\s*showPage\(index\);', learning_panel)
      and 'note(rows, result.emptyMessage)' in learning_panel
      and not any(term in learning_panel for term in ('render();', 'open(Screen.', 'search.setText('))
      and all(re.search(r'data\.' + operation + r';\s*refresh\(\);', learning_panel)
              for operation in (r'delete\(entry.key\)', r'clear\(\)')),
      '操作后只刷新列表，隐藏与恢复监听共用刷新，重新进页重建空搜索框')
lexicon_panel = guide_source.split('private final class LexiconPanel {', 1)[1].split('\n    }', 1)[0]
search_field = guide_source.split('private EditText searchInput(String hint) {', 1)[1].split('\n    }', 1)[0]
check('EditText search = input(hint);' in search_field and 'EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING' in search_field
      and 'search.setPrivateImeOptions(InputPolicy.LEARNED_SEARCH)' in search_field
      and 'search.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO)' in search_field
      and 'InputPolicy.LEARNED_SEARCH.equals(info.privateImeOptions)' in service_source
      and all(panel.index('search = searchInput(') < panel.index('add(search,') for panel in (learning_panel, lexicon_panel))
      and learning_panel.count('search.getText()') == 1,
      '已学词与分类词库搜索框在挂载前设置隐私标记，关闭系统内容捕获')
resume = guide_source.split('public void onResume() {', 1)[1].split('\n    }', 1)[0]
check('LEXICON("分类词库")' in guide_source and 'case LEXICON: lexiconPanel = new LexiconPanel()' in guide_source
      and re.search(r'if \(lexiconPanel != null\) lexiconPanel\.refreshCounts\(\);\s*else if \(current != Screen.SYMBOLS \|\| symbolEditor == null\) render\(\);', resume)
      and resume.count('render();') == 1 and 'lexiconPanel.jobs.close()' in guide_source
      and all('releaseLexicon();' in guide_source.split('void ' + method + '() {', 1)[1].split('\n    }', 1)[0]
              for method in ('render', 'onDestroy'))
      and 'PAGE_SIZE = 100;' in lexicon_panel and 'jobs.search(' in lexicon_panel
      and 'Lexicon.restoreDefaults(' in lexicon_panel and '.onManage(' not in guide_source,
      '分类词库后台搜索、固定分页、离屏释放，恢复默认不替换输入法管理回调')
frequency = Path("app/src/app/jiugong/ime/WordFrequency.java").read_text()
settings_source = Path("app/src/app/jiugong/ime/InputSettings.java").read_text()
log_provider_source = Path("app/src/app/jiugong/ime/LogFileProvider.java").read_text()
check(all(part in log_provider_source for part in ('getCacheDir(), "log-share"', 'parts.size() != 2',
      'parts.get(0).matches("share-', 'parts.get(1).matches("jiugong-log-', '!"r".equals(mode)', 'MODE_READ_ONLY'))
      and 'new File(getNoBackupFilesDir(), "logs")' in Path("app/src/app/jiugong/ime/BackupApplication.java").read_text(),
      "诊断目录与分享缓存分离，只读两段路径白名单")
check(all(part in guide_source for part in ('menu(Screen.LOGS', 'LogStore.Export.DETAILED', '旧版记录可能含有输入文字',
      'Intent.createChooser(send, "分享日志")', 'FLAG_GRANT_READ_URI_PERMISSION', 'setClipData(',
      '清空本机全部日志', 'setPositiveButton("清空"', 'app.logs.clear()', 'LogFileProvider.clean(app)',
      'postDelayed(discard,', '在菜单点「标记问题」')), "日志菜单、含文字分享确认、只读选择器、临时清理与清空确认")
check(all("WordFrequency.get(getNoBackupFilesDir()" in src and "InputSettings.LEARNING.read(settings)" in src
          for src in (guide_source, service_source)) and 'new Flag(WordFrequency.ENABLED, true)' in settings_source
      and "int type = info == null ? 0 : info.inputType;" in service_source
      and "EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING" in service_source,
      "同一私有免备份目录、默认开启、会话重新判断禁止学习")
check("newSingleThreadExecutor" in frequency and "AtomicFile" in frequency
      and all(x in frequency for x in ('data.writeUTF(entry.key)', 'data.writeInt(entry.day)', 'data.writeInt(entry.count)', '86_400_000L'))
      and all(x not in frequency for x in ['Log.', 'System.out', 'writeLong(', 'packageName', 'EditorInfo']),
      "学习文件串行异步原子写，仅按天聚合不记录宿主或精确时间")
check(all(x in guide_source for x in ['已开启', '已关闭', '学到了什么', '自动学习总开关', 'confirm("清空全部已学词"',
         'data.entries()', 'data.delete(entry.key)', 'data.clear()', 'entry.title(data.day())'])
      and all("学习默认开启，可关闭，只存本机，不保存逐次输入流水" in src for src in (guide_source, Path("build/README.md").read_text())),
      "学习子页开关、列表、逐条删除与确认清空，隐私说明同步")
check(all(term in guide_source for term in ('DATA("数据说明")', 'menu(Screen.DATA,', 'case DATA: dataInfo()', 'private void dataInfo()', '学习数据', '普通日志', '详细诊断',
         '选完最后一段，整句自动上屏', '学习草稿', '清空日志', '导出日志', '剪贴板历史需要在导出前单独勾选', '最近使用符号不会放进备份', '全部本地保存'))
      and all(term in keyboard_source for term in ('if (listener.canForget(word))', '忘记学习', 'listener.key("忘记/" + word)'))
      and all(term in frequency for term in ('boolean hasLearning(String word)', 'List<Entry> forgetWord(String word)')),
      '数据说明入口、忘记学习菜单及按候选文字清除学习记录已接入源码')
home = guide_source.split('private void home() {')[1].split('\n    }', 1)[0]
check('Settings.Secure.DEFAULT_INPUT_METHOD' in guide_source and 'getEnabledInputMethodList()' in guide_source
      and 'onWindowFocusChanged' in guide_source and 'status = readStatus();' in guide_source
      and 'menu(Screen.SETUP, status.label)' in home and 'enableButton();' in guide_source and 'switchButton();' in guide_source,
      "首页整行打开启用页，恢复及选择器返回刷新三档状态")
check(re.findall(r'menu\(Screen\.(\w+),', home) == ['SETUP', 'INPUT', 'LOGS', 'DATA', 'LEARNING', 'PHRASES', 'WORDS', 'LEXICON', 'SYMBOLS', 'BACKUP', 'ABOUT']
      and 'reminder.status()' in home
      and all(line.strip().startswith('menu(Screen.') for line in home.strip().splitlines())
      and not re.search(r'\d|VERSION|\.size\(|reset|toggle\(|\.limit\(', home),
      "首页九行一级入口，含分类词库、侧边栏符号与备份提醒，无硬编码数字、开关、操作按钮、版本与恢复")
check('case WORDS:' in guide_source and all(item in guide_source.split('case WORDS:')[1].split('break;')[0]
      for item in ('menu(Screen.HIDDEN,', 'menu(Screen.PINS,', 'renderWords();'))
      and 'this == HIDDEN || this == PINS' in guide_source and 'return WORDS;' in guide_source
      and 'if (this == TIPS) return ABOUT;' in guide_source and guide_source.count('open(current.parent())') == 2,
      '我的词语收纳隐藏和置顶，使用说明归帮助与关于，导航栏与系统返回均逐级退回')
check('new ScrollView(this)' in guide_source and 'setOnApplyWindowInsetsListener' in guide_source
      and 'setEllipsize' not in guide_source and 'setMaxLines' not in guide_source.replace('field.setMaxLines(6)', '')
      and not re.search(r'addView\(\w+, MATCH_PARENT, s.dp', guide_source)
      and 'row.setMinimumHeight' in guide_source, "引导页留系统内边距、可滚动，行高随文字增长")
check(all(term in guide_source for term in ('打字更快','输入字母和数字','找标点和符号','改候选','移动光标',
        '默认选数字','按键附近也能横滑','高亮消失后松手','转换整串','锁定一个字母','只删一个字符','输入右括号',
        'Shift 状态不变','工具菜单','直输框按空格','移动光标、改变选区','只对当前编码生效')),
      "使用说明保留长按、滑选、退格条件及编码范围")
help_copy, settings_pages = guide_source.split('private static final String VERSION', 1)
about = settings_pages.split('private void about() {')[1].split('\n    }', 1)[0]
check('TIPS("使用说明")' in settings_pages and 'ABOUT("帮助与关于")' in settings_pages
      and settings_pages.count('menu(Screen.TIPS,') == 1 and 'menu(Screen.TIPS,' in about
      and 'group("关于")' in about and 'VERSION' in about
      and 'SETTINGS_HELP.split(' in settings_pages and 'OVERVIEW.split(' in settings_pages
      and 'group(lines[0])' in settings_pages and 'add(left(CLIPBOARD_INFO,' not in settings_pages
      and all(term in help_copy and term not in settings_pages for term in (
          '在系统设置中打开', '关闭「学习词靠前」会暂停靠前和补入', '标点带出的末段不算', '选字后的剩余字母',
          '简拼请展开候选查看', '只保存你主动添加的词', 'liu a tan', '纯汉字词每字一个音节',
          '拼音留空时', '不保存逐次输入流水', '长按条目可编辑或删除')),
      '使用说明只有一个入口，设置教程、学习规则、注音示例和隐私长文只在分组说明页展示')
settings_help = help_copy.split('String SETTINGS_HELP =', 1)[1].split(';', 1)[0]
settings_text = ''.join(re.findall(r'"([^"]*)"', settings_help)).replace('\\n', '\n')
topics = dict(block.split('\n', 1) for block in settings_text.split('\n\n'))
for topic, details in {
    '启用与切换': ('系统设置中打开「九宫格输入法」', '再返回这里切换'),
    '词频学习': ('默认开启', '只存本机', '聚合权重', '活跃日', '相邻两词', '不保存逐次输入流水', '4 秒', '10 分钟', '14 天',
             '整句学习最多 64 字、96 键', '全拼点选非首选词', '一串全拼分段选完', '自动造词最多 6 字', '至少点选一次', '末段可用空格',
             '标点带出的末段不算', '2–32 个小写英文字母', 'nihao', '选字后的剩余字母', '点选英文词不计次',
             '直输框和禁止学习的输入框不记录、不显示学习词', '关闭后暂停记录和排序', '保留已学词', '删除后可重新学习'),
    '学习词靠前': ('默认满 1 次', '1–10', '中文按九键数字串匹配', '分词不同也能命中', '英文按完整键位匹配', '置顶优先', '按次数从高到低排列',
                  '次数相同先看有效权重，再看最近使用', '达标词全部排在未学候选前', '暂停靠前和补入，继续计数'),
    '我的词语': ('完整拼音时优先显示', '简拼请展开候选查看', '只保存你主动添加的词', '音节之间用空格隔开',
             'liu a tan', '纯汉字词每字一个音节', '拼音留空时', '点保存可自动填入', '核对或修改读音后再点保存'),
    '本机隐私': ('离线运行', '仅震动权限', '学习默认开启，可关闭，只存本机，不保存逐次输入流水'),
}.items():
    check(all(detail in topics.get(topic, '') for detail in details), '迁移内容按主题保留：' + topic)
check('离线运行，仅震动权限。' in guide_source.split('private void about()', 1)[1].split('\n    }', 1)[0],
      '关于页同步说明仅震动权限')
check(all(term in guide_source for term in ('剪贴板历史可能包含敏感内容', '键盘可见',
      'confirm("清除剪贴板历史"', 'confirm("清除最近符号"', 'setNegativeButton("取消", null).setPositiveButton("清除"',
      'clear.run();', 'Toast.makeText')) and all('LocalTexts.History.shared(' in src and 'RecentSymbols.clear(' in src
      for src in [guide_source, service_source]), "关于页隐私、取消无动作、二次确认后复用键盘清除逻辑并反馈")
check('n == 1 ? "分词" : Integer.toString(n)' in keyboard_source
      and 'String[] keys = {"分词", "ABC", "DEF", "GHI", "JKL", "MNO", "PQRS", "TUV", "WXYZ"}' in keyboard_source
      and 'fitted("符号", KeyboardGrid.LABEL_SP, s.ink()), 0, 3, s.alt(), "符号"' in keyboard_source and 'composition.separate()' in service_source,
      "九键 1 短按分词，底行符号入口不动")
check('if (n != 1) bindStrip(key, SelectionStrip.nine(' in keyboard_source and 'listener.key("长按/1")' in keyboard_source
      and '点 1 分词，长按 1 输入 1' in guide_source and '长按九键 2–9' in guide_source
      and all(old not in guide_source for old in ('长按空格', '@#', '长按九键 1–9'))
      and 'Punctuation.alternate(value)' in keyboard_source and 'listener.key(alternate)' in keyboard_source,
      "长按 1 出数字，2 至 9 绑定选择带，速览同步，中文括号长按保留")
check(all(part in keyboard_source for part in ('key.setOnLongClickListener', 'view.getOverlay().add(overlay)',
      'view.getOverlay().remove(overlay)', 'view.offsetDescendantRectToMyCoords(v, bounds)',
      'selection.move(fingerX, fingerY)', 'choice = selection.finish(fingerX, fingerY)',
      'if (choice != null) listener.key(choice)', 'active ? s.onAccent() : s.ink()',
      'active ? s.accent() : s.keySurface()', 'rule.setAlpha(64)', 'strip.edge(i + 1) - strip.edge(i)'))
      and 'PopupWindow' not in keyboard_source.split('private void highlight()', 1)[1].split('private void t9(', 1)[0]
      and 'WindowManager' not in keyboard_source,
      "选择带使用根视图覆盖层、原生长按、日夜颜色及同一像素边界")
strip_binding = keyboard_source.split("private void highlight()", 1)[1].split("private void t9(", 1)[0]
check('boolean active = i == selection.selected();' in strip_binding
      and 'labels.substring(i, i + 1)' in strip_binding
      and 'new SelectionStrip(labels, view.getWidth(), bounds.centerX(),' in strip_binding
      and 'getScaledTouchSlop(), bounds.bottom, s.dp(72), s.dp(5)' in strip_binding
      and strip_binding.index('highlight();') < strip_binding.index('view.getOverlay().add(overlay)')
      and 'if (selection.selected() != old) highlight();' in keyboard_source,
      "正式视图按选择带索引着色，初次展示与移动均刷新高亮")
check('label(list, visibleWords[i], candidateSp, i == 0 ? s.ink() : s.muted(),' in keyboard_source
      and '"词/" + visibleWords[i], Gravity.TOP)' in keyboard_source
      and 'v.setOnClickListener(button -> listener.key(action))' in keyboard_source.split(
          'private TextView label(', 1)[1].split('return v;', 1)[0]
      and 'new Keyboard(this, new Keyboard.Listener()' in service_source,
      "折叠候选点击把实际显示的候选原文交给服务分派")
check('if (!touching || !singleTouch || !v.isShown()) return true;' in keyboard_source
      and 'ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN' in keyboard_source
      and all('closeStrip();' in keyboard_source.split(point,1)[1].split('}',1)[0]
              for point in ('if (!focused)', 'void stopTouch()', 'singleTouch = false;', 'choice = selection.finish(')),
      "失焦、隐藏、取消、多指、松手均清理选择带")
touch = keyboard_source.split('boolean dispatchTouchEvent(MotionEvent event)', 1)[1].split('return handled;', 1)[0]
cancel_strip = touch.split('if (action == MotionEvent.ACTION_CANCEL || action == MotionEvent.ACTION_POINTER_DOWN)', 1)[1].split('} else', 1)[0]
check('String choice = null;' in touch and 'closeStrip();' in cancel_strip and 'choice =' not in cancel_strip
      and 'listener.key(' not in cancel_strip and 'selection.finish(' not in cancel_strip
      and 'else if (selection != null && action == MotionEvent.ACTION_UP)' in touch
      and touch.count('selection.finish(') == 1 and touch.count('listener.key(choice)') == 1,
      "系统取消无条件关闭选择带，只有松手取最终坐标并至多分派一次")
check('if (c.empty() || c.isLiteral()) showPunctuation();' in keyboard_source
      and 'if (!barLiteral) candidateArrow(lower)' in keyboard_source
      and 'candidateBox.update(!c.empty() && !barLiteral' in keyboard_source
      and 'if (!barLiteral) bindPin(v, visibleWords[i], pins, more)' in keyboard_source
      and 'if (!pin && !hide && !forget && word.equals(composition.input())) commitCurrent();' in service_source
      and 'words = new String[]{composition.input()}' in service_source,
      "大写数字原文独占候选，左列回标点，禁止展开与置顶")
check(keyboard_source.count('bindSpace(space)') == 3 and '长按空格/0' not in keyboard_source + service_source
      and 'swipe.finish(x, y)' in keyboard_source and 'v.performClick()' in keyboard_source
      and 'KeyEvent.KEYCODE_DPAD_LEFT' in service_source and 'KeyEvent.KEYCODE_DPAD_RIGHT' in service_source,
      "三页空格取消长按 0，轻点和滑移光标保留")
check('mode == Mode.PINYIN && (suggestions.length > 0 || !quickSymbols.isEmpty())' in keyboard_source
      and 'label(list, suffix,' in keyboard_source and '"联想/" + suffix' in keyboard_source,
      "空组合联想使用候选栏横滚列表和独立点击动作")
check('ThemeColors.isNight(configuration.uiMode)' in style_source
      and 'ThemeColors.forNight(night)' in style_source and 'static boolean isNight' in theme_source
      and 'view.setBackgroundColor(s.surface())' in keyboard_source
      and 'toolbar.setBackgroundColor(s.panel())' in keyboard_source
      and 'lower.setBackgroundColor(s.panel())' in keyboard_source
      and 'paint.setColor(style.panel())' in (src / 'ReadingStrip.java').read_text()
      and 's.guideSecondary()' in guide_source,
      "键盘、候选区和引导页跟随系统深色配色")
themes = resources.lower()
light, night = themes.split("style/apptheme", 1)[1].split("(night)", 1)
check(light.count("#ffeef1f5") == 3 and "#ff2e6bc5" in light
      and night.count("#ff1a1c1f") == 3 and "#ff8ab4f8" in night
      and 'back.setColorFilter(s.ink())' in keyboard_source and 'arrow.setColorFilter(s.accent())' in keyboard_source,
      "引导页日夜背景、系统栏及强调色，退格与展开图标随配色变化")
mark = dump("xmltree", "--file", "res/drawable/mark.xml").lower()
check(re.findall(r'fillcolor[^=]*=(#\w+)', mark) == ["#ff2e6bc5", "#ffffffff", "#ffaecbfa"]
      and 'icon.setImageResource(R.drawable.mark)' in guide_source, "桌面和引导页图标使用方案 A 的三色")
check('if (Composition.isStripDigit(value))' in keyboard_source
      and 'button.setContentDescription("数字 " + value + "，点按锁定")' in keyboard_source,
      "左列数字读出数字和锁定动作")
check('Punctuation.items()' in settings_source and 'c.stripOptions()' in keyboard_source
      and 'c.fullyLocked()' in keyboard_source and 'customize || chosen ? s.accent() : s.ink()' in keyboard_source
      and 'button.setBackground(s.key(s.alt(), 0))' in keyboard_source
      and '"音/" + value' in keyboard_source and '"解锁/" + index' in keyboard_source
      and 'composition.unlockFrom(' in service_source and 'composition.lock(' in service_source
      and len(re.findall(r'"[，。？！、：；…—「」『』《》“”‘’·～（）%¥]"', Path('app/src/app/jiugong/ime/Punctuation.java').read_text())) >= 25,
      "左列默认 25 项标点，音节锁定与解锁保留")
custom_board = keyboard_source.split('private void customLayout(', 1)[1].split('private void customKey(', 1)[0]
check('ListView' not in keyboard_source and 'BaseAdapter' not in keyboard_source
      and 'AbsListView' not in keyboard_source and 'recycled' not in keyboard_source
      and keyboard_source.replace(custom_board, '').count('new SideColumn(') == 3
      and keyboard_source.count('class SideColumn') == 1,
      "九键、展开和数字页共用左列构建逻辑且源码无 ListView/BaseAdapter 复用")
check(custom_board.count('new SideColumn(false)') == 1 and 'column.showNumbers(phone)' in custom_board
      and 'side = column' in custom_board, '布局编辑 自定义页复用同一动态左列')
check('new ScrollView(s.context)' in keyboard_source and 'itemsView.setOrientation(LinearLayout.VERTICAL)' in keyboard_source
      and 'scroll.addView(itemsView, MATCH_PARENT, WRAP_CONTENT)' in keyboard_source
      and 'itemsView.removeAllViews()' in keyboard_source and 'scroll.scrollTo(0, 0)' in keyboard_source,
      "左列使用 ScrollView 和纵向 LinearLayout 并在变化后回到顶部")
pinyin = keyboard_source.split('private void pinyinLayout()', 1)[1].split('private void bottomPinyin', 1)[0]
bottom = keyboard_source.split('private void bottomPinyin', 1)[1].split('private void numbersLayout', 1)[0]
numbers = keyboard_source.split('private void numbersLayout', 1)[1].split('private final class EnglishBoard', 1)[0]
english = keyboard_source.split('private final class EnglishBoard', 1)[1].split('private void symbolKey(', 1)[0]
english_bottom = english.split('private void bottomLetters(', 1)[1]
letter_face = keyboard_source.split('private void keyFace(', 1)[1].split('\n    }', 1)[0]
hint_view = keyboard_source.split('private void hint(', 1)[1].split('\n    }', 1)[0]
check('String hold = EnglishGrid.hold(row, i)' in english
      and english.count('keyFace(key, text, wide ? 16 : 20, hold)') == 1
      and letter_face.count('hint(key, hint)') == 1 and hint_view.count('key.addView(digit, lp)') == 1
      and 'bindStrip(key, SelectionStrip.english(text, hold), text)' in english,
      "英文三行每键只绘制一次角标，选择带复用同一映射")
check('board.key(eraseKey(), 4, 0, s.alt(), "退格")' in pinyin
      and 'retype = fitted("重输", KeyboardGrid.LABEL_SP, s.ink())' in pinyin
      and 'board.key(retype, 4, 1, s.alt(), "重输")' in pinyin
      and 'fitted("0", 21, s.ink()), 4, 2, s.alt(), "0"' in pinyin
      and 'pinyinEnter = s.text(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent())' in pinyin
      and 'refitEnter = fitLabel(pinyinEnter, 1f)' in pinyin
      and 'board.key(pinyinEnter, 4, 3, s.accent(), "回车")' in pinyin
      and 'pinyinEnter.setText(enterLabel)' in keyboard_source
      and 'board.key(key, 1 + (n - 1) % 3, (n - 1) / 3' in keyboard_source,
      "九键主区三行三列，右列退格、重输、0 同用功能底色，回车保留强调色")
key_binding = keyboard_source.split('private void bindKey(', 1)[1].split('\n    }', 1)[0]
check(key_binding.count('v.setOnClickListener(button -> listener.key(action))') == 1
      and all(token not in key_binding for token in ('postDelayed', 'OnLongClick', 'OnTouch', 'repeat.'))
      and not re.search(r'pinyinEnter\.setOn|(?:repeat|longPress)\([^\n]*"回车"', keyboard_source),
      "软键盘回车使用一次点击，不绑定长按或重复计时器")
check('board.key(retype, 4, 1, s.alt(), "重输")' in pinyin
      and 'bindKey(v, bg, action)' in keyboard_source and 'bindKey(target, color, action)' in keyboard_source
      and 'v.setOnClickListener(button -> listener.key(action))' in key_binding
      and not any(token in keyboard_source for token in ('retype.set', 'editedRetype', 'updateRetype(')),
      "默认和自定义重输键使用普通功能键点击，空闲和布局预览均不置灰")
side_bind = keyboard_source.split('private void rebuild(', 1)[1].split('void update(', 1)[0]
check('TextView button = s.text(value' in side_bind and 'button.setIncludeFontPadding(true)' in side_bind
      and 'scroll.setBackground(s.round(s.alt(), 10))' in keyboard_source
      and 'scroll.getLayoutParams().height, items.size(), s.dp(CandidateBox.EXPANDED_ROW_DP)' in side_bind
      and 'expanded ? rows.cellHeight(index) : pinyinGrid.cellHeight(index)' in side_bind
      and 'rule.setAlpha(64)' in side_bind and side_bind.count('itemsView.addView(') == 1
      and 'View divider' not in side_bind,
      "展开音节按实际滚动区高度和数量分格，沿用灰底和格内淡线且不额外占高")
check('board.place(side.scroll, 0, 0)' in pinyin and 'new SideColumn(false)' in pinyin
      and 'pinyinGrid.cellHeight(index)' in side_bind and 'if (index > 0)' in side_bind
      and 'button.setForeground(new InsetDrawable(rule,' in side_bind and 'cellHeight - line' in side_bind
      and 'itemsView.addView(button, MATCH_PARENT, cellHeight)' in side_bind,
      "九键标点线绘在滚动条目内，不另占高度，首屏四等分")
check('if (mode == Mode.PINYIN) pinyinLayout()' in keyboard_source
      and 'pad.addView(board, MATCH_PARENT, height * PinyinGrid.ROWS)' in pinyin
      and 'pinyinGrid.sideHeight() : pinyinGrid.keyHeight()' in keyboard_source
      and 'lp.topMargin = pinyinGrid.top(row)' in keyboard_source
      and 'pinyinGrid.setWidth(MeasureSpec.getSize(widthSpec))' in keyboard_source
      and 'new GridBoard(false)' in pinyin
      and 'numbers ? pinyinGrid.numberLeft(col) : pinyinGrid.left(col, bottom)' in keyboard_source
      and 'numbers ? pinyinGrid.numberRight(col) : pinyinGrid.right(col, bottom)' in keyboard_source
      and 'lp.leftMargin = Math.round(left)' in keyboard_source
      and 'lp.width = Math.round(right) - lp.leftMargin' in keyboard_source,
      "九键控件使用实测宽度和几何测试共用的列边界、行高与标点高度")
check('int nextHeight = s.dp(InputSettings.rowDp(portraitDp, landscape))' in keyboard_source
      and 'height = nextHeight;' in keyboard_source and 'new PinyinGrid(height,' in keyboard_source
      and 'pad.setPadding(inset, inset, inset, s.dp(KeyboardGrid.BOTTOM_DP))' in keyboard_source
      and 'mode == Mode.NUMBERS) numbersLayout(phone)' in keyboard_source and 'new GridBoard(true)' in numbers
      and 'pad.addView(board, MATCH_PARENT, height * PinyinGrid.ROWS)' in numbers
      and 'int row = 0; row < PinyinGrid.ROWS' in numbers and 'int col = 1; col < PinyinGrid.COLUMNS' in numbers
      and 'String action = KeyboardGrid.numberAction(row, col)' in numbers,
      "数字页实测宽度与主机几何共用边界，依照键位表填充四排十六格")
check('new SideColumn(false)' in numbers and 'marks.showNumbers(phone)' in numbers
      and 'board.place(marks.scroll, 0, 0)' in numbers and 'marks.update(' not in numbers
      and 'setItems(true, Arrays.asList(sideSymbols), 0, false)' in keyboard_source
      and 'setItems(true, Arrays.asList(KeyboardGrid.numberSide(phone, sideSymbols)), 0, false)' in keyboard_source
      and 'punctuation ? KeyboardGrid.markAction(value)' in side_bind
      and 'button.setOnClickListener(v -> listener.key(action))' in side_bind
      and 'fitted("符号", KeyboardGrid.LABEL_SP, s.ink()), 0, 3, s.alt(), "符号"' in numbers,
      "数字页数学与电话左列使用已测显示和输入映射，下接原符号键，中文标点独立")
check('int count = items.size() + (punctuation ? 1 : 0);' in side_bind
      and 'boolean customize = index == items.size();' in side_bind
      and 'customize ? "自定义" : items.get(index)' in side_bind
      and side_bind.count('itemsView.addView(button, MATCH_PARENT, cellHeight)') == 1
      and 'column == null ? null : column.read(settings)' in service_source,
      "自定义格仅跟在符号末尾，同循环同高度，音节列不增加格子")
check('showSymbolEditor' not in keyboard_source and 'SymbolPanel' not in keyboard_source
      and 'activeTool = "自定义"' not in service_source and 'showSymbolEditor' not in service_source
      and 'EXTRA_SYMBOL_TAB' in service_source and 'startActivity(settingsIntent(column))' in service_source
      and 'new Intent(this, GuideActivity.class)' in service_source and 'FLAG_ACTIVITY_CLEAR_TOP' in service_source
      and 'FLAG_ACTIVITY_SINGLE_TOP' in service_source,
      "旧键盘符号编辑面板已撤，侧边栏自定义格跳转设置页并传页签")
check('SYMBOLS("侧边栏符号")' in guide_source and 'menu(Screen.SYMBOLS, "")' in home
      and 'class KeyboardPreview' in guide_source and 'class SymbolDrag' in guide_source
      and 'postDelayed(undoExpiry, 5000)' in guide_source and 'deleteAt(index)' in guide_source
      and 'showSymbolAddPanel()' in guide_source and 'SymbolColumn.LIMIT' in guide_source,
      "侧边栏符号设置页含双页签预览、拖动排序、五秒撤销、分类添加和 40 项上限")
symbol_page = guide_source.split('private void renderSymbols()', 1)[1].split('private void inputSettings()', 1)[0]
check('return tab == SYMBOL_TAB_NUMBER ? SYMBOL_TAB_NUMBER : SYMBOL_TAB_CHINESE;' in guide_source
      and guide_source.count('validSymbolTab(') >= 3 and 'onNewIntent(Intent intent)' in guide_source
      and 'open(Screen.SYMBOLS)' in guide_source and 'setIntent(intent)' in guide_source,
      '首次和复用入口校验页签，未知参数回退九键')
check(symbol_page.index('row.addView(remove,') < symbol_page.index('row.addView(label,') < symbol_page.index('row.addView(handle,')
      and 'symbolEditing ? View.VISIBLE : View.GONE' in symbol_page
      and 'remove.setMinWidth(s.dp(52))' in symbol_page and 'handle.setMinWidth(s.dp(56))' in symbol_page
      and 'row.setMinimumHeight(s.dp(56))' in symbol_page and 'performAccessibilityAction' in symbol_page
      and '"上移"' in symbol_page and '"下移"' in symbol_page,
      '编辑态左删右拖、足够的触摸范围和无障碍排序动作')
check('requestDisallowInterceptTouchEvent(true)' in symbol_page and 'MotionEvent.ACTION_CANCEL' in symbol_page
      and 'postOnAnimation(' in symbol_page and 'removeCallbacks(' in symbol_page
      and 'symbolRows.removeView(' not in symbol_page and 'setTranslationY(' in symbol_page
      and 'child.getTop()' in symbol_page and 'child.getBottom()' in symbol_page
      and 'if (!symbolEditing) return false' not in symbol_page
      and 'symbolEditor.move(drag.original, drag.target)' in symbol_page
      and 'cancelSymbolDrag();' in guide_source.split('void onPause()', 1)[1].split('super.onPause()', 1)[0],
      '拖动保持触摸目标，边缘连续滚动，松手保存，取消和切后台中断')
check('root.addView(symbolUndoBar' in guide_source and 'symbolEditor.undoDeletes()' in symbol_page
      and 'GridView.AUTO_FIT' in symbol_page and 'setColumnWidth(s.dp(52))' in symbol_page
      and 'count >= SymbolColumn.LIMIT' in symbol_page and '请先删' in symbol_page
      and 'last.requestRectangleOnScreen(' in symbol_page,
      '撤销条在滚动区外，添加格宽度自适应，满额实时提示并回到末项')
check('board.key(eraseKey(), col, row, s.alt(), action)' in numbers
      and 'spaceFace(space)' in numbers and 'bindSpace(space)' in numbers
      and 'board.key(space, col, row, s.keySurface(), action)' in numbers
      and 'board.key(fitted(action, 21, s.ink()), col, row, gridInputColor(col), action)' in numbers,
      "数字页退格用功能色，空格保持主键底色和原手势")
grid_source = Path("app/src/app/jiugong/ime/KeyboardGrid.java").read_text()
check('return column == PinyinGrid.COLUMNS - 1 ? s.alt() : s.keySurface();' in keyboard_source
      and '{"1", "2", "3", "退格"}' in grid_source and '{"返回", "0", ".", "回车"}' in grid_source,
      "数字页 1–9、底行 0 与小数点用主键色，右列冒号随功能列")
check('{"7", "8", "9", ":"}' in grid_source and '{"4", "5", "6", "空格"}' in grid_source
      and 'action == null' not in numbers and '占位' not in numbers and 'continue;' not in numbers
      and 'board.key(fitted(action, 21, s.ink()), col, row, gridInputColor(col), action)' in numbers
      and 'lp.topMargin = pinyinGrid.top(row);' in keyboard_source,
      "数字右区第三行第四列独立冒号和第二行第四列空格均绑定原行列")
check('boolean enter = "回车".equals(action)' in numbers and 'String label = enter ? enterLabel : "返回"' in numbers
      and 'board.key(fitted(label, KeyboardGrid.LABEL_SP, enter ? s.onAccent() : s.ink()),' in numbers
      and 'col, row, enter ? s.accent() : s.alt(), action)' in numbers
      and 'switchMode(numberReturnMode)' in service_source,
      "功能色返回键文字固定且按来路返回，主色场景回车仅占一格")
check('InputPolicy.numeric(type) ? Mode.NUMBERS' in service_source
      and 'TYPE_CLASS_PHONE' in Path('app/src/app/jiugong/ime/InputPolicy.java').read_text()
      and 'phone = InputPolicy.phone(type)' in service_source
      and 'symbolCategory, recentSymbols, phone)' in service_source
      and numbers.count('phone') == 2,
      "电话类型传入共用数字页，只影响滚动左列")
check('private void bottomPinyin' in keyboard_source and 'private void bottomLetters' in keyboard_source
      and 'private void numbersLayout(boolean phone)' in keyboard_source and 'private void symbolsLayout' in keyboard_source
      and 'bottomPinyin(board)' in pinyin
      and 'fitted("符号", KeyboardGrid.LABEL_SP, s.ink()), 0, 3, s.alt(), "符号"' in bottom
      and 'fitted("123", KeyboardGrid.LABEL_SP, s.ink()), 1, 3, s.alt(), "数字"' in bottom
      and 'board.key(space, 2, 3, s.keySurface(), "空格")' in bottom
      and 'board.key(language, 3, 3, s.alt(), "英文")' in bottom
      and 'fitted(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent()), 3, 6, s.accent(), "回车"' in english_bottom,
      "拼音、英文、数字、符号使用各自定版底行")
check('languageLabel(language, "中", 16, s.ink(), Gravity.TOP | Gravity.START' in bottom
      and 'languageLabel(language, "英", 13, s.ink(), Gravity.BOTTOM | Gravity.END' in bottom
      and 'label.setGravity(gravity)' in bottom and 'TextView label = fitted(' in bottom,
      "九键中英键与字母同字色，左上大中、右下小英，文字按可用空间缩放")
check('FrameLayout space = new FrameLayout(s.context)' in bottom and 'spaceFace(space)' in bottom
      and 'bindSpace(space)' in bottom and 'hint(space' not in keyboard_source and 'space.addView(' not in keyboard_source
      and 'waveSpace' not in keyboard_source and 'space_wave' not in keyboard_source + themes
      and 'v.setGravity(Gravity.CENTER)' in style_source,
      "九键空格复用居中文字，无波形资源和 0 角标")
check('new LinearLayout.LayoutParams(0, MATCH_PARENT, weight)' in keyboard_source
      and 'int margin = s.dp(KeyboardGrid.MARGIN_DP)' in keyboard_source and 'lp.setMargins(margin, margin, margin, margin)' in keyboard_source
      and 'HorizontalScrollView scroll = new HorizontalScrollView(s.context)' in keyboard_source
      and 'SymbolLayout.categories()' in keyboard_source,
      "按键保留内缩边距，符号分类条可横向滚动")
check('keyFace(key, abc, compact ? 14 : 18, Integer.toString(n))' in keyboard_source and 'Gravity.TOP | Gravity.END' in keyboard_source
      and '"PQRS", "TUV", "WXYZ"' in keyboard_source and 'v.setSingleLine()' in keyboard_source
      and 'erase(row, 1)' in keyboard_source.split('private void symbolKey(', 1)[1].split('private void symbolsLayout', 1)[0]
      and 'back.setScaleType(ImageView.ScaleType.CENTER_INSIDE)' in keyboard_source,
      "九键数字右上角与符号网格按层绘制")
check('basePaint.measureText(text)' in keyboard_source and 'KeyboardGrid.fit(' in keyboard_source
      and 'fitted(enterLabel, KeyboardGrid.LABEL_SP' in english_bottom and 'fitted(symbol,' in keyboard_source
      and 'fitted(text, size, s.ink())' in keyboard_source, "键帽按实测文字与实际键宽适配")
check('new FrameLayout.LayoutParams(MATCH_PARENT, cap, Gravity.TOP | Gravity.END)' in keyboard_source
      and 'digit.setGravity(Gravity.END | Gravity.CENTER_VERTICAL)' in keyboard_source
      and 'digit = fitted(hint, compact ? 10 : 12, s.ink())' in keyboard_source
      and 'String text = EnglishGrid.letter(row, i, upper)' in english
      and 'board.key(key, row, row == 2 ? i + 1 : i, s.keySurface(), text)' in english
      and 'if (!hold.isEmpty()) bindStrip(' in english,
      "英文三排按同一字母表绘制大小写与灰色角标，空映射不绑定长按")
number_face = keyboard_source.split('private void spaceFace(', 1)[1].split('\n    }', 1)[0]
number_space = numbers.split('if ("空格".equals(action)) {', 1)[1].split('} else', 1)[0]
check('FrameLayout space = new FrameLayout(s.context)' in number_space and 'spaceFace(space)' in number_space
      and 'fitted("空格", KeyboardGrid.LABEL_SP, s.ink())' in number_face
      and 'value.setPadding(inset, 0, inset, 0)' in number_face
      and 'key.addView(value, MATCH_PARENT, MATCH_PARENT)' in number_face
      and (number_face + number_space).count('.addView(') == 1
      and 'hint(' not in number_face + number_space,
      "数字页空格只添加一个居中文字子视图，无 0 角标")
check('new EnglishBoard()' in english and 'new LayoutParams[EnglishGrid.columns(row)]' in english
      and 'grid.setWidth(MeasureSpec.getSize(widthSpec))' in english
      and 'lp.leftMargin = Math.round(grid.left(row, col))' in english
      and 'lp.width = Math.round(grid.right(row, col)) - lp.leftMargin' in english
      and 'englishRows.keyHeight()' in english and 'lp.topMargin = englishRows.top(row)' in english
      and 'englishRows = new PinyinGrid(height, density, true)' in keyboard_source
      and 'new PinyinGrid(pitch, density, english)' in (src/'LayoutGeometry.java').read_text()
      and 'height * PinyinGrid.ROWS' in english and 'weight' not in english and 'halfLetter' not in keyboard_source,
      "英文四行按实测共边取整，单独上下留白，自定义布局同步")
check('board.key(shiftKey(upper, locked), 2, 0, s.alt(), "大写")' in english
      and 'locked ? "大写锁定" : upper ? "小写" : "大写"' in english
      and 'board.key(eraseKey(), 2, 8, s.alt(), "退格")' in english
      and 'int alt() { return colors.alt; }' in style_source
      and 'arrow.setColorFilter(s.ink())' in keyboard_source,
      "英文第三行两端功能色，保留大小写说明及退格连删")
check(all(part in english_bottom for part in (
      'fitted("符号", KeyboardGrid.LABEL_SP, s.ink()), 3, 0, s.alt(), "符号"',
      'fitted("123", KeyboardGrid.LABEL_SP, s.ink()), 3, 1, s.alt(), "数字"')),
      "英文底行符号和 123 键位、颜色及动作")
for col, mark in ((2, ","), (4, ".")):
    check(f'board.key(fitted("{mark}", 21, s.ink()), 3, {col}, s.keySurface(), "{mark}")' in english_bottom,
          f"英文底行第 {col + 1} 键显示文字和输入动作均为半角 {mark}")
check('FrameLayout space = new FrameLayout(s.context)' in english_bottom and 'spaceFace(space)' in english_bottom
      and 'board.key(space, 3, 3, s.keySurface(), "空格")' in english_bottom and 'bindSpace(space)' in english_bottom,
      "英文空格同样只绘居中文字并复用滑移")
check('s.text("中", 13, s.ink())' in english_bottom and 'fitLabel(secondary, 13f / 16)' in english_bottom
      and 'languageLabel(language, secondary, Gravity.TOP | Gravity.START' in english_bottom
      and 'languageLabel(language, "英", 16, s.ink(), Gravity.BOTTOM | Gravity.END' in english_bottom
      and 'board.key(language, 3, 5, s.alt(), chinese ? "中文" : "英文")' in english_bottom,
      "英文中英键左上小中右下大英，功能色底并保留直输分派")
# Count the actual construction sites as well as checking each label/coordinate above.
def fixed_slots(block):
    return [(int(x), int(y)) for x, y in re.findall(r'board\.key\(.*?, (\d+), (\d+), s\.', block)]

t9 = keyboard_source.split('private void t9(', 1)[1].split('\n    }', 1)[0]
check('for (int i = 0; i < keys.length; i++) t9(board, i + 1, keys[i]);' in pinyin
      and '1 + (n - 1) % 3, (n - 1) / 3, s.keySurface(), n == 1 ? "分词" : Integer.toString(n)' in t9 and t9.count('board.key(') == 1
      and pinyin.count('board.place(') == 1 and (pinyin + bottom).count('board.key(') == 8
      and fixed_slots(pinyin + bottom) == [(4,0),(4,1),(4,2),(4,3),(0,3),(1,3),(2,3),(3,3)],
      "中文基线逐格核对，左列滚动区、同色九键（含分词 1）和八个固定键共 18 个布局项")
check(numbers.count('board.place(') == 1 and fixed_slots(numbers) == [(0,3)]
      and numbers.count('board.key(') == 5 and numbers.count('col, row, ') == 4
      and numbers.count('for (int ') == 2 and 'break;' not in numbers and 'return;' not in numbers,
      "数字基线逐格核对，左列滚动区、符号和 4×4 独立键共 18 个布局项")
check('for (int row = 0; row < 3; row++)' in english
      and 'for (int i = 0; i < EnglishGrid.letterCount(row); i++)' in english
      and 'if (row == 2) board.key(shiftKey' in english and english.count('board.key(') == 10
      and fixed_slots(english) == [(2,0),(2,8)] + [(3, i) for i in range(7)],
      "英文基线逐格核对，26 个字母、两侧功能键和底行七键共 35 格")
check('v.getIncludeFontPadding()' in keyboard_source and 'getFontMetricsInt()' in keyboard_source,
      "带字体边衬的标点与音节按含边衬高度缩放")
# 退格读屏说明里的“清空全部”不是候选页签。检查所有可见文字和入口。
visible_keyboard = re.sub(r'\bsetContentDescription\(deleteSwipe\s*\?[^;]+\);', '', keyboard_source)
check('String display = c.display(words, more, loading, pins)' in keyboard_source
      and 'composition.display(words, expanded, loading, pins)' in service_source
      and 'pinyin.setOnClickListener' in keyboard_source
      and 'listener.key("改音/" + index)' in keyboard_source and 'composition.reselect(' in service_source
      and 'candidateArrow(top)' in keyboard_source and all(s not in visible_keyboard for s in ('全部', '单字', '手写', '语音', '⌃', '⌄', 'cycleOptions')),
      "顶部按音节点击改切分，展开顶部右侧收起，无页签和其他入口")
segments = keyboard_source.split('String[] parts = display.split(', 1)[1].split('String status = loading ? ""', 1)[0]
check("""String title = (i == 0 ? "" : "'") + parts[i]""" in segments
      and 'pinyin.setPadding(0, 0, 0, 0)' in segments
      and all(t not in segments for t in ('setMinWidth', 'setMinimumWidth', 'setWidth(', 'setMargins', 'setEms'))
      and 'segments.addView(pinyin, WRAP_CONTENT, MATCH_PARENT)' in segments,
      "拼音逐段只占文字与撇号的自然宽度，无音节内边距或最小宽度")
check("""display.endsWith("'")""" in segments and 'if (c.inFallback()) {' in segments
      and 'pinyin.setContentDescription("简拼 " + parts[i])' in segments
      and segments.index('if (c.inFallback()) {') < segments.index('} else {') < segments.index('pinyin.setOnClickListener')
      and segments.count('pinyin.setOnClickListener') == 1,
      "兜底顶部保留末撇号，只给正常音节挂改音点击")
reading_source = Path('app/src/app/jiugong/ime/ReadingStrip.java').read_text()
folded = keyboard_source.split('candidates.refill(reuse);', 1)[1].split('private TextView fitRow', 1)[0]
check('setEllipsize' not in folded and 'label.measure(MeasureSpec.UNSPECIFIED, heightSpec)' in reading_source
      and 'addView(items, WRAP_CONTENT, MATCH_PARENT)' in reading_source
      and 'r.addView(v, WRAP_CONTENT, MATCH_PARENT)' in keyboard_source,
      "折叠长首选用自然宽度，单项与多项都可随整行横滑看尾字")
check('candidates = new ReadingStrip(s, false)' in keyboard_source
      and 'LinearLayout list = candidates.items' in keyboard_source
      and 'StripMetrics.peek(MeasureSpec.getSize(widthSpec), widths, ink, glyph)' in reading_source
      and 'getLayoutParams().width = widths[i]' in reading_source and 'label.getPaint().measureText(' in reading_source,
      "候选首屏按实测字宽露出下个候选，未改变箭头和键盘区域")
strip_draw = reading_source.split('protected void dispatchDraw(Canvas canvas)', 1)[1]
check('setHorizontalScrollBarEnabled(false)' in reading_source
      and 'setOverScrollMode(OVER_SCROLL_NEVER)' in reading_source
      and strip_draw.index('super.dispatchDraw(canvas)') <
          strip_draw.index('if (!StripMetrics.ellipsis(pinyin, x) || items.getWidth() <= getWidth()) return;') <
          strip_draw.index('canvas.drawRect(x, 0, x + w, getHeight(), paint)') < strip_draw.index('canvas.drawText("…"')
      and reading_source.count('canvas.draw') == 2,
      "候选无原生滚动条，所有自绘都在拼音省略判断之后，仅含省略背景和文字")
check('String[] visibleWords = loading ? Associations.EMPTY : words;' in keyboard_source
      and 'CandidatePanel.project(c, visibleWords, more, pins)' in keyboard_source
      and 'visibleWords.length == 0 && !status.isEmpty()' in keyboard_source
      and '正在查询' not in keyboard_source,
      "查询等待时清空旧候选，不闪状态小字")
check('reading = new ReadingStrip(s, true)' in keyboard_source
      and 'LinearLayout segments = reading.items' in keyboard_source
      and 'segments.addView(pinyin, WRAP_CONTENT, MATCH_PARENT)' in keyboard_source
      and 'position.save(same, pinyin, getScrollX()' in reading_source
      and 'scrollTo(position.restore(getScrollX(), StripMetrics.end(items.getWidth(), getWidth())), 0)' in reading_source
      and 'canvas.drawText("…"' in reading_source,
      "完整音节列表按实测宽度跟随末端，隐藏前文时才叠加省略号")
check('extends HorizontalScrollView' in reading_source and 'super.onInterceptTouchEvent(e)' in reading_source
      and 'getScaledTouchSlop()' in reading_source
      and 'action == MotionEvent.ACTION_UP && gesture.dragged()' in reading_source,
      "原生横滑拦截子按钮，快速松手同样防误选音节")
pins_source = Path('app/src/app/jiugong/ime/CandidatePins.java').read_text()
worker_source = Path('app/src/app/jiugong/ime/EngineWorker.java').read_text()
check('if (id == revision) callback.show(words, null)' in worker_source
      and 'input -> id == revision ? batch.lookup(input, previous) : null' in worker_source
      and 'if (row == null) row = Rime.lookup(input);' in worker_source
      and 'code.startsWith(previous.code)' in worker_source
      and 'last = null;' in worker_source.split('void cancel()', 1)[1].split('}', 1)[0]
      and 'if (id != revision) return;' in worker_source.split('if (id == revision &&', 1)[1]
              .split('if (fallback) callback.show', 1)[0],
      "精确回包、逐项补查和整批发布均检查查询版本")
check('String code = request.decoderInput();' in worker_source
      and 'request.filterCandidates(batch.lookup(code, previous))' in worker_source
      and 'primary.length == 0 ||' in pins_source
      and 'if (!fallback) ui.post(' in worker_source
      and worker_source.index('ExpandedCandidates.supplement(') < worker_source.index('if (fallback) callback.show(words, more)')
      and 'composition.resolveCandidates(result, ready)' in service_source
      and 'expanded = composition.inFallback() ? null : ready;' in service_source,
      "使用独立解码串，主结果为空等补查完成再判定兜底，展开按当前组合分组")
check(keyboard_source.count('bindPin(v, ') == 2 and 'view.setText("★" + word)' in keyboard_source
      and 'view.setOnLongClickListener' in keyboard_source and 'listener.key("置顶/" + word)' in keyboard_source
      and 'CandidatePanel.project(' in keyboard_source and 'flow.add(v, kind)' in keyboard_source
      and 'CandidatePins.needsSupplement(request, words, pins)' in worker_source,
      "展开和折叠共用长按标记，展开按内容分层显示，必要时等待补查")
check('getSharedPreferences("candidate_pins", MODE_PRIVATE)' in service_source
      and service_source.count('pinStore.toggle(') == 1 and 'pinStore.toggle(composition.input(), word)' in service_source
      and 'editor.remove(key)' in pins_source and pins_source.count('.putString(') == 1
      and 'MessageDigest.getInstance("SHA-256")' in pins_source
      and all(t not in pins_source for t in ('putInt(', 'putLong(', 'Log.', 'System.out', 'currentTimeMillis')),
      "置顶仅长按写私有存储，按当前完整编码索引，撤销移除，无历史、计数或日志")
personal_source = Path('app/src/app/jiugong/ime/PersonalWords.java').read_text()
check(all(t in keyboard_source for t in ('PopupMenu menu = new PopupMenu(s.context, v)',
      'pinned ? "取消置顶" : "置顶"', '"隐藏此词"', 'listener.key("隐藏/" + word)',
      'if (barLoading || barInput == null) return true;', 'code.equals(barInput)'))
      and 'if (item.getItemId() == 1) listener.key("置顶/" + word);' in keyboard_source
      and '? composition.digits() : composition.input();' in service_source
      and 'personal.hide(code, word, pinStore)' in service_source,
      "普通候选长按共用两项菜单，校验当前编码，等待中的旧行不可操作")
check('getSharedPreferences("candidate_pins", MODE_PRIVATE)' in guide_source
      and 'personal.save(readings, index,' in guide_source
      and 'case PREVIEW:' in guide_source and 'sound.setText(result.reading)' in guide_source
      and 'sound.setError(' in guide_source and 'word.setError(' in guide_source
      and 'dialog("删除' not in guide_source and 'offerUndo(wordRows,' in guide_source
      and 'personal.delete(index);' in guide_source and 'personal.restore(entry)' in guide_source
      and 'registerOnSharedPreferenceChangeListener(hiddenChanged)' in guide_source
      and 'pins.unpin(editor, code, word);' in personal_source
      and 'write(editor, HIDDEN, rows);' in personal_source
      and all(t not in personal_source for t in ('putInt(', 'putLong(', 'Log.', 'System.out', 'currentTimeMillis')),
      "引导页回填、框内报错、删除可撤销与逐条恢复，隐藏和撤销置顶共用一次写入")
check('offerUndo(phraseRows,' in guide_source and 'offerUndo(rows,' in learning_panel
      and 'data.restore(removed)' in learning_panel and 'action(notice, "撤销"' in guide_source
      and 'phrases.delete(index)' in guide_source and 'undo.run();' in guide_source
      and sorted(re.findall(r'confirm\("([^"]+)"', guide_source)) == sorted([
          '清空全部已学词', '清除剪贴板历史', '清除最近符号', '清空组合记录', '清空删改与纠错对', '重置校准并恢复原排序'])
      and '.setPositiveButton("删除"' not in guide_source,
      '常用语、我的词语和学习词单条删除可撤销，清空组合、删改与重置校准分别确认')
check('sizeMenu("晋升到个人词表", InputSettings.PROMOTE_WORD' in learning_panel
      and 'heading(wordRows, "自动晋升  "' in guide_source and 'data.removePromoted(' in guide_source
      and 'new Size("promote_word", 2, 1, 5)' in (src/"InputSettings.java").read_text(),
      '个人词表晋升默认两次、可设一到五次，设置页列出并可移除晋升词')
check('offerUndo(pinRows, position, "已取消置顶"' in guide_source
      and 'offerUndo(hiddenRows, position, "已恢复"' in guide_source
      and 'Runnable undo = personal.restore(entry);' in guide_source
      and 'Runnable undo = pins.removeEverywhere(word);' in guide_source,
      '单条恢复隐藏词及跨编码取消置顶后在本列表原位置提供撤销')
check('SymbolLayout.pages(symbolCategory, recentSymbols)' in keyboard_source
      and 'scroll.addView(pages' in keyboard_source and 'symbolKey(r, grid.get(i * 10 + j))' in keyboard_source,
      "符号滚动分页使用经主机验证的十列数据源")
# Frozen from 0.1.29 and verified unchanged in 0.1.31, including the enter-label binding.
top_sources = ("Composition", "InitialFallback", "JiugongService", "Keyboard", "ReadingStrip")
check(all(not re.search(r"·|\\u+00[bB]7|\\267", (src / (name + ".java")).read_text())
          for name in top_sources), "组合、声母、服务与顶部拼音条源码无占位点及其转义")
tables = ("EnglishGrid", "NavigationPadding", "Punctuation")
fixed_grid = grid_source.replace('"×", "/", "="', '"×", "÷", "="').replace('"^", "÷", "*"', '"^", "/", "*"')
fixed_grid = fixed_grid.replace('''        return numberSide(phone, MATH);
    }

    static String[] numberSide(boolean phone, String[] symbols) {
        int length = phone ? Math.max(PHONE.length, symbols.length) : symbols.length;
        String[] keys = java.util.Arrays.copyOf(symbols, length);''', '        String[] keys = MATH.clone();')
fixed_grid = fixed_grid.replace('wide ? 45 : 58', 'wide ? 45 : 62').replace(
    '    static int toolbarDp(boolean wide, int candidateDp) { return candidateDp + (wide ? 0 : 16); }\n\n', '')
check(hashlib.sha256(fixed_grid.encode() + b"".join((src/(name+".java")).read_bytes() for name in tables)).hexdigest()
      == "6d670e1312fb60957b85ed40e59637b6e684d3c15e3079d6acd959e9effeba99",
      "除行高、工具栏及数字列，公共键位表、英文网格、标点和导航栏算法未变")
vertical_grid = (src/"PinyinGrid.java").read_text().replace('''        this(pitch, density, false);
    }

    PinyinGrid(int pitch, float density, boolean english) {
''', '').replace('(english ? 6 : 2.5f) * density', '6 * density')
check(hashlib.sha256(vertical_grid.encode()).hexdigest()
      == "9da29bcf31ff80db3361bed065c829e0dcfbc9064e8c4fffed1bec357cb11527",
      "0.1.52 九键主区与数字页四行共用列线：左右 50、中三列平分余宽")
symbols = keyboard_source.split("private void symbolsLayout()", 1)[1].split("void layout(", 1)[0]
symbol_key = keyboard_source.split('private void symbolKey(', 1)[1].split('private void symbolsLayout', 1)[0]
check('item(row, key, 1, s.keySurface(), action)' in symbol_key and 'erase(row, 1)' in symbol_key
      and 'item(r, eraseKey(), weight, s.alt(), "退格")' in keyboard_source
      and 'strip.setBackgroundColor(s.alt())' in symbols,
      "符号页符号用主键色，退格、返回和分类条用功能色")
check(hashlib.sha256((src/"SymbolLayout.java").read_bytes()).hexdigest()
      == "40dca8ee9a7b56942aa15d3aa4114a9c0e76c8d9e803cf8cd198c27d1bb301d9"
      and 'for (int i = 0; i < 3; ++i)' in symbols and 'LinearLayout r = row(pages, height)' in symbols
      and 'for (int j = 0; j < 10; ++j) symbolKey(r, grid.get(i * 10 + j));' in symbols
      and symbols.count("symbolKey(") == 1 and 'pad.addView(scroll, MATCH_PARENT, 3 * height)' in symbols,
      "符号页全部分类及删除键与 0.1.31 对齐，每页原位三行十列")
placements = keyboard_source[keyboard_source.index("    private void t9("):keyboard_source.index("    void layout(Mode")]
placements = placements.replace('englishRows.', 'pinyinGrid.')
placements = placements.replace('                bindTap(button);\n', '')
placements = placements.replace('bindPress(key, FX_KEYPRESS_SPACEBAR, (v, event) -> {', 'key.setOnTouchListener((v, event) -> {')
# Restore non-geometric edits before comparing to the original, frozen digest.
placements = placements.replace('TextView retype = fitted("重输"', 'retype = fitted("重输"')
# Restore only the old palette references for the original layout digest.
placements = placements.replace('digit = fitted(hint, compact ? 10 : 12, s.ink()', 'digit = fitted(hint, compact ? 10 : 12, s.muted()')
placements = placements.replace('s.text("中", 13, s.ink()', 's.text("中", 13, s.muted()')
placements = placements.replace('languageLabel(language, "英", 13, s.ink()', 'languageLabel(language, "英", 13, s.muted()')
placements = placements.replace('customize || chosen ? s.accent() : s.ink()', 'chosen ? s.onAccent() : s.ink()')
placements = placements.replace('button.setBackground(s.key(s.alt(), 0))',
                                'button.setBackground(s.key(chosen ? s.accent() : s.alt(), 0))')
placements = placements.replace('4, 2, s.alt(), "0"', '4, 2, s.keySurface(), "0"')
placements = placements.replace('col, row, gridInputColor(col)', 'col, row, s.keySurface()')
placements = placements.replace('        strip.setBackgroundColor(s.alt());\n', '')
placements = placements.replace('boolean enter = "回车".equals(action);\n                    String label = enter ?',
                                'String label = "回车".equals(action) ?')
placements = placements.replace('enter ? s.onAccent() : s.ink()),\n                            col, row, enter ? s.accent() : s.alt()',
                                's.ink()), col, row, s.alt()')
placements = placements.replace('s.alt(), "数字"', 's.keySurface(), "数字"')
placements = placements.replace('s.alt(), "英文"', 's.keySurface(), "英文"')
placements = placements.replace('4, 3, s.accent()', '4, 3, s.alt()')
placements = re.sub(r'(2, [08]|3, [056]), s\.(?:alt|accent)\(\)', r'\1, s.englishFunction()', placements)
placements = placements.replace('fitted(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent()', 'fitted(enterLabel, KeyboardGrid.LABEL_SP, s.ink()')
placements = placements.replace('c.stripOptions()', 'c.options()')
placements = placements.replace('if (swipe.finish(x, y)) v.performClick();',
                                'if (swipe.finish(x, y) && event.getEventTime() - event.getDownTime()\n'
                                '                            < ViewConfiguration.getLongPressTimeout()) v.performClick();')
placements = placements.replace('''                if (expanded && index > 0) {
                    View divider = new View(s.context);
                    divider.setBackgroundColor(s.muted());
                    divider.setAlpha(0.25f);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH_PARENT, line);
                    lp.setMargins(s.dp(8), 0, s.dp(8), 0);
                    itemsView.addView(divider, lp);
                }
''', '')
placements = placements.replace('''            int count = items.size() + (punctuation ? 1 : 0);
            for (int index = 0; index < count; ++index) {''',
                                '            for (int index = 0; index < items.size(); ++index) {')
placements = placements.replace('                boolean customize = index == items.size();\n', '')
for prefix in ('customize ? "自定义" : ', 'customize ? 14 : ', 'customize ? "自定义符号" : '):
    placements = placements.replace(prefix, '')
placements = placements.replace('Arrays.asList(sideSymbols)', 'Arrays.asList(Punctuation.items())')
placements = placements.replace('KeyboardGrid.numberSide(phone, sideSymbols)', 'KeyboardGrid.numberSide(phone)')
placements = placements.replace('boolean compact = wide;', 'boolean compact = height < s.dp(50);')
placements = placements.replace('keyFace(key, text, wide ?', 'keyFace(key, text, height < s.dp(50) ?')
placements = placements.replace('                if (!punctuation && !chosen) bindLetterLock(button, value);\n', '')
placements = placements.replace('(n == 1 ? "，长按输入1" : "，长按滑选字母或数字")', '"，长按输入" + n')
placements = placements.replace("""if (n != 1) bindStrip(key, SelectionStrip.nine((char) ('0' + n)), Integer.toString(n));
        else key.setOnLongClickListener(v -> {
            listener.key("长按/1");""", """key.setOnLongClickListener(v -> {
            listener.key("长按/" + n);""")
placements = placements.replace('if (c.empty() || c.isLiteral()) showPunctuation();', 'if (c.empty()) showPunctuation();')
placements = placements.replace('if (!hold.isEmpty()) bindStrip(key, SelectionStrip.english(text, hold), text);',
                               """if (!hold.isEmpty()) key.setOnLongClickListener(v -> {
                    listener.key("英文长按/" + hold);
                    return true;
                });""")
placements = placements.replace('pinyinEnter = s.text(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent());\n        refitEnter = fitLabel(pinyinEnter, 1f);',
                                'pinyinEnter = fitted(enterLabel, KeyboardGrid.LABEL_SP, s.ink());')
placements = re.sub(r"    private Runnable fitLabel\(TextView v, float widthShare\) \{.*?\n    \}\n", """    private void fitLabel(TextView v, float widthShare) {
        v.setSingleLine();
        if (v.length() == 0) return;
        // Always measure from the original size so a wider window restores it on API 24 too.
        float size = v.getTextSize();
        float textWidth = v.getPaint().measureText(v.getText().toString()) / widthShare;
        float textHeight;
        if (v.getIncludeFontPadding()) {
            android.graphics.Paint.FontMetricsInt metrics = v.getPaint().getFontMetricsInt();
            textHeight = metrics.bottom - metrics.top;
        } else {
            textHeight = v.getPaint().getFontSpacing();
        }
        v.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            int w = r - l - v.getCompoundPaddingLeft() - v.getCompoundPaddingRight();
            int h = b - t - v.getCompoundPaddingTop() - v.getCompoundPaddingBottom();
            if (w <= 2 || h <= 0) return;
            int room = v.getIncludeFontPadding() ? h - 2 : h;
            v.setTextSize(TypedValue.COMPLEX_UNIT_PX, KeyboardGrid.fit(size, textWidth, textHeight, w, room));
        });
    }
""", placements, count=1, flags=re.S)
check(hashlib.sha256(placements.encode()).hexdigest()
      == "25d60c3644577fd1cc6085d0b745f3c296937647ad92b9fe2c3af10f9ea26cec",
      "四页构造、测量和逐键行列保持原位，滚动列仅展开音节按剩余高度分格")
editor = (src/'LayoutEditorActivity.java').read_text()
layout_method = keyboard_source.split('void layout(Mode', 1)[1].split('\n    }', 1)[0]
check('layouts.custom(id)' in layout_method and 'if (custom != null)' in layout_method
      and re.search(r'customLayout\(custom, [^;]+;\s+return;', layout_method)
      and all(method in layout_method for method in ('pinyinLayout();', 'numbersLayout(phone);',
          'lettersLayout(chinese, upper, shiftLocked);', 'symbolsLayout();')),
      '布局编辑 默认页仍走冻结四页构造，只有自定义页提前返回')
check('LayoutEditorActivity.class' in guide_source and 'new Keyboard(this,' in editor
      and 'addView(keyboard.view,' in editor and 'keyboard.preview(draft, id, settings)' in editor
      and 'onInterceptTouchEvent(' in editor and 'LayoutStore.save(settings, draft)' in editor,
      '布局编辑 设置入口复用实键盘，手势由外层接管且显式保存')
custom_key = keyboard_source.split('private void customKey(', 1)[1].split('\n    }', 1)[0]
check(all(token in custom_key for token in ('bindSpace(target)', 'bindRepeat(target, action)',
      'bindStrip(target, choices, action)', 'keyFace(', 'fitted("空格"')) and 'String.join(' not in (src/'KeyLayout.java').read_text(),
      '布局编辑 窄格空格不套固定边距、复用原手势，警告兼容 API 24')
space_touch = keyboard_source.split('private void bindSpace(', 1)[1].split('\n    }', 1)[0]
check('getLongPressTimeout' not in space_touch
      and 'if (swipe.finish(x, y)) v.performClick();' in space_touch and space_touch.count('performClick()') == 1
      and 'swipe.move(x, y)' in space_touch and 'swipe.cancel()' in space_touch
      and not any(token in space_touch for token in ('LongClick', 'postDelayed', 'listener.key(')),
      "静止长按空格松手只补一次点击，不出数字，滑移和取消正常接线")
bar = keyboard_source.split('void bar(Mode mode', 1)[1].split('int topHeight =', 1)[0]
associations_bar = bar.split('if (mode == Mode.PINYIN && (suggestions.length > 0 || !quickSymbols.isEmpty()))', 1)[1].split('return;', 1)[0]
calculation_bar = bar.split('if (mode == Mode.NUMBERS && calculation != null)', 1)[1].split('return;', 1)[0]
check('LinearLayout list = strip(top)' in calculation_bar and 'for (Calculation.Choice choice : calculation.choices)' in calculation_bar
      and 'label(list, choice.text, candidateSp' in calculation_bar and 'choice.action, Gravity.CENTER_VERTICAL' in calculation_bar
      and 'HorizontalScrollView scroll' in keyboard_source and 'scroll.addView(inner, WRAP_CONTENT, MATCH_PARENT)' in keyboard_source,
      '数字页按模型顺序将全部日期与算式接入原横滚区，复用候选字号和点击动作')
strip_method = keyboard_source.split('private LinearLayout strip(LinearLayout parent)', 1)[1].split('\n    }', 1)[0]
check('LinearLayout list = strip(top)' in associations_bar and '"联想/" + suffix' in associations_bar
      and 'parent.addView(scroll, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1))' in strip_method
      and associations_bar.count('label(top,') == 1 and '"收起联想"' in associations_bar and '"切换"' not in keyboard_source and '"切换输入法"' not in keyboard_source
      and 'showInputMethodPicker()' not in service_source and 'showInputMethodPicker()' in guide_source
      and 'lower.addView(candidates, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1))' in keyboard_source
      and 'candidateArrow(lower)' in keyboard_source and 'candidateArrow(top)' in keyboard_source,
      "候选栏无切换按钮，关联字横滚条占整行，普通栏伸展、两处展开箭头和引导切换保留")
check('boolean canPin = !WordFrequency.isEnglish(word) || candidateBox.pairedEnglish.contains(word)' in keyboard_source
      and 'if (canPin)' in keyboard_source
      and 'if (WordFrequency.isEnglish(word) && !matches.exact.contains(word)' in service_source
      and '&& !candidateBox.pairedEnglish.contains(word)) return;' in service_source
      and 'reading.isEmpty() ? ""' in frequency and 'data.delete(entry.key)' in guide_source,
      "成对英文可按写法置顶，纯学习英文仍只能隐藏，管理行省略空读音并按原键删除")
check('if (same && touching)' in bar and bar.index('pendingBar = () -> bar(') < bar.index('toolbar.removeAllViews()')
      and 'super.dispatchTouchEvent(event)' in keyboard_source and 'pendingBar.run()' in keyboard_source
      and 'if (!reuse)' in bar and 'reading.refill(reuse)' in keyboard_source
      and 'expandedPosition.save(reuse' in keyboard_source and 'expandedPosition.restore(' in keyboard_source
      and 'expandedScroll.scrollTo(0, 0)' not in keyboard_source,
      "同组合刷新延后到触摸结束，复用滚动条并保留展开偏移")
check('fitRow(clear, topHeight)' in keyboard_source and 'fitRow(pinyin, topHeight)' in keyboard_source
      and 'top.addView(reading, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1))' in keyboard_source
      and 'label(top, "清空"' in keyboard_source and 'row(toolbar, collapsedHeight - topHeight)' in keyboard_source
      and 'lower.addView(candidates,' in keyboard_source and 'event.getX() >= v.getWidth()' in keyboard_source
      and 'event.getY() >= v.getHeight()' in keyboard_source and 'TouchDelegate' not in keyboard_source
      and 'if (label.isClickable()) guardBounds(label)' in keyboard_source
      and 'return cancelPress(v, event)' in keyboard_source,
      "音节与清空在工具带上行分列，越界取消，命中区不侵入候选行")
check('fitRow(pinyin, topHeight)' in keyboard_source and 'fitRow(clear, topHeight)' in keyboard_source
      and 'label.getPaint().getFontMetricsInt()' in keyboard_source and 'label.getPaint().getTextBounds(' in keyboard_source
      and 'measured <= room' in keyboard_source and 'label.setTextSize(TypedValue.COMPLEX_UNIT_PX' in keyboard_source,
      "拼音和清空仍按实际字体和字面高度防裁切")
erase = keyboard_source.split('private ImageView eraseKey()', 1)[1].split('private void t9(', 1)[0]
check(all(part in erase for part in ('ACTION_DOWN', 'repeat.down(v)', 'ACTION_MOVE', 'repeat.move(v,',
      'ACTION_UP', 'ACTION_CANCEL', 'onWindowFocusChanged', 'setOnFocusChangeListener', 'cancelLongPress()',
      'repeat.stop()', 'return eraseKey("退格")', 'bindRepeat(back, action)', 'repeat.longPress(v, action)'))
      and 'keyboard.stopTouch()' in service_source and 'onWindowHidden()' in service_source,
      "删除键真触摸、离开键面、松开、取消、失焦和隐藏均接到连删控制")
check('toggle("删除键上下滑", InputSettings.DELETE_SWIPE)' in guide_source
      and 'keyboard.enableDeleteSwipe(deleteSwipeEnabled())' in service_source
      and re.search(r'bindPress\(back, keyEffect\(action\), \(v, event\) -> \{\s*'
                    r'if \(deleteSwipe && "退格".equals\(action\)\) return \(\(DeleteKey\) LayoutBoard.anchor\(v\)\).touch\(v, event\);', erase)
      and 'swipe.finish(' in erase and 'swipe.longPress()' in erase,
      "删除手势保留统一按键反馈，只在开启时接管普通退格，选择与方向键仍走原连发")
custom_language = keyboard_source.split('private View customLanguage(', 1)[1].split('\n    }', 1)[0]
check('int color = s.keySurface()' in custom_key and 'if (digit == 1) color' not in custom_key
      and 'if (pinyin || LayoutGrid.NUM.equals(page.id)) color = gridInputColor(cell % PinyinGrid.COLUMNS)' in custom_key
      and 'board.place(cell, face, color)' in custom_key and 'bindKey(target, color, action)' in custom_key,
      '布局编辑 九键和空格沿用主键底色，右列数字及标点与默认页一致，合并键共用底色')
check('face = customLanguage(pinyin, chinese);\n            color = s.alt();' in custom_key
      and custom_language.count('s.ink()') == 2 and 'categories.setBackgroundColor(s.alt())' in custom_board
      and 'face = fitted(text, KeyboardGrid.LABEL_SP, s.ink())' in custom_key,
      '布局编辑 中英键与返回用主文字色，分类条沿用功能底色')
check(custom_key.count('color = s.accent()') == 1 and 'face = enter;\n            color = s.accent();' in custom_key
      and 's.text(enterLabel, KeyboardGrid.LABEL_SP, s.onAccent())' in custom_key,
      '布局编辑 仅回车保留强调色底和对应文字色')
check('bindKey(target, color, action)' in custom_key and 'bindRepeat(target, action)' in custom_key
      and 'target = button;' in erase and 'target.getWidth(), target.getHeight()' in erase
      and 'target.performClick()' in erase and 'target.performLongClick()' in erase
      and 'repeat.down(target)' in erase and 'bindPress(back, keyEffect(action)' in erase,
      '布局编辑 合并退格共用反馈、整块手势尺寸、单击及连删目标')
layout_board = (src/'LayoutBoard.java').read_text()
check('LayoutBoard.bindDeleteArea(target, swipe)' in erase
      and 'joined.deleteSwipe = swipe;' in layout_board and 'return joined.region;' in layout_board
      and 'if (action == MotionEvent.ACTION_DOWN) return false;' in layout_board
      and '(deleteSwipe == null || !deleteSwipe.tracking())' in layout_board,
      '布局编辑 合并退格仅在滑动判定期间把越界事件交给原手势，按下仍按实际轮廓命中')
check('!"默认".equals(symbolCategory)' in custom_board and 'symbolsLayout();' in custom_board
      and '符号分类/默认' in custom_board and 'SymbolLayout.categories()' in custom_board
      and '"符号/" + text' in custom_key, '布局编辑 自定义符号页保留分类、最近和默认页返回路径')
check('settings.registerOnSharedPreferenceChangeListener(settingChanged)' in service_source
      and 'settings.unregisterOnSharedPreferenceChangeListener(settingChanged)' in service_source
      and all('readUpperSetting()' in service_source.split('void ' + method + '(', 1)[1].split('\n    }', 1)[0]
              for method in ('onStartInput', 'onStartInputView', 'onWindowShown')),
      "输入开始与键盘显示重读开关，运行时监听并释放")
editor_source = (src / 'ToolbarEditor.java').read_text()
idle_tools = keyboard_source.split('private void idleTools(', 1)[1].split('private void tool(', 1)[0]
check(all(k in keyboard_source and k in service_source for k in ('清除剪贴板历史', '清除最近符号'))
      and 'new MenuCard("清除剪贴板历史", R.drawable.tool_clear_clip, true)' in keyboard_source
      and 'if (clear) confirmClear(action)' in keyboard_source and 'menuAction(confirm, "确认" + action' in keyboard_source
      and 'case "清除剪贴板历史": case "清除最近符号": keyboard.confirmClear(name)' in service_source
      and 'if (!"菜单".equals(activeTool) && !k.equals(activeTool)) return;' in service_source
      and 'inputActive && viewActive && windowVisible' in service_source,
      "清除菜单和快捷入口共用二次确认，取消后拒绝迟到确认")
check('boolean idle = c.idle() && suggestions.length == 0 && quickSymbols.isEmpty() && calculation == null;' in bar
      and 'idleTools(title, toolsAllowed, null)' in bar and 'LinearLayout top = row(toolbar, collapsedHeight)' in bar
      and 'toolbar.addView(top, MATCH_PARENT, s.dp(KeyboardGrid.toolbarDp(wide, candidateHeightDp)))' in idle_tools
      and 'int toolbarHeight = s.dp(KeyboardGrid.toolbarDp(wide, candidateHeightDp))' in bar
      and 'int extra = idle || expanded ? 0 : toolbarHeight - collapsedHeight' in bar
      and 'toolbar.setPadding(0, extra / 2, 0, extra - extra / 2)' in bar,
      "工具栏随候选栏调高或降低，联想、算式和折叠候选平分竖屏留白")
check('icon.setColorFilter(active ? s.onAccent() : s.muted())' in keyboard_source
      and 'icon.setBackground(s.key(active ? s.accent() : s.keySurface(), 24))' in keyboard_source
      and 'new LinearLayout.LayoutParams(size, Math.min(size, top.getLayoutParams().height))' in keyboard_source and 'int size = s.dp(44)' in keyboard_source
      and '"菜单", "剪贴板", "常用语", "选择", "收起"' in settings_source and 'LIBRARY.subList(0, 5)' in settings_source
      and 'new InputSettings.Tools(settings).visible()' in idle_tools
      and idle_tools.index('if (i == 1) top.addView(status') < idle_tools.index('tool(top, names.get(i), true)')
      and idle_tools.index('if (!allowed) return;') < idle_tools.index('toolbar.addView(top,')
      and 'tool(top, "收起", false)' not in idle_tools and 'if (!title.isEmpty()) top.statusWidth' in idle_tools
      and all('drawable/tool_' + name in themes for name in ('menu', 'clip', 'phrases', 'select', 'hide')),
      "默认五钮和首钮后弹性状态区不变，受限空闲不创建工具行")
check('new ToolbarEditor(s, settings)' in guide_source and 'new ToolbarEditor.Order(s, settings, null)' in idle_tools
      and '"自定义工具栏"' in guide_source and '自定义工具栏' not in keyboard_source
      and 'top.onHold = name -> listener.key("调序/" + name)' in idle_tools
      and 'onHold.accept(name)' in editor_source and 'case "工具库": keyboard.showToolbarEditor()' in service_source
      and 'editorGrid = addToolGrid()' in keyboard_source and 'top.enterEditor()' in keyboard_source
      and all(token in editor_source for token in ('已添加', '未添加', '"常驻"', '"隐藏" : "显示"', '"移除"', '"添加"',
                                                  '"上移"', '"下移"', '"左移"', '"右移"', 'Tools.required(name)')),
      '长按原位管理快捷入口，设置页保留完整列表，两处支持无障碍调序')
check(keyboard_source.count('grid.addView(new MenuCard(') == 9
      and all(token in keyboard_source for token in ('card.edit(selected.contains(card.action))',
              'setEnabled(!selected)', 'getParent() == editorGrid', 'new InputSettings.Tools(settings).addFirst(action)',
              'drawBadge(canvas, this, true)', 'drawBadge(canvas, this, false)', 'minusDown && minus'))
      and all(token in idle_tools for token in ('"工具菜单，常驻"', '"完成，返回键盘"', 's.key(0xff2e6bc5, 24)',
              'badge.setColor(0xffffffff)', 'canvas.drawLine(')),
      '工具库九卡，已添加项禁用，加减标记与蓝底白勾')
check(all(f'case "{label}": return R.drawable.tool_{icon};' in editor_source for label, icon in zip(
          ('菜单', '收起', '剪贴板', '常用语', '选择', '键盘调节', '功能速览', '设置', '清除最近符号', '清除剪贴板历史', '标记问题'),
          ('menu', 'hide', 'clip', 'phrases', 'select', 'adjust', 'overview', 'settings', 'clear_symbols', 'clear_clip', 'mark'))),
      '十一项工具名与矢量图标一一对应')
check('void showToolMenu()' in keyboard_source and '"功能速览"' in keyboard_source
      and 'void showTexts(TextPanel panel' in keyboard_source and 'case "菜单": keyboard.showToolMenu()' in service_source
      and all('drawable/tool_' + name in themes for name in ('overview', 'clear_clip', 'clear_symbols', 'adjust', 'settings')),
      "菜单沿用工具入口，速览、两项清除、调节和设置矢量图标均已打包")
tool_body = keyboard_source.split('void openTool(String name)', 1)[1].split('void refreshTools(', 1)[0]
check('toolbar.removeAllViews' not in tool_body and 'row(toolbar' not in tool_body
      and 'activeIcon = toolbar.findViewWithTag(name)' in tool_body and 'tintTool(activeIcon, true)' in tool_body
      and 'if (keyboard != null && activeTool == null)' in service_source
      and 'TextPanel.Action.BACK' not in tool_body,
      "工具共用原工具栏，高亮当前图标且无剪贴板返回键")
icons = keyboard_source.split('private void tool(', 1)[1].split('\n    }', 1)[0]
key_feedback = (src / 'KeyFeedback.java').read_text()
check('tooltip' not in keyboard_source.lower() and 'bindTap(icon)' in icons and 'target.setHapticFeedbackEnabled(false)' in key_feedback
      and 'if (movable) top.bind(icon, icon, action)' in icons and 'handle.setOnLongClickListener' in editor_source
      and 'icon.setContentDescription(' in icons and 'if (!v.isAttachedToWindow()) return;' in icons
      and 'if (editorGrid == null) listener.key(movable ? "快捷/" + action : action)' in icons
      and 'else if ("收起".equals(action)) listener.key("工具返回")' in icons
      and 'else if (!InputSettings.Tools.required(action)) new InputSettings.Tools(settings).remove(action)' in icons
      and icons.count('listener.key(') == 2, "短按检查窗口，工具库内只处理完成和移除，长按绑定排序")
drag = editor_source.split('boolean dispatchTouchEvent(', 1)[1].split('private void preview()', 1)[0]
check(drag.count('move((String)') == 1 and drag.index('if (action == MotionEvent.ACTION_UP && from >= 0)') < drag.index('move((String)')
      and 'ACTION_POINTER_DOWN' in drag and 'ACTION_CANCEL' in drag and 'cancel();' in drag
      and all(part in editor_source for part in ('Tools.previewSlot(', 'shift(dragged,', 'postOnAnimation(autoScroll)',
          'removeCallbacks(autoScroll)', 'onDetachedFromWindow() { cancel();', 'if (!focused) cancel();')),
      '拖动实时让位、靠边滚动，松手才保存，多指、取消、失焦和移除复位')
check(all(part in editor_source for part in ('landing.draw(canvas)', 'highlight(slot, false)', 'highlight(saved, true)',
      'if (to != previousSlot)', 'slide.translationX(', 'slide.translationY(', 'slot.animate().cancel()',
      'slot.getForeground() == ring', 'KeyFeedback.vibrate(dragged, InputSettings.VIBRATION.read(settings)'))
      and all(part not in editor_source for part in ('Toast', '已移到', '长按图标拖动排序')),
      '调序落点框、换位动画、按偏好震动、保存高亮和复位，不显示位次或提示')
check('keyboard.refreshTools(activeTool)' in service_source and 'if (toolsTitle == null) return;' in keyboard_source
      and 'idleTools(toolsTitle, true, active)' in keyboard_source and 'top.findViewWithTag(active)' in idle_tools
      and 'new InputSettings.Tools(settings).visible().contains(name)' in service_source,
      '设置改变只刷新空闲图标和高亮，分发时复核当前可见入口')
clips = tool_body.split('void showTexts(', 1)[1].split('void showSelection(', 1)[0]
texts = clips.split('private final class TextPress', 1)[0]
check('row(toolBody' not in texts and 'header' not in texts and '清空' not in texts
      and 'panelButton(' not in keyboard_source and 'TextPanel.Action.CLEAR' not in keyboard_source + service_source
      and not re.search(r'\bCLEAR\b', (src / 'TextPanel.java').read_text()),
      "常用语和剪贴板不再创建标题行、面板内清空按钮或清空动作")
check(texts.count('rows.addView(') == 2 and 'rows.addView(s.text(hint,' in texts and 'rows.addView(line,' in texts
      and 'row(rows,' not in texts and '⋯' not in texts and 'triangle(' not in texts,
      "滚动列表只有空态提示或条目，无行内操作和角标")
check('view.addView(toolBody, MATCH_PARENT, toolHeight())' in tool_body
      and 'return 4 * height + pad.getPaddingTop() + pad.getPaddingBottom();' in tool_body
      and 'toolBody.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1))' in texts
      and 'scroll.setFillViewport(true)' in texts and 'scroll.addView(rows, MATCH_PARENT, WRAP_CONTENT)' in texts,
      "面板保持原高度，剪贴板滚动区占满，常用语为底部新增入口留位")
check('if (!panel.clipboard && canEdit) {' in texts and '＋ 新增常用语' in texts
      and 'actions.click(panel, TextPanel.Action.ADD, -1)' in texts and 'add.setEnabled(room)' in texts
      and texts.index('toolBody.addView(add, params)') < texts.index('if (panel.size() == 0)'),
      "仅常用语面板有固定新增入口，空列表也可用，达到上限禁用")
check('rows.setPadding(0, pad.getPaddingTop(), 0, pad.getPaddingBottom())' in texts
      and 'rows.setGravity(Gravity.TOP)' in texts and 'rows.setGravity(Gravity.CENTER_VERTICAL)' in texts
      and '暂无剪贴板记录，复制文本后在此查看' in texts and '暂无常用语，点下方新增' in texts,
      "列表上下沿用键盘留白，有条目时靠顶，空态居中并标明面板名")
check('String paneTitle = panel.clipboard ? "剪贴板" : "常用语"' in texts
      and re.search(r'if \(android\.os\.Build\.VERSION\.SDK_INT >= 28\)\s*scroll\.setAccessibilityPaneTitle\(paneTitle\);'
                    r'\s*else\s*scroll\.setContentDescription\(paneTitle\);', texts),
      "滚动区在 API 28 起设置无障碍窗格名，24–27 用内容描述")
clip_info = guide_source.split("String CLIPBOARD_INFO =", 1)[1].split(";", 1)[0]
check('在工具菜单点「清除剪贴板历史」并确认' in clip_info and '删除或清空全部历史' not in clip_info,
      "剪贴板说明将清空历史指向工具菜单二次确认")
panel_model = (src / 'TextPanel.java').read_text()
check(all(part in texts for part in ('rows.addView(line, MATCH_PARENT, s.dp(58))', 'text.setMaxLines(2)',
      'text.setEllipsize(android.text.TextUtils.TruncateAt.END)', 'line.addView(text, MATCH_PARENT, MATCH_PARENT)'))
      and texts.count('line.addView(') == 1, '剪贴板和常用语每行只有两行省略的全宽文字')
check('TextPanel.Action.SELECT, index' in texts and 'TextPanel.Action.MENU, index' in texts
      and 'text.setOnLongClickListener' in texts and 'KeyFeedback.vibrate(v, InputSettings.VIBRATION.read(settings)' in texts,
      '短按上屏，长按按已有震动档位打开菜单')
check(all(part in clips for part in ('ViewConfiguration.getLongPressTimeout()', 'getScaledTouchSlop()',
      'press.move(', 'text.performLongClick()', 'v.removeCallbacks(hold)', 'ACTION_UP && singleTouch && press.consume()')),
      '手势按系统长按时限和移动阈值执行，抬手仅处理未消费触摸')
check('new Action[]{Action.EXTRACT, Action.EDIT, Action.DELETE}' in panel_model and 'Action.PIN' not in clips
      and 'Action.COPY' not in clips and 'new PopupMenu(s.context, anchor)' in clips,
      '剪贴板系统菜单含智能提取、编辑和删除')
check('String preview = panel.label(i)' in texts and 'text.setContentDescription(preview' in texts
      and 'ClipExtractor.sensitive(value)' not in panel_model and 'panel.results.isEmpty()' in clips
      and '未提取到可用内容' in clips and 'TextPanel.Action.INSERT, index, result' in clips,
      '剪贴板朗读共用原文预览，提取有空态并按快照下标选择结果')
check('for (String symbol : quickSymbols)' in associations_bar and '"联想/" + symbol' in associations_bar
      and 'toggle("标点和 emoji 联想", InputSettings.QUICK_SYMBOLS)' in guide_source,
      '横滚栏追加可点选标点和 emoji，设置有独立开关')
check('new Action[]{Action.EDIT, Action.UP, Action.DOWN, Action.DELETE}' in panel_model
      and 'button.setEnabled(panel.enabled(action))' in clips and 'menu.update(x, y, width, height)' in clips
      and 'menu.setOnDismissListener' in clips and 'phraseMenu.setOutsideTouchable(true)' in clips,
      '常用语四项浮窗支持边界禁用、移动跟随及外部关闭')
check('new Action[]{Action.CONFIRM_DELETE, Action.CLOSE}' in panel_model
      and 'source.confirmingDelete' in service_source and 'panel = source.confirmDelete()' in service_source,
      '剪贴板和常用语共用二次确认菜单')
check('if (c.ready())' in bar and 'c.pendingText()' in bar and 'composition.undoStage()' in service_source
      and 'composition.stage(committed, consumed, english, selection);' in service_source, '未完成时支持退段，拒收后可重试整句')
check('new Size("learning_threshold", 1, 1, 10)' in settings_source
      and 'WordFrequency.selectionKey(' in service_source, '默认一次生效，中文上屏绑定原始按键串')
check(all(token in clips for token in ('new EditText(s.context)', 'TYPE_TEXT_FLAG_MULTI_LINE',
      'field.setShowSoftInputOnFocus(false)', 'field.setText(text)', 'field.setSelection(field.length())',
      'view.addView(editor, 0', 'field.onCreateInputConnection(new EditorInfo())', 'finish.accept(null)',
      'finish.accept(field.getText().toString())', 'void feedback(String message) { deleteHint(message); }'))
      and 'AlertDialog' not in clips and 'editing == null ? getCurrentInputConnection() : localConnection' in service_source,
      "键盘内多行原文、光标末尾、本地输入连接与保存取消，无系统弹窗")
input_page = guide_source.split('private void inputSettings() {')[1].split('\n    }', 1)[0]
vibration_row = guide_source.split('private void vibrationRow() {')[1].split('\n    }', 1)[0]
check('vibrationRow();' in input_page and 'toggle("按键声音", InputSettings.SOUND)' in input_page
      and all(token in vibration_row for token in ('"按键震动"', '"关", "轻", "标准", "强"', 'settingRow(vibration, control,',
          'slider.setMax(labels.length - 1)', 'value.setText(labels[', 'if (!fromUser) return;', 'preview.change(', 'preview.finish(',
          'KeyFeedback.vibrate(bar,')),
      '输入设置含震动档位、用户滑动预览及独立声音开关')
feedback_source = (src / 'AndroidFeedback.java').read_text()
check('performHapticFeedback(' in key_feedback
      and all(part in key_feedback for part in ('VibrationEffect.createOneShot', 'STRONG_DURATION_MS',
          'STRONG_AMPLITUDE', 'Vibrator', 'Build.VERSION.SDK_INT < 26'))
      and 'FLAG_IGNORE_GLOBAL_SETTING' not in feedback_source + key_feedback
      and 'new Size("key_vibration", 100, 0, 100)' in settings_source,
      '轻与标准档用系统预设，强档用缓存的自定义短震动，默认强档且不改系统全局开关')
check('sizeMenu("强档振幅", InputSettings.STRONG_AMPLITUDE' in input_page
      and 'new Size("strong_amplitude", 255, 1, 255, false)' in settings_source
      and 'InputSettings.STRONG_AMPLITUDE.read(settings)' in key_feedback
      and 'KeyFeedback.vibrate(bar, strength, settings)' in vibration_row,
      '强档振幅设置、预览与实际按键共用同一设置')
check('上滑退格键清空全部正文' in guide_source and '上滑清空全部' in keyboard_source,
      '使用说明与退格键无障碍文案均说明整段清空')
check('InputSettings.SOUND.read(settings)' in key_feedback and all(part in feedback_source for part in ('RINGER_MODE_SILENT',
          'RINGER_MODE_VIBRATE', 'INTERRUPTION_FILTER_NONE', 'playSoundEffect(effect, -1.0f)'))
      and 'requestAudioFocus' not in feedback_source and 'postDelayed' not in feedback_source,
      '系统音使用双参数接口，遵守静音、震动和完全勿扰，不抢焦点或排队播放')
check('feedback.bind(target, effect, gesture)' in keyboard_source
      and 'target.setSoundEffectsEnabled(false)' in key_feedback
      and 'bindPress(back, keyEffect(action),' in keyboard_source
      and 'if (choice != null) feedback.sound(FX_KEYPRESS_STANDARD)' in keyboard_source
      and 'feedback.bindStrip(key)' in strip_binding and 'feedback.sound(FX_KEYPRESS_STANDARD)' in strip_binding
      and 'key.setOnTouchListener(null)' not in strip_binding and 'feedback.press(' not in keyboard_source,
      '普通键和滑选键都在按下时震动，滑选确认时只播声音')
check('if (size == InputSettings.ROW_HEIGHT || size == InputSettings.CANDIDATE_HEIGHT)' in guide_source,
      '候选栏与键盘行高共用数值填写框和实时预览')
height_dialog = guide_source.split('if (size == InputSettings.ROW_HEIGHT || size == InputSettings.CANDIDATE_HEIGHT) {', 1)[1].split('AlertDialog.Builder builder', 1)[0]
check(all(part in height_dialog for part in ('number.addTextChangedListener', 'afterTextChanged(Editable text)',
      'size.editHeight(settings, text.toString(), false)', 'size.editHeight(settings, input, true)',
      'number.setOnFocusChangeListener', 'live.setOnDismissListener', 'number.requestFocus()', 'showSoftInput(number,'))
      and '保存' not in height_dialog and 'InputSettings.ROW_HEIGHT.key.equals(key)' in service_source,
      '设置页行高获焦弹键盘、逐次编辑实时应用，失焦或关闭回填钳制值，服务监听同一设置')
check('Intent.ACTION_APPLICATION_PREFERENCES.equals(getIntent().getAction())' in guide_source
      and 'Intent.ACTION_APPLICATION_PREFERENCES.equals(intent.getAction())' in guide_source
      and 'open(Screen.INPUT)' in guide_source and 'open(Screen.SYMBOLS)' in guide_source
      and 'EXTRA_SYMBOL_TAB' in guide_source and 'new Intent(this, GuideActivity.class)' in service_source
      and 'Intent.FLAG_ACTIVITY_NEW_TASK' in service_source, '设置入口新建或复用应用任务都直达输入设置')
check(keyboard_source.count('pad.addView(board, MATCH_PARENT, height * PinyinGrid.ROWS)') == 3
      and 'pad.addView(scroll, MATCH_PARENT, 3 * height)' in keyboard_source and 'row(pad, height)' in keyboard_source
      and 'int collapsedHeight = s.dp(candidateHeightDp)' in keyboard_source
      and 'panel.height = toolHeight()' in keyboard_source and 'view.addView(toolBody, MATCH_PARENT, toolHeight())' in keyboard_source,
      '中英数字与符号均按四行布局，工具面板实时等高，候选栏高度独立')
height_panel = keyboard_source.split('void showHeightPanel(', 1)[1].split('void showOverview()', 1)[0]
check(all(part in height_panel for part in ('"12345", "67890"', '"填写"', '"完成"', '"删除"', '"恢复默认"',
      '"返回"', '"−"', '"+"', 'bindRepeat(button, key)', '"行高/" + action'))
      and 'InputConnection' not in height_panel, '调节面板含本地数字区、加减连发、完成、返回及恢复默认')
check(all(item in input_page for item in ('toggle("删错恢复拼音", InputSettings.RESTORE_PINYIN)',
      'toggle("算式自动计算", InputSettings.AUTO_CALCULATE)',
      'toggle("句首自动大写", InputSettings.UPPER)', 'sizeMenu("键盘行高", InputSettings.ROW_HEIGHT',
      'sizeMenu("候选字号", InputSettings.CANDIDATE_SIZE')) and 'case INPUT: inputSettings();' in guide_source,
      '尺寸和输入开关都在输入设置二级页')
check(re.search(r'sizeMenu\("键盘行高", InputSettings.ROW_HEIGHT, null\);\s*sizeMenu\("候选栏高度", InputSettings.CANDIDATE_HEIGHT,', input_page)
      and 'InputSettings.CANDIDATE_HEIGHT.read(settings)' in keyboard_source,
      '候选栏高度紧接键盘行高，布局预览重读同一偏好')
check(all(item in learning_panel for item in ('toggle("自动学习总开关", InputSettings.LEARNING)',
      'toggle("学习词靠前", InputSettings.PROMOTIONS', 'InputSettings.limit(settings) > 0', 'InputSettings.saveLimit(settings, checked ? String.valueOf(InputSettings.PROMOTIONS.fallback) : "0")', 'sizeMenu("满几次生效", InputSettings.THRESHOLD'))
      and 'setRawInputType(android.text.InputType.TYPE_CLASS_NUMBER)' in guide_source
      and 'size.save(settings, number.getText().toString())' in guide_source
      and 'number.setText(String.valueOf(size.read(settings)))' in guide_source and 'number.setError(' in guide_source,
      '学习开关、靠前开关、生效门槛同页，数值复用预填、原文校验及报错')
check('settingRow(setting, control,' in guide_source and 'settingRow(size, control,' in guide_source
      and 'reset.setVisibility(item.modified(settings) ? View.VISIBLE : View.GONE)' in guide_source
      and re.search(r'item.reset\(settings\);\s*refresh.run\(\);', guide_source)
      and 'setNeutralButton("恢复默认"' not in guide_source and 'reset' not in learning_panel,
      '开关和数字行共用非默认才显示的单项恢复入口，点后只刷新本行')
check('恢复全部默认设置' in input_page and '包括9键和数字两列侧边栏符号' in input_page
      and 'InputSettings.resetAll(settings, which == DialogInterface.BUTTON_POSITIVE)' in input_page
      and '.setNegativeButton("取消", answer)' in input_page and '.setPositiveButton("恢复默认", answer)' in input_page
      and 'editor.remove(setting.key)' in settings_source and 'editor.remove(TOOLBAR)' in settings_source
      and 'editor.clear()' not in settings_source,
      '二级页全局恢复只在确认后移除设置白名单，取消不写入')
sizes = keyboard_source.split('boolean updateSizes(', 1)[1].split('\n    }', 1)[0]
check('Configuration.ORIENTATION_LANDSCAPE' in sizes and 'wide = landscape;' in sizes
      and keyboard_source.count('boolean compact = wide;') == 3 and 'height < s.dp(50)' not in keyboard_source
      and 'candidateHeightDp != barDp' in sizes and 'candidateHeightDp = barDp;' in sizes
      and 'view.removeView(expandedBody)' in sizes and 'buildExpandedPanel();' in sizes,
      "只按屏幕方向选键面字号，行高或候选栏高度变化同步重建展开区")
check('candidateSp = sizeSp;' in sizes and 'expandedSp = InputSettings.expandedSp(sizeSp)' in sizes
      and 's.text(word, expandedSp, first ? s.accent() : s.ink())' in keyboard_source
      and len(re.findall(r'\b(?:candidateSp|expandedSp)\s*=(?!=)', keyboard_source)) == 2,
      "折叠、展开字号取自设置与同比值，不随候选数量改变")
check(all(token in tool_body for token in ('direction(disk, "' + k + '"' for k in '上下左右'))
      and all(token in tool_body for token in ('bindRepeat(arrow, "选择/" + action)', 'editButton(first, "粘贴")', 'eraseKey("选择/退格")',
          'editButton(second, "复制")', 'editButton(second, "剪贴板")', 'editButton(third, "剪切")', 'editButton(third, "空格")',
          '"开头", "句首", "句尾", "结尾", "全选", "回车"', 'selectionToggle.setSelected(extending)',
          'enableSelectionAction(copyButton, selected)', 'enableSelectionAction(cutButton, selected)',
          'button.setEnabled(enabled)', 'button.setClickable(enabled)', 'enabled ? s.ink() : s.muted()')),
      "选择圆盘、右侧三行与底行布局完整，方向连发，复制剪切根据选区禁用并变灰")
box_source = Path("app/src/app/jiugong/ime/CandidateBox.java").read_text()
panel = keyboard_source.split('private void buildExpandedPanel()', 1)[1].split('private void showPanel', 1)[0]
refill = keyboard_source.split('if (expanded) {\n            expandedPosition.save(', 1)[1].split('candidates.refill(', 1)[0]
flow_source = (src / "CandidateFlow.java").read_text()
for section, creation, title in ((folded, 'TextView v = label(list, visibleWords[i], candidateSp,', '折叠'),
                                 (refill, 'TextView v = s.text(word, expandedSp,', '展开')):
    binding = section.split(creation, 1)[1]
    check('guardBounds(v);' in binding and all(token not in binding for token in
          ('fitRow(', 'fitLabel(', 'setTextSize(', 'setTextScaleX(', 'setAutoSize')),
          title + "候选保留越界取消，不在设置字号后按高度或数量二次缩小")
check('v.setSingleLine();' in refill and 'v.setSingleLine();' in keyboard_source.split('private TextView label(', 1)[1].split('return v;', 1)[0]
      and all(token not in reading_source + flow_source for token in ('setTextSize(', 'setTextScaleX(', 'setAutoSize')),
      "两种候选保持单行，横滚与展开容器仅测量排布、不重写字号")
# Keep the unchanged panel shell and scroll restoration frozen independently of content layout.
metrics = (src / "StripMetrics.java").read_bytes()
scrolling = metrics[metrics.index(b'static int end('):].split(b'static boolean ellipsis(', 1)[0].rstrip() + metrics[metrics.index(b'static final class Gesture'):]
left_panel = panel[panel.index('        expandedSide = '):panel.index('        expandedBody.addView(right, rightParams)')]
shell = panel.replace('\n' + left_panel, '')
delete_reference = '        expandedDelete = (DeleteKey) back;\n'
check(shell.count(delete_reference) == 1 and 'ImageView back = eraseKey();\n' + delete_reference in shell
      and 'if (expandedDelete != null) expandedDelete.describe();' in erase,
      "展开浮键复用手势退格键，开关变化同步更新无障碍提示")
shell = shell.replace(delete_reference, '', 1)
check('s.dp(KeyboardGrid.toolbarDp(wide, candidateHeightDp))' in shell, "展开区按实际工具栏高度补足，切换时总高度不变")
shell = shell.replace('s.dp(KeyboardGrid.toolbarDp(wide, candidateHeightDp))', 's.dp(CandidateBox.COLLAPSED_HEIGHT_DP)')
check(hashlib.sha256(shell.encode() + scrolling).hexdigest() == "819fdf0a238a62148169850a314c6419a0cd0ea484550ee80cc10e9082d0638c"
      and panel.count('new ScrollView(') == 1 and 'ScrollView(' not in refill,
      "展开外框、滚动保位与浮键保持原样，右侧单一滚动容器")
check('EXPANDED_ROW_DP = 44;' in box_source
      and 'int lineHeight = s.dp(CandidateBox.EXPANDED_ROW_DP)' in panel
      and 'new CandidateFlow(s, lineHeight)' in panel
      and 'expanded ? CandidateBox.EXPANDED_HEADER_DP : CandidateBox.pinyinRowDp(candidateHeightDp)' in keyboard_source,
      "展开候选独立使用 44dp 行高")
check('pad.setVisibility(expanded ? View.GONE : View.VISIBLE)' in keyboard_source
      and 'expandedBody.setVisibility(expanded ? View.VISIBLE : View.GONE)' in keyboard_source
      and 'expandedScroll = new ScrollView' in panel and 'expandedScroll.addView(flow, MATCH_PARENT, WRAP_CONTENT)' in panel
      and 'listener.key("候选切换")' in keyboard_source and 'keyboard.toggleCandidates()' in service_source
      and 'candidateBox.toggle()' in keyboard_source and 'HorizontalScrollView' in keyboard_source,
      "展开替换键盘，箭头切换展开纵滚和折叠横滚")
check('CandidateBox.expandedBodyHeight(height, pad.getPaddingTop() + pad.getPaddingBottom(),' in panel
      and 'int viewport = CandidateBox.expandedViewport(bodyHeight, lineHeight)' in panel
      and 'rightParams.bottomMargin = Math.min(bottomPadding, bodyHeight - viewport)' in panel
      and 'right.addView(expandedScroll, MATCH_PARENT, viewport)' in panel
      and panel.count('row(') == 1 and panel.count('expandedBody.addView(') == 2
      and 'new Space(' not in panel and 'erase(bottom' not in panel,
      "展开主体按全高取整，右区不扣键高、无底部删除行和空白间隔")
check('sideParams = new LinearLayout.LayoutParams(0, MATCH_PARENT, 0.82f)' in left_panel
      and 'rightParams = new LinearLayout.LayoutParams(0, MATCH_PARENT, 3.82f)' in panel
      and 'left.addView(expandedSide.scroll, MATCH_PARENT, syllableHeight)' in left_panel
      and 'returnParams = new LinearLayout.LayoutParams(MATCH_PARENT, eraseParams.height)' in left_panel
      and not any(token in left_panel for token in ('eraseParams.width', 'ERASE_WIDTH_DP', 'sideParams.width',
                  'returnParams.width', 'returnParams.leftMargin', 'returnParams.rightMargin', 'returnParams.setMargins(')),
      "展开左右列保持原 0.82:3.82 权重，返回与音节视口同列齐边，不借用退格宽度")
check('expandedBody.setGravity(Gravity.TOP)' in panel and 'int bottomPadding = s.dp(4)' in panel
      and 'expandedBody.setPadding(s.dp(3), 0, s.dp(3), 0)' in panel
      and 'LinearLayout left = column()' in left_panel and 'expandedBody.addView(left, sideParams)' in left_panel
      and 'sideParams.setMargins(margin, margin, margin, rightParams.bottomMargin)' in left_panel
      and 'bodyHeight - sideParams.topMargin - sideParams.bottomMargin' in left_panel
      and 'CandidateBox.syllableViewport(columnHeight, eraseParams.height, eraseParams.bottomMargin)' in left_panel
      and 'returnParams.topMargin = returnParams.bottomMargin = eraseParams.bottomMargin' in left_panel
      and left_panel.count('left.addView(') == 2
      and left_panel.index('left.addView(expandedSide.scroll, MATCH_PARENT, syllableHeight)')
          < left_panel.index('left.addView(returnKey, returnParams)'),
      "展开左列先放音节滚动区，底部独立固定返回键，高度与底边沿用右侧退格几何")
check('fitted("返回", KeyboardGrid.LABEL_SP, s.ink())' in left_panel
      and 'bindKey(returnKey, s.alt(), "候选切换")' in left_panel
      and 'arrow.setBackground(s.key(candidateBox.expanded() ? s.alt() : 0, 9))' in keyboard_source
      and 'arrow.setOnClickListener(v -> listener.key("候选切换"))' in keyboard_source
      and '(expanded ? expandedSide : side).update(c)' in bar
      and 'setItems(false, c.stripOptions(), c.lockedCount(), c.fullyLocked())' in keyboard_source
      and 'chosen ? "解锁/" + index : "音/" + value' in side_bind,
      "展开返回与收起箭头共用功能底色和切换动作，保留候选音节、选音和取消")
check('FrameLayout right = new FrameLayout(s.context)' in panel and 'expandedBody.addView(right, rightParams)' in panel
      and panel.count('right.addView(') == 2
      and panel.index('right.addView(expandedScroll') < panel.index('right.addView(back, eraseParams)')
      and 'FrameLayout.LayoutParams eraseParams = new FrameLayout.LayoutParams(' in panel
      and 's.dp(CandidateBox.ERASE_WIDTH_DP), s.dp(CandidateBox.ERASE_HEIGHT_DP)' in panel
      and 'Gravity.RIGHT | Gravity.BOTTOM' in panel
      and 'eraseParams.rightMargin = eraseParams.bottomMargin = s.dp(CandidateBox.ERASE_MARGIN_DP)' in panel,
      "右区仅两层，完整滚动区上方叠放右下浮动退格键")
check(keyboard_source.count('buildExpandedPanel();') == 1 and 'buildExpandedPanel();' in sizes.split('if (resize) {', 1)[1]
      and 'ImageView back = eraseKey()' in panel and 'bindKey(back, s.alt(), "退格")' in panel
      and 'v.setBackground(s.key(bg, 10))' in keyboard_source and 'v.setElevation(s.dp(1))' in keyboard_source
      and 'back.setOnLongClickListener' in erase and 'repeat.longPress(v, action)' in erase
      and 'flow.removeAllViews()' in refill and 'expandedBody.remove' not in keyboard_source
      and 'eraseKey(' not in refill and 'expandedScroll.remove' not in keyboard_source,
      "初次布局或行高变化时挂常驻浮键，沿用圆角、alt 底色、投影和长按连删，刷新仅重填候选")
check('flow.setPadding(0, 0, 0, eraseParams.height + eraseParams.bottomMargin)' in panel
      and 'resolveSize(rows * lineHeight + getPaddingBottom(), heightSpec)' in flow_source
      and 'expandedScroll.setPadding(' not in keyboard_source
      and 'StripMetrics.end(flow.getHeight(), expandedScroll.getHeight())' in refill
      and 'StripMetrics.end(flow.getHeight(), getHeight())' in panel,
      "浮键高度加下边距计入滚动内容，保位和末端范围均包含内衬")
check('CandidatePanel.project(c, visibleWords, more, pins)' in refill
      and 'for (CandidatePanel.Item item : expandedItems)' in refill
      and 'v.setOnClickListener(button -> listener.key(item.action()))' in refill and 'bindPin(v, word, pins, more)' in refill
      and 'chinese = InputPolicy.chineseAllowed(type)' in service_source
      and 'if (chinese && mode == Mode.PINYIN && !composition.empty() && !composition.isLiteral()' in service_source
      and 'item.action().equals(k)' in service_source and 'commitCandidate(item.word, Pick.TAP, item.end)' in service_source
      and 'expanded.extraEnds.containsKey(word)' in service_source and 'else commitCandidate(word, Pick.TAP, 0)' in service_source,
      "展开分层绑定词面与消费位置，保留长按、直输框限制及补查校验")
check('CandidateBox.Flow' in flow_source and 'child.getMeasuredWidth()' in flow_source
      and 'CandidateBox.MIN_WORD_DP' in keyboard_source and 'MeasureSpec.AT_MOST' in flow_source and 'MeasureSpec.makeMeasureSpec(flow.width, MeasureSpec.EXACTLY)' in flow_source
      and 'CandidateBox.kind(word)' in refill and 'v.setBackground(s.key(0, 9))' in refill
      and 'v.setGravity(Gravity.CENTER)' in style_source and 's.accent() : s.ink()' in refill,
      "候选按实宽连续排布，常用语整行，文本居中与首选彩色保留")
draw = flow_source.split('protected void dispatchDraw(Canvas canvas)', 1)[1]
check('right.setBackgroundColor(s.keySurface())' in panel
      and 'stripe.setColor(s.candidateStripe())' in flow_source
      and 'int candidateStripe() { return colors.candidateStripe; }' in style_source
      and 'int candidateDivider() { return colors.candidateDivider; }' in style_source
      and 'divider.setColor(s.candidateDivider())' in flow_source
      and 'dividerWidth = Math.max(1, Math.round(getResources().getDisplayMetrics().density * 0.5f))' in flow_source
      and 'v.setBackground(s.key(0, 9))' in refill and 'state_pressed' in style_source
      and draw.index('cell.y + lineHeight, stripe)') < draw.index('super.dispatchDraw(canvas)') < draw.index('bottom, divider)')
      and 'cell.alternate = flow.alternate' in flow_source and 'getScrollY' not in draw,
      "候选保留按压态，子项之后按当前主题覆盖约半 dp 的边线")
check('for (int i = 0; i < getChildCount(); i++)' in draw and 'if (!child.isClickable()) continue' in draw
      and 'int right = child.getRight(), bottom = child.getBottom()' in draw
      and 'canvas.drawRect(right - dividerWidth, child.getTop(), right, bottom, divider)' in draw
      and draw.count('canvas.draw') == 3 and draw.count('for (') == 2,
      "每块候选只沿实测右缘画一条竖线，宽词不在内部划列，跳过状态文字")
check('cell.x = flow.left' in flow_source and 'cell.y = flow.row * lineHeight' in flow_source
      and 'child.layout(cell.x, cell.y, cell.x + child.getMeasuredWidth(), cell.y + child.getMeasuredHeight())' in flow_source
      and 'child.measure(exactWidth, itemHeight)' in flow_source
      and 'if (cell.kind != CandidateBox.Kind.PHRASE) child.measure(itemWidth, itemHeight)' in flow_source
      and 'flow.place(child.getMeasuredWidth(), cell.kind)' in flow_source
      and 'if (child.getLeft() == 0)' in draw
      and 'canvas.drawRect(0, bottom - dividerWidth, getWidth(), bottom, divider)' in draw,
      "各行首块触发贯穿右区的下边线，换组及末行不满宽也绘制")
check(keyboard_source.index('lower.addView(abbreviationStrip, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1))')
      < keyboard_source.index('lower.addView(candidates, new LinearLayout.LayoutParams(0, MATCH_PARENT, 1))')
      and 'label.setMaxWidth(limit)' in reading_source and 'CandidateBox.previewWidth(' in reading_source
      and 'label.setMaxLines(expanded ? 2 : 1)' in keyboard_source
      and 'label.setEllipsize(android.text.TextUtils.TruncateAt.END)' in keyboard_source
      and refill.index('flow.add(abbreviation(') < refill.index('for (CandidatePanel.Item item : expandedItems)')
      and 'CandidateBox.Kind.PHRASE' in flow_source and '2 * lineHeight' in flow_source,
      "缩写独立限宽横滚保留正常首选，展开置顶整行最多两行并省略")
vector = ET.parse("app/res/drawable/candidate_arrow.xml").getroot()
android = '{http://schemas.android.com/apk/res/android}'
path = vector.find("path")
coords = list(map(float, re.findall(r'[0-9.]+', path.get(android + 'pathData'))))
x1, y1, x2, y2, x3, y3 = coords
width, depth = x3 - x1, y2 - y1
angle = math.degrees(2 * math.atan(width / (2 * depth)))
packaged_vector = dump("xmltree", "--file", "res/drawable/candidate_arrow.xml")
check(path.get(android + 'pathData') in packaged_vector and y1 == y3 and (x1 + x3) / 2 == x2 and depth > 0 and abs(angle - 100) < 1
      and path.get(android + 'strokeWidth') and 'R.drawable.candidate_arrow' in keyboard_source
      and 'setRotation(candidateBox.expanded() ? 180f : 0f)' in keyboard_source,
      f"上下共用矢量折线 {width:g}×{depth:g}，顶角 {angle:.2f}°")
shift_paths = []
for state in ('lower', 'upper', 'locked'):
    name = 'shift_' + state
    resource = 'res/drawable/' + name + '.xml'
    arrow = ET.parse('app/' + resource).getroot().find('path')
    shape = arrow.get(android + 'pathData')
    check('R.drawable.' + name in english and shape in dump("xmltree", "--file", resource),
          "英文大小写向上箭头已打包 " + state)
    shift_paths.append(arrow)
check(shift_paths[0].get(android + 'strokeWidth') and shift_paths[0].get(android + 'fillColor') == '#00000000'
      and shift_paths[1].get(android + 'fillColor') != shift_paths[0].get(android + 'fillColor')
      and shift_paths[2].get(android + 'pathData').count('M') == 2
      and 'locked ? R.drawable.shift_locked : upper ? R.drawable.shift_upper : R.drawable.shift_lower' in english,
      "小写空心、一次大写实心、锁定带横线，图标绑定三种状态")
check('NavigationPadding.resolveBottom' in keyboard_source and 'getSystemWindowInsetBottom()' in keyboard_source,
      "导航栏边衬继续应用在两种面板外层")
check('if (k.startsWith("符号/"))' in service_source
      and 'RecentSymbols.record' in service_source and 'switchMode(symbolReturnMode)' in service_source
      and 'symbolReturnMode = mode' in service_source and 's.alt(), "符号"' in numbers,
      "符号选后回原模式，最近记录和数字页符号入口保留")
with zipfile.ZipFile(apk) as z, apk.open("rb") as raw:
    names = z.namelist()
    dex = z.read("classes.dex")
    check(all(x.encode() in dex for x in ("智能提取", "未提取到可用内容", "验证码直接显示原文",
                                          "标点和 emoji 联想", "收起联想", "quick_symbols")),
          "成品含提取菜单、明文提示、空态、联想开关和收起操作")
    table = z.read("assets/english.tsv")
    check(table == Path("engine/data/english.tsv").read_bytes(), "成品英文词表与源表逐字节相同")
    rows_en = table.decode("ascii").splitlines()
    check(len(rows_en) >= 10000 and all(re.fullmatch(r"[a-zA-Z]{2,32}\t[1-9][0-9]*(?:\tnew)?", row) for row in rows_en),
          "英文表至少一万行，词形和正整数词频合法")
    frequencies_en = {w: int(n) for w, n, *_ in (row.split("\t") for row in rows_en)}
    old_en = ''.join(f'{w.lower()}\t{n}\n' for w, n, *flag in (row.split("\t") for row in rows_en) if not flag)
    check(hashlib.sha256(old_en.encode('ascii')).hexdigest() ==
          'b71014b00c237c23cfad0ba866fafba3171b1b73144d88b348302815b34870af',
          "剔除新增词后，原 10094 词的小写、权重及顺序逐字节不变")
    forms = {word for line in Path('engine/provenance/english-case.txt').read_text().splitlines()
             if line and not line.startswith('#') for word in line.split()[1:]}
    check(200 <= len(forms) <= 700 and {w for w in frequencies_en if not w.islower()} == forms
          and len({w.lower() for w in frequencies_en}) == len(rows_en)
          and {'AMD', 'CPU', 'GPU', 'USB', 'AI', 'OK', 'WiFi', 'iPhone', 'Android', 'Google', 'DeepSeek',
               'Monday', 'January', 'English', 'China', 'Beijing', 'Alice'} <= forms,
          "大小写表与包内词形一致，每个小写键一组，覆盖缩写、品牌、日历、地名、人名")
    check(len(frequencies_en) == len(rows_en) and list(frequencies_en.values()) ==
          sorted(frequencies_en.values(), reverse=True) and {"hello", "milk", "test"} <= frequencies_en.keys(),
          "英文词条唯一、词频降序且含回放样词")
    check('toggle("九键英文候选", InputSettings.ENGLISH)' in input_page
          and 'new Flag("t9_english", true)' in settings_source and b"t9_english" in dex
          and "九键英文候选".encode() in dex and b"english.tsv" in dex, "九键英文开关默认开，入口与资源名入包")
    check('toggle("全拼长句补充候选", InputSettings.BEAM)' in input_page
          and 'new Flag("full_sentence_beam", true)' in settings_source and b"full_sentence_beam" in dex
          and "全拼长句补充候选".encode() in dex and b"beam.bin" in dex, "全拼长句补位默认开启，设置开关和模型路径入包")
    check('toggle("拼装候选智能排序", InputSettings.NEURAL)' in input_page
          and 'new Flag("neural_rerank", true)' in settings_source and b"neural_rerank" in dex
          and "拼装候选智能排序".encode() in dex and b"sentence-model.safetensors" in dex,
          "智能排序默认开启，开关和离线模型路径入包")
    weights = "assets/sentence-model.safetensors"
    check(z.getinfo(weights).compress_type == zipfile.ZIP_DEFLATED
          and hashlib.sha256(z.read(weights)).hexdigest() ==
          "86ac529510cb3b4968a5e6ade83ec8080f5b34a0a681e75c362accbbd387d1c1",
          "随包 4M 原始权重及语料署名逐字节校验")
    check(all(z.read("assets/licenses/chinese-ime-lm-"+name) ==
              (Path("build/iter16/source")/name).read_bytes() for name in ("LICENSE", "NOTICE")),
          "随包 Apache-2.0 许可及 NOTICE 与官方原文一致")
    model = z.read("assets/beam.bin")
    length, crc = struct.unpack_from(">II", model)
    check(z.getinfo("assets/beam.bin").compress_type == zipfile.ZIP_DEFLATED
          and model == Path("build/out/assets/beam.bin").read_bytes()
          and length == len(model) - 8 and zlib.crc32(model[8:]) == crc,
          "压缩模型与构建产物一致，数据长度和校验值匹配")
    check(hashlib.sha256(model).hexdigest() == "3f5a5ac79d8815067e386c21f08827af861e5ae0c74e0c2e137c9f5a2f07ed01"
          and "assets/licenses/dialogue.txt" in names
          and not any(n.endswith((".jsonl.gz", "dialogue-bigrams.tsv")) for n in names),
          "固定对话搭配模型及来源声明入包，不附语料与计数原表")
    offset = 24
    for name, size in zip(("pairs", "ends", "classes", "lex"), struct.unpack_from("<4I", model, 8)):
        check(model[offset:offset+size] == Path("build/out/beam", name+".bin").read_bytes(),
              "补位模型表一致 " + name)
        offset += size
    check(offset == len(model), "四张模型表完整消费")
    outputs = Path("build/out")
    built = {Path(path): digest for digest, path in (line.split("  ", 1)
             for line in (outputs/"app.sha256").read_text().splitlines())}
    sources = {p for p in Path("app").rglob("*") if p.is_file()}
    check(set(built) == sources | {outputs/"dex/classes.dex", outputs/"lib/arm64-v8a/libjiugong.so"}
          and all(hashlib.sha256(p.read_bytes()).hexdigest() == digest for p, digest in built.items()),
          "源码清单及 D8、JNI 输出与本轮构建记录一致")
    check([n for n in names if n.endswith(".dex")] == ["classes.dex"]
          and dex == (outputs/"dex/classes.dex").read_bytes(), "唯一 DEX 与本轮 D8 输出逐字节相同")
    selection_icons = {
        'tool_select': '67a68ddeed951065fb85145df6d0ad949cf4781e000e9dfa986c9a596ec524f1',
        'direction': '8feb0f682df6afac3a73ef79ca3df66bf5bb80e42dcb8620616f937aeaa41b72',
        'erase': 'b388e7cbdc09b16407ff8e1f92c578d61f93829291aecf5fb1980357ca38f86b',
    }
    check('arrow.setImageResource(R.drawable.direction)' in tool_body
          and all(hashlib.sha256(z.read('res/drawable/' + name + '.xml')).hexdigest() == digest
                  for name, digest in selection_icons.items()), "选择入口、方向盘和退格图标与 0.1.49 成品逐字节一致")
    check(all(label.encode() in dex for label in ('日志与诊断', '导出日志', '清空日志', '标记问题', '已标记问题',
          'contains_detailed_content', 'log_detailed_until', 'app.jiugong.ime.logs')), "成品含日志设置、标记、到期及导出功能")
    check(all(label.encode() in dex for label in ('设备厂商和型号、Android 版本', '删除本机日志和临时分享文件',
          '已另存或发给别人的副本不受影响')) and '清空本机数据不会删除已导出的文件'.encode() not in dex,
          '数据说明列明日志设备信息并区分临时分享文件和另存副本')
    check("版本 0.1.89  ·  90".encode() in dex and "按宽度自动换行".encode() in dex
          and "单字每行五个".encode() not in dex, "引导页版本和展开技巧已同步打包")
    check(all(value.encode() in dex for value in ("算式自动计算", "auto_calculate", "计算/日期/", "计算/替换/", "计算/追加/")),
          "成品包含计算开关及日期、结果和等式动作")
    check(all(value.encode() in dex for value in ('帮助与关于', '满几次生效', 'learning_threshold', '恢复全部默认设置',
          '包括9键和数字两列侧边栏符号', '撤销', '已取消置顶', '已恢复')) and not any(value.encode() in dex for value in ('删除这条常用语？', '删除这个词语？')),
          '成品包含新菜单、学习阈值、全局确认与撤销，无旧单项确认文案')
    check(settings_text.encode() in dex and '使用技巧'.encode() not in dex
          and 'app.jiugong.ime.learnedSearch'.encode() in dex and b'setPrivateImeOptions' in dex,
          '分组使用说明全文及搜索隐私标记入包，无旧入口名')
    check(all(value.encode() in dex for value in ('搜索已学词', '没有匹配的词。', '还没有学过的词。',
          '学到了什么', '自动学习总开关', '自动造词', '常用词频', '搭配联想', '已降权',
          '清空全部已学词', '数据说明', '忘记学习', '使用说明', '学习词靠前', '纯汉字词每字一个音节', 'liu a tan',
          '简拼请展开候选查看', '关闭「学习词靠前」会暂停靠前和补入', '本机隐私', 'LearnedPage', 'addTextChangedListener')),
          '成品包含搜索、两种空状态、全量清空提示与迁移后的分组说明')
    check(all(value.encode() in dex for value in ("键盘行高", "候选字号", "恢复默认", "keyboard_row_height",
          "候选栏高度", "candidate_height", "candidate_size", "rime-assets-6")), "三项尺寸设置、恢复默认及新版部署标记进入 DEX")
    check(all(s.encode() in dex for s in ("默认设置下，用「确认」输入 token 满 1 次", "2–32 个小写英文字母", "点选英文词不计次",
          "英文按完整键位匹配", "已生效的搭配和已学英文一起排序", "删除后可重新学习"))
          and "切换输入法".encode() not in dex.replace("拼音加载失败，请切换输入法".encode(), b""),
          "成品含英文学习门槛、键位、统一排序与删除说明，无候选栏切换入口")
    check(all(s.encode() in dex for s in ("86536", "这是token", "长按该字母锁定", "小写和大写字母之间", "点数字锁定这一位", "松开再按"))
          and 'bindLetterLock(button, value)' in side_bind and 'listener.key("锁字母/" + value)' in keyboard_source,
          "回车上屏示例、长按锁字母与松开再按说明已打包")
    overview = guide_source.split("static final String OVERVIEW =", 1)[1].split(";", 1)[0]
    check(all(token in dex for token in (b"setPrimaryClip", b"setExtras", b"app.jiugong.ime.HISTORY_COPY",
          b"onCreateInputConnection", b"PopupWindow", "内容不能为空".encode(),
          "长按条目可编辑或删除".encode(), "按次数从高到低排列".encode(), "次数相同先看有效权重，再看最近使用".encode())),
          "成品包含自复制标记、面板编辑、浮窗操作与词频排序说明")
    check("CLIPBOARD_INFO" in overview and all(s in clip_info and s.encode() in dex for s in (
          "纯文本都会收录", "包括标为敏感的内容", "打开键盘或剪贴板面板时", "补收系统剪贴板当前的文字",
          "每条最多 1 万字", "最多保留 100 条", "不过期", "只存本机", "长按条目可编辑或删除", "在工具菜单点「清除剪贴板历史」并确认"))
          and all(s.encode() not in dex for s in ("跳过系统标记为敏感", "最多保留 20 条", "满 24 小时清除", "1 天过期")),
          "使用说明与功能速览共用剪贴板说明，成品无旧敏感过滤、容量或过期文案")
    check(all(part in overview and part.encode() in dex for part in (
          "点 123", "直输数字", "半角冒号", "电话框", "左列上下滑动", "长按左列的「", "双击 Shift 锁定大写",
          "输入字母后按空格回中文", "同一输入框原位置", "点候选或按空格", "无法确认位置",
          "从符号页成功输入", "直输框不显示旧项", "清除剪贴板历史和最近符号")),
          "七项速览要点和清除入口同时存在于共用文案与 DEX")
    check(all(s.encode() in dex for s in ('点 1 分词，长按 1 输入 1', '长按九键 2–9', '长按候选词会打开菜单',
               '英文页长按字母', '上屏原文', 'SelectionStrip', '英文长按/',
               'candidate_pins', '★', 'ReadingStrip', 'StripMetrics', 'CandidatePins'))
          and all(s.encode() not in dex for s in ('长按空格出 0', '长按空格/0', '长按 @# 分词', 'space_wave')),
          "新版速览、滚动视图与置顶实现入包，无旧波形或长按 0 动作")
    check(all(s.encode() in dex for s in ("功能速览", "长按九键", "左右滑动空格", "超级简拼", "64", "你好",
              "剪贴板", "常用语", "点拼音", "退格恢复", "临时英文", "打开选择工具", "再点中心保留选区"))
          and 'GuideActivity.OVERVIEW' in keyboard_source and 'OVERVIEW.split(' in guide_source,
          "引导页与键盘菜单共用简洁功能速览")
    check('3, 6, s.accent(), "回车"' in english_bottom and 'bindKey(key, bg, action)' in english
          and 'bindKey(v, bg, action)' in keyboard_source
          and 'enterBlue' not in theme_source
          and all(struct.pack("<I", color) in dex for color in (
              0xffe3e8ef, 0xff33373d, 0xff2e6bc5, 0xff8ab4f8, 0xff2c63b0, 0xffb4cdf7,
              0xffb3261e, 0xfff2b8b5, 0xffe9ecf0, 0xff35383d, 0xff26292d)),
          "回车与功能键区分底色，日夜危险色、分割线、深色主键和强调按下色已入包")
    check(z.testzip() is None and len(names)==len(set(names)), "ZIP 校验和及唯一条目")
    check([n for n in names if n.startswith("lib/")] == ["lib/arm64-v8a/libjiugong.so"], "只含 arm64-v8a 的 JNI 库")
    binary = z.read("lib/arm64-v8a/libjiugong.so")
    check(binary[:6] == b"\x7fELF\x02\x01" and struct.unpack_from("<H",binary,18)[0]==183, "ELF64 AArch64")
    lib = Path("build/out/lib/arm64-v8a/libjiugong.so")
    check(binary == lib.read_bytes(), "链接产物与装包内容一致")
    elf = subprocess.check_output([llvm/"llvm-readelf", "-l", "-d", "--dyn-syms", "--wide", lib], text=True)
    check(set(re.findall(r"Shared library: \[(.*?)\]",elf)) == {"liblog.so","libm.so","libdl.so","libc.so"}, "仅依赖 Android 系统库")
    loads = [r for r in elf.splitlines() if r.strip().startswith("LOAD ")]
    check(loads and all(int(r.split()[-1],16)>=16384 for r in loads), "16 KB ELF 段对齐")
    check(all("Java_app_jiugong_ime_Rime_"+s in elf for s in ("lookup","open","closeSession")), "JNI 导出")
    check(all("Java_app_jiugong_ime_NeuralRank_"+s in elf for s in ("load", "best")), "C++17 神经重排 JNI 均已链接")
    check(all("Java_app_jiugong_ime_BeamSearch_"+s in elf for s in ("decode","reset")), "解码和释放 JNI 均已链接")
    check(not re.search(r"(lua_gears|predict_module|octagram|librime-t9)", Path("build/out/native.map").read_text()), "排除可选插件")
    check("classes.dex" in names and not any(n.upper().startswith("META-INF/") for n in names)
          and b"APK Sig Block 42" not in apk.read_bytes(), "包含 DEX，保留未签名状态")
    aligned = True
    for item in z.infolist():
        if item.compress_type == zipfile.ZIP_STORED:
            raw.seek(item.header_offset+26)
            name_len, extra_len = struct.unpack("<HH",raw.read(4))
            aligned &= (item.header_offset+30+name_len+extra_len)%4 == 0
    check(aligned and z.getinfo("resources.arsc").compress_type==0, "未压缩资源四字节对齐")
    dictionary = z.read("assets/rime/pinyin_simp.dict.yaml")
    check(all(label.encode() in dex for label in ("我的词语", "新增词语", "编辑词语", "已隐藏的词",
              "还没有隐藏的词", "恢复", "隐藏此词", "相同词语和拼音已存在", "拼音音节无效")),
          "自定义词管理、校验、菜单、隐藏管理和空状态入包")
    best = {}
    for line in dictionary.decode().splitlines():
        if "\t" not in line or line.startswith("#"):
            continue
        word, reading, weight = line.split("\t")
        if len(word) == 1 and (word not in best or int(weight) > best[word][0]):
            best[word] = (int(weight), reading)
    defaults = [(ch, syllable) for line in z.read("assets/character-readings.tsv").decode().splitlines()
                for syllable, chars in [line.split("\t")] for ch in chars]
    check(len(defaults) == len(best) and dict(defaults) == {k: v[1] for k, v in best.items()},
          "逐字核对包内自动注音与原词典最高权重单字读音一致")
    # Independent reference: rank whole words first, then collect unique suffixes.
    ranked = {}
    for line in dictionary.decode().splitlines():
        if "\t" in line and not line.startswith("#"):
            word, _, freq = line.split("\t")
            ranked[word] = max(int(freq), ranked.get(word, 0))
    check("谢谢你" not in ranked and Path("engine/data/association-extra.tsv").read_text(encoding="utf8").splitlines()
          == ["谢谢你\t1"], "联想补充表仅含任务书中原词库缺失的谢谢你")
    ranked["谢谢你"] = 1
    expected = {}
    for word in sorted(ranked, key=lambda w: (-ranked[w], w)):
        for end in range(1, len(word)):
            suffixes = expected.setdefault(word[:end], [])
            if len(suffixes) < 8:
                suffixes.append(word[end:])
    rows = z.read("assets/associations.tsv").decode().splitlines()
    check(rows == ["\t".join([key, *expected[key]]) for key in sorted(expected)],
          f"随包联想索引 {len(rows)} 行逐项核对前缀、词频、去重和上限")
    check(all(len(fields[0]) == len(fields[1].split()) for fields in
              (row.split("\t") for row in dictionary.decode().splitlines() if "\t" in row and not row.startswith("#"))),
          "词库每个字对应一个音节，可按字的位置校验锁定读音")
    check({name for name in names if name.startswith("assets/rime/")} ==
          {"assets/rime/" + name for name in ("default.yaml", "jiugong.schema.yaml", "pinyin_simp.dict.yaml", "spellings.tsv", "common-han.bin", "idioms.txt")}
          and not any(name.endswith((".ocd", ".ocd2")) for name in names), "词库资产含汉字位图与成语纯词表，无 OpenCC 数据")
    han = z.read("assets/rime/common-han.bin")
    allowed = {chr(0x4e00+i) for i in range(len(han)*8) if han[i//8] & (1 << (i%8))}
    reference = {bytes([row, col]).decode("gb2312", errors="ignore")
                 for row in range(0xb0, 0xf8) for col in range(0xa1, 0xff)} - {""}
    check(len(han) == 2624 and len(allowed) == 6763 and allowed == reference
          and not allowed.intersection("給溼這攜獻憲餡銜嫻") and allowed.issuperset("给湿这携献宪馅衔娴"),
          "包内位图逐位等于 GB2312 汉字区，九组留简去繁")
    # Independent reference: order pronunciations globally, then keep the first
    # occurrence of a word for each keypad code.
    keypad = {letter: str(i) for i, group in enumerate(
        ("abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz"), 2) for letter in group}
    initials = {}
    readings = [line.split("\t") for line in dictionary.decode().splitlines()
                if "\t" in line and not line.startswith("#")]
    check(all(re.fullmatch(r"[2-9]+\t[a-z]+", row) for row in z.read("assets/rime/spellings.tsv").decode().splitlines())
          and all(re.fullmatch(r"[a-z]+(?: [a-z]+)*", row[1]) for row in readings),
          "包内音节表与词典读音只含小写字母和音节边界，无占位点")
    for word, reading, freq in sorted(readings, key=lambda r: (-int(r[2]), r[0])):
        if len(word) < 2 or not set(word) <= allowed:
            continue
        code = "".join(keypad[syllable[0]] for syllable in reading.split())
        words = initials.setdefault(code, [])
        if len(words) < 16 and word not in words:
            words.append(word)
    index = z.read("assets/initials.tsv")
    thank_you_rank = initials.get("99", []).index("谢谢") + 1 if "谢谢" in initials.get("99", []) else None
    check(index.decode().splitlines() == ["\t".join([key, *initials[key]]) for key in sorted(initials)]
          and index == Path("build/out/assets/initials.tsv").read_bytes() and thank_you_rank == 11,
          f"随包简拼索引 {len(initials)} 行逐项核对读音首字母、字表、词频、去重与 16 条上限，99码谢谢第{thank_you_rank}位")
    long_words = {word for word, _, _ in readings if len(word) > 4}
    check(len(long_words) == 38 and long_words == {word for code, words in initials.items()
                                                  if len(code) > 4 for word in words},
          "分类词库四字上限之外的 38 个长词全部进入随包简拼索引")
    check(b"initials.tsv" in dex and b"addPrimaryClipChangedListener" in dex
          and b"removePrimaryClipChangedListener" in dex and b"getPrimaryClip" in dex
          and b"android.content.extra.IS_SENSITIVE" not in dex and b"coerceToText" not in dex
          and b"getSharedPreferences" in dex, "DEX 含简拼索引、剪贴板监听和主动读取、私有存储，无敏感过滤与强制转换")
    check('idleTools(title, toolsAllowed, null)' in bar and 'tool(top, names.get(i), true)' in idle_tools
          and 'return editing == null || (!editing.clipboard && canMonitor() && suspended == null)' in service_source
          and b'Lapp/jiugong/ime/ToolbarEditor$Order;' in dex and b'toolbar_order' in dex
          and all(label.encode() in dex for label in ('自定义工具栏', '工具库', '常驻', '移除', '调序/', '确认删除', '上移', '下移'))
          and 'selection.sync(target())' in service_source and 'boolean canEdit = textEditor == null' in texts
          and 'void showTexts(' in keyboard_source
          and '4 * height + pad.getPaddingTop() + pad.getPaddingBottom()' in keyboard_source
          and 'toolBody.addView(scroll, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1))' in texts
          and 'row(toolBody' not in texts,
          "常用语草稿沿用空闲工具栏和本地选区，避免嵌套编辑")
    check(all(label.encode() in dex for label in ("编辑常用语", "新增常用语", "已删除", "撤销", "取消置顶")),
          "引导页常用语增删改及候选置顶操作已入包")
    classes = outputs / "classes"
    charset_users = {path.relative_to(classes).as_posix() for path in classes.rglob("*.class")
                     if b"java/nio/charset/Charset" in path.read_bytes()}
    check(b"common-han.bin" in dex and not any(token in dex for token in
          (b"GB2312", b"CharsetEncoder", b"canEncode")),
          "DEX 使用固定字表，无运行时 GB2312 编码判定")
    lexicon_source = (src / 'Lexicon.java').read_text()
    check(charset_users == {"app/jiugong/ime/BackupFile.class", "app/jiugong/ime/Lexicon.class",
                            "app/jiugong/ime/LogStore.class", "app/jiugong/ime/LogStore$Batch.class"}
          and 'import static java.nio.charset.StandardCharsets.UTF_8;' in (src / 'LogStore.java').read_text()
          and b"Ljava/nio/charset/StandardCharsets;" in dex and b"UTF_8" in dex
          and all(f'new InputStreamReader({stream}, StandardCharsets.UTF_8)' in lexicon_source
                  for stream in ('dictionary', 'idioms'))
          and 'StandardCharsets.UTF_8.encode(CharBuffer.wrap(password))' in (src / 'BackupFile.java').read_text(),
          "仅备份口令编码、分类词库双表读取与日志读写使用 Charset，均为标准 UTF-8")
    original = Path("engine/data/pinyin_simp.dict.yaml").read_bytes()
    check(hashlib.sha256(original).hexdigest()=="5d7b9ac2813a1ce02a180d35bce9fee4fb88120e8bed527ae5d0f5843c5fe673"
          and dictionary.startswith(original), "校准及简拼补词版哈希固定，成品前缀与源词库逐字节一致")
    extra = Path("engine/data/idiom-extra.tsv").read_bytes()
    check(z.read("assets/rime/idioms.txt").decode().splitlines() ==
          [line.split("\t")[0] for line in extra.decode().splitlines()], "成语纯词表逐行对应补表首列")
    phrases = Path("engine/data/phrase-extra.tsv").read_bytes()
    check(hashlib.sha256(phrases).hexdigest() == "ededc2f378e0e1a59bd56aa53be59a717f1dfac1a7fe0bac18125eadc8b4c27c"
          and dictionary.endswith(phrases), "长句及领域补词原件与打包末尾逐字节一致")
    check(hashlib.sha256(extra).hexdigest() == "ce81da64dab78bc882b923460df709a8e425b05fb873fc118d43e0d601985106"
          and dictionary[len(original):-len(phrases)].decode() == extra.decode().replace("　", " ").replace("ɡ", "g"),
          "成语补表原件未改，成品逐行追加，仅规范全角空格和字形")
    check(len(readings) == 65737 + 7126 + 146 and ["阿猫阿狗", "a mao a gou", "164"] in readings,
          "词库 65737 条增加 7126 条成语和146 条补词至 73009 条，含阿猫阿狗")
    check("阿猫阿狗" in initials["2624"] and "狗" in expected["阿猫阿"], "成语进入随包简拼与联想索引")
    check(hashlib.sha256(z.read("assets/rime/spellings.tsv")).hexdigest()
          == "ca8e82535b854a9135d91b1dca76c0c46ff01ab4cc45fbf220d2e4da628d4acb", "拼写表与原版 415 个音节及顺序一致")
    check(max(map(ord, dictionary.decode()))<65536, "词库字符均在 BMP")
    schema = z.read("assets/rime/jiugong.schema.yaml").decode()
    check("enable_user_dict: false" in schema and "enable_encoder: false" in schema
          and "derive/^ni$/64/" in schema and "derive/^mi$/64/" in schema, "九键规则和禁学习配置已入包")
    check(all(z.read("assets/licenses/"+p.name) == p.read_bytes() for p in Path("engine/licenses").glob("*.txt"))
          and "assets/licenses/NDK-NOTICE" in names, "第三方许可随包")
    print("APK bytes", apk.stat().st_size, "native", len(binary), "dex", len(z.read("classes.dex")),
          "shared_data", sum(z.getinfo("assets/rime/"+f).file_size for f in ["default.yaml","jiugong.schema.yaml","pinyin_simp.dict.yaml"]))
print("ApkTest passed="+str(count))
