"""Validate the packaged-in accessibility boundary, independently of historical companion fixtures."""
from pathlib import Path
import xml.etree.ElementTree as ET

ANDROID = "{http://schemas.android.com/apk/res/android}"
SERVICE = "com.kiyori.platform.accessibility.KiyoriAccessibilityService"
SERVICE_SOURCE = "apps/android/src/main/java/com/kiyori/platform/accessibility/KiyoriAccessibilityService.kt"
CONFIG = "apps/android/src/main/res/xml/kiyori_accessibility_service.xml"
RETIRED = (
    "apps/android/src/main/assets/accessibility.apk",
    "apps/android/src/main/assets/accessibility_version.txt",
    "apps/android/src/main/java/com/kiyori/runtime/tools/system/AccessibilityProviderInstaller.kt",
    "apps/android/src/main/java/com/kiyori/data/repository/UIHierarchyBindingSession.kt",
    "apps/android/src/compatibility/aidl/android/view/accessibility/AccessibilityEvent.aidl",
    "apps/android/src/compatibility/aidl/com/ai/assistance/operit/provider/IAccessibilityProvider.aidl",
    "apps/android/src/compatibility/aidl/com/ai/assistance/operit/provider/IAccessibilityEventCallback.aidl",
    "config/architecture/kiyori-accessibility-support-sha256.txt",
)


def check_builtin_accessibility(root: Path, errors: list[str]) -> None:
    for relative in RETIRED:
        if (root / relative).exists():
            errors.append(f"ARCH045 retired accessibility companion input remains: {relative}")
    manifest = ET.parse(root / "apps/android/src/main/AndroidManifest.xml").getroot()
    services = [node for node in manifest.iter("service") if node.get(ANDROID + "name") == SERVICE]
    if len(services) != 1:
        errors.append("ARCH045 exactly one built-in accessibility service is required")
    else:
        service = services[0]
        if service.get(ANDROID + "permission") != "android.permission.BIND_ACCESSIBILITY_SERVICE":
            errors.append("ARCH045 accessibility service must require system bind permission")
        if service.get(ANDROID + "exported") != "true" or service.get(ANDROID + "process"):
            errors.append("ARCH045 system service must use the declared main-process lifecycle")
        if not any(node.get(ANDROID + "name") == "android.accessibilityservice.AccessibilityService" for node in service.iter("action")):
            errors.append("ARCH045 system accessibility discovery action missing")
        if not any(node.get(ANDROID + "name") == "android.accessibilityservice" and
                   node.get(ANDROID + "resource") == "@xml/kiyori_accessibility_service" for node in service.iter("meta-data")):
            errors.append("ARCH045 accessibility configuration reference missing")
    if not (root / SERVICE_SOURCE).is_file() or not (root / CONFIG).is_file():
        errors.append("ARCH045 built-in accessibility source/configuration missing")
        return
    config = ET.parse(root / CONFIG).getroot()
    for key in ("canRetrieveWindowContent", "canPerformGestures", "canTakeScreenshot"):
        if config.get(ANDROID + key) != "true":
            errors.append(f"ARCH045 accessibility capability missing: {key}")
    if config.get(ANDROID + "isAccessibilityTool") != "false":
        errors.append("ARCH045 a general agent must not claim disability-tool status")
