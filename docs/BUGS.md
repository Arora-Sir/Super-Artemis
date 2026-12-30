# Known bugs and regression-prone fixes

Each entry records a problem that was fixed in a way a future change could silently undo, or a known issue that is still open. Statuses are Fixed, Open, Known (accepted, not caused by this fork) or Workaround.

### Bug Resolution and Edge Case Audit Protocol for Claude AI

Tackle open bugs strictly one by one in priority order. For each bug, do not write a shallow fix for the immediate symptom alone. Deeply audit the surrounding subsystem for adjacent edge cases and failure modes, implement surgical fixes without touching working code, verify against unit tests and physical devices, and update the status here before moving to the next bug.

## BUG-001: Microphone source rejection crashes capture

- **Symptom:** On devices that reject the UNPROCESSED audio source, starting the mic threw from `AudioRecord.Builder.build()` instead of trying the next source.
- **Root Cause:** The upstream mic PR only checked `getState()` after building, but some devices throw during `build()`. This was the open P1 from the review of ClassicOldSong/moonlight-android#537.
- **Fix Applied:** `MicrophoneCaptureManager.buildAudioRecord` catches `IllegalArgumentException`, `UnsupportedOperationException` and `SecurityException` and returns null, so the loop tries VOICE_RECOGNITION and then MIC.
- **Verification:** Mic tests pass, and capture starts on the Tab S10 Ultra.
- **Status:** Fixed.

## BUG-002: Five-finger tap stopped working when Back Menu was off

- **Symptom:** Turning off the Back Menu setting also disabled the five-finger tap that opens the in-stream menu.
- **Root Cause:** Both five-finger paths in `Game.java` checked `prefConfig.enableBackMenu`, although that setting only describes the physical back key.
- **Fix Applied:** The five-finger tap first got its own setting, which configurable gestures later replaced: the `gesture_tap_5` binding decides what it does, and the old `checkbox_five_finger_menu` value migrates into it. The back key, floating button and controller combo still follow Back Menu. Gestures must never check `enableBackMenu`.
- **Verification:** On the Tab, Floating Button greys out with Back Menu off while "Five-finger tap opens menu" stays independent.
- **Status:** Fixed.

## BUG-003: Backups contained framework and library files

- **Symptom:** A backup included `android.app.ActivityThread.IDS`, `_has_set_default_values` and `preferenceSearch` (search history).
- **Root Cause:** The backup enumerated every file in `shared_prefs/` and only excluded crash and GPU state.
- **Fix Applied:** `PrefsSnapshot.isExcluded` skips names starting with `android.` or `_`, plus `DecoderTombstone`, `GlPreferences` and `preferenceSearch`. Restore skips those names when an older backup contains them.
- **Verification:** `BackupRestoreTest` and an on-device backup that lists only app settings files.
- **Status:** Fixed.

## BUG-004: Restore deletes every saved PC

- **Symptom:** Restoring a backup without pairing keys removes PCs that are paired on this device, even though the device's pairing identity is untouched.
- **Root Cause:** `applyBackup` deleted all rows from `computers4.db` before inserting the backup's PCs, whether or not the backup carried pairing keys.
- **Fix Applied:** `RestoreStrategy.forBackup` picks `MergeHostsStrategy` for backups without keys. It keeps every local PC row, the identity and local entries in `HiddenApps` and `MicrophoneState`, and only adds backup PCs whose UUID is new. Backups with keys use `ReplaceAllStrategy`, which still mirrors the backup because the identity changes too. Do not route keyless backups through the replace path.
- **Verification:** `BackupRestoreTest` merge cases, and on the Tab a settings-only restore kept the existing PC and brought back the five-finger setting.
- **Status:** Fixed.

## BUG-005: Line breaks in string resources collapsed into one paragraph

- **Symptom:** A dialog message written with real line breaks in `strings.xml` rendered as a single dense block.
- **Root Cause:** Android collapses raw whitespace in string resources. Only escaped `\n` sequences produce line breaks.
- **Fix Applied:** Use `\n` escapes. The backup dialog was later rebuilt with a dedicated layout instead of a long message.
- **Verification:** On-device screenshot of the backup dialog.
- **Status:** Fixed.

## BUG-006: androidx default preferences name is private

- **Symptom:** `PreferenceManager.getDefaultSharedPreferencesName(Context)` does not compile against androidx.
- **Root Cause:** The method is private in androidx.preference (it is public only in the deprecated framework class).
- **Fix Applied:** `PrefsSnapshot.defaultPreferencesName` uses `context.getPackageName() + "_preferences"`, which is the same name androidx uses.
- **Verification:** Backup and restore round trip test, and the on-device restore of frame rate, Back Menu and menu style.
- **Status:** Fixed.

## BUG-007: Settings search could not reach collapsed items

- **Symptom:** Tapping a search result for a setting inside a collapsed category scrolled nowhere, and short queries ranked loosely related settings first.
- **Root Cause:** SearchPreference finds a result through its adapter position, which does not exist for children hidden by `initialExpandedChildrenCount`. Fuzzy matching was on by default.
- **Fix Applied:** `StreamSettings.onSearchResultClicked` rebuilds the list with the result's parent groups expanded, then scrolls to the result and marks it. Fuzzy matching is disabled.
- **Verification:** On the Tab, searching "customize" opens UI Settings expanded at the item, and "menu style" lists only relevant settings.
- **Status:** Fixed.

## BUG-008: Mixed line endings in upstream files

- **Symptom:** Cherry-picks and scripted edits produced diffs where unchanged lines appeared as removed and re-added.
- **Root Cause:** Upstream files mix CRLF and LF, and tools that normalize endings rewrite whole files.
- **Fix Applied:** Workaround. Edits preserve each file's existing line ending style, and cherry-picked files are normalized back to the style of their upstream version before committing.
- **Verification:** `git diff --ignore-cr-at-eol --stat` matches `git diff --stat` for every commit.
- **Status:** Workaround.

## BUG-009: Five upstream unit tests fail

- **Symptom:** `LayoutInflationTest.allLayoutsInflateSuccessfully`, both `ProfilesNavigationTest` cases, `SimpleStartupTest.testApplicationOnCreate` and `StartupTest.testApplicationStartup` fail.
- **Root Cause:** They fail identically on untouched upstream commit `c5cf27f` (Robolectric class casts and a null base context), so they are not caused by this fork.
- **Fix Applied:** The tests click the profiles button as a `View` (it is an extended floating action button), inflate every layout with the app theme in both app styles instead of `Theme.AppCompat`, and run `onCreate()` on the application the test framework builds from the manifest instead of a bare `new ArtemisApplication()` without a base context.
- **Verification:** All 233 unit tests pass.
- **Status:** Fixed.

## BUG-010: Restore preview called unpaired PCs paired

- **Symptom:** On a fresh install, the restore preview said "Your 1 paired PC stays paired" although the PC list showed that PC locked (never paired).
- **Root Cause:** `computers4.db` also stores PCs found by LAN discovery. Pair state is not stored there, it is only known after the app asks each host.
- **Fix Applied:** The preview counts saved PCs ("Your 1 PC is kept as it is") and only mentions pairing for PCs added from a backup from another identity, which it detects with the certificate fingerprint.
- **Verification:** `BackupRestoreTest.previewWithoutKeysCountsKeptAndNewPcs` and the Tab screenshot of the preview.
- **Status:** Fixed.

## BUG-011: Three-finger trackpad tap fired two actions

- **Symptom:** In trackpad mode a three-finger tap sent a middle mouse click to the PC and also toggled the soft keyboard.
- **Root Cause:** Upstream commit `16d21834` (ClassicOldSong/moonlight-android) made `TrackpadContext` send a middle click for three fingers, while `Game` still mapped the same tap to the keyboard. Its author reports the follow-up fix in ClassicOldSong/moonlight-android#409 as still unreliable.
- **Fix Applied:** The middle click change is reverted in `TrackpadContext`, and "Middle mouse click" is a gesture action that any tap or double tap can run. Do not reintroduce finger-count handling inside the touch contexts, gestures belong to `GestureDispatcher`.
- **Verification:** `GesturesTest`. A device check of trackpad mode is pending.
- **Status:** Fixed.

## BUG-012: Frame pacing forced to Balanced and half the frames dropped

