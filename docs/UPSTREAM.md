# Staying current with upstream

Super Artemis builds on Artemis, Moonlight, moonlight-common-c and Apollo, and borrows fixes from several forks. This file is the rule for keeping up with them, for both features and security.

## What is tracked

`scripts/upstream_sources.json` lists every repository and branch, with the last commit someone reviewed:

| Role | Repositories |
| :--- | :--- |
| Base | ClassicOldSong/moonlight-android (`moonlight-noir`) |
| Upstream | moonlight-stream/moonlight-android |
| Native core | ClassicOldSong/moonlight-common-c, moonlight-stream/moonlight-common-c (our fork: Arora-Sir/moonlight-common-c, branch `super-artemis`) |
| Host | ClassicOldSong/Apollo |
| Forks | qiin2333/moonlight-vplus, derflacco/moonlight-android (`moonlight-noir` and `Artemide_Experimental_Async`), MikalaiKryvusha/KAST (`moonlight-noir`), Rafael-CN/VibeArtemis (`dev`), coroiu/twilight-android (`moonlight-noir`), logabell/moonlight-android (`moonlight-noir`), 4had45/moonlit-artemis (`moonlit`), MrOz59/Hestia-Android (`moonlight-noir`), kefrens/ariane-android (`ariane-main`), joemossjr16/artemis-android-pyrowave (`pyrowave`), Taveszfito/Artemis-Extended-Native-Wireless-DualSense-Features (`agent/controller-emulation-settings`) |

Add a repository there when code is taken from a new source, so it is watched from then on.

## How changes are found

- On the 1st of every month the "Upstream watch" workflow runs `scripts/upstream_watch.py` and updates one open issue labelled `upstream-watch` with new commits (likely fixes are flagged), releases and published security advisories since each `reviewed` commit.
- Run it locally at any time with `python scripts/upstream_watch.py` (set `GH_TOKEN` for a higher API limit).
- Dependabot (`.github/dependabot.yml`) opens pull requests for Gradle libraries, GitHub Actions and the native submodule, and GitHub security alerts cover known vulnerable dependencies.

## When to review

- Security advisories and fixes for crashes, hangs or data exposure are reviewed as soon as they appear.
- Everything else is reviewed before every release and whenever the monthly issue lists new items.
- Before tagging a release, the report must show nothing unreviewed.

## How to take a change

1. Read the actual diff and the reasoning behind it. Prefer small, proven fixes. Large rewrites need a device test plan before they are taken.
2. Port with authorship: `git am` or `git cherry-pick` keeps the original author for clean picks. A hand port carries a `Co-authored-by:` trailer with the author's GitHub noreply address. Every commit lists its sources in a `Refs:` line (see CONTRIBUTING.md).
3. Keep upstream files close to upstream: change only what the fix needs and keep each file's line ending style (BUGS.md, BUG-008).
4. Add the people to `app/src/main/res/raw/credits.json`, run `python scripts/render_credits.py --write`, and add a CHANGELOG entry.
5. Run the unit suite and the device checks the change touches.

## Recording the review

After a review, mark every source as reviewed:

```
python scripts/upstream_watch.py --mark-reviewed
```

Commit the updated `scripts/upstream_sources.json` with the ports, so the next report starts where this review ended. Close the issue when it lists nothing new.

## 1.3.1 review, 2026-12-31

Compared all 17 tracked branches against their saved markers and checked releases and published security advisories. Fifteen branches were unchanged. The two advancing branches are listed below. No newly published advisory appeared in the tracked repositories. The review records dispositions for the release. Potentially relevant fixes were checked against their commit descriptions, file lists and corresponding local paths. The other commits were triaged by title and scope.

