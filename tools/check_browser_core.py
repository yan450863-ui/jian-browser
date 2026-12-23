#!/usr/bin/env python3
"""Fast source-boundary check, not a substitute for Gradle or Android device tests."""
from pathlib import Path
import re
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]


def check(root: Path) -> None:
    app = root / "app"
    core = root / "browser-core"
    core_gradle = (core / "build.gradle").read_text(encoding="utf-8")
    app_gradle = (app / "build.gradle").read_text(encoding="utf-8")
    settings = (root / "settings.gradle").read_text(encoding="utf-8")
    props = (root / "gradle.properties").read_text(encoding="utf-8")
    assert re.search(r"include[^\n]*:browser-core", settings), "Core module not included"
    assert "implementation project(':browser-core')" in app_gradle, "Host does not depend on core"
    assert "project(':app')" not in core_gradle, "Reverse dependency from core to app"
    assert len(re.findall(r"^jianMozillaComponentsVersion\s*=", props, re.M)) == 1
    assert all("gradleProperty('jianMozillaComponentsVersion')" in f for f in (core_gradle, app_gradle))
    manifest = ET.parse(core / "src/main/AndroidManifest.xml").getroot()
    assert manifest.tag == "manifest" and not list(manifest), "Library must not declare host components/permissions"
    core_files = sorted((core / "src/main").rglob("*.kt"))
    app_files = sorted((app / "src/main/java").rglob("*.kt"))
    assert core_files, "Library has no implementation"
    core_texts = {p: p.read_text(encoding="utf-8") for p in core_files}
    for p, source in core_texts.items():
        assert not re.search(r"^import\s+com\.cookiejarapps\.android\.smartcookieweb\b", source, re.M), p
        assert not re.search(r"\b(?:BuildConfig|R\.drawable|R\.string|R\.layout)\b", source), p
    host_text = "\n".join(p.read_text(encoding="utf-8") for p in app_files)
    core_text = "\n".join(core_texts.values())
    for factory in (r"GeckoRuntime\.create\(", r"\bGeckoEngine\(", r"\bGeckoViewFetchClient\(", r"WebCompatFeature\.install\("):
        assert not re.search(factory, host_text), f"Duplicate engine factory remains in app: {factory}"
        assert len(re.findall(factory, core_text)) == 1, f"Expected one shared factory: {factory}"
    host = (app / "src/main/java/com/cookiejarapps/android/smartcookieweb/components/Components.kt").read_text(encoding="utf-8")
    for call in ("BrowserCoreRuntime(", "browserCore.engine", "browserCore.client", "browserCore.newPrivatePreviewSession()",
                 "browserCore.setJavaScriptPolicy(", "BrowserCoreStore(", "coreStore.store", "coreStore.sessionUseCases",
                 "coreStore.tabsUseCases", "coreStore.customTabsUseCases", "BrowserSessionCoordinator(", "sessionCoordinator.restoreSessions()",
                 "sessionCoordinator.autoSaveSessions()", "sessionCoordinator.checkpointSessions("):
        assert call in host, f"Core API is not wired into original app: {call}"
    assert len(re.findall(r"\bSessionStorage\(", core_text)) == 1, "Expected one core disk-session factory"
    assert not re.search(r"\bSessionStorage\(", host), "Duplicate session factory remains in app"
    assert not re.search(r"\bBrowserStore\(", host), "Host ordinary store assembly bypasses core"
    assert "excludedTabIds = { ecosystemPageRead.excludedSnapshotTabIds(it) }" in host
    assert "ecosystemPageRead.trackSnapshotRemoval" in host
    for dependency in ("concept-engine", "concept-fetch", "browser-engine-gecko", "browser-state",
                       "browser-session-storage", "feature-tabs", "feature-session", "lib-state"):
        assert re.search(r'api\s+"org\.mozilla\.components:' + dependency + r':', core_gradle), dependency
    for name in ("TabKeepAlive", "TabSleepPolicy", "TabSleepStatus", "SiteConnection"):
        assert len(re.findall(r"\b(?:class|object|enum class|data class)\s+" + name + r"\b", core_text)) == 1, name
        assert not re.search(r"\b(?:class|object|enum class|data class)\s+" + name + r"\b", host_text), name
    print(f"Core source boundary OK ({len(core_files)} Kotlin implementation files; {len(app_files)} host files checked).")


if __name__ == "__main__":
    check(ROOT)
