package com.kiyori.integration.ai

import com.ai.assistance.operit.terminal.ui.ManagedRuntime
import com.ai.assistance.operit.terminal.ui.PackageCategory
import com.ai.assistance.operit.terminal.ui.PackageItem

/** Only host code contributes executable recipes. ToolPkg callers select known IDs. */
object KiyoriEnvironmentCatalog {
    private const val officeRoot = ".local/share/kiyori/venvs/office"
    private const val imports = "import docx, openpyxl, pptx, pypdf, reportlab, lxml.etree, PIL.Image, cryptography"
    private const val officePython = "\"${'$'}HOME/$officeRoot/current/bin/python\""
    private const val wheels = "'python-docx>=1.1,<2' 'openpyxl>=3.1,<4' 'python-pptx>=1,<2' " +
        "'pypdf>=5,<8' 'reportlab>=4,<5' 'lxml>=5,<7' 'Pillow>=11,<14' 'cryptography>=44,<51'"

    private val runtime = ManagedRuntime(
        "office-py-1",
        """
            python3 -m venv "${'$'}dest"
            "${'$'}dest/bin/python" -m pip install --only-binary=:all: $wheels
        """.trimIndent(),
        """
            "${'$'}dest/bin/python" -m pip check
            "${'$'}dest/bin/python" -I -c '$imports'
        """.trimIndent(),
        officeRoot, python = true,
        updateProbe = """
            $officePython -I -m pip install --dry-run --upgrade --quiet --no-cache-dir --only-binary=:all: --report - $wheels |
              $officePython -I -c 'import json,sys
            packages = [p["metadata"] for p in json.load(sys.stdin)["install"]]
            print("ENV_UPDATES=" + ", ".join(p["name"] + " " + p["version"] for p in packages))'
        """.trimIndent()
    )
    private fun office(id: String, name: String, packages: String, description: String, executable: String,
                       check: String, size: Int) =
        PackageItem(id, name, packages, description, "command -v $executable", check,
            "command -v $executable", consumers = listOf("办公文档"), estimateMiB = size, localOnly = true)

    private val libreOffice = """
        dir=${'$'}(dirname "${'$'}(readlink -f "${'$'}(command -v soffice)")")
        for lib in libswlo.so libsclo.so libsdlo.so; do
            test -f "${'$'}dir/${'$'}lib" || { echo "缺少 ${'$'}lib"; exit 4; }
        done
        soffice --version
    """.trimIndent()

    private val runner = ManagedRuntime(
        "runner-py-1",
        """
            legacy="${'$'}HOME/.code_runner/py"
            python3 -m venv "${'$'}dest"
            if [ -e "${'$'}legacy" ]; then
                "${'$'}legacy/bin/python" -m pip freeze > "${'$'}dest/legacy.txt"
                if grep -Ev '^[[:alnum:]_.-]+==[[:alnum:]_.+!-]+$' "${'$'}dest/legacy.txt" >/dev/null; then
                    echo "Local/editable dependencies need manual migration; legacy venv retained." >&2
                    exit 1
                fi
                "${'$'}dest/bin/python" -m pip install --only-binary=:all: --no-deps -r "${'$'}dest/legacy.txt"
            fi
        """.trimIndent(),
        """"${'$'}dest/bin/python" -m pip check""",
        ".local/share/kiyori/venvs/code-runner", python = true, preserveUserPackages = true
    )

    private val deviceFonts = ManagedRuntime(
        "fonts-1",
        """
            for font in /system/fonts/Noto*CJK*.ttc /system/fonts/DroidSansFallback*.ttf; do
                [ -f "${'$'}font" ] || continue
                cp -- "${'$'}font" "${'$'}dest/"
            done
        """.trimIndent(),
        """
            fc-cache -f "${'$'}dest"
            fc-list :lang=zh file | grep -F "${'$'}dest/" >/dev/null
        """.trimIndent(),
        ".local/share/fonts/kiyori"
    )

