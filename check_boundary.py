#!/usr/bin/env python3
"""检查 launcher 与播放内核之间的边界，防止两层代码再次缠在一起。

规则：
  1. 根目录 launcher/ 下的 launcher 源码不得 import TVBox / OkHttp / 播放器的类。
  2. Kernel 接口声明的每个方法，tvbox 的 TvBoxKernel 都必须实现（编译器也会查，这里是让纯壳路径也能提前发现）。
  3. launcher 调用的每个 SourceCatalog.xxx() 都必须在 SourceCatalog 里定义。
  4. tvbox 里不允许再出现 launcher 文件的副本。
  5. launcher 引用的 R.string 必须在 strings.xml 里，且 tvbox 的桥接 R.java 覆盖全部 string 键。

在仓库根目录运行 python3 check_boundary.py。
"""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parent
LAUNCHER = ROOT / "launcher/src/main/java/com/nextv/launcher"
KERNEL_DIR = ROOT / "tvbox/app/src/main/java/com/nextv/launcher"

FORBIDDEN_IMPORTS = ("com.github.tvbox", "com.github.catvod", "okhttp3", "xyz.doikki", "com.orhanobut", "com.google.zxing")
KERNEL_ONLY = {"TvBoxKernel", "SourceBridge", "LineCollector", "PlayerBridge", "DiskBridge", "KernelUtil",
               "QuarkDrive", "QuarkLogin", "QuarkCookieBridge", "PictureMode"}

problems = []

launcher_files = sorted(LAUNCHER.glob("*.java"))
if not launcher_files:
    problems.append("launcher 源码目录是空的: %s" % LAUNCHER)

for path in launcher_files:
    text = path.read_text(encoding="utf-8")
    for line_no, line in enumerate(text.splitlines(), 1):
        stripped = line.strip()
        if stripped.startswith("import ") and any(stripped[7:].startswith(p) for p in FORBIDDEN_IMPORTS):
            problems.append("%s:%d launcher 不能 import 内核的类: %s" % (path.name, line_no, stripped))
        for name in KERNEL_ONLY:
            if path.name != "SourceCatalog.java" and re.search(r"\b%s\." % name, line):
                problems.append("%s:%d launcher 不能直接调用 %s，请经由 SourceCatalog" % (path.name, line_no, name))
    for p in FORBIDDEN_IMPORTS:
        if re.search(r"\b%s\." % re.escape(p), text) and path.name != "SourceCatalog.java":
            # 全限定名也不允许
            for line_no, line in enumerate(text.splitlines(), 1):
                if p + "." in line and not line.strip().startswith("//"):
                    problems.append("%s:%d launcher 不能引用 %s" % (path.name, line_no, p))

source_catalog = LAUNCHER / "SourceCatalog.java"
if source_catalog.exists():
    sc = source_catalog.read_text(encoding="utf-8")
    defined = set(re.findall(r"\n    static [\w<>\[\].]+ (\w+)\(", sc))
    used = set()
    for path in launcher_files:
        if path == source_catalog:
            continue
        used |= set(re.findall(r"SourceCatalog\.([a-z]\w*)\(", path.read_text(encoding="utf-8")))
    for name in sorted(used - defined):
        problems.append("SourceCatalog 缺少 launcher 用到的方法: %s()" % name)

    kernel_impl = KERNEL_DIR / "TvBoxKernel.java"
    kernel_api = LAUNCHER / "Kernel.java"
    if kernel_impl.exists() and kernel_api.exists():
        method = r"\n    (?:@\w+\s+)*(?:public\s+)?(?:final\s+|synchronized\s+)*[\w<>\[\].,?\s]+?\s(\w+)\("
        declared = set(re.findall(method, kernel_api.read_text(encoding="utf-8")))
        implemented = set(re.findall(method, kernel_impl.read_text(encoding="utf-8")))
        for name in sorted(declared - implemented):
            problems.append("TvBoxKernel 没有实现 Kernel.%s()" % name)
        null_impl = LAUNCHER / "NullKernel.java"
        if null_impl.exists():
            nulls = set(re.findall(method, null_impl.read_text(encoding="utf-8")))
            for name in sorted(declared - nulls):
                problems.append("NullKernel 没有实现 Kernel.%s()" % name)

# 5. 资源一致性：launcher 引用的每个 R.string.xxx 都要在 strings.xml 里；
#    tvbox 侧的桥接 R.java（把 com.nextv.launcher.R 接到 com.github.tvbox.osc.R）要覆盖全部 string 键。
strings_xml = ROOT / "launcher/src/main/res/values/strings.xml"
bridge_r = ROOT / "tvbox/app/src/nextv/java/com/nextv/launcher/R.java"
if strings_xml.exists():
    defined_strings = set(re.findall(r'<string name="([A-Za-z_0-9]+)"', strings_xml.read_text(encoding="utf-8")))
    used_strings = set()
    for path in launcher_files:
        used_strings |= set(re.findall(r"\bR\.string\.([A-Za-z_0-9]+)", path.read_text(encoding="utf-8")))
    for name in sorted(used_strings - defined_strings):
        problems.append("strings.xml 缺少 launcher 用到的文案: %s" % name)
    if bridge_r.exists():
        bridged = set(re.findall(r"public static final int ([A-Za-z_0-9]+) = com\.github\.tvbox\.osc\.R\.string\.", bridge_r.read_text(encoding="utf-8")))
        for name in sorted(defined_strings - bridged):
            problems.append("tvbox 桥接 R.java 缺少 string.%s（在 tvbox/app/src/nextv/java/com/nextv/launcher/R.java 里补一行）" % name)

if KERNEL_DIR.exists():
    for path in KERNEL_DIR.glob("*.java"):
        if path.stem not in KERNEL_ONLY:
            problems.append("tvbox 里不应再有 launcher 文件副本: %s（请只改根目录 launcher/ 下的那份）" % path.name)

if problems:
    print("边界检查未通过：")
    for item in problems:
        print("  - " + item)
    sys.exit(1)
print("边界检查通过：launcher %d 个文件。" % len(launcher_files))
