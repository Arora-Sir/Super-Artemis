# Super Artemis architecture

An ADB shell UserService loads a native library and exchanges physical input events and control messages with the stream over dedicated pipes. The helper closes its input descriptors if a fresh challenge goes unanswered or a pipe fails. Ordinary Android input remains available for devices without an exclusive grab. Shizuku consent is stored in a device-local preference file excluded from backup and restore.

Super Artemis is a fork of [Artemis](https://github.com/ClassicOldSong/moonlight-android) (itself a fork of Moonlight for Android). This document describes how the fork is put together today, which parts are upstream code, which parts are new, and why the non-obvious choices were made. Planned work lives in [CONTEXT.md](CONTEXT.md), not here.

## Layers

```
Android UI (Java, androidx)
  PcView / AppView ............ host and app lists
  StreamSettings .............. settings screen (PreferenceFragmentCompat, search)
  backup/ ..................... backup and restore dialogs, file format, merge and replace strategies
  Game ........................ the stream activity (input, overlays, in-stream menu, mic lifecycle)
        |
Java stream layer
  nvstream/NvConnection ....... connection setup, pairing, launch and resume
  nvstream/StreamConfiguration  per-stream options (resolution, codec, mic, control timeout)
  nvstream/jni/MoonBridge ..... JNI surface into the native core
        |
Native (app/src/main/jni/moonlight-core)
  callbacks.c, simplejni.c .... JNI glue, Opus mic encoder thread
  moonlight-common-c .......... git submodule: Arora-Sir/moonlight-common-c, branch super-artemis
                                (native test: scripts/native_tests/run_depacketizer_test.sh <adb serial>)
        |
Host: Apollo (RTSP, video, audio, control stream over ENet, mic stream over UDP)
```

## Modules added or changed by the fork

| Area | Files | Responsibility |
| :--- | :--- | :--- |
| Microphone capture | `binding/audio/MicrophoneCaptureManager.java` | Opens AudioRecord (UNPROCESSED, then VOICE_RECOGNITION, then MIC), runs the `MicStreamCapture` thread and feeds PCM to the native encoder |
| Microphone state | `binding/audio/MicrophoneStateStore.java`, `preferences/PreferenceConfiguration.java` | Resolves the "Microphone at stream start" setting (off, on, follow last state) and remembers the last manual state per host |
| Microphone lifecycle | `Game.java` (`applyMicrophoneInitialState`, `toggleMicrophoneCapture`) | Starts capture after the connection is up when the setting asks for it, and pauses or resumes capture from the in-stream menu |
| Native mic path | `jni/moonlight-core/callbacks.c`, submodule `MicrophoneStream.c` | Opus encoding on a native worker and the negotiated mic stream to the host |
| Control stream timeout | `StreamConfiguration`, `MoonBridge.startConnection`, `callbacks.c`, submodule `ControlStream.c` | Passes the "Network drop grace period" to the ENet peer timeout |
| Stream actions | `actions/StreamAction.java`, `actions/StreamActionRegistry.java`, `actions/StreamActionHost.java`, `GameActionHost.java` | One catalog of everything a user can trigger in a stream, with stable IDs, live availability, on/off state and labels. Menus, the quick-action bar and gestures run actions through `StreamActionHost`, which `GameActionHost` implements on top of `Game` |
| In-stream menu | `GameMenu.java` (facade), `menu/GameMenuLayout.java`, `menu/GameMenuRenderer.java`, `menu/MenuSections.java`, `menu/GameMenuEditor.java`, `res/layout/game_menu_*.xml` | The sectioned Quick Menu (pinned actions, Session in red, Menu), the Advanced Menu with "Back to Quick Menu", one RecyclerView renderer for the list, compact and grid styles, and the editor with the only style picker (List, Grid, Compact) next to a live preview. `GameMenuLayout.menuActions` is the configurable list without Settings, which the Quick Menu shows as a gear beside Search. Stacked sections are the default. A separate app-wide setting permits the same section order side by side for Grid on wide tablets. Settings from a stream runs `Game.openSettingsAndResume`, which marks the session and opens `StreamSettings` with `EXTRA_RESUME_STREAM`, and closing it reconnects through `SessionResumer.resumeNow` |
| Quick-action bars | `menu/BarSets.java` (sets, bars, grid fill), `menu/QuickActionBar.java`, `menu/QuickBarEditor.java`, `menu/QuickBarLayout.java` (item format and the corner keys of earlier versions), hooks in `Game.java` (`initQuickActionBar`, `connectionStarted`, picture-in-picture) | Any number of bars per set, each at one of nine anchors with a dp offset, as a grid of 1 to 20 rows and columns filled from the anchor corner. Bars are clamped on screen after layout. FloatingMenuPlacement uses the measured, translated bounds of visible bars, collapsed handles and idle peeks to resolve the button position without changing the bar anchors. One set is active, the Quick Menu switches sets, and sets are read through the profile overlay and saved into the active profile. The editor draws the set to scale and edits anchor, grid, offset and items per bar. On wide screens `QuickBarEditor.arrangePanes` splits it into two panes that scroll on their own, the settings on the left and the button list filling the right side |
| Special keys | `customkeys/` package (`BuiltInKeys` with the More keys group, `SpecialKeys`, `SpecialKeysManager`, `CustomKeyStore`, `CustomKeyEditor`, `KeyStep`, `FlowRunner`, `KeyPicker`, `IconPicker`, `KeyNames`, `IconCatalog`, `RecorderKeyboard`, `Hotkey`, `HotkeyDispatcher`), `Game.runKey`, `Game.hotkeyDown`, `res/layout/dialog_custom_key_editor.xml`, `res/layout/custom_key_step_row.xml` | Every special key is a list of steps (shortcut, Unicode text, wait, hold, release, repeat, stream action). `FlowRunner` runs one key at a time on a background thread and releases held keys at the end, on cancel and when the stream stops. Cancel interrupts the running step, so a long wait ends at once. A one-step key is stored as before and flows add a `steps` list next to `keys`. `KeyPicker` creates a key from any picker and hands it back. A key can carry a phone hotkey (`hotkey` and `hotkeyToPc` in the JSON), which `HotkeyDispatcher` matches in `Game.handleKeyDown`: it releases the modifiers already sent, runs the key and swallows the key down and up. `RecorderKeyboard` is the sectioned recorder for phones in portrait |
| Settings screen | `preferences/StreamSettings.java` (`setupSearchBar`, `onSearchResultClicked`), `preferences/SettingsSections.java`, `preferences/SettingsListStyle.java`, `preferences/AppStylePreference.java`, `res/layout/activity_stream_settings.xml`, `res/xml/preferences.xml` | A search bar fixed above the list opens SearchPreference in its own overlay, `search:keywords` and `StreamSettings.SEARCH_SYNONYMS` let everyday words find settings, collapsed sections expand before a result is highlighted. SearchPreference is vendored in `third_party/searchpreference` (MIT, from v2.5.1) and patched to return every match ranked by title, then section, then summary, entries and keywords, then synonyms, because the published library keeps only its 10 best fuzzy scores (see its README). Wide screens get a section list that jumps to and follows the current section. Material You draws each section as one rounded container |
| Backup and restore | `backup/` package, `res/layout/dialog_backup_options.xml`, `res/layout/dialog_restore_preview.xml` | Exports and imports one `.sabackup` file with typed SharedPreferences, profiles, the PC list and optional pairing keys, saved through the file picker or shared. `BackupCrypto` encrypts it with a password (AES-256-GCM, PBKDF2-HMAC-SHA256, authenticated header), `BackupOpenActivity` opens files from other apps, `RestoreSelection` holds the parts the user ticked and `DeviceCompatibility` lists settings the device cannot use. `BackupRestoreController` runs the dialogs and file pickers, `BackupRestoreManager` moves bytes, `BackupCodec` owns the format and validation (`minReaderVersion` for newer files), the `*Snapshot` classes capture and restore one kind of data each, `RestoreStrategy` decides merge or replace, and `RestorePreview` describes the outcome before anything is written |
| Decoder | `binding/video/MediaCodecHelper.java` (`applyFrameworkLowLatencyPostStart`), `MediaCodecDecoderRenderer.java` | Requests framework low latency again after the codec starts (Android 11+) |
| Stylus | `ui/StreamView.java` (`init`) | Disables automatic handwriting on Android 13+ so stylus strokes reach the host |
| App style | `theme/ThemeManager.java`, `theme/AppStylePicker.java`, `AppTheme.MaterialYou` in `res/values/styles.xml` and `ui/ThemedDialogs.java` | Material is the only app style. Android 12 and later can use wallpaper, preset or custom palettes. Earlier versions use the static Material 3 palette. AMOLED Black and its surface lift are applied over Material. On first read, a legacy Classic selection is migrated by updating only `list_app_style`, including when an older backup restores it. Activities apply the theme before inflating and rebuild when the palette or AMOLED settings change |
| Leaving the stream | `session/BackgroundPolicy.java`, `session/ResumeStore.java`, `session/SessionResumer.java`, hooks in `Game.java` (`onUserLeaveHint`, `onStop`, `rememberSession`), `PcView.java` and `AppView.java` (`onResume`) | Disconnect, resume when reopened (pending resume for 30 minutes, relaunched through `ShortcutTrampoline`) or picture-in-picture, plus connecting to the last PC on app start |
| Gestures | `gestures/` package (`GestureBindingStore`, `MultiFingerGestureRecognizer`, `MultiFingerTapDetector`, `GestureDispatcher`, `GestureEditor`), hook at the top of the finger branch in `Game.handleMotionEvent` | Maps 3, 4 and 5-finger taps, double taps and holds (0.5, 1 or 2 s) and 3 and 4-finger swipes to an action, a special key, a key combo, the Quick Menu, a middle click or Nothing. The recognizer runs before every touch mode, so gestures work in pan and zoom too. Fingers must land within 250 ms. Swipes and holds claim their finger count at landing, and a tap is claimed at the first finger lift, before the two-finger touch modes can read the lifts as a right click |
| Diagnostics | `diagnostics/CrashReporter.java`, `ui/SafeRun.java`, hooks in `ArtemisApplication` and `PcView.completeOnCreate` | Saves a report for a Java crash (stack trace and the app's own log through `logcat --pid`), reads native crashes and ANRs from `ApplicationExitInfo` on Android 11+, offers the report once on the next launch, and sends logs to a new or existing GitHub issue, Downloads, any app or the clipboard. SafeRun guards menu entries, bar buttons, gestures and Settings editors so an error is logged instead of ending the stream |
| Credits | `res/raw/credits.json`, `scripts/render_credits.py`, `about/CreditsRepository.java` | One credits source rendered into the README, the release notes and the in-app credits |
| Design foundation | `ui/Dialogs.java`, `ui/FlowRow.java`, `res/values/attrs_superartemis.xml`, `res/values/styles.xml` (dialog themes, type scale, buttons), `res/drawable/bg_*.xml` | Color roles (`saSurfaceContainerHigh`, `saPrimary` and so on) resolved from the Material palette and AMOLED overlays, one rounded centered dialog treatment, one type scale, compact headers with a leading icon and screen-specific actions, inline search that replaces the title, and dialog widths based on current window bounds minus system bars and cutouts. Switches, rounded text fields and segments share styles, every scrolling dialog area gets Material 3 scroll dividers from `Dialogs.fitWidth`, and `Dialogs.isCompact` stacks side by side content under 600 dp |
| Dialogs over the stream | `ui/ThemedDialogs.java`, `ui/Dialogs.java`, `StreamDialogsTest` | Every dialog the stream, the PC list or the app list builds gets the app style context, and a test reads the sources and fails on a dialog built without it |
| Two-target settings rows | `preferences/SwitchTargetPreference.java`, `res/drawable*/bg_switch_target.xml` | The row opens an editor and the switch after a divider toggles the setting (used by Multi-finger gestures) |
| Drag to reorder | `ui/DragReorder.java` | One ItemTouchHelper setup for every editor list, with an edge scroll that starts at a useful speed and moves that match notifyItemMoved |
| Settings search engine | `third_party/searchpreference` (SearchPreference v2.5.1, MIT, vendored and patched) | Uncapped exact search ranked by title, section, details and synonyms. Its README lists every change from the original |
| About and support | `about/` package (`Links`, `SupportDialog`, `AboutDialogs`, `AboutSection`), `res/layout/dialog_support.xml`, `res/drawable-nodpi/support_upi_qr.png`, `res/drawable/ic_brand_*.xml` | Settings > About: a Support dialog (UPI card with QR, ID and UPI app button, PayPal), developer links with their icons, credits as cards with link chips, source, issues, privacy and version. Every external link of the fork lives in `Links` |
| Key labels and edits | `customkeys/KeyLabels.java`, `customkeys/KeyEditActions.java`, `customkeys/KeyTiming.java`, `res/layout/sa_action_chip.xml` | `KeyLabels` is the one place that decides how a key reads: the name or its keys, "Ctrl + M (Gemini Talk)" for a named shortcut, and "Key:" or "Flow:" in pickers. `KeyEditActions` edits an existing key from the bar editor, the menu editor, the gesture editor and the long press menu of a bar button, and saves under the same ID so every reference keeps working. `KeyTiming` sets how long a shortcut holds its keys and marks the Windows key like a keyboard does |
| Icon catalogue | `customkeys/IconCatalog.java`, `customkeys/IconPicker.java`, `res/drawable/ic_ck_*` | 235 icons in sections with search words. Saved IDs are never renamed or removed (`IconCatalogTest` keeps the original 75). The picker shows a title per section and a search field |
| Bar fit | `menu/BarFit.java`, hooks in `menu/QuickActionBar.java` and `menu/QuickBarEditor.java` | How many buttons fit a line on this screen and whether bars overlap. The saved per line value is the intent and the drawn value is the smaller of it and what fits, so the line wraps instead of clipping. Bars rebuild when the parent size changes |
| Picture-in-picture rules | `session/PipGuard.java`, `session/CallModeWatcher.java`, hooks in `Game.java` | One pure class decides when a stream may shrink into picture-in-picture (not during a call, screen off, the lock screen, split screen or the app's own screens) and when a stream that stopped because the screen turned off should reconnect later. Auto-enter follows the call state |
| Performance presets | `presets/` package, `res/raw/presets.json`, `res/xml/preferences.xml` row `pref_performance_presets` | A preset is a patch of settings stored in a settings profile with a fixed ID, so the settings of the app are never overwritten. Applying saves the current values as a "Before" profile and switching the profile off undoes it. A test checks every preset value against the real settings screen |
| Pure black and custom color | `theme/ThemeManager.java`, `theme/AccentColors.java`, `theme/ColorPickerDialog.java`, `theme/HsvPickerView.java`, `ThemeOverlay.SuperArtemis.Amoled` in `res/values/styles.xml` | Pure black is an overlay on either style that sets the window and every dialog to #000000 through the color roles `saDialogSurface` and `saDialogStroke`. The Custom scheme feeds a picked color to the dynamic color engine as its seed |
| Lock key help | `hosthelp/LockKeyHelp.java`, `res/layout/dialog_lock_help.xml`, `scripts/host/SuperArtemisLock.ahk`, `docs/lock-key-options.md` | Windows ignores a Win+L that a stream injects. The Settings row shows the AutoHotkey script and a Copy button, and the findings page lists every option. |
| Support row heart | `preferences/HeartPreference.java`, `res/drawable/ic_sa_favorite_red.xml` | A red heart whose drawable beats between 90 and 100 percent of its box, only while visible and only when system animations are on. |
| Surface lift | `theme/AmoledLadder.java`, `theme/SurfaceLiftDialog.java`, `theme/LiftSlider.java`, `preferences/AmoledBlackPreference.java`, `ThemeOverlay.SuperArtemis.Amoled.Lift0` to `Lift9` (level 4 is the base overlay) in `res/values/styles.xml`, `res/layout/dialog_surface_lift.xml` | Ten levels of the Pure black greys (cards, fields, highest), computed in straight steps from the flat, recommended and lifted greys. Level 4 (shown as 5 of 10) is the first look. The Pure black row is one `CheckBoxPreference` subclass: a tap on its text opens the dialog while it is on and the switch has its own zone. The slider only changes the sample in the dialog, Apply stores `amoled_surface_lift_10` and rebuilds the screen. `AmoledBlackTest` compares every overlay with the ladder. |
| Lock key command | `hosthelp/LockKeyAction.java`, hook in `Game.sendKeys` | Win+L from the built-in key runs an Apollo server command whose name contains Lock, and sends the keys with a one time hint when the host has none. |
| Update check | `about/UpdateChecker.java`, `about/UpdateDialogs.java` | A manual, anonymous request to the GitHub latest release API after a one time explanation. Parsing and version comparison are pure and tested, and only a link back to this project is ever opened |
| Stream start tries | `session/StartAttempts.java`, `session/StartMessages.java`, `nvstream/NvConnection.java` (`start`, `prepareApp`, `connectStream`), hooks in `Game.java` (`stageFailed`, `stageStarting`, `retryStart`, `onStop`) | A handshake the PC did not answer in time is tried again up to three times with a new session key and resume request, while the spinner stays up. It is tried again only while the streaming port still accepts a connection, so a blocked or closed port fails on the first try. `StartAttempts` holds the loop and the rules with no Android types, so tests drive it with a fake start. The error box names ports only when the PC's streaming port cannot be reached (BUG-083). |
| Network resume | `session/NetworkResumer.java`, `session/ResumePlan.java`, `ui/NetworkStatusCard.java`, `res/layout/view_network_status.xml`, hooks in `Game.java` (`checkNetworkDrop`, `startAutoResume`, `launchResumeIfVisible`) | After a stream ends in a network drop, the card shows the state and `NetworkResumer` waits for a connectivity callback and a TCP answer from the PC, with growing gaps and a five minute limit, then relaunches through `SessionResumer`. `ResumePlan` holds the rules as pure functions. |
| PC poll selection | `computers/PollSelection.java`, `ComputerManagerService.parallelPollPc` | All saved addresses are polled at once and the result with the highest precedence (local, manual, remote, IPv6) wins. A lower address that has answered wins after a 600 ms grace period, so a dead higher address cannot block it for its whole connect timeout. |
| Saved home address | `nvstream/http/ComputerDetails.update` | The host reports the address a request arrived on as its local address, so a reported Tailscale address never replaces a saved address outside the Tailscale range (BUG-082). |
| App language | `utils/AppLanguage.java`, language callbacks in `ArtemisApplication`, `preferences/LanguagePreference.java` | The app applies the chosen language itself when each screen is created and recreates a screen once when it returns out of date, never through the system app locale API, which relayouts the window and flashed black. The picker uses the shared `ChoiceList`. |
| Quick bar looks | `menu/QuickActionBar.java` (`STYLE_RAIL`, `STYLE_ROUND`, `STYLE_HANDLE`, peek tab, handle chip, manual hide, idle hide), `menu/IdlePlan.java`, `menu/QuickBarIdleEditor.java`, `res/drawable/bg_quick_*.xml` | Three looks for the same bars. The rail is one translucent container, round keeps a circle per button, and the handle shows one chip that opens the rail. An idle rail leaves a thin peek tab on its edge, and an idle handle closes into its chip. `IdlePlan` holds the two idle stages (dim after X seconds to an opacity, hide after Y seconds, edge tab opacity) as pure rules that count from the last touch, and `QuickBarIdleEditor` is the Settings dialog for its four values. A time of 0 skips that stage and a tab opacity of 0 leaves no tab. |
| Picker search | `ui/SearchField.java`, `ui/ChoiceList.java` (`enableSearch`), search box in `menu/QuickBarEditor.java` | One search rule for the gesture picker and the bar editor: every typed word must appear in the label. The bar editor pauses reordering while a search is active. |
| Quick Menu order | `menu/GameMenuLayout.java` (`getSectionOrder`, `setSectionOrder`), `menu/MenuSectionOrderDialog.java`, `menu/GameMenuEditor.java`, Settings row `pref_menu_section_order` | The three Quick Menu sections are shown in the saved order, set by dragging in Settings or directly inside the in-stream menu editor under its Section order tab. The editor preview updates live as sections are reordered. Damaged values keep every section once. |
| On-screen keyboard extras | `binding/input/virtual_controller/keyboard/KeyBoardLayoutController.java`, `Game.sendVirtualKey` | An Fn key swaps F1 to F12 for F13 to F24, an optional second row holds F13 to F24, and the keyboard rises above the quick bars while open. Keys without an Android key code travel as `vk:` tags and go out as Windows virtual keys. |
| Find panel | `ui/FindPanel.java`, `res/layout/view_find_panel.xml`, `ui/SearchField.java`, `ui/ChoiceList.java` (`enableSearch`), Find button in `menu/QuickBarEditor.java` | One full-screen search layer for the quick bar editor and the gesture picker. It lives in its own window, so the system keyboard never squeezes a dialog, and it handles the keyboard, system bars and cutouts itself. Type mode filters by words, press mode shows `RecorderKeyboard` and lists the items that send every key pressed. Rows are 48 dp targets with a screen reader state. |
| Quick bar preview | `menu/QuickBarPreview.java`, `menu/QuickBarLook.java` | The editor preview lays the real screen out at full size with the same views as the stream and shrinks it inside a frame that has the shape of the screen. `QuickBarLook` holds the rail, round and handle look for both the stream and the preview. |
| Mouse actions | `actions/StreamActionRegistry.java` (`mouse_left`, `mouse_right`, `mouse_middle`, `mouse_back`, `mouse_forward`, `scroll_up`, `scroll_down`), `StreamActionHost.mouseClick` and `mouseScroll`, `Game.mouseClick` and `mouseScroll` | Mouse buttons and the wheel are stream actions, so a bar, the Advanced Menu, a gesture or a special key App action step can send them. The gesture list hides `mouse_middle` because the older Middle mouse click binding already covers it. |
| Menu settings as actions | `actions/StreamActionRegistry.java` (`menu_style`, `quick_bar_style`, `menu_section_order`), `GameMenu` pickers | Settings that change how the menus and bars look are stream actions, so they can be pinned, listed in the Advanced Menu or bound to a gesture like any other action. |
| Packaging and CI | `app/build.gradle`, `.github/workflows/build-unified.yml`, `.github/workflows/docs-check.yml`, `.github/workflows/ci.yml`, `scripts/release/` | Package IDs `com.mohitarora.superartemis` (debug `.debug`), `SuperArtemis-<version>-<abi>-<buildType>.apk` names, environment-driven release signing, signed arm64 release builds and the credits check |

## Data and state

| Store | Location | Contents |
| :--- | :--- | :--- |
| Default SharedPreferences | `shared_prefs/<applicationId>_preferences.xml` | Every setting on the settings screen, the Quick Menu layout and style, the quick-action bar sets (`quick_bar_sets`, `quick_bar_active_set`, unless a profile holds them), the corner bar keys of earlier versions read once to migrate them, the hidden Advanced Menu actions (`game_menu_hidden_items`) and the gestures master switch (`checkbox_gestures_enabled`), gesture bindings |
| Named SharedPreferences | `HiddenApps`, `specialPrefs`, `OSC`, keyboard layout files, `MicrophoneState` | Hidden apps per host, custom keys JSON (`{data:[{id, name, sticky, icon, keys}]}` with keys as Windows VK hex) with the hidden built-in keys, their icons and the key order, on-screen control layouts, per-host last mic state |
| Device-only SharedPreferences | `DecoderTombstone`, `GlPreferences`, `SessionResume`, `CrashReporter` | Crash counters, GPU fingerprint, the last stream with its pending resume time and the newest exit record already offered, never backed up |
| Diagnostics | `files/diagnostics/last-crash.txt`, `files/diagnostics/handled-errors.txt` | The last crash report until it is offered, and errors SafeRun caught, both included in the diagnostic log |
| Profiles | `files/profiles/profiles.json` | Settings profiles, overlaid on the default prefs by `ProfilesManager`. `profiles/ProfileScope` is the one list of app-wide settings, which the profile editor (the Settings screen in profile mode) greys out with a note. `ProfilesActivity` shows them as cards (`row_profile.xml`) with a title bar and themed dialogs |
| Paired PCs | `databases/computers4.db` via `ComputerDatabaseManager` | UUID, name, addresses, MAC and server certificate per PC |
| Client identity | `files/uniqueid`, `files/client.crt`, `files/client.key` | The pairing identity the host trusts |

## Control flows

### Stream start and microphone negotiation

```
Game.onCreate -> StreamConfiguration (enableMicrophone, controlPeerTimeoutMs)
  -> NvConnection.start -> MoonBridge.startConnection -> LiStartConnection (native)
     RTSP DESCRIBE: host advertises opus mic support
     RTSP SETUP/PLAY streamid=mic (only when the mic setting is on and the host supports it)
  -> connectionStarted -> Game.applyMicrophoneInitialState
     off ............... nothing starts (no AudioRecord, no encoder, no privacy indicator)
     on ................ MicrophoneCaptureManager.startStreaming
     follow last state . MicrophoneStateStore.getLastState(host) decides
```

### Mute and unmute during a stream

```
Quick Menu "Unmute microphone" -> Game.toggleMicrophoneCapture
  -> RECORD_AUDIO granted? (otherwise request, resume in onRequestPermissionsResult)
  -> MicrophoneCaptureManager.startStreaming -> AudioRecord + native Opus encoder start
Quick Menu "Mute microphone" -> MicrophoneCaptureManager.stop
  -> AudioRecord released, encoder cleaned up, mic UDP socket stays open for the session
Manual toggles write the per-host state used by "Follow last state".
```

### In-stream menu

```
Back key / floating button / a gesture bound to the Quick Menu (five-finger tap by default) -> GameMenu.showMenu
  -> StreamActionRegistry actions, filtered by isAvailable(GameActionHost), labels from the live state
  -> Quick Menu   Actions: pinned IDs in user order
                  Session: Disconnect and Quit in red (always present, not configurable)
                  Menu:    Advanced Menu, Customize menu, Cancel
                  (the three sections appear in the order saved by the Quick Menu section order setting)
  -> Advanced Menu  Actions: every available action not pinned
                    Controller: input device options
                    Menu: Back to Quick Menu, Cancel
  -> GameMenuRenderer draws list, compact or grid in one RecyclerView (style read on every open)
Customize menu -> GameMenuEditor: style picker, drag to reorder, live preview from the same renderer
```

### Backup and restore

```
Backup: BackupRestoreController dialog (pairing keys switch off by default, password required with keys)
  -> Save to device (SAF CreateDocument) or Share (FileProvider, ACTION_SEND)
  -> BackupCodec.create: typed prefs of every non-excluded file + profiles.json + PC rows
     + SHA-256 of the public client certificate (+ identity only if opted in)
  -> BackupCrypto.encrypt when a password is set (PBKDF2 310,000 rounds, AES-256-GCM, header as AAD)
Restore: SAF OpenDocument or BackupOpenActivity (a .sabackup opened from another app)
  -> password prompt for an encrypted file -> BackupCodec.parse validates the whole file (nothing written yet)
  -> preview: one tick per part (settings, layouts, profiles, PCs, pairing keys) and DeviceCompatibility issues
  -> user confirms -> RestoreStrategy.forBackup with the RestoreSelection
     no keys:   MergeHostsStrategy  prefs replaced, HiddenApps and MicrophoneState merged (local wins),
                                    local PCs and identity kept, backup PCs with new UUIDs added
     with keys: ReplaceAllStrategy  prefs mirrored, PC list replaced, identity replaced
  -> process restart so ComputerManagerService, IdentityManager and ProfilesManager reload
```

## Inter-component communication

- Java to native goes through `MoonBridge` static native methods. Native to Java goes through the `BridgeConnListenerCallbacks` and renderer callbacks in `callbacks.c`.
- Settings reach the stream through `PreferenceConfiguration.readPreferences`, which reads the profile overlay on top of the default SharedPreferences.
- The host is reached over RTSP (setup), ENet (control stream, input), UDP (video, audio, mic) and HTTPS (pairing, app list, server commands).
- Host-side automation on connect and disconnect belongs to Apollo's per-client Do and Undo commands, which Apollo runs on every session start and stop.

## Constraints and trade-offs

- The mic stream can only be negotiated during the RTSP handshake, so "off at start" means negotiated but idle, not absent. Turning the mic setting off entirely skips negotiation.
- The control stream timeout only helps if the host's own ping timeout is at least as long.
- Upstream files mix CRLF and LF line endings. Edits preserve each file's existing style so diffs against upstream stay small.
- Five upstream Robolectric tests fail on untouched upstream code as well (see [BUGS.md](BUGS.md)).

## Key Design Decisions

| Decision | Rationale |
| :--- | :--- |
| Combine the native mic and timeout changes in our own `moonlight-common-c` fork (branch `super-artemis`) by cherry-picking | Two upstream sources (logabell's three mic commits and KAST's timeout commit) apply cleanly on the Artemis core, and cherry-picks keep the original authors on every commit |
| Pause and resume capture instead of renegotiating the mic | The mic stream is set up only at connect, while stopping AudioRecord and the encoder already removes the battery cost and the privacy indicator |
| "Always off" is the default mic start state | Most sessions never use the mic, so the safe and low-power behaviour is the default |
| Do not port derflacco's Sync LFR | It depends on derflacco's rewritten render loop, and Artemis already ships its own latest-frame LFR option |
| Do not port CPU affinity or sustained performance mode | Their author removed or reverted them, and decoding runs in the media codec process the app cannot pin |
| Keep the Qualcomm fence keys as they are | They are already in upstream Artemis with the same gating |
| Menu actions have stable IDs and run by position | Allows reordering and hiding, and two items with the same label can no longer trigger each other |
| Anything left out of the Quick Menu stays in the Advanced Menu unless the user hides it | Hidden actions still run from gestures and bars, pinning one shows it again and Reset brings every action back, so customization never makes an action unreachable |
| Disconnect and Quit sit in a fixed, red Session section of the Quick Menu | They end the stream, so they must always be one tap away and never be mistaken for ordinary actions |
| One action registry behind the menu, the quick-action bar and gestures | An action is defined once, so labels, icons, availability and behaviour cannot drift between the places that trigger it |
| `GameActionHost` adapts `Game` instead of `Game` implementing the interface | Keeps the upstream `Game.java` untouched, which keeps future upstream merges small |
| The UPI QR code is a bundled image generated from the same payment link the app opens | No QR library in the app, and the image was verified by decoding it back to the link |
| Support never prompts on its own | It only opens from Settings > About, so it never interrupts a stream |
| Upstream performance log sharing is hidden, not removed | It sends data to a dataset this fork does not run, while hiding keeps the upstream code intact for merges |
| Stale translations of changed strings are removed instead of kept | The English text is accurate, and an outdated translation would describe upstream behaviour |
| Material renders preference checkboxes as switches through the preference theme | The shared setting definitions remain compatible with upstream preference XML |
| Framework dialogs get one Super Artemis dialog theme in both styles | Dozens of upstream dialogs use `android.app.AlertDialog`, so one `android:alertDialogTheme` gives all of them rounded corners, centered placement and matching colors. The device default (One UI) anchored dialogs to the bottom and kept them narrow on tablets |
| Resume relaunches through `ShortcutTrampoline` instead of storing the stream intent | The intent holds a certificate byte array and a list that cannot be persisted, and the trampoline already binds the PC service, waits for the PC and resolves the app |
| Only Home, Recents and quick switches mark a stream for resume | `onUserLeaveHint` is not called for Disconnect, Quit, Back or the app's own dialogs, so those never reconnect by surprise |
| The picture-in-picture fallback runs only when auto-enter did not start | Android 12+ auto-enter gives the smoother animation, and the fallback covers launchers that skip it on a quick switch |
| A single tap waits for the double tap window only when that finger count has a double tap bound | Users without double taps keep instant single taps |
| Gestures bound to Nothing are passed to the PC instead of being swallowed | Games that use three-finger touches keep working, which is what ClassicOldSong/moonlight-android#540 asks for |
| The quick-action bar never offers Disconnect or Quit | A stray tap on an always-visible button must not end the stream |
| Quick-action bars sit at one of nine anchors with an offset instead of being dragged freely | Anchors survive rotation and different screen sizes, the offset gives fine placement, and clamping keeps every bar on screen so it can always be long pressed |
| Custom keys keep the upstream JSON format and only add an optional `icon` field | Files from the upstream wiki, imports, exports and backups keep working in both directions |
| Built-in special keys get stable `builtin_` IDs and a small state store instead of being copied into the custom keys JSON | Hiding, re-icon and order stay reversible with one reset, and the upstream JSON format and the on-screen layer positions stay untouched |
| A custom key without an ID gets its list position as ID on first save | The on-screen key layer already names such keys `custom_<position>`, so their saved positions survive the switch to the editor |
| One RecyclerView renderer for every menu style and the editor preview | The preview cannot disagree with the real menu, and D-pad focus works the same in every style |
| Colors come from theme roles, never raw values | The same layouts work in standard and AMOLED Material appearances, with layout inflation tests covering both |
| Removed duplicate settings are migrated, not dropped | Users keep what they had: hidden default keys, the zoom overlay button as a Pan/Zoom pin, and the menu style in the editor |
| Held keys are released when the built-in keyboard hides, by default | A key held out of sight stays pressed on the PC with nothing on screen to show it. The option stays for Shift-click style use |
| Multi-finger gestures do not depend on Back Menu | Back Menu only describes the physical back key, so turning it off must not remove gesture bindings |
| Gestures are recognized on the stream view before any touch mode, not on the whole window | Touches on on-screen controls and the keyboard stay with those views, so held virtual buttons can never form a gesture, while pan and zoom, trackpad and direct touch all get the same gestures |
| Swipes claim their finger count when the fingers land, taps only at the end | A bound swipe must not move anything on the PC first, while a tap binding should not take three-finger drags away from apps that use them |
| The floating menu button does not depend on Back Menu either | It opens the Quick Menu by itself, so it is useful exactly when Back Menu is off |
| Numeric Settings retain the AndroidX edit dialog lifecycle with app-styled draft actions | Text entry keeps saved draft state and preference validation on Apply |
| Settings search uses exact matching and expands collapsed categories first | Fuzzy matching ranked loosely related settings first, and the library cannot scroll to items hidden in a collapsed group |
| Backups are settings-only by default, pairing keys are opt-in | A file with keys can connect to the user's PCs as this device, so including them must be a deliberate choice |
| Restore validates the whole file and shows a preview before writing, then restarts the process | A half-applied or surprising restore is worse than none, and long-lived services cache hosts and identity |
| Restore only writes allowlisted files | A crafted backup cannot write outside the expected paths |
| A backup without pairing keys merges PCs, a backup with keys replaces them | Without keys this device keeps its own identity, so its PCs stay valid and must survive. With keys the device becomes the backed-up client, so its PC list must match that identity |
| Per-PC files keep local values on a merge | Hidden apps and the last mic state belong to PCs this device keeps, so local choices win and only missing entries come from the backup |
| Backups record a fingerprint of the public client certificate | The preview can tell whether added PCs work as is or need pairing again, without storing any secret |
| The restore preview counts saved PCs and never calls them paired | `computers4.db` also holds PCs found by LAN discovery, and pair state is only known after asking each host |
| Credits live in one JSON file | README, release notes and the app always agree, and CI catches drift |
| Upstream changes are tracked from a reviewed commit per source, with a monthly report | Nothing slips between reviews, and the report starts exactly where the last review ended |
| Backups are encrypted with a password, never hashed | A hash cannot be reversed, so it cannot protect a file that must be restored. Encryption with a password-derived key does, and the header is authenticated so a weaker iteration count cannot be swapped in |
| Restore asks per part and keeps settings the device cannot use | A tablet backup restored on a phone must not set a resolution the phone cannot show, so those settings keep the local value unless ticked |
| A gesture tap is claimed at the first finger lift | The touch modes track only two fingers, so lifts that reach them turn every 3-finger tap into a right click |
| Crash reports are offered for sharing and never uploaded automatically | Users without root, Shizuku or a PC can report a crash, and the user picks where each report goes |
| SafeRun guards user actions, tests guard layouts | A guard can only catch errors during the call, so view casts and layouts are checked by `scripts/check_view_casts.py` and `EditorsSmokeTest` instead |
| Upstream contributions are small bug fixes only | The upstream maintainer declined menu reordering and Material 3 pending a UI rewrite |
| A special key is a list of steps, and a plain shortcut is a one-step key | One model covers shortcuts, typed text and macros, the runner is the only place keys are sent, and older versions still read the first shortcut |
| Typed text goes through `sendUtf8Text`, not the clipboard | Any language and emoji arrive as typed, nothing on the PC clipboard is overwritten, and it is the path the soft keyboard already uses |
| Bar sets live in the active profile | A game profile and a desktop profile need different bars, and the profile overlay already carries the rest of their settings |
| Color schemes come from seed colors through the dynamic color engine | One engine builds every palette with correct contrast, so seven schemes cost seven seed values instead of seven hand-tuned themes. It needs Android 12, so older versions use the static Material palette |
| SearchPreference is vendored instead of replaced | The library works well apart from a private 10 result limit and title-biased ranking, so a small documented patch keeps its UI, history and breadcrumbs |
| Picture-in-picture also starts from `onPause` | App switches without a leave hint (One Hand Operation+) otherwise ended the stream, and the guards keep screen off, the lock screen, split screen and the app's own screens out of it |
| Keep in Recents reuses the resume policy instead of changing the manifest | The stream runs in the app task, whose card already stays in Recents, so a second policy or new manifest flags would change the back stack for nothing |
| Presets are profile patches, never writes to the base settings | A tile that overwrote the settings would destroy hand tuned values, while a profile can be switched off and a "Before" profile restores every value |
| Only the screen off and call states change picture-in-picture rules for now | A floating assistant overlay cannot be told apart from an app switch without logs, so the debug lifecycle logs record focus, audio mode and screen state until it can be |
| A named shortcut reads with its keys | "Ctrl + M (Gemini Talk)" says what a tap sends and what the user called it, and a flow is told apart from a key by its label |
| Settings icons mark rows that open their own screen | A row with an icon opens an editor, a dialog or a link, and every icon is unique. Switches and values stay plain, so titles line up and the icon keeps its meaning. |
| Choice lists align to the direction of the app | A language name written in another script, such as Hebrew, used to jump to the other side. The text direction now follows the app language, so every row lines up and a Hebrew app mirrors the whole list. |
| The language entry reads System default | It follows the per-app language of Android 13 and newer, then the system language, which is the wording Android's own App languages screen uses. |
| Dialogs close when the stream goes into picture-in-picture | Picture-in-picture shows the whole window of the activity, so an open menu or editor was drawn oversized and cut off in the small window. `Dialogs` keeps weak references to the dialogs it shows and `Game` closes them on entering. |
| Search happens in its own layer, not inside the dialog that holds the list | On a phone in landscape the keyboard leaves a dialog about a quarter of the screen, so a search box inside it showed only a title and buttons. A separate full-screen layer has the whole screen to share between the field, the results and the keyboard. |
| The Advanced Menu lists custom keys only on request | A user can have dozens of keys, so showing them all would bury the actions. A key outside the Quick Menu starts hidden and its eye shows it (`game_menu_advanced_keys`). An action is shown until its eye hides it (`game_menu_hidden_items`). The two lists differ because the defaults differ. |
| The quick bar style is a draft in the bars editor | The editor owns the preview, so it owns the style too. `QuickBarPreview.render` takes the style as a parameter, the editor keeps the choice in the session and writes it on Save. Cancel leaves the setting alone. |
| Idle behavior has its own dialog | Four values with two units do not fit one text field. A slider gives quick changes, the number field gives exact ones, and both stay in step. |
| Network changes restart the stream through one path | A drop, a silent stream after the network returns, and a stream that started on mobile data when Wi-Fi arrives all end in `Game.restartForResume`, which stops the connection and hands over to `NetworkResumer`, so the card, the retries and the final dialog behave the same. `ResumePlan` holds the pure rules (`shouldRestartEarly`, `shouldRestartForQuality`), `HostProbe` is the one TCP check of every saved address of the PC (`ResumeAddresses`), used by the resumer and by the quality restart. The watchdog never arms again once the stream is stopped, because the native silence counter is destroyed with it (BUG-072). |
| A default template profile for new profiles | `ProfilesManager.defaultTemplateId` (saved in `profiles.json`, cleared when that profile is deleted) and `EditProfileActivity.loadProfile`. A new profile starts from the current settings with the template options laid over them, so a setting the template does not hold keeps today's behavior and existing profiles are never touched. The mark is set in the Copy profile menu of `ProfilesAdapter` (a `ChoiceList`, so it has its own surface in Pure black) and shows as a star after the profile name. |
| Short choices share a chip grid | `ChoiceList.addChips` puts several short choices in one grid of equal cells (used for the standard resolutions, `chipColumns` picks a column count that fills every line), registered with the Find panel like rows, so a picker with many short options stays short on a phone. |
| One home for each setting that has an editor | The quick bar style, the idle dim and hide dialog and the Quick Menu section order live in the editors (`QuickBarEditor`, `GameMenuEditor`), which are reached from Settings and from the stream menu, so there is no second Settings row for the same thing. The preference keys stay, so backups and profiles are unchanged, and the matching stream actions still exist for buttons and gestures. |
| Idle stages wait while a finger is down | `QuickActionBar.onStreamTouchAction` is fed every down, up and cancel of a finger or trackpad touch from `Game`. While `touching` is set no dim or hide runs, and the clock restarts on the lift. |

## Stream touch ownership

`StreamPinchGesture` classifies trackpad pinch separately from scrolling and gives configured gestures priority. Local three-finger movement updates `PanZoomHandler` around the centroid and consumes the rest of the sequence. Trackpad pinches use native touch on compatible hosts and fall back to scoped Ctrl+wheel packets. `QuickBarPreview` updates the existing bar draft, and `RepeatKeyButton` owns key repeat only for a single Delete or Backspace shortcut.

## Choice lists and editor drafts

`ui/ChoiceList` renders the current choice with a tick and a rounded highlight. After layout, it scrolls the first current row into view. `ui/InlineSearch` keeps the toolbar above the scrolling list and uses `ui/KeySearch` for text or Windows key matching. Filters preserve the underlying items and their selection state.

`ui/EditorDraft` tracks editor snapshots and Undo. Cancel, Back and an outside tap go through the same discard check. Gesture and menu settings each use one preference write on Save. The special keys manager saves the custom keys, built-in icon overrides, order and hidden IDs together. A newly hidden key stays dimmed in its original position until Save. Quick-action bar drafts keep the existing profile and style storage paths.

### Destructive control audit

| Control | Before writing |
| --- | --- |
| On-screen keyboard Clear All | Shows a Yes and No confirmation. The change hides keys in the layout. |
| Keyboard and gamepad layout reset | The settings confirmation must return a positive result before clearing the saved layout. |
| Delete a profile or copy settings over one | The profile list shows a confirmation for deletion and for overwriting a target profile. |
| Delete a PC | The PC menu shows a named confirmation before removing the saved host. |
| Restore a backup | The preview shows the selected sections and requires Apply. |
| Quick setups | The preset preview shows the changes and requires Apply. The current affected settings are saved in a profile for recovery. |