    private val everyday = setOf("office-python", "pandoc", "poppler-utils", "poppler-data", "office-fonts", "weasyprint")
    val categories = listOf(PackageCategory("office", "办公文档", "本地 Ubuntu · Pandoc 与文件转换共享", listOf(
        PackageItem("office-python", "基础文档读写", "", "T1 · Word、Excel、PPT 与 PDF 独立 Python 环境",
            "test -x $officePython", "$officePython -I -c '$imports'", "echo $officePython",
            setOf("python3-venv"), listOf("办公文档"), 90, runtime, localOnly = true),
        office("poppler-utils", "PDF 转图与文本", "poppler-utils", "T2 · Poppler", "pdftoppm",
            "pdftoppm -v && pdftotext -v", 20),
        office("poppler-data", "中文 PDF 数据", "poppler-data", "T2 · Adobe-GB1 CMap", "dpkg-query",
            "test -s /usr/share/poppler/cMap/Adobe-GB1/Adobe-GB1-UCS2", 15)
            .copy(presence = "test -d /usr/share/poppler/cMap/Adobe-GB1"),
        office("fontconfig", "字体索引", "fontconfig", "中文字体发现与缓存", "fc-list", "fc-list --version", 2),
        PackageItem("office-device-fonts", "复用设备中文字体", "", "复制可见的 Android CJK 字体，保留源文件",
            """test -d "${'$'}HOME/.local/share/fonts/kiyori/current" """,
            """fc-list :lang=zh file | grep -F "${'$'}(readlink -f "${'$'}HOME/.local/share/fonts/kiyori/current")/" >/dev/null""",
            """ls /system/fonts/Noto*CJK*.ttc /system/fonts/DroidSansFallback*.ttf 2>/dev/null""",
            setOf("fontconfig"), listOf("办公文档"), 80, deviceFonts, localOnly = true),
        office("office-fonts", "中文字体", "fonts-noto-cjk", "T2 · 复用已注册中文字体或安装 Noto CJK", "fc-list",
            "fc-list :lang=zh family | grep . >/dev/null", 100).copy(dependencies = setOf("fontconfig"), preferredLocalComponent = "office-device-fonts"),
        office("weasyprint", "HTML 转 PDF", "weasyprint", "T2 · WeasyPrint", "weasyprint", "weasyprint --version", 80),
        office("office-libreoffice", "完整排版与公式重算", "libreoffice-core libreoffice-writer libreoffice-calc libreoffice-impress",
            "T3 · LibreOffice Writer、Calc、Impress", "soffice", libreOffice, 900),
        office("office-ocr", "中文 OCR 引擎", "tesseract-ocr tesseract-ocr-chi-sim", "T4 · Tesseract 简体中文语言包", "tesseract",
            "tesseract --list-langs | grep -Fx chi_sim", 200),
        office("office-tex", "专业排版", "texlive-xetex texlive-lang-chinese texlive-fonts-recommended",
            "T4 · XeLaTeX 与中文宏包，大型下载", "xelatex", "xelatex --version && kpsewhich xeCJK.sty", 3072),
    ).map { it.copy(leaseDirectory = "kiyori_office/work/.leases") },
        presets = mapOf("日常办公" to everyday, "完整办公" to (everyday + "office-libreoffice"))
    ), PackageCategory("runner", "代码运行器", "个人依赖与办公环境分开", listOf(
        PackageItem("runner-python", "Python 项目环境", "", "首次初始化或从旧环境重建固定版本依赖。保留旧目录，私有和本地依赖请手动迁移。",
            """test -x "${'$'}HOME/${runner.root}/current/bin/python" """,
            """"${'$'}HOME/${runner.root}/current/bin/python" -m pip --version""",
            """if [ -d "${'$'}HOME/.code_runner/py" ]; then echo "发现历史环境 ~/.code_runner/py"; fi""",
            setOf("python3-venv"), listOf("Code Runner"), 40, runner, localOnly = true)
    )), PackageCategory("android", "Android 开发", "项目模板管理 SDK 与 AAPT2", listOf(
        PackageItem("android-sdk", "Android SDK", "", "在 Android 工作区运行 setup_android_env.sh 配置",
            """test -d "${'$'}{ANDROID_HOME:-${'$'}{ANDROID_SDK_ROOT:-${'$'}HOME/Android}}" """,
            """sdk="${'$'}{ANDROID_HOME:-${'$'}{ANDROID_SDK_ROOT:-${'$'}HOME/Android}}"; test -d "${'$'}sdk/platforms/android-36" && test -x "${'$'}sdk/build-tools/36.0.0/aapt2" """,
            """echo "${'$'}{ANDROID_HOME:-${'$'}{ANDROID_SDK_ROOT:-${'$'}HOME/Android}}" """, localOnly = true, inspectOnly = true)
    )))
}
