const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const base = path.resolve(__dirname,"../../app/src/main/java/com/cookiejarapps/android/smartcookieweb");
const read = p => fs.readFileSync(path.join(base,p),"utf8");
test("private settings keep the ordinary password and data cleanup screen inaccessible", () => {
    const settings=read("settings/activity/SettingsActivity.kt");
    const headers=read("settings/fragment/HeadersSettingsFragment.kt");
    const privacy=read("settings/fragment/PrivacyAndSecuritySettingsFragment.kt");
    const chrome=read("components/toolbar/JianBrowserChrome.kt");
    assert.match(settings,/if \(privateMode\) window\.addFlags\(android\.view\.WindowManager\.LayoutParams\.FLAG_SECURE\)/);
    assert.match(headers,/findPreference<Preference>\("header_privacy"\)\?\.isVisible = !privateMode/);
    assert.match(privacy,/privateMode == true\) \{[\s\S]*?preferenceScreen\.removeAll\(\)[\s\S]*?return[\s\S]*?val preferences/);
    assert.match(chrome,/Tool\("clean",[\s\S]*?enabled = !privateMode[\s\S]*?if \(!privateMode\) SettingsActivity\.open/);
    assert.match(chrome,/SettingsActivity\.open\(context, SettingsActivity\.Section\.TextSize, privateMode\)/);
});
