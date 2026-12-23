# Tab navigation and sign-in windows

- A bookmark tap, including a bookmark suggestion in the address bar, opens a new tab. The bookmark menu still offers an explicit current-tab or background-tab choice.
- Trusted, unmodified top-level anchor clicks to ordinary pages use the current tab when the existing link-guard setting is enabled. Downloads, named windows, embedded frames, canceled clicks and explicit modifiers are left to the engine.
- A recognizable plain cross-host HTTPS login or registration anchor opens a new tab in regular browsing. Explicit login/authorization windows retain their original target. Full-page OAuth/SAML redirects or form submissions remain native in the current browsing context: splitting a POST or stateful redirect would break some providers.
- Real Gecko window requests are not converted to URL loads. The child uses the actual prepared EngineSession, its parent ID, context ID and privacy mode. A foreground child that closes returns to its still-open compatible parent. Parent and child are protected from the app's background suspension while the native child exists. An exact HTTPS return to the opener's origin is permitted by cross-site jump protection outside safety mode; arbitrary automatic cross-site jumps remain guarded.
- Automatic popup denial and safety mode remain separate. No automatic credentials, callback replay, code extraction, or forced page refresh is performed. An authentication tab is not closed just because its URL looks like a callback; the site can close its own popup, and the user can close it manually.

Device acceptance (original signed APK):
1. Tap a bookmark from a page with text entered; a new tab appears and the source draft remains intact. Explicit current/background menu items behave as labeled.
2. Ordinary links, including target=_blank when link guard is on, remain current-tab; named targets and downloads retain their original behavior.
3. Test a simple external HTTPS login link and an actual OAuth popup using window.open, then postMessage and window.close. Verify the original EngineSession keeps the page state; closing the foreground popup selects its original parent.
4. Test OAuth full-page redirect with state and a login form POST; no request is replayed or split at an unknown method/redirect. Test privacy and context isolation, and safety mode popup rejection.
5. Switch apps long enough for background tab suspension and return during OAuth; both live native windows should remain intact. Try manual close, multiple windows and reordered tabs.

## Floating tab and display order

- Long-press an ordinary web tab and choose Floating window. Exactly one floating tab is supported. The main browser can keep another tab (or the homepage) selected; the floating view renders that tab's live EngineSession, not a cloned page.
- The small window can be dragged by its title, closed without closing the underlying tab, or expanded back into the main browser. Selecting its card automatically expands it and releases the floating display first. Private/isolated/task tabs never enter floating mode. Permission prompts, downloads and fullscreen requests expand the floating tab into the main browser when possible.
- While the tab is in floating mode its card shows an independent status in addition to any manual keep-running badge; the temporary background protection does not toggle the persistent keep-running preference. Native login windows started from a visibly floating tab open in the main area and retain the floating opener until the popup closes.
- The default tab tray presentation orders normal and private groups separately from oldest to latest access (stable ties), regardless of list or grid view. Manual drag order remains available and reversible via the automatic ordering switch.

Additional original-signed APK acceptance:
6. Open a page with an editable form, then float that tab. Move the small window, type into it, switch the main tab, expand and verify the document session is the same. Close only the small window, then reopen its retained tab.
7. Check the independent status in both list and grid, including when keep-running is also enabled. Open the tab tray and confirm the small window hides without duplicating or destroying its session; return and verify it reappears.
8. Rotate, background/resume, switch to private browsing, start a download/permission prompt or sign in from the small window while the main area is on the homepage. Verify sensitive and fullscreen flows expand appropriately and no two GeckoViews bind one session.
9. Recently accessed tabs should move to the bottom, with normal/private groups independent. Apply a manual reorder, restore automatic order, then search and clear tabs to check the correct IDs are used.

### First-party sign-in handoff

The default automatic cross-site guard can also interrupt a first-party ChatGPT login document when it hands off to its authentication host through JavaScript without a Gecko gesture event. The narrow runtime-only login chain permits the exact HTTPS ChatGPT / OpenAI auth origins only, expires per EngineSession, and is cleared on leaving those origins or entering safety mode. This does not allow arbitrary external identity providers, replay a request, disable popup protection or store login parameters. Native windows, server redirects and explicit gestures remain handled by the engine.
