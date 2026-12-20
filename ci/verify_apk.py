#!/usr/bin/env python3
"""Release gate: fail the build if the APK's attack surface grew.

Usage: verify_apk.py <manifest.xml printed by apkanalyzer>

A dependency update can silently merge new permissions or exported components
into the manifest. This check compares the final, merged manifest against an
explicit allowlist, so such a change needs a deliberate edit of this file.
"""
import sys
import xml.etree.ElementTree as ET

A = "{http://schemas.android.com/apk/res/android}"
PACKAGE = "app.securefiles"

ALLOWED_PERMISSIONS = {
    "android.permission.USE_BIOMETRIC",
    "android.permission.HIDE_OVERLAY_WINDOWS",
    "android.permission.MANAGE_EXTERNAL_STORAGE",
    "android.permission.REQUEST_INSTALL_PACKAGES",
    "android.permission.FOREGROUND_SERVICE",
    "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
    "android.permission.POST_NOTIFICATIONS",
    # Signature-level permission AndroidX declares for its own unexported receivers.
    PACKAGE + ".DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION",
}
ALLOWED_COMPONENTS = {
    ("activity", PACKAGE + ".MainActivity", True),
    ("provider", "androidx.core.content.FileProvider", False),
    ("service", PACKAGE + ".OperationService", False),
    ("provider", "androidx.startup.InitializationProvider", False),
}
REQUIRED_APPLICATION_FLAGS = {
    "allowBackup": "false",
    "usesCleartextTraffic": "false",
    "extractNativeLibs": "false",
}


def main() -> int:
    root = ET.parse(sys.argv[1]).getroot()
    errors = []

    permissions = {e.get(A + "name") for e in root.iter("uses-permission")}
    permissions |= {e.get(A + "name") for e in root.iter("uses-permission-sdk-23")}
    for extra in sorted(permissions - ALLOWED_PERMISSIONS):
        errors.append(f"unexpected permission: {extra}")

    app = root.find("application")
    if app is None:
        errors.append("no <application> element")
        app = ET.Element("application")
    if app.get(A + "debuggable") == "true":
        errors.append("release APK is debuggable")
    for flag, expected in REQUIRED_APPLICATION_FLAGS.items():
        if app.get(A + flag) != expected:
            errors.append(f"application {flag} must be {expected}, is {app.get(A + flag)}")

    components = set()
    for kind in ("activity", "activity-alias", "service", "receiver", "provider"):
        for e in app.iter(kind):
            exported = e.get(A + "exported") == "true"
            if e.get(A + "exported") is None and e.find("intent-filter") is not None:
                exported = True
            components.add((kind, e.get(A + "name"), exported))
    for extra in sorted(components - ALLOWED_COMPONENTS, key=str):
        errors.append(f"unexpected component: {extra}")

    for e in errors:
        print("APK GATE FAILED:", e)
    if not errors:
        print(f"APK gate passed: {len(permissions)} permissions, {len(components)} components.")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
