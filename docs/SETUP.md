# Development setup

This guide covers building Super Artemis, installing it on a device, pairing it with Apollo, producing signed releases and the repository's documentation checks.

## Prerequisites

- JDK 17 or newer (the JetBrains Runtime bundled with Android Studio works).
- Android SDK with platform 36 and build tools.
- Android NDK `27.0.12077973` (install with `sdkmanager --install "ndk;27.0.12077973"`).
- Python 3.10 or newer for the repository scripts.
- A Windows, Linux or macOS host running Apollo for streaming tests.

## Clone and build

1. Clone with the native submodule: `git clone --recurse-submodules https://github.com/Arora-Sir/Super-Artemis.git`
2. If you cloned without submodules, run `git submodule update --init --recursive`. The core lives in `app/src/main/jni/moonlight-core/moonlight-common-c` on branch `super-artemis` of `Arora-Sir/moonlight-common-c`.
3. Create `local.properties` in the repository root with `sdk.dir=<path to your Android SDK>`.
4. Build the debug APKs: `./gradlew assembleNonRoot_gameDebug` (on Windows `gradlew.bat assembleNonRoot_gameDebug`).
5. The arm64 APK is `app/build/outputs/apk/nonRoot_game/debug/SuperArtemis-<version>-arm64-v8a-debug.apk`.

Release builds install as `com.mohitarora.superartemis` and debug builds as `com.mohitarora.superartemis.debug`, so both install next to Artemis, Artemis-mic and stock Moonlight.

## Install on a device

- USB: `adb install -r app/build/outputs/apk/nonRoot_game/debug/SuperArtemis-<version>-arm64-v8a-debug.apk`
- Wireless: `adb connect <device-ip>:5555`, then the same install command with `-s <device-ip>:5555`.
- Debug builds are debuggable, so settings can be inspected with `adb shell run-as <applicationId> cat shared_prefs/<applicationId>_preferences.xml`.

## Pair with Apollo

1. Open the app, tap the PC (it appears automatically on the same network, or add it by IP).
2. The app shows a PIN. Enter it in the Apollo web UI (`https://<host>:47990`, PIN tab).
3. Each build has its own pairing identity, so a new debug install needs pairing once.

## Apollo host settings used by the fork

### Microphone streaming setup on the host

