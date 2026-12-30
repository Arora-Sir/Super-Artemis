# Super Artemis project rules

Super Artemis is a fork of Artemis (ClassicOldSong/moonlight-android, branch `moonlight-noir`). Start with docs/CONTEXT.md for the current state, then docs/ARCHITECTURE.md, docs/SETUP.md and docs/BUGS.md.

## Always

- Credit every person, PR, issue and commit used: `credits.json`, `Co-authored-by:` trailers with GitHub noreply addresses and `Refs:` lines (CONTRIBUTING.md).
- Follow docs/UPSTREAM.md: before every release and whenever the monthly "Upstream watch" issue lists new items, review upstream and fork changes for security fixes, bug fixes and features, port what fits with credit, then run `python scripts/upstream_watch.py --mark-reviewed`.
- Keep `Game.java` and `StreamSettings.java` as wiring only. New behaviour goes in its own package (`actions/`, `menu/`, `customkeys/`, `gestures/`, `session/`, `backup/`, `about/`, `theme/`).
- Keep each upstream file's line ending style (docs/BUGS.md, BUG-008) and change only what a feature needs.
- UI: every editor edits a draft with Save and Undo, and asks before discarding changes. No tap destroys data without a way back.
- UI: the current choice in a list is highlighted as well as ticked, and the list opens scrolled to it.
- UI: Search and Add sit in a fixed header, search filters in place without a second popup, and common actions are icon buttons with a long press tooltip and a content description.
- UI: labels never break mid word or lose their meaning to an ellipsis. Wrap at spaces or "+" and show the full name on long press.
- Update docs/CONTEXT.md, CHANGELOG.md (Unreleased) and, when structure or a workaround changes, docs/ARCHITECTURE.md and docs/BUGS.md in the same change.
- At the start of a session read `HANDOFF.md` (local, gitignored) for the stable context, rules and release process, then `PROJECT_TRACKER.md` for the live state.
- Keep `PROJECT_TRACKER.md` (local, gitignored) current: read it before any change, add new findings first, tick items only when verified on a device or by a passing test, and log what was done.
- Docs use no em dashes, en dashes or double hyphens. Run `python scripts/clean_dashes.py --check` on changed docs.
- The unit suite must show no failures (595 tests at 1.3.0). The five failures inherited from upstream are fixed (docs/BUGS.md, BUG-009).
- Never stage or commit local diagnostic logs, device screenshots, personal media, device test backups, or local working notes (`docs/logs/`, `docs/images/`, `bugs/`, `logs/`, `*.log`, `backup.tar`, `ui.xml`, `HANDOFF.md`, `PROJECT_TRACKER.md`). Keep all local test assets strictly gitignored to guarantee zero personal data or debug noise reaches the public repository.
- Run `python scripts/public_scan.py` before every push and fix every finding. The pre-push hook runs it too. Private words that must stay local go in `.public-scan-words`.
- Never commit or push without showing the diff, message and branch and getting an explicit yes.
