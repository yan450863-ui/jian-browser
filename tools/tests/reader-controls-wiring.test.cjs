const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const dir = path.resolve(__dirname, "../../app/src/main");
const base = path.join(dir, "java/com/cookiejarapps/android/smartcookieweb");
const controls = fs.readFileSync(path.join(base,"integration/JianReaderControlsView.kt"),"utf8");
const integration = fs.readFileSync(path.join(base,"integration/ReaderModeIntegration.kt"),"utf8");
const chrome = fs.readFileSync(path.join(base,"components/toolbar/JianBrowserChrome.kt"),"utf8");
const xml = fs.readFileSync(path.join(dir,"res/layout/fragment_browser.xml"),"utf8");
test("Jian Reader controls have distinct font and theme entry points and preserve Gecko preference callbacks", () => {
    assert.doesNotMatch(xml, /mozilla\.components\.feature\.readerview\.view\.ReaderViewControlsBar/);
    assert.match(integration,/private val view = JianReaderControlsView\(context\)/);
    assert.match(integration,/ReaderViewFeature\(context, engine, store, view\)/);
    assert.match(chrome,/appearance\(ReaderAppearanceSection\.FONT\)/);
    assert.match(chrome,/appearance\(ReaderAppearanceSection\.THEME\)/);
    assert.match(controls,/onFontChanged\(type\)/);
    assert.match(controls,/onFontSizeIncreased\(\)/);
    assert.match(controls,/onFontSizeDecreased\(\)/);
    assert.match(controls,/onColorSchemeChanged\(scheme\)/);
    assert.match(controls,/override fun asView\(\): View = visibilityProxy/);
    assert.match(controls,/visibilityProxy\.visibility = View\.GONE/);
});
test("video secondary bar receives live playing and playable resource counts", () => {
    const video=fs.readFileSync(path.join(base,"media/VideoToolbar.kt"),"utf8");
    assert.match(video,/update\(mediaCount, candidates\.count \{ it\.playing \}, candidates\.size, downloadable\)/);
    assert.match(video,/enabled = playable > 0/);
    assert.match(video,/enabled = downloadable && MediaDownloads\.canSave\(context\)/);
});
