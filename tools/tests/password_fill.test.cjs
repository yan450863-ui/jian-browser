const vm = require("node:vm");
const fs = require("node:fs");
const assert = require("node:assert/strict");
const script = fs.readFileSync("app/src/main/assets/extensions/jian-password-fill/fill.js", "utf8");

function scenario({
  method = "post", action = "/login", focus = "user", passwordHint = "current-password",
  userHint = "email", named = true, noForm = false, extraPassword = false,
  hidden = false, stale = false, frame = false, override = false, afterPrepare = null,
} = {}) {
  const url = new URL("https://fixture.invalid/login");
  const doc = {baseURI: url.href, hidden, body: {}, addEventListener() {}};
  const form = noForm ? null : {
    method: method ?? "get",
    getAttribute: attr => ({action, method})[attr],
    hasAttribute(attr) { return this.getAttribute(attr) != null; },
  };
  class Input {
    constructor(type, autocomplete) {
      Object.assign(this, {type, autocomplete, form, name: named ? type : "", isConnected: true});
    }
    getRootNode() { return doc; }
    matches() { return false; }
    closest() { return null; }
    getClientRects() { return [1]; }
    checkVisibility() { return true; }
    hasAttribute(attr) { return override && attr === "formaction"; }
    get value() { return this.text ?? ""; }
    set value(text) { this.text = text; }
    dispatchEvent() {}
  }
  const user = new Input("email", userHint);
  const pass = new Input("password", passwordHint);
  const inputs = extraPassword ? [user, pass, new Input("password", "new-password")] : [user, pass];
  if (form) form.elements = inputs;
  doc.activeElement = {user, pass, other: {}}[focus];
  doc.querySelectorAll = () => inputs;
  const window = {};
  const replies = [];
  let receive;
  const port = {
    onDisconnect: {addListener() {}},
    onMessage: {addListener(handler) { receive = handler; }},
    postMessage(message) { replies.push(message); },
  };
  vm.runInNewContext(script, {
    document: doc, window, top: frame ? {} : window, isSecureContext: true, location: url,
    HTMLInputElement: Input, addEventListener() {}, URL, Event, performance,
    browser: {runtime: {connectNative: () => port}},
  });
  const request = {id: "probe", url: stale ? url.href + "?old" : url.href};
  receive?.({...request, phase: "prepare"});
  if (!afterPrepare) return replies[0]?.ok;
  const apply = {...request, phase: "apply", username: "test-user", password: "test-only"};
  afterPrepare({doc, user, pass, form, inputs, Input, apply});
  receive?.(apply);
  return {ok: replies[1]?.ok, username: user.value, password: pass.value};
}

const cases = [
  [{}, true],
  [{focus: "pass"}, true],
  [{focus: "other"}, false],
  [{action: "https://other.invalid/login"}, false],
  [{action: "http://fixture.invalid/login"}, false],
  [{override: true}, false],
  [{method: "get"}, false],
  [{method: null, action: null, named: false}, true],
  [{method: null, action: null, named: true}, false],
  [{method: null, action: null, named: false, passwordHint: ""}, true],
  [{method: null, action: "/login", named: false}, false],
  [{passwordHint: "new-password"}, false],
  [{extraPassword: true}, false],
  [{userHint: "one-time-code"}, false],
  [{noForm: true}, true],
  [{noForm: true, focus: "pass"}, true],
  [{noForm: true, passwordHint: ""}, true],
  [{frame: true}, undefined],
  [{hidden: true}, undefined],
  [{stale: true}, undefined],
];

for (const [options, expected] of cases) {
  assert.equal(scenario(options), expected, JSON.stringify(options));
}

const applied = [
  [({doc}) => { doc.activeElement = doc.body; }, true],
  [({inputs, Input}) => { inputs[1] = new Input("password", "current-password"); }, false],
  [({pass}) => { pass.name = "changed"; }, false],
  [({doc}) => { doc.activeElement = {}; }, false],
  [({apply}) => { apply.id = "unrelated"; }, false],
];
for (const [afterPrepare, ok] of applied) {
  assert.deepEqual(scenario({afterPrepare}), {
    ok, username: ok ? "test-user" : "", password: ok ? "test-only" : "",
  });
}
console.log(cases.length + applied.length + " cases passed");
