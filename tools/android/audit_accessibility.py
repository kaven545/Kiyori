"""Verify the system binding and referenced capabilities in the actual compiled APK resources."""
from dataclasses import dataclass, field
import re

SERVICE = "com.kiyori.platform.accessibility.KiyoriAccessibilityService"


@dataclass
class Node:
    name: str
    attributes: dict[str, str] = field(default_factory=dict)
    children: list["Node"] = field(default_factory=list)


def parse_tree(tree: str) -> list[Node]:
    roots: list[Node] = []
    stack: list[tuple[int, Node]] = []
    for line in tree.splitlines():
        element = re.match(r"^(\s*)E: ([\w-]+)(?:\s|$)", line)
        if element:
            depth = len(element[1])
            while stack and stack[-1][0] >= depth:
                stack.pop()
            node = Node(element[2])
            (stack[-1][1].children if stack else roots).append(node)
            stack.append((depth, node))
        elif stack:
            attribute = re.match(r"^\s*A: android:(\w+)\([^)]*\)=(.*)$", line)
            if attribute:
                if attribute[1] in stack[-1][1].attributes:
                    raise ValueError("Duplicate accessibility resource attribute")
                stack[-1][1].attributes[attribute[1]] = attribute[2].strip()
    return roots


def quoted(node: Node, key: str, expected: str) -> bool:
    return bool(re.match(r'^"' + re.escape(expected) + r'"(?:\s|$)', node.attributes.get(key, "")))


def boolean(node: Node, key: str, expected: bool) -> bool:
    match = re.fullmatch(r"\(type 0x12\)(0x[\da-fA-F]+)", node.attributes.get(key, ""))
    return match is not None and bool(int(match[1], 16)) == expected


def verify_builtin_accessibility(manifest: str, config: str, resources: str) -> dict[str, bool]:
    applications = [app for root in parse_tree(manifest) if root.name == "manifest"
                    for app in root.children if app.name == "application"]
    services = [service for app in applications for service in app.children
                if service.name == "service" and quoted(service, "name", SERVICE)]
    if len(applications) != 1 or len(services) != 1:
        raise ValueError("APK must contain exactly one built-in accessibility service")
    service = services[0]
    if (not quoted(service, "permission", "android.permission.BIND_ACCESSIBILITY_SERVICE") or
            not boolean(service, "exported", True) or "process" in service.attributes or
            "process" in applications[0].attributes):
        raise ValueError("APK accessibility service binding permission or process differs")
    actions = [action for child in service.children if child.name == "intent-filter"
               for action in child.children if action.name == "action"]
    metadata = [child for child in service.children if child.name == "meta-data" and
                quoted(child, "name", "android.accessibilityservice")]
    if len(actions) != 1 or not quoted(actions[0], "name", "android.accessibilityservice.AccessibilityService") or len(metadata) != 1:
        raise ValueError("APK accessibility discovery or metadata differs")
    resource_ids = set(re.findall(r"\bresource (0x[\da-fA-F]+) [^\s:]+:xml/kiyori_accessibility_service(?:\s|:)", resources))
    # aapt 将编译后的引用打印为 @0x...；部分版本输出显式 TYPE_REFERENCE。
    reference = re.fullmatch(r"(?:@|\(type 0x1\))(0x[\da-fA-F]+)", metadata[0].attributes.get("resource", ""))
    if len(resource_ids) != 1 or reference is None or int(reference[1], 16) != int(next(iter(resource_ids)), 16):
        raise ValueError("APK accessibility metadata must reference the audited configuration")
    configs = parse_tree(config)
    if len(configs) != 1 or configs[0].name != "accessibility-service" or any(
        not boolean(configs[0], key, expected) for key, expected in {
            "canRetrieveWindowContent": True, "canPerformGestures": True,
            "canTakeScreenshot": True, "isAccessibilityTool": False,
        }.items()
    ):
        raise ValueError("APK accessibility capabilities or tool classification differs")
    return {"builtinAccessibilityVerified": True, "accessibilitySystemBindingVerified": True,
            "accessibilityCapabilitiesVerified": True}