- [Moonlight common-c](https://github.com/moonlight-stream/moonlight-common-c/compare/f007641bd148...44e770af3c04c440bca21856785bde3e936bf163) had 47 commits and no new GitHub release. Defer native packet and input validation, RTSP cleanup, connection teardown races and audio jitter handling to the native core review. Prioritize the termination callback race and the audio reordering wait fix. Verify reconnect, packet loss and long audio playback on the eventual candidate. The native pairing and server identity changes add APIs this Android fork does not use.
- [Moonlight V+](https://github.com/qiin2333/moonlight-vplus/compare/1ff3e1a527fd...18071b0738413c374f1c1749f0885cc23d944ced) had 77 commits. [Releases](https://github.com/qiin2333/moonlight-vplus/releases) included v12.19.0 and v12.19.1-rc.3. The zero-scale crash comes from V+'s per-app copy and resolution callback. This fork sends the scale to the host and has no matching dividing callback. The keyboard gesture fix applies to V+'s separate touch handler. This fork already wakes codec recovery waiters before closing the frame scheduler, covering the main shutdown ordering change.
- Track the V+ controller battery change ([#1016](https://github.com/qiin2333/moonlight-vplus/pull/1016)) separately. This fork still queries Android battery state on a worker. Removing generic polling would also remove battery reporting for system-managed controllers. Test controller stalls, reconnect and battery reporting on affected hardware before deciding. Also defer Android 17 external touchpad routing and audio focus changes until they can be tested with the relevant hardware and streaming paths. Crown, EasyTier, remote invites, Dolby Vision passthrough and V+ CI cache changes are specific to that fork.

The 1.3.1 review took no upstream ports.

## Deferred upstream changes

Marking a source as reviewed moves its reviewed commit forward, so anything reviewed and not taken is listed here to stay visible. Each entry needs its own branch and a long stream test before it is taken.

- moonlight-stream/moonlight-common-c, reviewed 2026-11-18. Taken on 2026-11-20 for 1.3.0 and credited to Cameron Gutman: the `isInSubnetV6` mask fix (`dc09c9f2e`), the `motionType` check (`f0df33caf`), the ENet batching fix for mouse and UTF-8 input (`d5b38a3ac`), the multi-waiter fix for Lbq and PLT_EVENT (`eac4c469c`) and the `LiGetEstimatedRttInfo` race fix (`a0262e78e`, merged by hand, with `stdatomic.h` included explicitly). Still deferred: the VideoDepacketizer lock (`e64327c86`), which needs newer upstream interfaces that this fork does not have (frame type flags and microsecond timestamps) and conflicts in 5 places, and the RTP stats redesign (`541e39683`), which the app does not need because it never calls the RTP stats functions and only uses `LiGetPendingVideoFrames`. Revisit both when the fork is rebased onto a newer upstream core.
- qiin2333/moonlight-vplus, reviewed 2026-11-18 and not taken for 1.2.0: the DualSense Bluetooth host state check (`37a3b3b80`, a test only change in a haptics path this fork does not have) and the bounded long vibration stop (`2318af027`, built on vplus's authored haptics pipeline, which this fork does not have). The ARM64 AES detection (`6c58f7a76`) was ported on 2026-11-19 and credited.
- The review for release 1.2.0 found no security advisory for any readable source. Four sources answered 403 and could not be read.
- qiin2333/moonlight-vplus, reviewed 2026-11-21 (21 commits since `c8619aaaf6f3`, releases v12.15.28 to v12.15.31) and not taken. No security advisory was published for any source. The input fixes (`6740261d7` accessibility key sequence ownership, `4c217ec53` keyboard state while the stream is paused, `e7272f407` external mouse sending absolute coordinates after remote desktop mode is turned off, `7b24f56f0` stylus input after pan and zoom) are written against vplus's Kotlin `Game.kt` and `KeyboardInputHandler.kt` and its own remote desktop mode and accessibility service, which this fork does not have, so they cannot be cherry-picked. Revisit them if the same symptoms show up here. The rest is vplus's own UI (crown profile editor, performance monitor menu, switch styling), Chinese string work, native keyboard capture for Android 16.1 and external stream windows (needs a device this fork's owner does not have), and release and CI bookkeeping.
- Rafael-CN/VibeArtemis, reviewed 2026-11-21: two repository hygiene commits (planning docs and agent config moved out of the public repo), nothing to take.
- Review of the 2026-12-01 Upstream watch report (issue 17). Taken: the mouse emulation fix, same symptom as derflacco/moonlight-android#41 by ThrowStuff, implemented independently and credited. Not taken: moonlight-common-c `b4ee1cea3` (MPEG-2 and H.263+ negotiation, a Sunshine extension with no MediaCodec use), vplus `269a2edd8` (Native resolution on TV, written against Kotlin code this fork lacks), vplus `9b70cc970` and `fa6f7466d` (launcher aliases, none here), vplus `f833dbd4f` and `57c58dabe` (external display, out of scope), vplus `72f4a3edd` (PyroWave statistics, no PyroWave decoder here), vplus `bbf5f275f` (ColorOS floating ball refresh rate, no floating ball window here, revisit only if a 90 Hz drop is reported on ColorOS) and the derflacco settings export, CPUboost, mchelper and Snappy Input work. Deferred to the native core rebase: moonlight-common-c `b618ef257` (C23 const warnings) and `ff7604063` (enet submodule update), vplus `656af1929` (a submodule pointer bump, the change itself is inside moonlight-common-c). Deferred until it has its own branch and a long stream test: the derflacco AAudio renderer. The remaining vplus UI and bookkeeping commits were judged by title only.
- Assessment 2026-12-05 of the two deferred moonlight-common-c commits `b618ef257` (C23 const warnings) and `ff7604063` (enet submodule update): both live inside the native core submodule, which points at the `super-artemis` branch of the fork. Taking either means committing in that fork and bumping the pointer, an edit in another repository, and the enet bump also needs a connect and ping test on the Tab and the phone. Neither object is in the local submodule clone, so the diffs were not read. Blocked until the next native core rebase, and the first one has no runtime effect.
- qiin2333/moonlight-vplus, reviewed 2026-12-09 (23 commits since `e04ff46f6b06`, releases v12.18-rc4 to v12.18-rc6) and nothing taken. No security advisory was published for any source. The physical touchpad gesture fixes (`390993ea3`, `ec77cc137`, by Yundi339) repair vplus's own `HardwareTouchpadGesture` handler and remote desktop mode, which this fork does not have. The decoded frame queue (`8b2502096`) is built on vplus's Kotlin `FramePacingController`. The route, EasyTier, crown button and settings work belongs to vplus's own features. Judged by titles and file lists, not by reading every diff.
- moonlight-stream/moonlight-android, reviewed 2026-12-27 (59 commits since `b48494cb96bf`). Taken: the host reply, discovery and native allocation hardening, the STUN lookup, PC removal race, subnet match, controller and stream screen crash guards and jmDNS 3.6.5, all credited in credits.json. Not taken: the stable server identity work (`36fbd430b`, `004c3abfb`, `957a3805e`, `4078d6a6b` and the related database commits), because this fork has no server identity. The move of pairing into moonlight-common-c (`d335c81e7`, `176b9604d`, `32664c901` and related), which needs a native core rebase. Same key certificate renewal (`8bc365ae1`, `3b21c0a2e`), which loosens exact certificate pinning. Call timeouts (`0b098b30d`), because a total time limit can cut off box art on a slow link. Decoder changes (`bc862139d`, `3323ab8fa`), JNI refactors that matter only on crash paths (`850b46c76`, `af56f6372`, `3946df1be`) and refactors with no visible change. `ac389578b` and `745a21194` are already covered by stricter code here.
- moonlight-stream/moonlight-common-c and qiin2333/moonlight-vplus, not reviewed on 2026-12-27, so their markers are unchanged. moonlight-common-c has input and packet validation fixes waiting, which need commits in the `super-artemis` submodule branch and a long stream test.
- qiin2333/moonlight-vplus, reviewed 2027-01-01 (11 commits since `18071b073841`, release v12.19.1-rc.4, 0 published security advisories) and nothing taken. The four fix commits were inspected against their diffs and local code. Controller window focus recovery (`3dae543ef`, [qiin2333/moonlight-vplus#1135](https://github.com/qiin2333/moonlight-vplus/pull/1135)) patches V+'s `ControllerInputFocus` gate, which this fork does not have (`ControllerHandler` never drops input on a cached focus flag, and `GameMenu.runWithGameFocus` polls live `hasWindowFocus()`). Host route cleanup and `discoveryRevision` (`f3e3ff0d8`, [qiin2333/moonlight-vplus#1139](https://github.com/qiin2333/moonlight-vplus/pull/1139)) target V+'s `HostRoute` multi-route history and concurrent pollers. Here, `ComputerDetails` stores one slot per address type, `ComputerManagerService` serializes polling per PC under `networkLock`, and `wouldReplaceHomeAddress` already protects LAN addresses from Tailscale overwrites. Remote long-press release guard (`be765fb90`, [qiin2333/moonlight-vplus#1140](https://github.com/qiin2333/moonlight-vplus/pull/1140)) patches V+'s Compose `AppActionSheet.ConfirmKeyHandler`. Here, `PcView` uses the platform `ContextMenu`. Desktop mouse capture mode and pointer speed (`f4bd2a8da`, [qiin2333/moonlight-vplus#1143](https://github.com/qiin2333/moonlight-vplus/pull/1143)) replace V+'s `checkbox_absolute_mouse_lock` and extend its Compose `GameMenuCards`, which do not exist here. The remaining seven commits are V+ partnership UI and translations (`cd64143df`, `efe64b3d6`), update workshop animation (`7d2cd5436`), local background image picker (`e238515d8`), EasyTier remote enrollment and identity key guard (`5d0cc0e38`, `cae8578a1`), and release sync (`f7e27fb9b`).

## Candidates for a future edition

Assessed on 2026-12-05 from the upstream diffs, file lists and sizes, not from reading every line of native code. Each needs its own branch, credit and the test named here before it is taken.

- derflacco AAudio renderer (`cfea59856`, about 535 added lines, a native low latency audio output with a Java wrapper). Do first. This fork only has the AudioTrack renderer, so lower audio latency is not yet covered. Keep AudioTrack as the fallback. Credit derflacco and find the original author of the cherry-picked commit before crediting. Test: S24 and one older phone, a stream of 60 minutes or more in stereo and 5.1, a Bluetooth headset switch, and a measured output latency.
- derflacco CPUboost (`dc7ad4a86`, `c042cfe32`, `40dea0962`, CPU warm-up and affinity). Maybe, after AAudio. It costs power and heat and the gain depends on the device, so it would be an off by default setting. Take it only if an A/B run on the S24 over 30 minutes or more shows a measurable gain in decode time or jitter.
- Skipped: the derflacco Snappy Input rework (it overlaps the mouse emulation fix and has no objective test), derflacco mchelper (needs an NVIDIA device), vplus PyroWave and video negotiation (no PyroWave decoder here, and `656af1929` could not be read), vplus Native resolution on TV (already covered by this fork) and common-c MPEG-2 and H.263+ negotiation (no benefit on current hosts and a new hard failure path). Reopen a skipped item only when a user reports the problem it solves.
