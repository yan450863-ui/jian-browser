const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "../..");
const offline = path.join(root, "app/src/main/java/com/cookiejarapps/android/smartcookieweb/offline");
const bridge = fs.readFileSync(path.join(offline,"OfflineSiteBridge.kt"),"utf8");
const capture = fs.readFileSync(path.join(offline,"OfflineCapture.kt"),"utf8");
const viewer = fs.readFileSync(path.join(root,"app/src/main/assets/extensions/jian-offline/site.js"),"utf8");

test("extension page native port is registered on its Gecko session, not only in background", () => {
  const nativeName = bridge.match(/VIEWER_PORT = "([^"]+)"/)?.[1];
  assert.equal(nativeName, "jianOfflineSite");
  assert.match(viewer, new RegExp('connectNative\\("' + nativeName + '"\\)'));
  assert.match(bridge, /registerContentMessageHandler\(session, VIEWER_PORT, viewerMessages\)/);
  assert.doesNotMatch(bridge, /registerBackgroundMessageHandler\("jianOfflineSite"/);
  assert.match(capture, /if \(regular\) siteBridge\?\.attachSession\(session\)/);
  assert.match(capture, /tab\.contextId == null/);
});
test("viewer data is resolved only for the exact native sender and regular tab session", () => {
  assert.match(bridge, /val session = port\.engineSession/);
  assert.match(bridge, /route\(port\.senderUrl\(\)\)/);
  assert.match(bridge, /!it\.content\.private && it\.contextId == null/);
  assert.match(bridge, /it\.engineState\.engineSession === session && route\(it\.content\.url\) == expected/);
  assert.match(bridge, /matchingViewer\(session, senderRoute\) != null\) reply/);
});
