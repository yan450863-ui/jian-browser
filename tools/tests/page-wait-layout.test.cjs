const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");

test("page loading actions avoid the unresolved borderless button theme on cold start", () => {
  const xml = fs.readFileSync(path.join(__dirname, "../../app/src/main/res/layout/fragment_browser.xml"), "utf8");
  for (const id of ["pageWaitStop", "pageWaitRetry"]) {
    const widget = xml.match(new RegExp("<TextView\\s+android:id=\"@\\+id/" + id + "\"[\\s\\S]*?/>"));
    assert.ok(widget, id + " must inflate as a plain TextView");
    assert.doesNotMatch(widget[0], /\?attr\//);
    assert.match(widget[0], /android:background="@drawable\/jian_page_wait_action"/);
    assert.match(widget[0], /android:focusable="true"/);
  }
});
