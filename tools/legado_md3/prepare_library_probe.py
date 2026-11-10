"""Stage the MD3 comic sources as a private Android library compile probe."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import sys
import tomllib
from xml.etree import ElementTree as ET

from audit_upstream import ANDROID, KIYORI, LOCK, git, tree
from prepare_resources import MANIFEST, prepare


BUILD_FILES = ("settings.gradle", "gradle.properties", "app/build.gradle.kts")
ROOT_BUILD = '''plugins {
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.compose.compiler) apply false
    alias(libs.plugins.kotlin.parcelize) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.aboutlibraries.android) apply false
}
'''
READER_SHARE_PATHS = '''<?xml version="1.0" encoding="utf-8"?>
<paths>
    <cache-path name="manga" path="legado-md3/manga-actions/" />
    <cache-path name="share" path="legado-md3/share/" />
    <files-path name="reader-files" path="legado-md3/" />
    <external-files-path name="reader-external-files" path="legado-md3/" />
</paths>
'''


def replace_once(text: str, before: str, after: str) -> str:
    if text.count(before) != 1:
        raise ValueError(f"Expected exactly one upstream match: {before.splitlines()[0]}")
    return text.replace(before, after)


def write(path: Path, text: str) -> None:
    path.write_text(text, encoding="utf-8", newline="\n")


def private_manifest(path: Path) -> None:
    # 编译探针没有注册外部接口或宿主级权限；真正启用每个接口前要审查调用方。
    for name, uri in (("android", ANDROID[1:-1]), ("tools", "http://schemas.android.com/tools")):
        ET.register_namespace(name, uri)
    original = ET.parse(path).getroot()
    manifest = ET.Element("manifest")
    # 这是固定上游自身的兼容合同，不是为了合包忽略任意依赖的 minSdk。
    # 原版在进入模糊效果前检测系统能力；丢掉该声明会让宿主被错误抬到 API 33。
    uses_sdk = original.find("uses-sdk")
    if uses_sdk is not None:
        manifest.append(uses_sdk)
    app = ET.SubElement(manifest, "application")
    for item in original.find("application"):
        name = item.get(ANDROID + "name", "")
        kind = item.tag
        if not name.startswith((".", "io.legado.app.")) or kind not in {"activity", "service", "receiver", "provider"}:
            continue
        if name.startswith(".ui.main.Launcher"):
            continue
        item.set(ANDROID + "name", "io.legado.app" + name if name.startswith(".") else name)
        item.set(ANDROID + "process", ":reader")
        item.set(ANDROID + "exported", "false")
        if kind == "activity":
            item.attrib.setdefault(ANDROID + "theme", "@style/Base.AppTheme")
        if kind == "provider":
            item.set(ANDROID + "enabled", "false")
            item.set(ANDROID + "authorities", "${applicationId}.legado.readerProvider")
        for entry in list(item):
            if entry.tag == "intent-filter" or (entry.tag == "meta-data" and name == ".ui.main.MainActivity"):
                item.remove(entry)
        app.append(item)
    ET.SubElement(app, "activity", {
        ANDROID + "name": "io.legado.app.embedded.DocumentReadActivity",
        ANDROID + "process": ":reader",
        ANDROID + "exported": "false",
        ANDROID + "theme": "@style/AppTheme.Transparent",
    })
    provider = ET.SubElement(app, "provider", {
        ANDROID + "name": "io.legado.app.embedded.ReaderShareProvider",
        ANDROID + "process": ":reader",
        ANDROID + "exported": "false",
        ANDROID + "authorities": "${applicationId}.legado.fileProvider",
        ANDROID + "grantUriPermissions": "true",
    })
    ET.SubElement(provider, "meta-data", {
        ANDROID + "name": "android.support.FILE_PROVIDER_PATHS",
        ANDROID + "resource": "@xml/legado_md3_file_paths",
    })
    if any(node.get(ANDROID + "exported") != "false" or node.find("intent-filter") is not None for node in app):
        raise ValueError("Probe manifest may not expose Android components")
    ET.indent(manifest, space="    ")
    write(path, '<?xml version="1.0" encoding="utf-8"?>\n' + ET.tostring(manifest, encoding="unicode") + "\n")


def prepare_file_sharing(target: Path) -> None:
    src = target / "app/src/main"
    base = src / "java/io/legado/app"
    write(src / "res/xml/legado_md3_file_paths.xml", READER_SHARE_PATHS)
    write(base / "embedded/ReaderShareProvider.kt",
          Path(__file__).with_name("reader_share_provider.kt").read_text(encoding="utf-8"))
    extensions = base / "utils/ContextExtensions.kt"
    text = extensions.read_text(encoding="utf-8")
    text = replace_once(text, 'import java.io.FileOutputStream\n', "")
    text = replace_once(text, '@SuppressLint("SetWorldReadable")\nfun Context.shareWithQr(',
                        'fun Context.shareWithQr(')
    text = replace_once(text, '''            val file = File(externalCacheDir, "qr.png")
            val fOut = FileOutputStream(file)
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fOut)
            fOut.flush()
            fOut.close()
            file.setReadable(true, false)
            val contentUri = FileProvider.getUriForFile(this, AppConst.authority, file)
            val intent = Intent(Intent.ACTION_SEND)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.putExtra(Intent.EXTRA_STREAM, contentUri)
            intent.type = "image/png"
            startActivity(Intent.createChooser(intent, title))''',
                        '''            val directory = File(cacheDir, "share").apply { mkdirs() }
            val file = File.createTempFile("qr-", ".png", directory)
            file.outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            share(file, "image/png", title)''')
    # 非阅读私有文件须使用系统 content:// URI；错误仍走原版的打开失败处理。
    text = replace_once(text, '''    val uri = if (uri.isContentScheme()) uri
    else FileProvider.getUriForFile(this, AppConst.authority, File(uri.path!!))
    intent.setDataAndType(uri, type ?: IntentType.from(uri))
    try {
        startActivity(intent)''',
                        '''    try {
        val sharedUri = if (uri.isContentScheme()) uri
        else FileProvider.getUriForFile(this, AppConst.authority, File(requireNotNull(uri.path)))
        intent.setDataAndType(sharedUri, type ?: IntentType.from(sharedUri))
        startActivity(intent)''')
    write(extensions, text)
    style = base / "ui/book/read/ReadStyleDelegate.kt"
    write(style, replace_once(style.read_text(encoding="utf-8"),
                              '            val file = File(context.cacheDir, fileName)',
                              '            val directory = File(context.cacheDir, "share").apply { mkdirs() }\n'
                              '            val file = File(directory, fileName)'))


def library_build(upstream: str) -> str:
    dependencies = upstream[upstream.index("dependencies {"):upstream.index("// 每个测试类")].rstrip()
    dependencies = "\n".join(line for line in dependencies.splitlines()
                             if not any(key in line for key in ("baselineProfile", "libs.firebase", "noinspection GradleDependency")))
    dependencies = replace_once(dependencies, '"comicImplementation"(libs.onnxruntime.android)',
                                "implementation(libs.onnxruntime.android)")
    dependencies = dependencies.replace('"comicImplementation"(', 'implementation(')
    return '''plugins {
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.android.library)
    alias(libs.plugins.aboutlibraries.android)
    alias(libs.plugins.kotlin.parcelize)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.room)
    alias(libs.plugins.ksp)
}

aboutLibraries {
    collect {
        configPath = file("aboutlibraries")
    }
}

android {
    namespace = "io.legado.app"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        minSdk = 26
        buildConfigField("boolean", "MANGA_LOCAL_ENGINE", "true")
        buildConfigField("String", "VERSION_NAME", "\\"0.1.0\\"")
        buildConfigField("String", "Cronet_Version", "\\"${project.findProperty("CronetVersion")}\\"")
        buildConfigField("String", "Cronet_Main_Version", "\\"${project.findProperty("CronetMainVersion")}\\"")
        consumerProguardFiles("proguard-rules.pro", "cronet-proguard-rules.pro", "proguard-manga-engine.pro")
    }

    buildFeatures {
        compose = true
        buildConfig = true
        viewBinding = true
    }

    sourceSets {
        getByName("main") {
            kotlin.directories += "src/comic/java"
            assets.directories += "src/comic/assets"
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

kotlin.jvmToolchain(21)
room { schemaDirectory("$projectDir/schemas") }
ksp {
    arg("room.incremental", "true")
    arg("room.expandProjection", "true")
    arg("room.generateKotlin", "false")
}

''' + dependencies + "\n"


def prepare_script_files(target: Path) -> None:
    base = target / "app/src/main/java/io/legado/app"
    script = base / "help/JsExtensions.kt"
    text = script.read_text(encoding="utf-8")
    text = replace_once(text, "import io.legado.app.utils.externalCache\n", "")
    text, count = re.subn(
        r"    fun getFile\(path: String\): File \{\n.*?\n    }\n",
        '    private val scriptRoot get() = File(appCtx.cacheDir, "legado-md3-rule-files")\n\n'
        '    fun getFile(path: String): File = readerScriptFile(scriptRoot, path)\n',
        text, count=1, flags=re.DOTALL,
    )
    if count != 1:
        raise ValueError("Missing upstream script file boundary")
    for root_expression in ('File(FileUtils.getCachePath())',
                            'FileUtils.createFolderIfNotExist(FileUtils.getCachePath())'):
        text = replace_once(
            text,
            '        val path = FileUtils.getPath(\n'
            f'            {root_expression},\n'
            '            "${MD5Utils.md5Encode16(url)}.${type}"\n'
            '        )\n        val file = File(path)\n',
            '        if (type.any { it == \'/\' || it == \'\\\\\' || it.isISOControl() }) {\n'
            '            throw SecurityException("书源文件后缀不合法")\n'
            '        }\n'
            '        val path = "/${MD5Utils.md5Encode16(url)}.${type}"\n'
            '        val file = getFile(path)\n',
        )
    if text.count("return path.substring(FileUtils.getCachePath().length)") != 2:
        raise ValueError("Unexpected number of upstream download results")
    text = text.replace("return path.substring(FileUtils.getCachePath().length)", "return path")
    text = replace_once(text, 'return ArchiveUtils.deCompress(zipFile.absolutePath).let {',
                        'return ArchiveUtils.deCompress(zipFile, getFile(ArchiveUtils.TEMP_FOLDER_NAME).path).let {')
    write(script, text)
    write(base / "help/ReaderScriptFile.kt", Path(__file__).with_name("script_files.kt").read_text(encoding="utf-8"))

    archive = base / "utils/compress/LibArchiveUtils.kt"
    archive_text = replace_once(archive.read_text(encoding="utf-8"),
                                'import io.legado.app.lib.icu4j.CharsetDetector\n',
                                'import io.legado.app.help.readerArchiveEntry\n'
                                'import io.legado.app.lib.icu4j.CharsetDetector\n')
    archive_text = replace_once(
        archive_text,
        '                val entryFile = File(destDir, entryName)\n'
        '                if (!entryFile.canonicalPath.startsWith(destDir.canonicalPath)) {\n'
        '                    throw SecurityException("压缩文件只能解压到指定路径")\n'
        '                }\n'
        '                val entryStat = ArchiveEntry.stat(entry)\n',
        '                val entryStat = ArchiveEntry.stat(entry)\n'
        '                val entryFile = readerArchiveEntry(destDir, entryName) ?: if (entryStat.isDir()) {\n'
        '                    continue\n'
        '                } else {\n'
        '                    throw SecurityException("压缩文件条目没有文件名")\n'
        '                }\n',
    )
    write(archive, archive_text)

    rhino = target / "modules/rhino/src/main/java/com/script/rhino/RhinoClassShutter.kt"
    write(rhino, replace_once(
        rhino.read_text(encoding="utf-8"),
        '            "com.script",\n',
        '            // 进程共享宿主 UID；此规则只关闭已知宿主类型，不替代脚本隔离。\n'
        '            "com.kiyori",\n'
        '            "com.ai.assistance.operit",\n'
        '            "com.script",\n',
    ))


def prepare_local_document(target: Path) -> None:
    local_book = target / "app/src/main/java/io/legado/app/model/localBook/LocalBook.kt"
    text = local_book.read_text(encoding="utf-8")
    text = replace_once(text, "import java.io.InputStream\n", "import java.io.InputStream\nimport java.util.concurrent.Callable\n")
    method = '''    /** 文档入口只建立可读记录；是否加入书架仍由上游阅读器决定。必须在 IO 线程调用。 */
    internal fun openDocumentForReading(uri: Uri): Book {
        require(uri.isContentScheme()) { "文档阅读只接受只读内容 URI" }
        val input = FileDoc.fromUri(uri, false)
        require(!input.isDir) { "文档阅读不能打开目录" }
        val fileName = input.name
        require(fileName.endsWith(".txt", true) || fileName.endsWith(".epub", true)) {
            "文档阅读只接受 TXT 或 EPUB"
        }
        require(uri.inputStream(appCtx).getOrThrow().use { it.read() != -1 }) { "文档为空" }
        val bookUrl = input.toString()
        // 与显式书架导入共用主键。重复阅读不刷新目录、复位进度或重新归组。
        return appDb.runInTransaction(Callable {
            appDb.bookDao.getBook(bookUrl)?.let { return@Callable it }
            val (name, author) = analyzeNameAuthor(fileName)
            Book(
                type = BookType.text or BookType.local or BookType.notShelf,
                bookUrl = bookUrl,
                name = name,
                author = author,
                originName = fileName,
                latestChapterTime = input.lastModified,
                order = appDb.bookDao.minOrder - 1,
            ).also { book ->
                upBookInfo(book)
                book.upKind()
                appDb.bookDao.insert(book)
            }
        })
    }

'''
    import_entry = "    /**\n     * 导入本地文件\n     */\n    fun importFile(uri: Uri): Book {"
    write(local_book, replace_once(text, import_entry, method + import_entry))
    activity = target / "app/src/main/java/io/legado/app/embedded/DocumentReadActivity.kt"
    activity.parent.mkdir()
    write(activity, Path(__file__).with_name("document_read_activity.kt").read_text(encoding="utf-8"))


def prepare_webview(target: Path) -> None:
    base = target / "app/src/main/java/io/legado/app"
    write(base / "embedded/ReaderWebView.kt",
          Path(__file__).with_name("reader_webview.kt").read_text(encoding="utf-8"))
    cleaner = base / "help/webView/WebViewDataCleaner.kt"
    text = cleaner.read_text(encoding="utf-8")
    text = replace_once(text, "import android.webkit.WebViewDatabase\n",
                        "import android.webkit.WebViewDatabase\nimport io.legado.app.embedded.ReaderWebView\n")
    text = replace_once(text, "import java.io.File\nimport java.io.IOException\n", "")
    text = replace_once(text, "    suspend fun clear(context: Context) {\n",
                        "    suspend fun clear(context: Context) {\n        ReaderWebView.requireConfigured()\n")
    start = text.index("        val directoriesCleared = withContext")
    end = text.index("    private suspend fun clearPlatformData", start)
    text = text[:start] + ("        withContext(Dispatchers.IO) {\n"
                           "            ReaderWebView.clearDataDirectories(context)\n"
                           "        }\n"
                           "    }\n\n") + text[end:]
    write(cleaner, text[:text.index("\ninternal fun clearDataDirectories(")].rstrip() + "\n")


def prepare_reader_runtime(target: Path) -> int:
    base = target / "app/src/main/java/io/legado/app"
    for name, source in (("ReaderContext", "reader_context"), ("LegadoReaderRuntime", "reader_runtime")):
        write(base / f"embedded/{name}.kt", Path(__file__).with_name(f"{source}.kt").read_text(encoding="utf-8"))

    # 同包的书源和服务不再取得未限定路径的宿主 Context。
    scoped_files = 0
    for source_set in ("main", "comic"):
        for file in (target / f"app/src/{source_set}").rglob("*.kt"):
            text = file.read_text(encoding="utf-8")
            if "import splitties.init.appCtx\n" in text:
                write(file, replace_once(text, "import splitties.init.appCtx\n",
                                         "import io.legado.app.embedded.appCtx\n"))
                scoped_files += 1
    if scoped_files == 0:
        raise ValueError("No upstream application contexts found")

    app = base / "App.kt"
    text = app.read_text(encoding="utf-8")
    for old, new in (
        ("import android.content.Context\n", "import android.content.Context\nimport android.content.ContextWrapper\n"),
        ("import org.koin.android.ext.android.get\nimport org.koin.android.ext.koin.androidContext\n",
         "import org.koin.core.component.KoinComponent\nimport org.koin.core.component.get\n"
         "import org.koin.dsl.module\n"),
        ("class App : Application(), SingletonImageLoader.Factory {",
         "internal class App(private val application: Application) : ContextWrapper(appCtx), KoinComponent {"),
        ("    override fun newImageLoader(context: Context): ImageLoader {\n"
         "        return get()\n"
         "    }\n\n"
         "    override fun onCreate() {",
         "    fun initialize() {"),
        ("            androidContext(this@App)\n"
         "            modules(appDatabaseModule, appModule, mangaEngineModule)\n",
         "            modules(module {\n"
         "                single<Application> { application }\n"
         "                single<Context> { appCtx }\n"
         "            }, appDatabaseModule, appModule, mangaEngineModule)\n"),
        ("        @Suppress(\"DEPRECATION\")\n        AppConfig.initialize(",
         "        SingletonImageLoader.setSafe { get<ImageLoader>() }\n"
         "        @Suppress(\"DEPRECATION\")\n        AppConfig.initialize("),
        ("DynamicColors.applyToActivitiesIfAvailable(this, options)",
         "DynamicColors.applyToActivitiesIfAvailable(application, options)"),
        ("                DynamicColors.applyToActivitiesIfAvailable(\n                    this,\n",
         "                DynamicColors.applyToActivitiesIfAvailable(\n                    application,\n"),
        ("        super.onCreate()\n", ""),
        ("        registerActivityLifecycleCallbacks(LifecycleHelp)",
         "        application.registerActivityLifecycleCallbacks(LifecycleHelp)"),
    ):
        text = replace_once(text, old, new)
    write(app, text)

    model = base / "base/BaseViewModel.kt"
    text = replace_once(model.read_text(encoding="utf-8"), "import io.legado.app.App\n",
                        "import io.legado.app.embedded.appCtx\n")
    write(model, replace_once(text, "val context: Context by lazy { this.getApplication<App>() }",
                              "val context: Context get() = appCtx"))

    # 以 Activity 或 Service 为 Context 的路径同样不能落到宿主默认存储。
    for relative, declaration in (
        ("base/BaseActivity.kt", ") : AppCompatActivity() {\n"),
        ("base/BaseComposeActivity.kt", ") : AppCompatActivity() {\n"),
        ("base/BaseService.kt", "abstract class BaseService : LifecycleService() {\n"),
    ):
        file = base / relative
        text = file.read_text(encoding="utf-8")
        package, imports = text.split("\n\n", 1)
        if "import android.content.Context\n" not in imports:
            imports = "import android.content.Context\n" + imports
        text = package + "\n\nimport io.legado.app.embedded.ReaderContext\n" + imports
        write(file, replace_once(text, declaration, declaration + "\n"
                                 "    override fun attachBaseContext(newBase: Context) {\n"
                                 "        super.attachBaseContext(ReaderContext(newBase))\n"
                                 "    }\n"))

    manager = base / "ui/file/FileManageViewModel.kt"
    text = replace_once(manager.read_text(encoding="utf-8"), "import io.legado.app.utils.toastOnUi\n",
                        "import io.legado.app.utils.externalFiles\nimport io.legado.app.utils.toastOnUi\n")
    write(manager, replace_once(text, "val rootDoc = context.getExternalFilesDir(null)?.parentFile",
                                "val rootDoc: File? = context.externalFiles"))

    # 这几处取的是 AndroidViewModel 注入的真实 Application，显式切到阅读存储。
    for relative, attribute, count in (
        ("data/repository/manga/MangaReaderActionRepository.kt", "cacheDir", 1),
        ("data/repository/manga/MangaReaderDataRepository.kt", "cacheDir", 1),
        ("data/repository/manga/translation/MangaTranslationRepository.kt", "filesDir", 3),
        ("data/repository/manga/translation/MangaTranslationRepository.kt", "cacheDir", 1),
        ("ui/book/readaloud/cloudtts/CloudTtsViewModel.kt", "cacheDir", 2),
    ):
        file = base / relative
        text = file.read_text(encoding="utf-8")
        if text.count(f"application.{attribute}") != count:
            raise ValueError(f"Unexpected real Application storage usage: {relative}")
        text = text.replace(f"application.{attribute}", f"appCtx.{attribute}")
        if "import io.legado.app.embedded.appCtx\n" not in text:
            text = replace_once(text, "import android.app.Application\n",
                                "import android.app.Application\nimport io.legado.app.embedded.appCtx\n")
        write(file, text)
    return scoped_files


def prepare_consumer_rules(target: Path) -> None:
    # App 级混淆策略不能由库传给宿主；反射、JS、JNI 和序列化规则仍随库交付。
    rules = target / "app/proguard-rules.pro"
    text = rules.read_text(encoding="utf-8")
    for option in (
        "-dontusemixedcaseclassnames",
        "-verbose",
        "-optimizations !code/simplification/cast,!field/*,!class/merging/*",
        "-flattenpackagehierarchy",
    ):
        text = replace_once(text, f"{option}\n", "")
    text, count = re.subn(r"^-assumenosideeffects class android\.util\.Log \{\n.*?^\}\n", "",
                         text, flags=re.MULTILINE | re.DOTALL)
    if count != 1:
        raise ValueError("Missing upstream app-wide logging rule")
    for package in ("data.entities", "help.http.CookieStore", "help.CacheManager", "help.http.StrResponse"):
        text = replace_once(text, f"-keep class **.{package}", f"-keep class io.legado.app.{package}")
    write(rules, text)


def align_host_toolchain(target: Path) -> dict:
    catalog = target / "gradle/libs.versions.toml"
    text = catalog.read_text(encoding="utf-8")
    old = tomllib.loads(text)["versions"]
    host = tomllib.loads((KIYORI / "gradle/libs.versions.toml").read_text(encoding="utf-8"))["versions"]
    for name in ("agp", "kotlin"):
        text = replace_once(text, f'{name} = "{old[name]}"\n', f'{name} = "{host[name]}"\n')
    write(catalog, text)
    return {name: {"upstream": old[name], "host": host[name]} for name in ("agp", "kotlin")}


def prepare_legacy_jsoup(target: Path, options: list[str]) -> dict:
    java, asm_classpath, jsoup, xpath = options
    artifact = target / "app/libs/reader-jsoup.jar"
    artifact.parent.mkdir(exist_ok=True)
    relocator = KIYORI / "buildSrc/src/main/java/com/kiyori/buildlogic/reader/RelocateReaderJsoup.java"
    subprocess.run([java, "-cp", asm_classpath, str(relocator),
                    jsoup, xpath, str(artifact)], check=True)
    build = target / "app/build.gradle.kts"
    text = replace_once(build.read_text(encoding="utf-8"), "    implementation(libs.jsoup)\n", "")
    write(build, replace_once(text, "    implementation(libs.jsoupxpath)\n",
                              '    implementation(files("libs/reader-jsoup.jar"))\n'
                              '    implementation("org.antlr:antlr4-runtime:4.7.2")\n'
                              '    implementation("org.apache.commons:commons-lang3:3.12.0")\n'
                              '    implementation("org.slf4j:slf4j-api:1.7.36")\n'))
    sources = 0
    for source_set in ("main", "comic", "test", "testComic", "androidTest", "androidTestComic"):
        for file in (target / f"app/src/{source_set}").rglob("*"):
            if file.suffix not in (".kt", ".java"):
                continue
            text = file.read_text(encoding="utf-8")
            if "org.jsoup." in text:
                # 不改 assets 和用户规则里的旧类名；由 Rhino 解析到阅读版本。
                write(file, text.replace("org.jsoup.", "io.legado.embedded.jsoup."))
                sources += 1
    if not sources:
        raise ValueError("No upstream Jsoup references found")
    rules = target / "app/proguard-rules.pro"
    write(rules, replace_once(rules.read_text(encoding="utf-8"), "keep class org.jsoup.",
                              "keep class io.legado.embedded.jsoup."))
    engine = target / "modules/rhino/src/main/java/com/script/rhino/RhinoScriptEngine.kt"
    text = replace_once(engine.read_text(encoding="utf-8"), "    init {\n        ContextFactory.initGlobal",
                        '    private val readerClassLoader = object : ClassLoader(RhinoScriptEngine::class.java.classLoader) {\n'
                        '        override fun loadClass(name: String): Class<*> {\n'
                        '            val target = if (name.startsWith("org.jsoup.")) {\n'
                        '                "io.legado.embedded.jsoup." + name.removePrefix("org.jsoup.")\n'
                        '            } else name\n'
                        '            return super.loadClass(target)\n'
                        '        }\n'
                        '    }\n\n'
                        '    init {\n        ContextFactory.initGlobal')
    write(engine, replace_once(text, "                val cx = RhinoContext(this)\n",
                               "                val cx = RhinoContext(this)\n"
                               "                cx.applicationClassLoader = readerClassLoader\n"))
    return {"patched_sources": sources, "jar_sha256": hashlib.sha256(artifact.read_bytes()).hexdigest()}


def stage(upstream: Path, source: Path, target: Path, host_toolchain: bool = False,
          relocate_jsoup: list[str] | None = None) -> dict:
    lock = json.loads(LOCK.read_text(encoding="utf-8"))
    inventory = json.loads((source / MANIFEST).read_text(encoding="utf-8"))
    if inventory["commit"] != lock["commit"]:
        raise ValueError("Unexpected source snapshot")
    pinned = [(blob.path.as_posix(), blob.oid, blob.size) for blob in tree(upstream, lock)]
    extracted = [(item["path"], item["git_blob"], item["bytes"]) for item in inventory["files"]]
    if extracted != pinned:
        raise ValueError("Source inventory differs from the pinned Git tree")
    build_inputs = {name: git(upstream, "show", f"{lock['commit']}:{name}") for name in BUILD_FILES}
    settings, properties, application_build = (build_inputs[name].decode("utf-8") for name in BUILD_FILES)
    result = prepare(source, target)
    target = target.resolve()
    settings = replace_once(settings, "include ':baselineprofile'\nproject(':baselineprofile').projectDir = file('baselineProfile')\n", "")
    write(target / "settings.gradle", settings)
    write(target / "gradle.properties", properties)
    # 与上游根工程一样共享 AGP/Kotlin 插件 classpath，子模块不能各自解析默认 Kotlin。
    write(target / "build.gradle.kts", ROOT_BUILD)
    write(target / "app/build.gradle.kts", library_build(application_build))
    private_manifest(target / "app/src/main/AndroidManifest.xml")

    base = target / "app/src/main/java/io/legado/app"
    for relative, old, new in (
        ("constant/AppConst.kt", 'const val authority = BuildConfig.APPLICATION_ID + ".fileProvider"',
         'val authority: String get() = appCtx.packageName + ".legado.fileProvider"'),
        ("App.kt", "import io.legado.app.utils.FirebaseManager\n", ""),
        ("App.kt", "        FirebaseManager.init(this)\n", ""),
    ):
        path = base / relative
        write(path, replace_once(path.read_text(encoding="utf-8"), old, new))
    (base / "utils/FirebaseManager.kt").unlink()
    main_intent = base / "ui/main/MainIntent.kt"
    text, count = re.subn(
        r"    fun createLauncherIntent\(context: Context\): Intent \{\n.*?\n    }\n",
        "    // 内置阅读的宿主是 MD3 MainActivity，不能查找 Kiyori 的 Launcher。\n"
        "    fun createLauncherIntent(context: Context): Intent = Intent(context, MainActivity::class.java)\n",
        main_intent.read_text(encoding="utf-8"), count=1, flags=re.DOTALL,
    )
    if count != 1:
        raise ValueError("Missing upstream reader launch boundary")
    write(main_intent, text)
    prepare_script_files(target)
    prepare_local_document(target)
    prepare_webview(target)
    result["scoped_context_files"] = prepare_reader_runtime(target)
    prepare_file_sharing(target)
    prepare_consumer_rules(target)
    if host_toolchain:
        result["host_toolchain"] = align_host_toolchain(target)
    if relocate_jsoup:
        result["relocated_jsoup"] = prepare_legacy_jsoup(target, relocate_jsoup)
    result["probe_gradle_task"] = ":app:assembleDebug"
    result["upstream_build_inputs"] = {name: hashlib.sha256(content).hexdigest()
                                       for name, content in build_inputs.items()}
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--upstream", type=Path, required=True)
    parser.add_argument("--source", type=Path, required=True, help="Verified source export under work/")
    parser.add_argument("--target", type=Path, required=True, help=f"New directory under {KIYORI / 'work'}")
    parser.add_argument("--host-toolchain", action="store_true",
                        help="Use the host AGP and Kotlin pins to probe the combined dependency graph")
    parser.add_argument("--relocate-jsoup", nargs=4, metavar=("JAVA", "ASM_CLASSPATH", "JSOUP_JAR", "XPATH_JAR"),
                        help="Build a private reader parser from the two verified upstream artifacts")
    args = parser.parse_args()
    try:
        print(json.dumps(stage(args.upstream, args.source, args.target, args.host_toolchain, args.relocate_jsoup), indent=2))
    except (OSError, ValueError, subprocess.CalledProcessError, ET.ParseError) as error:
        print(f"Legado MD3 library staging failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