Stock Apollo releases by ClassicOldSong do not include remote microphone passthrough yet. The configuration keys `stream_mic` and `mic_backend` are part of unmerged pull request [ClassicOldSong/Apollo#1428](https://github.com/ClassicOldSong/Apollo/pull/1428) by Logan Abell. Stock Apollo releases (such as `0.4.6` or `0.4.7-alpha.1`) reject these keys with `Warning: Unrecognized configurable option` and will not negotiate a microphone channel.

To stream your microphone to a Windows 11 or 10 host:

1. **Install Steam Streaming Microphone**:
   Install Steam on the PC. Open Steam settings, select **Remote Play**, and install the Steam audio drivers. Confirm that `Speakers (Steam Streaming Microphone)` and `Microphone (Steam Streaming Microphone)` exist in Windows Sound settings.
2. **Install the mic-enabled Apollo host build**:
   Download `Apollo-v2026.3.18-mic.1-windows-installer.exe` from [logabell/apollo-microphone releases](https://github.com/logabell/apollo-microphone/releases/tag/v2026.3.18-mic.1). Run the installer to update your Apollo installation. Alternatively, if you prefer not to run the installer, you can extract `sunshine.exe` using 7-Zip and replace `C:\Program Files\Apollo\sunshine.exe`.
3. **Configure sunshine.conf**:
   Add the following lines to `C:\Program Files\Apollo\config\sunshine.conf`:
   ```ini
   stream_mic = enabled
   mic_backend = steam_streaming_microphone
   ```
4. **Restart ApolloService**:
   Restart the service or restart your PC. When Super Artemis connects with microphone streaming enabled, Apollo will negotiate the channel and forward audio into the Steam Streaming Microphone endpoint.

Keep the host on a network you trust, such as your home Wi-Fi or Tailscale. Do not forward its ports to the internet, and update Apollo when a new release is published.

### Microphones from two or more devices at once

The host build above hears only one device at a time (BUG-062). A patched build mixes all of them. It is not published yet, so these steps apply to a machine that has the patch kit. docs/APOLLO_MIC.md records the design and what was tested.

1. Complete steps 1 to 4 above with the original installer.
2. In PowerShell 7, inside the patch kit folder, run `.\setup-apollo-mic.ps1` to check the state, then `.\setup-apollo-mic.ps1 -Mode Install`. The script backs up the original host and restores it by itself if the patched one does not start.
3. In the Apollo web page, give every client its input permissions. The patched host gives a view only client no microphone.
4. Stream from two devices with both microphones on and watch the input level of `Microphone (Steam Streaming Microphone)` while speaking into each.
5. Run the check again after any Apollo installer or update, because it replaces the patched host.

To rebuild the host instead of using the saved build: take tag `v2026.3.18-mic.1` of [logabell/apollo-microphone](https://github.com/logabell/apollo-microphone) with its submodules, apply the kit's patch, and build `sunshine` and `test_sunshine` with CMake and Ninja in an MSYS2 UCRT64 shell with `PROCESSOR_ARCHITECTURE=AMD64`. The kit's `build-from-source.sh` does this.

### Other Apollo settings

- Network drop grace period: the app setting only helps if Apollo's ping timeout is at least as long.
- Connect and disconnect actions: see the next section.

## Run commands on the PC when a stream starts and stops

Apollo runs per-client commands on the host: Do commands when a session starts and Undo commands when it stops, which includes Disconnect, Quit and a dropped connection. This replaces watching logs on the PC (for example with AutoHotkey) to react to disconnects, and nothing is needed in the app.

1. Open the Apollo web UI (`https://<host>:47990`), go to Clients and select this device.
2. Add a Do command and an Undo command, and enable "Run as administrator" only when the command needs it.
3. Save. The commands run for this device only, so other clients are not affected.

Example: a faster mouse while streaming from a tablet, and the normal speed afterwards. Save this as `mouse-speed.ps1` on the PC:

```powershell
param([int]$Speed = 10)
$signature = '[DllImport("user32.dll")] public static extern bool SystemParametersInfo(int action, int param, IntPtr value, int update);'
$user32 = Add-Type -MemberDefinition $signature -Name User32 -Namespace Win32 -PassThru
# SPI_SETMOUSESPEED (0x71), saved to the profile and broadcast to running apps
$user32::SystemParametersInfo(0x71, 0, [IntPtr]$Speed, 3) | Out-Null
```

- Do: `powershell -NoProfile -ExecutionPolicy Bypass -File C:\Scripts\mouse-speed.ps1 -Speed 16`
- Undo: `powershell -NoProfile -ExecutionPolicy Bypass -File C:\Scripts\mouse-speed.ps1 -Speed 10`

Windows mouse speed ranges from 1 to 20, and 10 is the default.

Example: make Steam Streaming Microphone the default Windows microphone while a stream runs, so voice chat apps on the PC hear the tablet, and put the previous microphone back on Disconnect or Quit. It needs the AudioDeviceCmdlets module once (`Install-Module AudioDeviceCmdlets -Scope CurrentUser`). Save this as `stream-mic.ps1` on the PC:

```powershell
param([switch]$Restore)
$state = Join-Path $env:LOCALAPPDATA 'SuperArtemis\default-mic.txt'
if ($Restore) {
    # Put back the microphone that was the default before the stream started
    if (Test-Path $state) {
        Set-AudioDevice -ID (Get-Content $state) | Out-Null
        Remove-Item $state
    }
    return
}
$current = Get-AudioDevice -Recording
if ($current.Name -notlike '*Steam Streaming Microphone*') {
    New-Item -ItemType Directory -Force (Split-Path $state) | Out-Null
    Set-Content $state $current.ID
}
$steam = Get-AudioDevice -List | Where-Object { $_.Type -eq 'Recording' -and $_.Name -like '*Steam Streaming Microphone*' } | Select-Object -First 1
if ($steam) {
    Set-AudioDevice -ID $steam.ID | Out-Null
}
```

- Do: `powershell -NoProfile -ExecutionPolicy Bypass -File C:\Scripts\stream-mic.ps1`
- Undo: `powershell -NoProfile -ExecutionPolicy Bypass -File C:\Scripts\stream-mic.ps1 -Restore`

Leave "Run as administrator" off, because the default microphone belongs to your Windows user. The Steam microphone stays silent until the microphone is unmuted in the app, so keeping it as the default for the whole session is harmless. Apollo only creates it when `mic_backend = steam_streaming_microphone` is set.

## Lock the PC from a button

The Lock key sends Win+L, and Windows refuses to lock for keys that come from a stream. Pick one of the two fixes below. Settings, Host, "Lock key does nothing?" shows the same steps with Copy buttons. A real keyboard on the PC keeps working as before.

### Option 1: Apollo, nothing to install

Use this when the host is Apollo.

1. On the PC, open the Apollo web page and go to Configuration, then General.
2. Under Server commands, add a command named `Lock` with this command line, and leave "Run as administrator" off, since the lock belongs to your Windows user:

   ```
   rundll32.exe user32.dll,LockWorkStation
   ```

3. Save, and restart Apollo if the page asks.

From then on the Lock key runs that command through the Server commands channel. The app looks for a server command whose name contains the word Lock (Lock, Lock PC, Lock screen) and ignores names such as Unlock. If the host has no such command, the first Lock key press shows a one time hint that points here.

### Option 2: Any host, with AutoHotkey

Use this for Sunshine, GameStream or any host that has no server commands.

1. Install AutoHotkey v2 on the PC from autohotkey.com.
2. Save these two lines in a file named `Lock.ahk` and double-click it:

   ```
   #Requires AutoHotkey v2.0
   #l::DllCall("user32\LockWorkStation")
   ```

3. Press Win+R, type `shell:startup`, and put the file in that folder so it runs after every restart.

The repository also has the script as `scripts/host/SuperArtemisLock.ahk`.

## Shizuku exclusive keyboard and mouse grab

Super Artemis includes an optional native helper (`libsa_inputgrab.so`, derived from `tiann/iDroid` `app/jni/keygrab.c` at commit `04af0e84fe3f425f5af1dde09d534102bf018dbf`, GPL-3.0-or-later) that captures physical keyboards and relative mice via Linux `EVIOCGRAB` through a Shizuku `UserService` (`ShizukuInputGrabUserService`).

### Requirements and privilege policy

- Requires Android 7.0 (API 24) or newer. On API 21 to 23 devices the Shizuku bridge is never loaded and both switches stay disabled.
- Both ADB-backed Shizuku (`uid=2000`) and root-backed Shizuku (`uid=0`) are supported through the official `Shizuku.bindUserService` API. The deprecated `IShizukuService.newProcess()` API is not used.
- Both switches default to off and are reset to off whenever a `.sabackup` backup is restored, requiring fresh local opt-in on each device.

### Device selection and coexistence

- Any evdev node advertising `EV_ABS` (touchscreens, styluses, absolute touchpads such as `sec_touchpad`) is always skipped so touch controls stay usable.
- Composite nodes advertising both alphabetic keyboard keys and relative mouse axes (`DEV_BOTH`) are grabbed only when both switches are enabled (`mask=3`). With only one switch enabled, composite nodes remain ungrabbed and fall back to Android's normal input path.
- Android's existing pointer capture provider stays active while Shizuku holds a mouse node so secondary mice and touchpads keep working alongside the grabbed device. Events from grabbed nodes are suppressed by kernel `EVIOCGRAB` and do not double-deliver.
- The existing `KeyboardAccessibilityService` remains independent and compatible for users who do not enable Shizuku capture.

### Fail-safes and escape paths

- The helper enforces bounded per-poll read batches, non-blocking stdout writes (dropping stale relative motion lines if the pipe fills; exiting on pipe error or 200 ms write timeout), checked `EVIOCGRAB` release with immediate `close(fd)` fallback, and a 3 second heartbeat watchdog fed by periodic `h` pings every 1 second from the client.
- Closing `stdin` or killing the app exits the helper immediately so the kernel releases every `EVIOCGRAB` hold.
- Escape chords: `Ctrl+Alt+Shift+Z` releases capture and toggles grab, `Ctrl+Alt+Shift+Q` releases capture and quits the stream, and `Ctrl+Alt+Shift+C` toggles cursor visibility while keeping capture enabled.
- Touch escape: while Shizuku capture is active, the Quick Menu exposes **Stop Shizuku input grab** so you can stop capture by touch even in mouse-only grab mode.

## Keeping up with upstream

Follow UPSTREAM.md. The monthly "Upstream watch" issue lists new commits, releases and security advisories from every project the fork builds on, and `python scripts/upstream_watch.py` produces the same report locally.

## Tests

- Unit tests: `./gradlew testNonRoot_gameDebugUnitTest`
- The suite has 595 tests at 1.3.0 and all pass. The five tests that failed on untouched upstream code are fixed (see BUGS.md, BUG-009), so any failure is a regression.

## Release builds and signing

- Release builds are signed only when `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD` are set. Without them the release APK stays unsigned.
- Follow RELEASING.md: run `python scripts/release/generate_keystore.py --out-dir <folder outside the repo>` once, then store the four secrets in the protected `release` environment. The password is read with a hidden prompt and never printed.
- Keep the keystore and its password backed up. Losing either blocks updates of the installed app.
- [RELEASING.md](RELEASING.md) has the full step-by-step guide: keystore, protected environment, certificate check, checksums and each release.
- Pushing a `v*` tag runs `.github/workflows/build-unified.yml`, which builds, verifies the signature, the package and that the tag equals `v<versionName>`, and creates a draft release with `SuperArtemis-v<version>-arm64-v8a.apk`.

## Documentation checks

- Enable the repository hook once: `git config core.hooksPath .githooks`. It checks only the lines a commit adds, so upstream text is never rewritten.
- The hook blocks em dashes, en dashes and spaced or joined double hyphens in added comment and documentation lines, personal Windows user paths and the machine name, and a stale credits table.
- Fix dashes in specific files with `python scripts/clean_dashes.py <file>` (use `--check` to only report). Do not run it on whole upstream files.
- Refresh the README credits table after editing `app/src/main/res/raw/credits.json`: `python scripts/render_credits.py --write`.
