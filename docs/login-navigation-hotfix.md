# Login navigation hotfix (stable 2.51 base)

The old media navigation script replaced window.open with a location assignment and rewrote targets. The old request middleware also replayed native OPEN as loadUrl and closed the prepared window. Both lose original browsing context / opener and may break an authorization, even if the URL itself is valid.

- Preserve native Gecko windows and close/return relationship; retain popup prompts and safety-mode policy, and protect a live opener/child pair from background suspension.
- Ordinary trusted top-level anchors still follow the existing current-tab preference. Explicit authorized windows and form submissions retain native browser semantics.
- Cross-site automatic jump protection still denies untrusted jumps. A runtime-only, per-session, expiring exception permits only the exact HTTPS ChatGPT/OpenAI first-party login flow (chatgpt.com or chat.openai.com auth route, auth.openai.com/auth0.openai.com, and return). No arbitrary external host is allowed by that rule, no URL or credential is persisted, and safety mode is not bypassed.
- No changes to user cookies, account data, browser engine, APK signing, or the separate browser-core refactor are included.

Reproduction checklist on original-signed device: open ChatGPT, tap login, observe first-party auth page rendering, and test a native popup provider that closes back to its original page; verify ordinary unsolicited cross-site redirects remain blocked and safety mode still prevents popups. Device login remains unverified. The original user report is consistent with the existing silent deny and window-flattening defects but does not prove a unique cause.
