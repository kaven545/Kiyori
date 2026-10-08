package com.ai.assistance.showerclient



/** Shell 进程不属于 APK 沙箱，必须按实际宿主隔离；禁止按公共 Main 类杀掉其他应用的服务。 */
internal class ShowerHostIdentity(packageName: String) {
    init {
        require(packageName.matches(Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")))
    }

    val processName = "kiyori-shower-$packageName"
    val jarPath = "/data/local/tmp/$processName.jar"
    val logPath = "/data/local/tmp/$processName.log"
    // 使用 argv[0] 的完整边界；包名中的点必须作为字面量，不能匹配 sibling/clone。
    val stopCommand = "pkill -f '^${processName.replace(".", "[.]")}( |$)' || true"
}