- **Symptom:** Render FPS stayed below the incoming FPS on Samsung and other 120 Hz devices (ClassicOldSong/moonlight-android#416, #415, #376), and the frame pacing setting had no effect.
- **Root Cause:** The 20.3.0 experimental renderer work in the base overwrote `prefConfig.framePacing` with Balanced on both branches of the low-delay block, a "latest-only" drain loop discarded all but the newest output buffer once two were ready, the drop thresholds were sampled once at stream start, and a reflective `setFrameRate` with a fixed surface size added stutter.
- **Fix Applied:** Ports of coroiu/twilight-android `a3d872503`, `e34cf77c5` and `98298aa6e`, and derflacco/moonlight-android `e3eaf4939` and `5c0d3981a`. `Game.java` must not assign `framePacing` outside the frame rate cap fallbacks, and the renderer must not drain and discard ready buffers.
- **Verification:** Unit suite and build. Render and discard FPS at 120 FPS on the Tab and the S24 are part of the device checks.
- **Status:** Fixed, device check pending.

## BUG-013: Decoder setup could hang the app at connection time

- **Symptom:** On some NVIDIA and MediaTek decoders, connecting never finished and showed no error.
- **Root Cause:** `initializeDecoder()` retries while the low-latency helper reports new options. The NVIDIA block always reported new options and the MediaTek block reported them outside its retry guard.
- **Fix Applied:** Port of Rafael-CN/VibeArtemis `a502acb23`: both guards fixed and the retry loop has an absolute bound. New vendor blocks must keep their `tryNumber` guard.
- **Verification:** Unit suite and build.
- **Status:** Fixed.

## BUG-014: Gestures stopped working in pan and zoom mode

- **Symptom:** After a three-finger double tap turned on pan and zoom, the same gesture could not turn it off. No multi-finger gesture worked until pan and zoom was turned off from the menu.
- **Root Cause:** `Game.handleMotionEvent` sent every touch to `PanZoomHandler` and returned before reaching the multi-finger tap detection.
- **Fix Applied:** `MultiFingerGestureRecognizer` runs at the top of the finger branch, before on-screen control editing, pan and zoom and every touch mode. A recognized gesture cancels what the touch started (a pan, or the touch on the PC). Keep the recognizer first when adding touch modes.
- **Verification:** `GestureRecognizerTest`, and a device check with injected multi-finger touches.
- **Status:** Fixed.

## BUG-015: Floating menu button greyed out with Back Menu off

- **Symptom:** "Floating Button" could not be turned on while "Back Menu" was off, and the button never showed in a stream in that case.
- **Root Cause:** Upstream made the setting depend on `checkbox_enable_quit_dialog`, and `Game` only showed the button when both were on.
- **Fix Applied:** The dependency is removed in `preferences.xml` and `Game` reads only the floating button setting.
- **Verification:** Settings shows the switch enabled with Back Menu off, device check in a stream.
- **Status:** Fixed.

## BUG-016: Material You dialogs sat at the bottom and were narrow on tablets

- **Symptom:** With Material You on, credits, support and other dialogs opened as Samsung bottom sheets about a quarter of the Tab's width, with large type, while Classic dialogs had sharp corners.
- **Root Cause:** Framework `AlertDialog`s used `Theme.DeviceDefault.Dialog.Alert`, which One UI anchors to the bottom, and Classic used the platform Material dialog with 2 dp corners.
- **Fix Applied:** Both styles set `android:alertDialogTheme` to a Super Artemis dialog theme (centered, 28 dp corners, role colors, sentence-case buttons). Super Artemis dialogs also size themselves with `ui/Dialogs`.
- **Verification:** `StyleLayoutsTest` and screenshots on the Tab in both styles.
- **Status:** Fixed.

## BUG-017: Backup dialog crashed in Material You

- **Symptom:** Tapping "Back up settings" closed the app on the Tab with Material You on.
- **Root Cause:** `Theme.SuperArtemis.AppCompatDialog` set `android:textColorPrimary` to `?attr/saOnSurface`, a nested attr chain that `DialogTitle` cannot resolve, so inflation threw `UnsupportedOperationException: Failed to resolve attribute`.
- **Fix Applied:** The androidx dialog theme no longer overrides framework text colors with app roles, and its buttons use `?attr/colorPrimary`. `StyleDialogsTest` opens a framework and an androidx dialog in both styles.
- **Verification:** `StyleDialogsTest`, and the dialog opening on the Tab and the S24 in both styles.
- **Status:** Fixed.

## BUG-018: "Report an issue" opened the GitHub app home screen

- **Symptom:** The bug report link opened the GitHub app, which showed its home screen and then an "Open with" sheet across work profiles.
- **Root Cause:** The GitHub app claims every github.com link but cannot render `/issues/new/choose`. The fork also had Issues turned off on GitHub, so the page returned 404 in a browser.
- **Fix Applied:** `Links.openInBrowser` resolves the default browser and opens the page there, with a `<queries>` entry for browsable https links. Issues must be enabled on the repository.
- **Verification:** Brave opened the page on the S24.
- **Status:** Fixed in the app, and Issues are enabled on the repository.

## BUG-019: Collapsed settings groups still said "Advanced"

- **Symptom:** The expand row of collapsed groups showed "Advanced" on an English (India) device although the app overrides it with "Show more".
- **Root Cause:** androidx Preference ships `expand_button_title` in `values-en-rAU`, `rCA`, `rGB`, `rIN` and `rXC`. A region folder in a library outranks the app's default `values`.
- **Fix Applied:** The override is repeated in those five folders.
- **Verification:** The Tab and the S24 show "Show more".
- **Status:** Fixed.

## BUG-020: Phone layouts clipped labels and keys

- **Symptom:** On the S24 with a large font, "Grid with icons" wrapped and clipped, the UPI ID was cut in half, F10, Home and PgUp wrapped on the recorder keyboard, and the password fields hid behind the keyboard.
- **Root Cause:** Fixed 40 dp segment height, side by side UPI details on a narrow card, selectable text that ignores ellipsize, fixed 12 sp key labels, and dialogs without a resize input mode.
- **Fix Applied:** Segments grow with their text on one line, compact screens stack the UPI card, key labels autosize on one line on a taller keyboard, and input dialogs use `SOFT_INPUT_ADJUST_RESIZE`.
- **Verification:** Screenshots on the S24 and the Tab.
- **Status:** Fixed.

## BUG-021: Multi-finger taps also sent a right click

- **Symptom:** In the mouse and trackpad modes, every 3, 4 or 5-finger tap ran its action and also right clicked on the PC.
- **Root Cause:** The touch contexts only track two fingers. Events of the third finger return before `setPointerCount`, so context 1 believed the gesture had two fingers and its `isTap` sent `BUTTON_RIGHT` when its finger lifted. The recognizer only claimed a tap at the last lift, after that click.
- **Fix Applied:** `MultiFingerGestureRecognizer` claims a qualifying tap at the first lift and cancels the touch modes before any of them sees a lift. Finger counts with a hold or a swipe bound are claimed when the fingers land.
- **Verification:** `GestureRecognizerTest.firstLiftOfATapNeverReachesTheTouchModes`, and injected 3-finger taps on the Tab in trackpad mode with no context menu on the PC.
- **Status:** Fixed.

## BUG-022: Quick-action bar editor closed the app

- **Symptom:** Opening "Quick-action bars" in Settings or from the in-stream menu closed the app on the Tab.
- **Root Cause:** The editor rows reuse the menu editor row, whose checkbox became a switch, while `QuickBarEditor` still cast it to `CheckBox`. The `ClassCastException` happened while the list was laid out, after `show()` returned.
- **Fix Applied:** The holder uses `CompoundButton`. `scripts/check_view_casts.py` compares every `findViewById` type with the layouts, and `EditorsSmokeTest` opens and lays out every dialog in both styles.
- **Verification:** The smoke test fails with the old cast and passes with the fix. The editor opens in Settings and in a stream on the Tab.
- **Status:** Fixed.

## BUG-023: Gesture toggles did not update the quick-action bar

- **Symptom:** After Pan/Zoom was turned on by a gesture, its bar button stayed grey.
- **Root Cause:** Only menu taps refreshed the bar states, and gestures run actions through `GameMenu.runAction`.
- **Fix Applied:** `runAction` refreshes the bars after every action.
- **Verification:** The bar button turns green after a 4-finger hold on the Tab.
- **Status:** Fixed.

## BUG-024: An app switch without a Home gesture ended the stream instead of entering picture-in-picture

- **Symptom:** With picture-in-picture as the leave policy, switching to the previous app with One Hand Operation+ disconnected the stream.
- **Root Cause:** Picture-in-picture started only from auto-enter (Home and Recents gestures) or `onUserLeaveHint`, and an app opened over the stream gives neither. The stream paused, stopped and `onStop` disconnected it.
- **Fix Applied:** `Game.onPause` enters picture-in-picture when the policy asks for it, guarded against screen off, the lock screen, split screen, finishing, USB prompts and the app's own screens.
- **Verification:** Tab S10 Ultra, 2026-12-09: Home and the app switch key during a full screen stream both shrink it into picture-in-picture and the host logs no disconnect. Not checked on the S24, with One Hand Operation+ or with an `am start` switch.
- **Status:** Fixed, checked on the Tab for Home and the app switch key.

## BUG-025: In-stream dialogs ignored the app style

- **Symptom:** The mouse mode picker, the quit confirmation, connection errors and the connecting spinner kept the plain platform look under Material You and Classic.
- **Root Cause:** They were built with `new AlertDialog.Builder(activity)` or `new ProgressDialog(activity)` on the stream activity, whose theme is the stream theme.
- **Fix Applied:** `ui/ThemedDialogs` wraps the context with the app style, and `StreamDialogsTest` fails on any dialog in the stream sources built without it.
- **Verification:** Unit test, in-stream look pending.
- **Status:** Fixed.

## BUG-026: Dragging to the end of a list stalled and fast drags saved a different order

- **Symptom:** Holding a dragged row at the top or bottom of the special keys, menu editor or bar editor list barely scrolled, and after a fast drag the saved order differed from the screen.
- **Root Cause:** ItemTouchHelper's default edge scroll grows with the fifth power of time over two seconds (about 3% speed after one second), and the lists used `Collections.swap` while the adapter drew `notifyItemMoved`, which only match for neighbouring rows.
- **Fix Applied:** `ui/DragReorder` with a distance and time based edge scroll that starts at a third of full speed, and a real move of the item.
- **Verification:** On the Tab a 1.3 second hold moved a row about 29 places instead of 1.5, and a drag down and back up restored the exact saved order.
- **Status:** Fixed.

## BUG-027: Settings search missed settings for broad words

- **Symptom:** Searching "mouse" did not show Touchscreen Mode, Remember mouse mode or Remote desktop mouse mode.
- **Root Cause:** SearchPreference returns at most 10 results ranked by a greedy fuzzy score that favors titles starting with the query. The limit is a private constant up to version 2.7.3.
- **Fix Applied:** SearchPreference v2.5.1 is vendored in `third_party/searchpreference` and returns every match ranked by title, section, details and synonyms.
- **Verification:** `SettingsSearchTest` indexes the real settings screen. Reproduced on the Tab before the fix (exactly 10 results). After the fix "mouse" lists every mouse setting and "pointer" finds them through synonyms on the Tab.
- **Status:** Fixed.

## BUG-028: Text fields built in code never opened the keyboard

- **Symptom:** Tapping the field in the restore password prompt, a key step value dialog or the set name dialog showed a cursor but no keyboard, so nothing could be typed.
- **Root Cause:** Those fields were built with `new EditText(context, null, 0, R.style.Widget_SuperArtemis_TextField)`. A default style attribute of 0 drops the platform `editTextStyle`, and the text field style had an empty parent, so the field was not focusable in touch mode and a tap never started input. Fields declared in XML kept `editTextStyle` and worked.
- **Fix Applied:** `Widget.SuperArtemis.TextField` has `android:Widget.Material.EditText` as its parent.
- **Verification:** `TextFieldsTest` checks focusable in touch mode, clickable and text editor in both styles. Reproduced on the S24 (cursor, `mInputShown=false`). On the Tab the Type text step and Rename set fields now show the keyboard (`mInputShown=true`).
- **Status:** Fixed.

## BUG-029: A new key landed after all the More keys

- **Symptom:** After the special keys had been reordered once, a newly recorded key appeared at the very end of the list, under the 24 More keys, instead of with the other everyday keys.
- **Root Cause:** `SpecialKeys.order` placed keys named in the saved order first and appended every other key at the end, and the More keys are part of the saved order.
- **Fix Applied:** A key missing from the saved order goes before the first More key.
- **Verification:** `SpecialKeysTest.aKeyAddedAfterASavedOrderGoesBeforeMoreKeys`, and on the Tab a new key showed right above the More keys entry.
- **Status:** Fixed.

## BUG-030: The key editor lost its chip styles when opened from another editor

- **Symptom:** Opening Add key or flow from the bar, menu or gesture editor showed the step chips and segments without their outline and fill.
- **Root Cause:** `KeyPicker` opened the key editor from the picker dialog's own context. A dialog theme does not carry the chip and segment styles, so the nested dialog fell back to plain buttons.
- **Fix Applied:** `KeyPicker.addButton` takes the activity context for the editor and the dialog context only for the button itself.
- **Verification:** On the Tab the editor opened from the bar editor shows the same chips as the one opened from Settings.
- **Status:** Fixed.

## BUG-031: The keyboard accessibility service claimed to be a screen reader

- **Symptom:** With the physical keyboard service enabled, apps that look for a screen reader (YouTube and others) read their screens aloud although TalkBack was off. Reported upstream as ClassicOldSong/moonlight-android#609.
- **Root Cause:** `KeyboardAccessibilityService.onServiceConnected` set `FEEDBACK_SPOKEN`, and `res/xml/keyboard_accessibility_service.xml` declared `feedbackAllMask`, which includes spoken feedback.
- **Fix Applied:** Both declare generic feedback. The service only filters key events and gives no feedback of its own.
- **Verification:** `KeyboardServiceFeedbackTest` reads the service XML. The device check needs the service enabled in Accessibility settings, which neither test device has.
- **Status:** Fixed.

## BUG-032: The microphone permission prompt shrank the stream into picture-in-picture

- **Symptom:** Unmuting the microphone for the first time showed the permission prompt and the stream went into picture-in-picture behind it.
- **Root Cause:** `Activity.requestPermissions` starts the prompt through a hidden `startActivityForResult` overload, so `Game`'s override never marked it as the app's own screen, and `onPause` entered picture-in-picture.
- **Fix Applied:** `Game` marks the prompt as its own screen right before `requestPermissions`. `onResume` clears the mark as before.
- **Verification:** Found in the release code review. The device check needs the microphone permission revoked first, since both devices already granted it.
- **Status:** Fixed.

## BUG-033: A key flow kept running after the stream ended

- **Symptom:** A flow in a long Wait step kept its thread and the stream activity alive for up to a minute after the stream ended, then sent its key releases to a closed connection.
- **Root Cause:** `FlowRunner.cancel` only set a flag that is read between steps, and `shutdown` let the running task finish. A run after shutdown threw and left the runner marked as busy.
- **Fix Applied:** The runner keeps the running task, cancels it with an interrupt that ends a wait at once, stops its thread with `shutdownNow`, and refuses new keys after shutdown. Flow actions check that the stream is still connected, and the stream closes its open menus when it is destroyed.
- **Verification:** `FlowStepsTest.cancelEndsALongWaitAtOnceAndShutdownRefusesNewKeys` runs a 60 second wait on a real thread and stops it within 2 seconds with the held key released.
- **Status:** Fixed.

## BUG-034: The profile editor crashed when Android rebuilt it

- **Symptom:** "Unable to start activity EditProfileActivity: could not find Fragment constructor", reported from the S24 after the editor was in the background.
- **Root Cause:** `EditProfileActivity.ProfilePreferenceFragment` only had a constructor with arguments. Android rebuilds fragments by class name after a theme change, a rotation or process death, which needs one without arguments. The rebuilt fragment also asked for the profile during `super.onCreate`, before the activity had loaded it.
- **Fix Applied:** A public constructor without arguments, the profile settings read in `onCreatePreferences`, the profile loaded on first use, and the rebuilt fragment kept instead of replaced.
- **Verification:** `EditProfileRecreateTest` recreates the editor and checks the fragment and its settings.
- **Status:** Fixed.

## BUG-035: Rotating at stream start crashed in onConfigurationChanged

- **Symptom:** NullPointerException on `ControllerHandler.enableSensors()` in `Game.onConfigurationChanged`, seen on the S24 when a stream started from portrait.
- **Root Cause:** The branch meant for leaving picture-in-picture ran on every configuration change that was not picture-in-picture, including the rotation to landscape before the controller handler existed.
- **Fix Applied:** Overlays are restored only when leaving picture-in-picture, and both sensor calls check the handler.
- **Verification:** Code path review. Device check on the S24 starting a stream from portrait.
- **Status:** Fixed.

## BUG-036: One Hand Operation+ ended the stream instead of shrinking it into picture-in-picture

- **Symptom:** With picture-in-picture on, "previous app" through One Hand Operation+ switched apps and ended the stream, while YouTube went into picture-in-picture with the same gesture.
- **Root Cause:** One Hand Operation+ uses `startActivityFromRecents`. With Android 12 auto-enter set, the system hid the stream window before pausing it, so `surfaceDestroyed` stopped the connection and `onPause` found nothing to shrink. A screen without picture-in-picture (the PC list) was paused normally on the same gesture.
- **Fix Applied:** First turned auto-enter off and entered picture-in-picture by hand. That broke the Home swipe (BUG-041), so the final fix keeps auto-enter on and enters by hand in `onTopResumedActivityChanged(false)` for switches auto-enter does not cover, while the stream window is still visible.
- **Verification:** On the Tab the One Hand Operation+ swipe and hold now leaves the stream in picture-in-picture over YouTube, expanding returns to the same stream, and Home still enters picture-in-picture.
- **Status:** Fixed.

## BUG-037: Dialog buttons and menu tiles pressed as a sharp box

- **Symptom:** Tapping Reconnect or OK on the "Connection terminated" dialog, and tiles in the Quick Menu, showed a square ripple that did not match the rounded Material 3 look.
- **Root Cause:** Dialog buttons used the platform borderless button background, and the tiles and grids used `selectableItemBackground`. Both draw an unmasked rectangular ripple.
- **Fix Applied:** Dialog buttons use the rounded `bg_button_text` ripple with a pill shape. Tiles and grid items use `bg_pressable_rounded`, a ripple masked to 16dp corners.
- **Verification:** `DialogButtonShapeTest` builds the stream dialogs in both app styles and checks every button ripple has a rounded mask. Seen on the Tab in the backup dialog, the PC and app grids and the Quick Menu.
- **Status:** Fixed.

## BUG-038: The F13 to F24 row filled the whole key recorder

- **Symptom:** In the key recorder on the Tab, the new F13 to F24 row took the full keyboard height and pushed every other key out of view.
- **Root Cause:** `CustomKeyEditor.addHighFunctionKeys` copied the first row's layout params through the `LinearLayout.LayoutParams(ViewGroup.LayoutParams)` constructor, which drops `layout_weight`. The row kept `match_parent` height without the weight that shares the height between rows.
- **Fix Applied:** The params are copied through the `LinearLayout.LayoutParams` overload, which keeps the weight.
- **Verification:** `CustomKeysTest.highFunctionRowIsOneRowTall` measures the keyboard and fails without the fix. On the Tab the recorder shows all rows, and Ctrl + F13 recorded there reached the PC as Left Ctrl (0xA2) and F13 (0x7C).
- **Status:** Fixed.

## BUG-039: The menu editor showed two rows on a phone in landscape

- **Symptom:** On the S24 in landscape the menu editor showed about two action rows under the style buttons and the hint, and dragging the list scrolled only the list.
- **Root Cause:** The short-screen body is a `NestedScrollView`, but the action list handles the drag first, so the page with the header never scrolled out of the way.
- **Fix Applied:** `ui/PageFirstScrollView` scrolls the page first when the list is dragged up, then the list. A drag down returns the list to its top first and then the page.
- **Verification:** `PageFirstScrollViewTest` and `EditorsSmokeTest.menuEditorScrollsOnAPhoneInLandscape`. On the S24 one drag on the list moves the header away and the list and preview fill the dialog.
- **Status:** Fixed.

## BUG-040: Disabled dialog buttons looked the same as enabled ones

- **Symptom:** In the key editor, Save looked tappable before any key was confirmed, and Clear on the hotkey row looked tappable with no hotkey set.
- **Root Cause:** The dialog and text button styles set one fixed accent color as the text color, with no disabled state, so `setEnabled(false)` changed nothing visible.
- **Fix Applied:** `Dialogs.fitWidth` gives every dialog button a color list with the Material 3 disabled look (38 percent of its color), and the same helper fades in-layout text buttons such as Clear. The list is built in code, since Android 5 and 6 cannot read theme colors from a color list file.
- **Verification:** `DialogButtonShapeTest.disabledDialogButtonsLookDisabled`. On the S24, Save and Clear fade until they can be used.
- **Status:** Fixed.

## BUG-041: The Home swipe paused the stream and the move into picture-in-picture was abrupt

- **Symptom:** Reported on the S24 and the Tab: with picture-in-picture on, swiping up to Home stopped the stream, and when it did shrink it jumped into the small window instead of sliding.
- **Root Cause:** The BUG-036 fix turned Android 12 auto-enter off. A gesture Home then had no swipe-to-picture-in-picture animation and relied on a manual request one frame after `onUserLeaveHint`, which came after the launcher animation (abrupt) or after the window was hidden (stream stopped).
- **Fix Applied:** Auto-enter is on while streaming, so the launcher runs its own swipe animation. `onTopResumedActivityChanged(false)` enters by hand for switches without auto-enter, `onUserLeaveHint` keeps a one-frame fallback, and both use the same checks as `onPause` (screen off, lock screen, split screen, this app's own screens).
- **Verification:** Debug lifecycle logs (`PIPDBG`) on both devices: the Home swipe runs `onSwipePipToHomeAnimationStart` and is already in picture-in-picture when the activity pauses, an app switch enters picture-in-picture, Settings from a stream does not, closing the window with X offers Reconnect, and expanding returns to the same stream.
- **Status:** Fixed.

## BUG-042: Opening Recents ended a picture-in-picture stream for good

- **Symptom:** On the Tab, the Recents gesture showed the stream as a card, and tapping the card went back to the PC list instead of the stream.
- **Root Cause:** Android refuses picture-in-picture while the Recents overview shows the task (every request returned false, with auto-enter on or off), so the hidden surface stopped the connection. The resume mark was only written under the "Resume when reopened" policy and only in `onStop`, after the connection was already gone.
- **Fix Applied:** Under the picture-in-picture policy, `surfaceDestroyed` marks a stream the user left and that could not shrink for resume, and `SessionResumer.maybeResume` now reconnects for every policy except "End the stream" (`BackgroundPolicy.resumesWhenReopened`).
- **Verification:** `SessionTest.onlyTheDisconnectPolicyNeverReconnects`. On the Tab, Recents then tapping the card reconnects to the same app.
- **Status:** Fixed.

## BUG-043: A stray network packet aborted debug builds in the audio thread

- **Symptom:** The debug app on the Tab ended with a native crash (signal 6, thread `AudioRecv`) twice in two days, on 2026-10-21 and 2026-10-23. Release builds were not affected.
- **Root Cause:** The audio socket is bound to a random local port and is not connected, so it accepts any datagram sent to that port, including late packets of an earlier session on a reused port. A datagram whose RTP packet type is neither 97 (audio) nor 127 (FEC) reached `LC_ASSERT_VT(false)` in `RtpAudioQueue.c`, which aborts in debug builds and is compiled out in release builds.
- **Fix Applied:** The audio receive loop drops datagrams of any other type before the queue sees them and logs the first one every second with its length and first eight bytes. `RtpAudioQueue` counts and drops too short packets, bad shard indexes and mismatching FEC headers instead of asserting, and a failed decryption no longer asserts. The submodule `moonlight-common-c` carries the change.
- **Verification:** `scripts/native_tests/audio_queue_foreign_packet.c` aborts with the exact message of the crash report on the old code and passes on the new code (run on the Tab with `run_audio_queue_test.sh`). The log line shows which sender and packet type caused it the next time.
- **Status:** Fixed. The sender of the stray packets is still unknown, and the new log line records it.

## BUG-044: Back needed one extra press after every settings search

- **Symptom:** After tapping a search result in Settings, Back first showed the same Settings again, and every further search added another press before Super Artemis closed.
- **Root Cause:** The search page is added with `addToBackStack`, and `closeSearchPage` only removed the fragment, so each search left one empty back stack entry. Android 13 and later run those entries before the activity finishes.
- **Fix Applied:** `closeSearchPage` pops the search page from the back stack, and `StreamSettings.onBackPressed` lets Back close an open search page on Android 12 and older, which used to end Settings instead.
- **Verification:** `SearchBackStackTest` runs five search cycles and expects an empty back stack.
- **Status:** Fixed.

## BUG-045: The microphone input preview row slid from the bottom of Settings

- **Symptom:** After picking a search result such as Stream, the "Microphone input preview" row appeared at the bottom of the list and moved to its place within a second or two. No other row did.
- **Root Cause:** The level meter rebound its row about 20 times per second, and the default item animator slid any row whose position changed during the two scrolls that bring a search result to the top. The row was always the one in a pending change.
- **Fix Applied:** The settings list has no item animator, the level bar updates in place and only a new status text rebinds the row, and the second scroll follows the first in the same frame.
- **Verification:** `MicrophonePreviewListTest` checks the list has no animator and 100 level updates rebind nothing. The device check is a search for "stream" on the Tab.
- **Status:** Fixed, device check pending.

## BUG-046: Done and Set buttons in the key editor were hard to read

- **Symptom:** The round Done and Set buttons showed a light label on a light fill in every style and color scheme.
- **Root Cause:** A layout `Button` inflated through an AppCompat activity becomes a `MaterialButton`, which tints its own background with the primary color unless `backgroundTint` is cleared. The label color stayed the tonal on-container color.
- **Fix Applied:** `Widget.SuperArtemis.Button` sets `backgroundTint` to null, so the tonal and filled fills keep the roles they were designed with.
- **Verification:** `EditorsSmokeTest.tonalEditorButtonsKeepTheirFillAndStayReadable` failed with the tint `#D0BCFF` before the fix and checks a 4.5 to 1 label contrast in Classic and Material You.
- **Status:** Fixed.

## BUG-047: A key made in the quick bar editor vanished after switching sets

- **Symptom:** Adding a key or flow in the bar editor pinned it, but switching to another set and back, or adding a bar, rebuilt the rows without it, and Save then removed it from the bar.
- **Root Cause:** The editor kept a snapshot of the special keys that was never updated when a key was made. The gesture editor had the same snapshot, so a new key showed as "Deleted custom key" until the editor was reopened.
- **Fix Applied:** A new key joins the editor's own list before rows are rebuilt, the list scrolls to it, and the gesture editor adds it to its options.
- **Verification:** `QuickBarEditorKeysTest` pins a key, switches sets twice and expects it pinned.
- **Status:** Fixed.

## BUG-048: A bar with 20 buttons per line ran off a phone screen

- **Symptom:** The per-line slider allowed 20, which needs 712dp, so buttons past the screen edge were clipped and could not be tapped.
- **Root Cause:** Buttons are a fixed 36dp and the line never wrapped to the screen width. Bars at different anchors were not checked against each other either.
- **Fix Applied:** `BarFit` works out how many buttons fit and the bar wraps there, in the live bars and in the editor preview. The saved number stays as the intent, so a wider screen shows the whole line. The editor says what fits on this screen and offers presets.
- **Verification:** `BarFitTest` and `QuickActionBarFitTest` build a 20 per line bar on a 360dp phone, a landscape phone and a tablet.
- **Status:** Fixed.

## BUG-049: The Lock key (Windows + L) did nothing on the PC

- **Symptom:** The built-in Lock key from a bar did not lock Windows, while Win + L typed on a keyboard did.
- **Root Cause:** Not proven on the host yet. A button held Win and L for 25 ms and sent the Windows key without its own modifier flag, while a keyboard holds the keys for a human length of time and marks the Windows key.
- **Fix Applied:** Shortcuts with a Windows key hold their keys 120 ms and send the Windows key with its modifier flag (`KeyTiming`), for buttons and flows alike. All other shortcuts keep the 25 ms hold.
- **Verification:** `FlowStepsTest` checks the order, the flag and the hold. The device check is the Lock key on the Tab with the PC in front of you.
- **Status:** Fixed, device check pending. If Windows still ignores the injected shortcut, use the Apollo server command in SETUP.md.

## BUG-050: Picture-in-picture started for calls and the Gemini overlay

- **Symptom:** With the picture-in-picture policy, a ringing or answered phone call and the Gemini overlay moved the stream into the small window. The resume policy stayed full screen.
- **Root Cause:** Not fully proven. `onTopResumedActivityChanged(false)`, the leave hint and Android 12 auto-enter all start the window, and none of them checked whether a call was running.
- **Fix Applied:** `PipGuard` refuses the window while the audio mode is a ringtone, a call or a voice chat, and auto-enter is switched off while one runs (`CallModeWatcher`). `PIPDBG` now logs window focus, the audio mode and the screen state to settle the Gemini overlay.
- **Verification:** `PipGuardTest`. The device check is the call and the overlay with `adb logcat | grep PIPDBG`.
- **Status:** Calls are fixed pending the device check. The Gemini overlay is guarded through the assist request that announces it (log of 2026-10-24: `FloatyActivity` opens from the power button, then auto-enter shrinks the stream), and needs one more device check.

## BUG-051: Unlocking the screen did not bring the stream back

- **Symptom:** After the screen turned off and was unlocked, the home screen showed and the stream was gone.
- **Root Cause:** Screen off stops the stream, and only a Home, Recents or app switch marked it for resume.
- **Fix Applied:** A stream that stops while the screen is off is marked for resume under the picture-in-picture and resume policies, so unlocking reconnects it. "End the stream" never reconnects.
- **Verification:** `PipGuardTest.aScreenThatTurnedOffResumesOnlyUnderAResumePolicy`. The device check is power off, wait five seconds, power on and unlock.
- **Device check (2026-12-09):** Passed on the Tab for a stream started from the app, after the second fix in BUG-054. A stream started from a home screen shortcut is not checked yet.
- **Status:** Fixed, checked on the Tab for a stream started from the app.

## BUG-052: The stream screen crashed on open with "Aspect ratio is too extreme"

- **Symptom:** On the Tab, opening a stream ended the app twice with an IllegalArgumentException from `setPictureInPictureParams`, so no stream could start (2026-10-24, debug build with the call guard).
- **Root Cause:** The call guard made `onResume` refresh the picture-in-picture params, and before the first layout the stream view is 0 by 0. Android rejects that ratio, and the exception ended the activity.
- **Fix Applied:** `PipGuard.aspectRatioFor` returns no ratio until the view has a size and keeps any ratio inside 0.43 to 2.38, and `updatePipAutoEnter` catches a rejected value instead of ending the stream.
- **Verification:** `PipGuardTest.aspectRatioStaysInsideWhatAndroidAccepts`. The device check is opening a stream on the Tab.
- **Status:** Fixed, device check pending.

## BUG-053: One Hand Operation+ on the Tab ended the stream with no way back

- **Symptom:** The "previous app" edge swipe moved YouTube to the front and the stream ended, and returning to Super Artemis did not reconnect.
- **Root Cause:** Android hides the stream window and destroys its surface about 1.3 seconds before it calls `onTopResumedActivityChanged`, `onPause` or `onWindowFocusChanged` (log of 2026-10-24, after `startActivityFromRecents`). No leave hint comes either. No app callback runs while the window is still visible, so the stream cannot enter picture-in-picture, and only a leave hint marked a stream for resume.
- **Fix Applied:** A stream whose surface is lost while the screen is on, outside a rotation, Settings or the app's own prompts, and under a policy other than "End the stream", is marked for resume in `surfaceDestroyed` (`PipGuard.shouldResumeAfterSurfaceLoss`), so coming back reconnects as it does after Recents.
- **Verification:** `PipGuardTest.aStreamLostToAnotherAppReconnectsOnReturn`. The device check is the edge swipe, then the Super Artemis card.
- **Status:** Fixed for the way back. Picture-in-picture for this gesture is not possible from the app, and the Home swipe, the Gemini overlay and normal app switches are covered.

## BUG-054: A stream that ended with the screen off was not reconnected on unlock

- **Symptom:** After the screen turned off and was unlocked, the PC list showed instead of the stream (Tab, 2026-10-24).
- **Root Cause:** The stream ending brought the PC list to the front while the screen was still off, and its resume check took the saved mark and started the reconnect 35 ms after the screen went off. The reconnect had nobody to show it to, and nothing was left to resume at unlock.
- **Fix Applied:** `SessionResumer.maybeResume` keeps the mark while the screen is off or locked, and the lists resume again at unlock, which reconnects the stream.
- **Verification:** `SessionTest.aMarkWaitsUntilTheScreenIsOnAndUnlocked`. The device check is power off, wait five seconds, power on, unlock.
- **Second cause (2026-12-09):** On the Tab the screen on broadcast arrived while the keyguard flag still read locked, and no unlock broadcast followed, so the retry never ran. `SessionResumer` now accepts the unlock broadcast as proof and polls every 500 ms for 10 seconds after a screen on.
- **Verification (device):** Tab S10 Ultra, debug build, stream with the PC list underneath, power off for 20 seconds, wake and swipe. The host logged a new session 2 seconds after the screen on and the stream was back in front. Not yet checked from a stream started by a home screen shortcut, which has no list underneath.
- **Open (2026-12-09):** A stream that was in picture-in-picture when the screen turned off still does not come back. The mark is set, but the picture-in-picture window closes, no list is left to act on it, and Android holds the screen on broadcast back from the app because it has no window and counts as cached (the broadcast showed as DEFERRED in `dumpsys activity broadcasts`). A listener registered on the application context did not help. Options: a foreground service while waiting, or a "Tap to reconnect" notification at screen off.
- **Status:** Fixed for a full screen stream started from the app. Open for a stream in picture-in-picture.

### BUG-055: Gemini share dialogs shrink the stream

The Gemini share button opens an account picker over the stream, 5 seconds after the assistant call, and the manual picture-in-picture entry shrank the stream. The assistant hold now lasts until the stream is the top app again, up to 120 seconds (`PipGuard.ASSISTANT_HOLD_MS`). Dialogs from other apps that appear with no assistant call are not covered yet, because a Recents gesture and a dialog look the same in the log (no leave hint, focus lost). Needs a device check.

Device check, 2026-10-26: the stream stayed full screen on the account picker. An incoming call on the Tab (10:15, ringing for 5 seconds, then a leave hint) shrank the stream with the audio mode still normal, because Samsung does not set a call mode while the phone rings. Detecting that needs the READ_PHONE_STATE permission, so it is left as is until the owner decides.

### BUG-056: Dialogs of other apps and a locked screen

Entering picture-in-picture from onTopResumedActivityChanged and onPause shrank the stream for any overlay, and the screen-off mark was skipped when the display still reported interactive behind the lock screen (Tab log, 2026-10-26). Android 12 and later now shrink only through auto-enter and the leave hint, and the screen-off mark also counts a locked keyguard. Recents without a leave hint is the case to re-check on a device. A debug-only KEYDBG log in NvConnection.sendKeyboardInput traces Win+L from the on-screen keyboard.

### BUG-057: Win+L from a stream does nothing on Windows

The Tab sends Win down, L down, L up and Win up with the Windows modifier (KEYDBG log), and Windows still does not lock, because it ignores an injected Win+L. A local `keybd_event` test on the host gave the same result, and an AutoHotkey `#l` hotkey locks for the injected keys. Options and sources are in docs/lock-key-options.md. The Settings row Lock key does nothing? shows the script.

### BUG-058: Unit tests failed at random and a full run took up to 50 minutes

The test JVM ran with Gradle's default 512 MB heap. Robolectric with this many layouts and the 235 icon catalogue filled it, the JVM thrashed in garbage collection and finally died with an OutOfMemoryError, so single tests such as the quick bar editor, the style dialogs and the stream view tests appeared to fail depending on the run. Setting `unitTests.all { maxHeapSize = "2g" }` in `app/build.gradle` fixed it. The full suite now runs 345 tests in about 5 minutes with no failures.

## BUG-059: ShortcutTrampoline activity stack race on Android 16 and 17

- **Symptom:** Launching desktop PC shortcuts on Android 16 and 17 (specifically on HONOR and Xiaomi devices) crashes with a system NPE in `Task.mLaunchNextToBubble`.
- **Root Cause:** When `ShortcutTrampoline` (declared with `android:noHistory="true"`) launched PC view without an explicit app target, it called `finish()` before calling `startActivities()` with `FLAG_ACTIVITY_CLEAR_TASK | FLAG_ACTIVITY_NEW_TASK`. Finishing the trampoline early destroyed the active task before the system could resolve the target task stack. Ported from qiin2333/moonlight-vplus#778 (commit `167e6ea67`).
- **Fix Applied:** Omit the explicit `finish()` call before `startActivities()`. The `FLAG_ACTIVITY_CLEAR_TASK` flag replaces the task, and the `noHistory` attribute finishes the trampoline automatically once the destination stack starts.
- **Verification:** Unit tests in `SessionTest` pass. Code path verified against Android 16 task lifecycle invariants.
- **Status:** Fixed.

## BUG-060: Uncaught exception in MediaCodec decoder reconstruction crashes process

- **Symptom:** When hardware video decoder reconstruction fails during runtime recovery (`recreateDecoder`), the application process abruptly crashes instead of stopping the stream gracefully.
- **Root Cause:** In `MediaCodecDecoderRenderer.doCodecRecoveryIfRequired`, when decoder recreation threw `IllegalStateException`, the method threw `RendererException` directly inside the monitor block. Because the exception escaped before `codecRecoveryMonitor.notifyAll()` and `codecRecoveryThreadQuiescedFlags = 0` ran, all other quiesced decoder threads remained deadlocked, and the uncaught runtime exception killed the process. Ported from qiin2333/moonlight-vplus#783 (commit `b7d606129`).
- **Fix Applied:** Catch `IllegalStateException` during decoder reset, mark `stopping = true`, and store the exception in `recoveryFailure`. Wake all waiting threads and release `codecRecoveryMonitor` before dispatching `crashListener.notifyCrash(recoveryFailure)`. In `tryConfigureDecoder`, throw `IllegalStateException` on `IOException` when `throwOnCodecError` is set so all configuration errors route through the same recovery handler.
- **Verification:** Unit tests pass. Diffs conform to BUG-008 line ending preservation rules.
- **Status:** Fixed.

## BUG-061: Picture-in-picture shows a cropped, shrunken picture with black borders when zoom and pan are saved

- **Symptom:** In picture-in-picture on the Galaxy S24 Ultra the stream is drawn small in the top-left of the window with black on the right and bottom, and the black area changes with the window size. The first report described a fully black window. Audio and decoding continue normally, and expanding the window restores the picture.
- **Evidence:** Screenshots from the owner. `dumpsys activity` showed the window, `StreamContainer` and the `SurfaceView` all filling the PiP bounds (979x451 inside 979x452), so the layout was correct. `dumpsys SurfaceFlinger` showed the video layer with scale 1/0.4892 and translate (-282, -162) and a source crop of about 1340x617 of the 1560x720 buffer. The saved preferences held `number_zoom_scale = 1.1642313`, `number_pan_offset_x = -281.5061` and `number_pan_offset_y = -161.24078`, which are the same numbers.
- **Root Cause:** The stream view keeps the fullscreen zoom (1.164) and pan (a fixed pixel offset) when the window shrinks to picture-in-picture. The zoomed and shifted layer is clipped by the small window, so only a cropped part shows and the rest is black. The pan offset is in fixed pixels, so the result changes with the PiP size. A fresh install has zoom 1.0 and no pan, which hides the bug, and restoring a backup brings it back. The clean v1.0.0 build reproduces it with the same saved values.
- **Rejected causes:** `setSeamlessResizeEnabled(true)`, the SurfaceView z-order and the decoder buffer size were suspected first. With the zoom and pan parked, the picture fills the window with the original `true` setting, so no change to the seamless flag is needed. An earlier attempt that skipped `PanZoomHandler.handleSurfaceChange()` in picture-in-picture left the zoom in place and was removed.
- **Fix Applied:** `PanZoomHandler.enterPictureInPicture()` parks the real zoom and pan and shows scale 1 and offset 0. `exitPictureInPicture()` restores them and refits. `handleSurfaceChange()` is ignored while in picture-in-picture, and the getters keep returning the real values so the saved preferences never store the temporary state. `Game.onPictureInPictureModeChanged` calls both methods.
- **Verification:** Unit tests in `PanZoomHandlerPipTest`. On the S24 Ultra with zoom 1.164 saved, the compositor layer for the video maps the whole buffer onto the PiP window (scale 0.4196 by 0.4130 at the window origin, 658x304) and the picture shows the whole PC desktop at the small and the large PiP size. Expanding to fullscreen restored the saved zoom and pan. The fully black variant from the first report did not reproduce again.
- **Note:** The black bars left and right inside the PiP picture belong to the stream itself, because the PC desktop is narrower than the stream frame. The fullscreen zoom hides them.
- **Status:** Fixed.

## BUG-062: Microphone silent on a newly paired debug client and with two devices streaming

- **Symptom:** The PC receives no voice from the phone microphone. The app logs `Sent first client microphone packet` and Apollo logs `Received first client microphone packet`.
- **Evidence:** Apollo is built from the unmerged microphone pull request (ClassicOldSong/Apollo pull 1428) and has one shared microphone writer with one Opus decoder and one packet sequence queue. A recording of the PC's `Microphone (Steam Streaming Microphone)` with ffmpeg read about -90 dB (silence) for the debug build, the clean v1.0.0 build and the release app while a second device was connected. After the Tab's session ended, the same release app produced a full level signal and the host logged `Client microphone audio is being rendered into [Speakers (Steam Streaming Microphone)]`.
- **Root Cause:** Not the audio source. The earlier theory that Samsung blocks `UNPROCESSED` was disproven: `UNPROCESSED` works when one device streams. Two causes were found. A freshly paired client gets Apollo's view-only permissions (list and view), so input is refused until the client is given input permissions in the Apollo web UI. With two devices streaming, the single shared microphone writer drops the second sender and the first device keeps the microphone even when muted.
- **Fix Applied:** No app change. The temporary change that tried `VOICE_COMMUNICATION` first was reverted. Workarounds: grant the client its permissions in Apollo, and stream from one device at a time. A proper fix belongs in Apollo (per client decoder and packet state, and whoever unmutes owns the microphone). The code level cause and a patch design are in docs/APOLLO_MIC.md: the host merges every client into one packet sequence, so the later client is dropped as stale.
- **Host Fix (2026-12-07):** A patched host gives every client its own decoder and queue and mixes them. A tablet and a phone streaming together were both heard. The patch is local and not yet published or upstream. Details and limits are in docs/APOLLO_MIC.md.
- **Status:** Fixed in a local host build. Open upstream, so a stock host still has the limitation.

## BUG-063: Alt + F4 does nothing from the phone during a stream

- **Symptom:** Alt + F4 sent from the on-screen keyboard or the Quick Menu does not close the active window on the PC. It worked before.
- **Evidence:** The phone sends Alt down, F4 down with the Alt modifier, F4 up and Alt up on both paths. Apollo with debug logging received the same packets and logged no error. The PC kept the window open, and even the physical keyboard failed once a naive fix was tried.
- **Root Cause:** Not in the app. An AutoHotkey script on the host (`ClosePrograms.ahk`) defined `$!F4` and returned early unless F4 was physically down. A hook hotkey cannot tell physical keys from keys injected by a streaming host, and it also blocks the native shortcut, so every injected Alt + F4 was swallowed. Removing the check was not enough: the script then re-sent the shortcut with `Send`, which releases and restores Alt to match the physical state and left AutoHotkey and Windows disagreeing about the modifier state.
- **Fix Applied:** No app change. The host script now gates the hotkey with `#HotIf F4PhysicallyDown()`, so injected Alt + F4 passes straight to Windows. Committed in the AutoHotKey scripts repository (53e3871) with documentation.
- **Verification:** Owner confirmed Alt + F4 works from the phone and the physical keyboard. Scancode injection tests against throwaway windows closed the window with the new logic and never with a copy of the old logic.
- **Status:** Fixed on the host.

## BUG-064: The stream did not reconnect by itself when the network came back

- **Symptom:** After a network drop the label said the connection was lost, but the stream stayed ended once the network returned and the owner had to start it again.
- **Evidence:** The label only counted seconds while the host was silent. When the grace period ran out the usual terminated dialog showed, and nothing waited for the network.
- **Root Cause:** Nothing in the app watched for the network to return or tried to start the stream again after a drop.
- **Fix Applied:** `NetworkResumer` waits for a connectivity callback, checks that the PC answers on its port with growing gaps for up to five minutes, then relaunches through `SessionResumer`. `NetworkStatusCard` shows the state with Cancel and Reconnect now, and a Settings switch turns the behavior off. `ResumePlan` keeps graceful ends, protected content and frame conversion failures out, because they repeat forever when resumed.
- **Verification:** Unit tests for `ResumePlan`, `NetworkStatusCard` and `NetworkResumer` with a loopback server. Not yet checked on a device by switching Wi-Fi off and on during a stream.
- **Status:** Fixed in code, device check pending.

## BUG-065: Changing the language needed a restart and flashed black

- **Symptom:** After picking another language the app force quit or waited for a restart, and the screen flashed black.
- **Evidence:** The old code restarted the process and exited, and the system app locale API relayouts the whole window.
- **Root Cause:** The language was applied through the system app locale API and a process restart instead of by the app itself.
- **Fix Applied:** `AppLanguage` applies the language to each screen as it is created, `ArtemisApplication` recreates a screen once when it returns out of date, and `LanguagePreference` recreates the settings screen at once when the value changes.
- **Verification:** On the S24 Ultra the picker switched Settings to German in place. A frame by frame check of a screen recording showed no black frame, only the dialog dim fading out.
- **Status:** Fixed.

## BUG-066: Quick bar editor preview piled buttons onto each other

- **Symptom:** In the bar editor preview, a bar with many buttons on a high resolution screen drew its buttons on top of each other.
- **Evidence:** The preview kept a 12 dp floor for the button size while its container shrank, so the grid grew past the preview.
- **Root Cause:** The size floor won over the room the longest bar needs.
- **Fix Applied:** The floor is 6 dp and the button size is capped so the widest and tallest bar fit the preview.
- **Verification:** Not checked on a device yet. The live bars at the corners were not changed.
- **Status:** Fixed in code, device check pending.

## BUG-067: Quick bar preview was letterboxed in landscape

- **Symptom:** On a phone in landscape the editor preview showed a small screen in the middle of a wide empty box, and the bars at the left and right edges appeared mid-box.
- **Evidence:** The preview box was about 4.6 times wider than tall, the screen about 2.2 times, and the miniature screen was scaled by height and centered.
- **Root Cause:** The box kept its own shape and the screen was fitted inside it, so the box and the screen were different shapes.
- **Fix Applied:** `QuickBarPreview` makes the frame the shape of the screen and draws the real bars inside it, so a bar at a corner of the screen sits at the same corner of the preview.
- **Verification:** `QuickBarPreviewTest` checks the frame shape for a wide and a tall room. On the S24 Ultra in landscape the frame has the screen's shape and the three bars sit at their real corners.
- **Status:** Fixed.

## BUG-068: The keyboard took over the screen when searching in landscape

- **Symptom:** Tapping a search field on a phone in landscape opened the keyboard as a fullscreen text box with a Search button, hiding the list and the results.
- **Evidence:** `dumpsys input_method` reported the extract view as the fullscreen input. After the fix it reports `mIsFullscreen=false`.
- **Root Cause:** The fields did not ask the keyboard to stay out of fullscreen mode (`IME_FLAG_NO_EXTRACT_UI`, `IME_FLAG_NO_FULLSCREEN`).
- **Fix Applied:** The shared search field and the vendored Settings search field set both flags. Searching the items of a bar or a gesture happens in the Find panel, which has its own window, because a dialog is left with a quarter of the screen once the keyboard is up.
- **Verification:** On the S24 Ultra in portrait and landscape the field stays in place and the results show above the keyboard. `DialogsBehaviorTest` checks the flags.
- **Status:** Fixed.

## BUG-069: Menus were drawn inside the picture-in-picture window

- **Symptom:** With the Quick Menu or an editor open, going Home shrank the stream into picture-in-picture and the dialog showed oversized and cut off in the small window.
- **Evidence:** Screenshot from the owner on the S24 Ultra.
- **Root Cause:** Nothing closed the dialogs of the stream screen when it entered picture-in-picture.
- **Fix Applied:** `Dialogs` tracks the dialogs it shows and `Game.onPictureInPictureModeChanged` closes them, together with the menu and the network card.
- **Verification:** `DialogsBehaviorTest` and `FindPanelTest` check that every open dialog of an activity closes and that another activity's dialogs stay open. Not yet checked with a live stream on a device.
- **Status:** Fixed in code, device check pending.

## BUG-070: The network card waited out the whole grace period

- **Symptom:** After a Wi-Fi drop that lasted 5 seconds, the card "Connection lost, waiting for the network" stayed for 29 to 30 seconds before the stream came back.
- **Evidence:** Screenshots and timing from the owner on the S24 Ultra. The restart rule only fired when the grace period of 30 seconds ran out.
- **Root Cause:** The silent stream was only restarted by the grace period timer, so a network that came back early changed nothing.
- **Fix Applied:** `ResumePlan.shouldRestartEarly` restarts the stream when the network has been back for 3 seconds, or after 10 seconds of silence when no drop was seen. `Game.restartEarlyWhenNetworkIsBack` applies it and hands over to the automatic resume.
- **Verification:** `ResumePlanTest` covers the rule. Not yet checked with a real Wi-Fi toggle during a stream.
- **Status:** Fixed. The owner saw the stream reconnect at once after a Wi-Fi drop on the S24 Ultra (2026-11-05).

## BUG-071: A symbol key showed two characters in the Find panel

- **Symptom:** In press-a-key mode, pressing the semicolon, bracket or similar key showed two characters in the pressed bar and the filter.
- **Evidence:** Report from the owner. The layout label of those keys has two characters (for example `;` and `:`).
- **Root Cause:** The pressed bar used the layout label of the key button, which names the shifted and unshifted symbol together.
- **Fix Applied:** `FindPanel.symbolName` gives each symbol key one name by its virtual key code.
- **Verification:** `FindPanelTest.everySymbolKeyHasOneCleanName`. Not yet checked on a device.
- **Status:** Fixed. The owner pressed the symbol keys in the Find panel and each shows one character (2026-11-05).

## BUG-072: The app aborted after an early restart on a network drop

- **Symptom:** Toggling Wi-Fi during a stream sometimes closed the app and showed the PC list or home screen instead of the reconnect card.
- **Evidence:** Logcat from the S24 Ultra shows `FORTIFY: pthread_mutex_lock called on a destroyed mutex` in `LiGetControlStreamSilenceMs`, called from `Game.checkNetworkDrop`, right after the log line "restarting early".
- **Root Cause:** The early restart stopped the connection from inside a watchdog tick, and the tick then armed itself again, so the next tick asked the destroyed native control stream for its silence time.
- **Fix Applied:** The watchdog arms itself only while the stream is connected, and `checkNetworkDrop` returns at once when it is not.
- **Verification:** The crash signature is gone in code review of the call path. Needs the Wi-Fi toggle test again on the S24.
- **Status:** Fixed. The owner repeated the Wi-Fi toggle test on the S24 Ultra and the app no longer aborts (2026-11-05).

## BUG-073: The stream did not reconnect after Wi-Fi changed to mobile data

- **Symptom:** With Wi-Fi switched off and mobile data on, the reconnect card kept waiting until Wi-Fi came back.
- **Evidence:** Report from the owner on the S24 Ultra. The PC is reachable on mobile data by its VPN address only.
- **Root Cause:** `NetworkResumer` checked one address, the local address the stream was started with, which cannot be reached over mobile data.
- **Fix Applied:** `ResumeAddresses.candidates` lists the stream address and every other saved address of the PC, and `NetworkResumer` tries each one on every check.
- **Verification:** `ResumeAddressesTest` covers the list. Needs the Wi-Fi to mobile data test again on the S24.
- **Status:** Fixed. The owner switched from Wi-Fi to mobile data and the stream reconnected by itself (2026-11-05).

## BUG-074: The stream kept the mobile data quality after Wi-Fi came back

- **Symptom:** After a Wi-Fi to mobile data switch and back, the stream stayed at the low mobile quality until the owner reconnected by hand.
- **Evidence:** Report from the owner. `Game` picks the bitrate once at stream start from `isActiveNetworkMetered()` (`meteredBitrate` or `bitrate`), and nothing restarted the stream when the network became unmetered again.
- **Root Cause:** The bitrate belongs to the session and cannot change while it runs.
- **Fix Applied:** `ResumePlan.shouldRestartForQuality` and `Game.restartForQualityWhenUnmetered` start the stream again through the automatic resume once an unmetered network has been up for 1.5 seconds and a probe (`session/HostProbe`, a TCP check of every saved address of the PC) shows that the PC answers over it. A stream younger than 8 seconds, equal bitrates, a stream that started on Wi-Fi, or the reconnect switch being off all mean no restart.
- **Verification:** `ResumePlanTest` covers the rule. Needs the Wi-Fi, mobile data, Wi-Fi test on the S24.
- **Status:** Fixed. The owner confirmed the stream returns to the normal quality after Wi-Fi comes back (2026-11-05).

## BUG-075: The Stream closed dialog was wider than the screen

- **Symptom:** After a stream closed from its picture-in-picture window, opening the app in portrait showed the reconnect dialog as one wide card running off the right edge, with the question and the Reconnect button out of view.
- **Evidence:** Screenshot from the owner on the S24 Ultra. The dialog is shown from `onResume`, while the activity can still hold the landscape metrics of the stream.
- **Root Cause:** `Dialogs.sizeWindow` read `widthPixels` from the resources of the dialog context, which were stale, so the window was sized for the landscape width.
- **Fix Applied:** `Dialogs.availableWidth` reads the current window bounds from the window manager on Android 11 and later, and the dialog is fitted again once on the next frame for older versions.
- **Verification:** `DialogsBehaviorTest.aDialogNeverGetsWiderThanTheRealScreenWhenTheResourcesAreStale`, and the owner checked it on the S24 Ultra.
- **Status:** Fixed. The owner confirmed on the S24 Ultra that the dialog fits the screen (2026-11-13).

## BUG-076: The stream closed by itself right after swiping into picture-in-picture

- **Symptom:** After a swipe from the stream into picture-in-picture, the small window vanished about 5 seconds later and the app was gone, so the stream had to be started again. No crash report was offered at the next start.
- **Evidence:** Logs of the S24 Ultra (Android 17, One UI) from 2026-11-13. Three of four swipes finished entering in 120 to 290 ms. In the failing one (08:57:05) the app received `onPictureInPictureModeChanged(true)` normally, but System UI stayed in `scheduled_enter_pip` and logged `PipTransitionState: stuck-state watchdog recovering after 5000ms`, then ran `removeTask ... killProcess=true` on the task. All four swipes show the same `TransitionChain` warnings (a display rotation transition merged into the PiP transition, because the stream is landscape and Home is portrait), so a timing race in the system decides the outcome. The crash buffer, dropbox, tombstones, process exit records and the app's own `diagnostics` folder hold nothing for the app.
- **Root Cause:** A platform race between the PiP enter transition and the rotation change to Home. The system gives up after 5 seconds and kills the task itself, so the process ends with "remove task", which is neither a Java crash, a native crash nor an ANR.
- **Fix Applied:** None in the app, because the state machine and the kill are in System UI and `system_server`. The existing recovery works: the app marks the stream as closed from picture-in-picture when the stream activity stops while it is in picture-in-picture (`Game.onStop`), and the next start of the PC or app list offers Reconnect once (`SessionResumer.maybeOfferReconnectAfterPipClose`). `CrashReporter` stays silent on purpose, since no crash happened.
- **Verification:** Reproduction needs the race, so it is not forced. Check by swiping into picture-in-picture many times from landscape and counting `wm_enter_pip` against `entered-pip` in logcat. If the failure repeats often, test a Home swipe without Recents first and report to Samsung.
- **Status:** Open, platform issue. Recovery is covered by the reconnect offer.

## BUG-077: Hardware video decoder crashes with MediaCodec error 1101 (ERROR_RECLAIMED) in picture-in-picture mode

- **Symptom:** During an active stream in picture-in-picture mode on the Galaxy S24 Ultra, the stream terminates abruptly. `CrashReporter` captures a full Java crash report in `diagnostics/last-crash.txt`. On the next app launch, `CrashReporter.offerPendingReport()` displays the crash dialog with options to share or copy the diagnostic report, while `UiHelper.showDecoderCrashDialog()` displays the decoder crash tombstone.
- **Evidence:** Full crash report generated by Super Artemis `CrashReporter` on the Galaxy S24 Ultra (`SM-S928B`, Android 17 API 37, One UI 8.5, build `CP2A.260605.016.S928BXXU6EZJB`, Snapdragon 8 Gen 3 SM8650, Adreno 750) on 2026-11-14 at 22:53:09:
  ```text
  Super Artemis Java crash
  App: 1.1.0 (2, debug)
  Package: com.mohitarora.superartemis.debug
  Device: samsung SM-S928B (e3q)
  Android: 17 (API 37), build CP2A.260605.016.S928BXXU6EZJB
  Report time: 2026-11-14 22:53:09 +0530

  Thread: Thread-63

  ErrorWhileStreamingFormat: 100
  AVC Decoder: c2.qti.avc.decoder.low_latency
  HEVC Decoder: c2.qti.hevc.decoder.low_latency
  AV1 Decoder: (none)
  AVC supported width range: [96, 8192]
  AVC achievable FPS range: [326.53061224489795, 653.0612244897959]
  HEVC supported width range: [96, 8192]
  HEVC achievable FPS range: [408.16326530612247, 816.3265306122449]
  Configured format: {max-height=720, vdec-lowlatency=1, vendor.qti-ext-dec-low-latency.enable=1, mime=video/hevc, vendor.qti-ext-output-sw-fence-enable.value=1, vendor.qti-ext-output-fence.enable=1, vendor.qti-ext-dec-picture-order.enable=1, color-standard=1, operating-rate=32767, color-transfer=3, max-width=1560, low-latency=1, width=1560, color-range=2, frame-rate=60, height=720, vendor.qti-ext-output-fence.fence_type=1}
  Input format: {crop-right=1559, crop-bottom=719, mime=video/hevc, profile=1, width=1560, crop-left=0, priority=4, crop-top=0, frame-rate=60, max-input-size=8388608, feature-secure-playback=0, height=720}
  Output format: {max-height=720, sar-width=1, color-format=2130708361, mime=video/raw, hdr-static-info=java.nio.HeapByteBuffer[pos=0 lim=25 cap=25], vendor.qti-ext-output-fence.enable=1, p-extraBC=6, vendor.qti-ext-dec-picture-order.enable=1, color-standard=1, feature-secure-playback=0, color-transfer=3, sar-height=1, crop-bottom=719, color-range=2, crop-top=0, rotation-degrees=0, frame-rate=60, height=736, vendor.qti-ext-output-fence.fence_type=1, crop-right=1559, timeUs=61269776000, priority=4, hdr10-plus-info=java.nio.HeapByteBuffer[pos=0 lim=0 cap=0], max-width=1560, crop-left=0, width=1568}
  Adaptive playback: true
  GL Renderer: Adreno (TM) 750
  SOC: QTI - SM8650
  Performance class: 0
  Consecutive crashes: 0
  RFI active: true
  Using modern SPS patching: true
  Fused IDR frames: true
  Video dimensions: 1560x720
  FPS target: 60
  Bitrate: 12000 Kbps
  CSD stats: 10, 10, 10
  Frames in-out: 19069, 19068
  Total frames received: 19069
  Total frames rendered: 18940
  Frame losses: 12 in 5 loss events
  Average end-to-end client latency: 4ms
  Average hardware decoder latency: 4ms
  Frame pacing mode: 0
  Diagnostic Info: android.media.MediaCodec.error_1101
  Recoverable: false
  Transient: false
  Codec Error Code: 1101
  android.media.MediaCodec$CodecException: 
  	at com.limelight.binding.video.MediaCodecDecoderRenderer.handleDecoderException(MediaCodecDecoderRenderer.java:1090)
  	at com.limelight.binding.video.MediaCodecDecoderRenderer.-$$Nest$mhandleDecoderException(MediaCodecDecoderRenderer.java:0)
  	at com.limelight.binding.video.MediaCodecDecoderRenderer$3.run(MediaCodecDecoderRenderer.java:1500)
  ```
  Dual-thread fatal crash and IDR storm logcat extract:
  ```text
  11-14 22:53:00.720 I/ResourceManagerService( 2634): getMediaResourceInfo (PID : 3246, clientID : -5476376651801992384, non-secure-codec/hw-video-codec:[]:1, 1560x720 (fps:32767) - sw codec : no, encoder : no componentName = c2.qti.hevc.decoder.low_latency bitrate = 17000000)
  11-14 22:53:08.012 E/MediaCodec( 3246): resource already released
  11-14 22:53:08.012 E/com.limelight.LimeLog( 3246): android.media.MediaCodec.error_1101
  ... [over 100 consecutive error_1101 entries on TID 22702 between 22:53:09.044 and 22:53:09.814] ...
  11-14 22:53:09.113  3246 22703 I moonlight-common-c: Waiting for IDR frame
  11-14 22:53:09.114  3246 22703 E MediaCodec: resource already released
  11-14 22:53:09.114  3246 22703 E com.limelight.LimeLog: android.media.MediaCodec.error_1101
  11-14 22:53:09.114  3246 22703 I moonlight-common-c: Requesting IDR frame on behalf of DR
  11-14 22:53:09.115  3246 22672 I moonlight-common-c: IDR frame request sent
  11-14 22:53:09.815  3246 22703 E AndroidRuntime: FATAL EXCEPTION: Thread-63
  11-14 22:53:09.815  3246 22703 E AndroidRuntime: Process: com.mohitarora.superartemis.debug, PID: 3246
  11-14 22:53:09.818  3246 22702 E AndroidRuntime: FATAL EXCEPTION: Video - Renderer (MediaCodec)
  11-14 22:53:09.818  3246 22702 E AndroidRuntime: Process: com.mohitarora.superartemis.debug, PID: 3246
  11-14 22:53:10.104 I/Process ( 3246): Sending signal. PID: 3246 SIG: 9
  11-14 22:53:49.627 I/WindowManager(30028): WindowManagerGlobal#addView, ty=2, view=...[Video Decoder Crashed], caller=android.view.WindowManagerImpl.addView:188 android.app.Dialog.show:545 com.limelight.utils.Dialog.run:133
  ```
- **Root Cause:** While Super Artemis ran in picture-in-picture mode, a foreground application (Instagram, PID 27369) requested hardware video decoding (`c2.qti.av1.decoder`). Android `ResourceManagerService` prioritized the active foreground application over the picture-in-picture stream and reclaimed the hardware decoder instance (`c2.qti.hevc.decoder.low_latency`). This caused the Qualcomm Codec2 HAL to release the underlying hardware resource. MediaCodec returned error code 1101 (`ERROR_RECLAIMED`, `isRecoverable() == false`). In `MediaCodecDecoderRenderer.java`, `handleDecoderException()` suppresses exceptions for 3 seconds hoping for recovery. During this interval, TID 22702 was bombarded by over 100 `error_1101` exceptions in under 800 ms. Concurrently, TID 22703 repeatedly called into the released codec, triggering a tight IDR request loop between `moonlight-common-c` and the renderer. Once the 3-second delay elapsed without recovery, `MediaCodecDecoderRenderer` threw `RendererException`. Both `Thread-63` (TID 22703) and `Video - Renderer (MediaCodec)` (TID 22702) terminated with uncaught fatal exceptions, causing `CrashReporter` to record `last-crash.txt` before process exit.
- **Fix Applied:** `DecoderReclaim` recognises error 1101. `MediaCodecDecoderRenderer.handleDecoderException` then marks the renderer as stopping, which makes `submitDecodeUnit` drop frames without IDR requests and silences the 3 second delayed crash, and tells `Game` through `CrashListener.onDecoderReclaimed()`. `Game` stores the reconnect offer, shows a message and ends the stream. Re-creating the decoder in place and a software fallback were not done, because they need a device to prove they hold.
- **Architectural Resolution Pathways for Claude AI:**
  1. *Graceful Reclaim Handling:* In `MediaCodecDecoderRenderer.handleDecoderException()`, check `e.getErrorCode() == MediaCodec.CodecException.ERROR_RECLAIMED` (value 1101). Do not treat platform resource reclamation as a fatal crash.
  2. *Picture-in-Picture Fallback:* When in picture-in-picture mode and the hardware codec is reclaimed, drop incoming video packets or pause decoding cleanly without terminating the process. Attempt to re-initialize the hardware codec when the activity returns to full foreground focus.
  3. *IDR Request Storm Prevention:* In `MediaCodecDecoderRenderer.java`, signal `moonlight-common-c` or pause the depacketizer when `ERROR_RECLAIMED` occurs. Prevent redundant IDR frame requests while the codec resource is unavailable.
  4. *Software Decoder Fallback:* Fall back to software HEVC decoding (`c2.android.hevc.decoder`) if the hardware decoder cannot be reallocated.
  5. *Diagnostic Log Dialog Alignment:* `CrashReporter.offerPendingReport()` already exports the full Java report. Update `UiHelper.showDecoderCrashDialog()` to also offer a direct button to view or copy recent logs from `diagnostics/last-crash.txt` when a tombstone is detected.
- **Verification:** Reproduce by streaming in picture-in-picture mode, opening an app that plays hardware-accelerated video in the foreground, and confirming that Super Artemis handles `ERROR_RECLAIMED` gracefully without throwing a fatal exception or killing the process.
- **Status:** Fixed in code and unit tests (`DecoderReclaimTest`). The crash could not be reproduced on a Galaxy S24 Ultra on 2026-11-18, so the device step is closed as not reproducible and the unit tests are the evidence.

## BUG-078: Stream freezes without auto-reconnecting when switching between Wi-Fi networks

- **Symptom:** While streaming on a Wi-Fi network (such as a home Wi-Fi), switching Wi-Fi to another network (such as Galaxy S24 Ultra mobile hotspot or another access point) causes the stream to freeze indefinitely on the last received frame instead of automatically reconnecting to the host PC.
- **Evidence:** Code analysis of `Game.java`, `NetworkResumer.java`, and `ResumePlan.java`:
  1. `Game.java` does not register a `ConnectivityManager.NetworkCallback` during an active stream.
  2. The native streaming layer (`moonlight-common-c` UDP and ENet sockets) remains bound to the previous local network interface and IP address.
  3. When switching from home Wi-Fi to a phone mobile hotspot, the device moves to a completely different subnet (for example from `192.168.0.x` to `192.168.43.x`).
  4. The host PC local LAN IP is no longer directly routable on the new subnet, requiring candidate address fallback (such as Tailscale VPN or public WAN IP).
  5. Because `Game.java` lacks a live default network callback, it has no immediate notification of the network interface handover. The surface view continues displaying the last frame, giving the appearance of a hard freeze.
  6. `ResumePlan.shouldRestartEarly()` requires either `networkWentDownInDrop` (which fails if the OS maintains continuous connectivity during handover) or 10 seconds of silence, during which the stream remains completely stuck.
- **Root Cause:** `Game.java` relies solely on polling `MoonBridge.getControlStreamSilenceMs()` instead of listening for OS network interface changes via `registerDefaultNetworkCallback()`. When switching between Wi-Fi networks or connecting to a mobile hotspot, the local routing changes immediately, breaking the native socket pipes, but the stream does not proactively trigger a session resume with candidate address resolution.
- **Fix Applied:** `Game` registers a network callback while connected (API 24 and later, only with automatic resume on). On Android 12 and later it watches the best matching network without a VPN (`registerBestMatchingNetworkCallback`), because with Tailscale active the app's default network is the VPN, whose id does not change on a Wi-Fi to mobile switch. Older versions use the default network callback. A different network than the one the stream started on starts a check after 1.5 s, and a host still silent for 1 s restarts the stream through `restartForResume()` (`ResumePlan.shouldRestartAfterNetworkSwitch`). `HostProbe` and `ResumeAddresses` already probe every known address, so no change was needed for step 4.
- **Original Blueprint:**
  1. *Register Live Default Network Callback:* In `Game.java`, register a `ConnectivityManager.NetworkCallback` using `connMgr.registerDefaultNetworkCallback()` when the stream starts.
  2. *Detect Network Switch:* In `onAvailable(Network newNetwork)`, compare `newNetwork` with the network handle recorded at stream connection time. If the network changes while streaming, treat it as an immediate network transition.
  3. *Proactive Auto-Reconnect:* Immediately trigger `restartForResume()` rather than waiting out the 10-second silence watchdog.
  4. *Multi-Address Probing on New Network:* `NetworkResumer` and `HostProbe` already support `ResumeAddresses.candidates()`. Ensure that upon a Wi-Fi network switch, candidate probing checks all known host addresses (LAN, Tailscale, WAN) so the stream reconnects seamlessly even when switching between different subnets.
- **Verification:** Start a stream on a home Wi-Fi, switch Wi-Fi to the S24 Ultra mobile hotspot, and verify that Super Artemis detects the network change immediately, displays the reconnecting card, and resumes streaming within 2 to 3 seconds.
- **Status:** Fixed. Verified on a Galaxy S24 Ultra on 2026-11-18 with Tailscale active: Wi-Fi turned off while streaming, the log showed the network change, the restart 1.5 s later and the host session connected again about 17 s after the switch (the mobile path becoming ready and the session relaunch take most of that). The 2 to 3 s target of the Verification step is not reachable over mobile data.

## BUG-079: Video stream blocked from entering picture-in-picture mode while on a call or video chat

- **Symptom:** When streaming in Super Artemis while a voice call, video call (such as WhatsApp, Google Meet, Zoom, Telegram), or phone call is active, attempting to enter picture-in-picture mode fails completely. Swiping to Home or switching apps tears down the stream and disconnects instead of shrinking into a picture-in-picture window.
- **Evidence:** Code analysis and logcat from Galaxy S24 Ultra (`SM-S928B`, Android 17 API 37, One UI 8.5) on 2026-11-16 at 03:19:26:
  1. In `PipGuard.java` (lines 60 to 64, 78, 86):
     ```java
     public static boolean isCallMode(int audioMode) {
         return audioMode == AudioManager.MODE_RINGTONE
                 || audioMode == AudioManager.MODE_IN_CALL
                 || audioMode == AudioManager.MODE_IN_COMMUNICATION;
     }

     public static boolean mayEnterPip(State s) {
         ...
         if (isCallMode(s.audioMode) || s.assistantRecently) {
             return false;
         }
         ...
     }

     public static boolean autoEnterArmed(boolean connected, boolean pipSuppressed, int audioMode, boolean assistantRecently) {
         return connected && !pipSuppressed && !isCallMode(audioMode) && !assistantRecently;
     }
     ```
  2. In `PipGuardTest.java` (line 24), a dedicated unit test `callsAndVoiceChatsNeverEnter()` explicitly enforces that `MODE_IN_COMMUNICATION` and `MODE_IN_CALL` must return `false` from `mayEnterPip()`.
  3. In `Game.java`, `updatePipAutoEnter()` queries `PipGuard.autoEnterArmed()`. While a video or voice call runs, `currentAudioMode()` returns `AudioManager.MODE_IN_COMMUNICATION` (value 3). This unconditionally disarms Android 12 auto-enter (`setAutoEnterEnabled(false)`).
  4. When the user swipes Home or switches apps, `onUserLeaveHint()` and `onPause()` evaluate `shouldEnterPipOnPause()`, which delegates to `PipGuard.mayEnterPip()`. Because `isCallMode()` returns `true`, the leave hint fallback is completely blocked.
  5. S24 Ultra logcat from 2026-11-16 03:19:26 (PID 31598, Task 24861):
     ```text
     11-16 03:19:26.497  3422  6344 I InputDispatcher: Channel [Gesture Monitor] swipe-up is stealing input gesture for device 6 from [aa4ecde com.mohitarora.superartemis.debug/com.limelight.Game
     11-16 03:19:26.498  5671  5671 I HoneySpace.RecentsAnimationManager: start, taskId=24861
     11-16 03:19:27.156  3422  5080 V WindowManager: ChangeInfo{ebe190b container=Task{b65d8fb #24861 type=standard A=10269:com.mohitarora.superartemis.debug} flags=0x4}
     11-16 03:19:27.157  3422  5080 D ActivityTaskManager: scheduleTopResumedActivityChanged, onTop=false, r=ActivityRecord{... com.limelight.Game t24861}
     11-16 03:19:27.293 31598   702 I moonlight-common-c: Stopping microphone stream...
     11-16 03:19:27.296 31598 31598 I SV[73617015 Game]: updateSurface: mVisible = false mSurface.isValid() = true
     11-16 03:19:27.324 31598 31598 I SV[73617015 Game]: windowStopped(true) false
     11-16 03:19:27.369 31598   702 I moonlight-common-c: Stopping video stream...
     11-16 03:19:27.488 31598   427 I MediaCodec: Codec shutdown complete
     ```
  6. The task remained `type=standard`. PiP was never requested, causing `Game.onStop()` to execute, surfaces to be destroyed, and native streaming pipes to shut down immediately.
- **Root Cause:** `PipGuard` was intended to prevent unsolicited PiP shrinking when a phone ring or incoming call alert interrupted the stream. However, `PipGuard` incorrectly treated active, steady-state user communication (`MODE_IN_COMMUNICATION` and `MODE_IN_CALL`) as a reason to permanently veto both automatic and user-initiated picture-in-picture transitions. When a user intentionally navigates to Home while on a call, Super Artemis refuses to enter PiP, causing the OS to pause, stop, and destroy the activity.
- **Fix Applied:** `PipGuard` now splits `isRingingMode` from `isCommunicationMode`, and only a ringing phone or the assistant vetoes `mayEnterPip` and `autoEnterArmed`. `CallModeWatcher.mode()` maps the phone state RINGING to the ringtone mode and OFFHOOK to the call mode. The existing `try/catch` around `enterPictureInPictureMode` already covers a PiP slot held by another app (step 4).
- **Original Blueprint:**
  1. *Differentiate Incoming Ringing from Active Communication:* In `PipGuard.java`, split `isCallMode()` into `isRingingMode()` (`AudioManager.MODE_RINGTONE`) and `isCommunicationMode()` (`MODE_IN_CALL`, `MODE_IN_COMMUNICATION`).
  2. *Allow User-Initiated PiP during Calls:* In `Game.java`, allow user-initiated navigation (`onUserLeaveHint()`, Home gesture, or an explicit PiP trigger) to enter picture-in-picture mode even when `audioMode == AudioManager.MODE_IN_COMMUNICATION`. Only incoming phone ringtones should suppress automatic background transitions.
  3. *Arm Auto-Enter during Active Communication:* When a VoIP or video call is already established and stable, allow `autoEnterArmed()` to remain true so swiping between the game stream and other applications functions normally.
  4. *Multi-PiP Platform Handling:* Android supports only one pinned PiP window at a time. If another app (such as WhatsApp video call) already holds the system PiP slot, catch `IllegalStateException` or check `enterPictureInPictureMode()` return status. If the system rejects PiP, keep the stream session alive in background or offer clean reconnect rather than crashing or terminating unexpectedly.
  5. *Update Unit Tests:* Update `PipGuardTest.java` to reflect the new distinction, ensuring incoming ringtones stay blocked while active user communication permits picture-in-picture navigation.
- **Verification:** Start a stream in Super Artemis while connected to an active WhatsApp voice or video call. Swipe to Home. Verify that Super Artemis smoothly transitions into a picture-in-picture window without closing or tearing down the native stream.
- **Status:** Fixed in code and unit tests (`PipGuardTest`). Verified on a Galaxy S24 Ultra on 2026-11-18 (recorded in docs/CONTEXT.md).

## BUG-080: The native depacketizer test ran an old binary

- **Symptom:** `scripts/native_tests/run_depacketizer_test.sh` aborted with an assertion in `VideoDepacketizer.c` after the native sources changed, although the same sources passed when built by hand.
- **Cause:** The script wrote its binary to `/tmp/depacketizer_test`. The Windows compiler put it in one folder and the MSYS `adb push` sent an older file from another `/tmp`, so a stale binary from 2026-11-13 was run.
- **Fix Applied:** The script builds under `app/build` with a Windows style path that both tools resolve to the same file. The harness also stubs the new `PltBroadcastConditionVariable`.
- **Verification:** The rebuilt binary is byte identical to the manual build and prints ALL PASSED on the a13 emulator.
- **Status:** Fixed.

## BUG-081: The host laptop panel stayed off after streaming tests (host side)

- **Symptom:** After test sessions on 2026-11-19 the laptop that runs Apollo showed a black screen. Windows reported the Apollo virtual display (`HDP-V104`, SudoMaker adapter) as the only active display and the panel (`CMN1521`) as offline. A first connect right after the display change took about 12 seconds, because Apollo logged `Encoder reenumeration is required` and probed encoders. Later connects took about 2 seconds.
- **Evidence:** The app setting `checkbox_use_virtual_display` was false and every paired client had `always_use_virtual_display = False` in Apollo, so the app did not ask for a virtual display. The app only sends the display mode of the session, as in every earlier release. Windows logged no graphics driver errors.
- **Workaround:** Run `DisplaySwitch.exe /internal` on the laptop, or press `Win+P` and choose PC screen only.
- **Re-check 2026-11-20:** The Apollo log shows only client display mode requests (2560x1600 from the tablet, 1560x720 from the phone) and no topology change from the test tooling. Both monitors were active, and the panel stayed on through a 242 second tablet session at 06:29.
- **Status:** Not reproduced since 2026-11-19. This is a host side Apollo behavior with no app change, and the cause inside Apollo's display handling is not known. Reopen it if the panel goes black again.

## BUG-082: A poll over Tailscale replaced the saved home address

- **Symptom:** A phone at home kept starting streams over Tailscale. On 2026-11-26 the saved record on a Galaxy S24 Ultra held the Tailscale address as both the local and the manual address.
- **Cause:** The host reports as `LocalIP` the address a request arrived on (measured: the LAN address when asked over the LAN, the Tailscale address when asked over Tailscale). `NvHTTP` reads it as the local address and `ComputerDetails.update` saved it over the home address.
- **Fix Applied:** `ComputerDetails.update` keeps a saved address outside the Tailscale range when the reported one is inside it (`100.64.0.0/10` or `fd7a:115c:a1e0::/48`). A reported Tailscale address is still saved when no home address is known.
- **Verification:** `ComputerDetailsLocalAddressTest` failed before the change on the case that keeps the home address.
- **Status:** Fixed. Verified on a Galaxy S24 Ultra on 2026-11-26: the LAN address was learned at home and was still saved after repeated polls over Tailscale with Wi-Fi off. A record that already lost its home address gets it back only when discovery or a poll over the LAN reports it.

## BUG-083: The first connections failed while a busy PC was still starting the stream

- **Symptom:** Starting a stream showed "Failed to start RTSP handshake (error 110)" with a firewall hint, twice in a row, and the third try connected. Seen on a Galaxy Tab S10 Ultra on 2026-12-16.
- **Cause:** The PC answered the first setup messages at once and then took about 45 seconds to finish starting the stream, because it was out of CPU from other work (100% load, about 90 threads waiting). The app waits 15 seconds for each setup reply, so it gave up while the PC was still working, and a second try made during that time could not be answered.
- **Fix Applied:** `session/StartAttempts` tries the handshake again up to three times, 2 seconds apart, with a new session key and a new resume request each time. It does this only when the PC did not answer (errors 110, 111, 104 and a closed connection) and its streaming port still accepts a TCP connection, which tells a busy PC apart from a blocked or closed port. A blocked port fails on the first try with the port list, and a refusal from the PC is never repeated. The final error offers Retry.
- **Verification:** `StartAttemptsTest` and `StartMessagesTest`. On an Android 13 emulator on 2026-12-16, against a test host that accepts the launch and then never answers: four tries with a new key each, then the busy PC error; Retry starts again; Back stops the tries; a connection closed without reply behaves the same; a closed port fails on the first try with the port list. On a Galaxy Tab S10 Ultra the same build made a normal start on the first try, and again on 2026-12-17 after the PC's host software was updated. On the same tablet on 2026-12-17, against that test host, four tries ran 2 seconds after each 15 second wait with a new key each, the spinner showed the try count, the busy PC error offered Retry, and Retry started again.
- **Status:** Fixed.

## BUG-084: Leaving during a start did not stop the stream

- **Symptom:** Found while reading the code for BUG-083. Pressing Back while the spinner was showing closed the screen but left the start running.
- **Cause:** `Game.stopConnection` only stops a connection marked as connecting or connected, and nothing sets the connecting mark.
- **Fix Applied:** `Game.onStop` cancels the start tries, and a stream that comes up after that is stopped at once.
- **Verification:** `StartAttemptsTest.aStreamThatCameUpAfterLeavingIsStopped`. On an emulator and on a Galaxy Tab S10 Ultra (2026-12-17), Back during a start ran no further try.
- **Status:** Fixed.

## BUG-085: A CI run failed before any test on a broken NDK download

- **Symptom:** The Build and test run for `f9d0f3a5` on 2026-12-17 failed in the NDK install step with "Error reading Zip content", and every later step was skipped.
- **Cause:** The runner received a broken NDK archive. The same commit passed when the job ran again.
- **Fix Applied:** `ci.yml` and `build-unified.yml` try the NDK install three times, removing the partial files between tries.
- **Verification:** The loop text run under `bash -e` with a fake installer goes on after zero, one or two failures and stops the run after three.
- **Status:** Fixed. A retried install has not happened on a runner yet.

## BUG-086: Turning the screen off during an automatic reconnect lost the stream

- **Symptom:** Found while reading the code. After a network drop the stream waits for the network. Turning the screen off or pressing Home during that wait closed it, and nothing reconnected on return.
- **Cause:** `Game.onStop` marks a stream for resume only while it is connected, and it is not connected during the wait. `onStop` then finishes the screen, which ends the wait.
- **Fix Applied:** `PipGuard.shouldResumeAfterWaitStopped` marks the stream for resume when the screen stops during the wait, except under "End the stream" and after Cancel on the card.
- **Verification:** `PipGuardTest.aStoppedNetworkWaitResumesOnlyUnderAResumePolicy`.
- **Status:** Fixed. Not yet checked on a device.

## BUG-087: Cancelling a special key during a shortcut left its keys held on the PC

- **Symptom:** Found while reading the code. Ending a stream or cancelling a special key while a shortcut step was being held could leave keys such as Ctrl down on the PC.
- **Cause:** `FlowRunner` released the keys of a shortcut only after the hold time ran out. The interrupt that cancels a flow skipped the release.
- **Fix Applied:** The release runs in a `finally` block.
- **Verification:** `FlowStepsTest.cancelDuringAShortcutHoldStillLetsGoOfItsKeys`.
- **Status:** Fixed.

## BUG-088: Launch retries went on after leaving the stream

- **Symptom:** Found while reading the code. Leaving while the app was still retrying the launch request could start the game on the PC seconds later.
- **Cause:** The retry loop in `NvConnection.prepareApp` never looked at the cancel flag that `cancelStart` sets.
- **Fix Applied:** The loop stops after its wait when the start was cancelled.
- **Verification:** Code reading and the existing start tests.
- **Status:** Fixed. Not yet checked on a device.

## BUG-089: The PC's external address was never looked up without a VPN

- **Symptom:** A PC added on the home network had no internet address, so it could not be reached away from home.
- **Cause:** In `ComputerManagerService.populateExternalAddress` the STUN request sat inside the block that runs only when a VPN is active. Inherited from Moonlight.
- **Fix Applied:** The request now runs with or without a VPN. Ported from moonlight-stream/moonlight-android@8b600a2d0.
- **Verification:** Code reading and compile.
- **Status:** Fixed. Not yet checked on a device.

## BUG-090: The Windows touchpad preset switched desktops the wrong way

- **Symptom:** After Use Windows touchpad swipes, a 4-finger swipe did not move between virtual desktops as expected. The same shortcuts added by hand worked.
- **Cause:** `GestureBindingStore.applyWindowsPreset` bound the swipe to the left to Win+Ctrl+Left. A Windows touchpad drags the desktops with the fingers, so a swipe to the left shows the desktop on the right. On the first desktop, the swipe a person makes to reach the second one therefore did nothing.
- **Fix Applied:** The two 4-finger bindings are swapped. Saved bindings are left alone, so a person who used the row before taps it again.
- **Verification:** `GesturesTest.windowsPresetBindsKeyCombosThatParseBack`. The direction of a real touchpad is taken from a Microsoft Q&A answer: https://learn.microsoft.com/en-us/answers/questions/2852969/reverse-touchpad-4-finger-swipe-gesture-on-windows
- **Status:** Fixed. Not yet checked against a PC.

## BUG-091: Gesture pickers missed the current Windows preset shortcut

- The preset stores raw key combinations. The picker previously checked for an equal stored ID, so this selection had no tick or matching name.
- The editor now matches the exact key codes to a visible built-in or custom shortcut. When there is no match, it lists the raw shortcut as the current choice. The preset still uses raw bindings, so hiding a key leaves the gesture working.
- GesturesTest verifies the preset label and raw preference. ChoiceListTest covers selection, highlight and initial scroll.

## BUG-092: The floating menu button can get trapped behind a quick-action bar

- **Symptom:** A remembered floating button overlapped the upper-left quick-action controls and could not reliably be tapped or dragged again.
- **Root Cause:** The button was only clamped to the screen. Quick bars were layered above it, and a fixed corner cutoff could also change a bar's placement while the button moved.
- **Correction:** Measure visible quick-action controls and resolve the floating button clear of them after layout and on release. Keep configured bar anchors and saved offsets. Reset is reachable through the Quick Menu or the context menu for a bar.
- **Status:** Verified on the Tab. The saved overlap moved clear of the bar without moving its controls. The button responded to taps and its new dragged position persisted after reconnect.
