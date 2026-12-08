# Microphone with several devices on one Apollo host

Research and design record, 2026-12-06. This is a host side problem in Apollo, not an app bug. The app side is covered in BUG-062 in docs/BUGS.md. A fix has since been built, unit tested and checked live with two devices. See "Implementation status" below.

## Implementation status (2026-12-07)

The fix is a port of the per client microphone mixer from AlkaidLab/foundation-sunshine (GPL-3.0, pull requests 929, 1015, 1061 and 1065, by Yundi339 and contributors) onto Logan Abell's `v2026.3.18-mic.1` tag. Each client now has its own decoder and queue, and all active clients are mixed. As of 2026-12-08 the host suite runs 332 tests with 325 passing, 7 skipped and none failing, including the 33 that failed on the unmodified tag. A device free test with two clients starting at sequence 0 reproduces the bug on a single queue and passes with the fix.

Behaviour changes in the patched host:

- A client with no input permission gets no microphone. New clients start with view and list only.
- The first 80 ms of a new microphone stream is dropped while the host confirms the sender.
- Only 20 ms Opus frames are accepted, which is what Super Artemis sends.

Known limits: the protocol encrypts microphone packets but does not sign them. The output device is still found by a partial name match.

Live check on 2026-12-07: a Galaxy Tab S10 Ultra and a Galaxy S24 Ultra streamed at the same time to the patched Windows host over the home network, and the owner heard both microphones. The host accepted audio from both sessions and logged no microphone warning or error. On 2026-12-08 a tablet mute, unmute, disconnect and rejoin cycle also passed, measured with a test tone at the host microphone. Not tested live: device loss and reopening, a view only client, long sessions, latency and lossy links. Linux and macOS have not been compiled.

The same host build also carries two fixes found while testing (the encoder is checked again after an app's prep commands, which cured a black first stream on a two GPU laptop, and refresh rate remapping now matches in automatic mode) and the published Sunshine September 2026 fixes for input sizes, text length, short control packets and the pairing PIN.

## Symptom

With two devices streaming at once, only one device's voice reaches the Windows Steam Streaming Microphone. The second device's packets reach the host and are logged ("Received first client microphone packet"), but the host never logs "Client microphone audio is being rendered into [Speakers (Steam Streaming Microphone)]" for it. Measured on 2026-12-06: the phone session stayed open, the tablet joined (`active sessions: 2`), and the tablet's microphone stayed silent. Ending the other session is the only workaround today.

## What was read

Source: ClassicOldSong/Apollo pull request 1428 (client microphone redirection by Logan Abell), read at the fork logabell/apollo-microphone, tag v2026.3.18-mic.1, which equals the pull request head. The installed host is the same family of build. Runtime behaviour was not tested and the device initialisation code (`mic_write.cpp` lines 419 to 555), the web UI and the Artemis companion pull request 537 were not read.

Status of the work upstream: pull request 1428 is open and conflicting. On 2026-05-20 the Apollo owner said it can be merged but might not get a release, because he is rewriting Apollo. Apollo has had no microphone commits since, and the latest release is v0.4.6. Vibepollo has separate microphone forks that use a different protocol, so they do not apply here.

## Data flow on the host

1. The client sends encrypted Opus packets over UDP to the microphone port.
2. `micRecvThread` in `stream.cpp` finds the session with `find_mic_session`, which matches only the sender's IP address.
3. The packet is decrypted with the session key and passed to `audio::write_mic_data`, then to the Windows `mic_write_wasapi_t::write_data`.
4. That class holds one `pending_packets` map keyed by sequence number, one playout cursor (`expected_sequence_number`) and one Opus decoder. All sessions write into it.
5. The backend is created by the first microphone session and freed when the last one ends.

## Cause

Each client numbers its packets from 0 and the host merges every client into one stream. Once the first sender sets the cursor, `write_data` drops any packet whose sequence number is behind the cursor by less than 0x8000 as stale, and drops a matching number as a duplicate. The second client has the lower counter, so its packets are dropped until its counter passes the cursor. If the first client mutes, the cursor stops moving, so the second client stays stale. A client with a higher counter instead drags the cursor forward through packet loss concealment.

The same defects were flagged by the review bot on the pull request: the decoder is shared between sessions, and the session match uses the IP address only.

What the app sends when the microphone is muted: nothing. `MicrophoneCaptureManager.stop()` runs, the encoder worker idles and the socket stays open. Sequence and timestamp are not reset, so an unmute resumes at the next number. The host cannot tell a mute from packet loss, so ownership has to be inferred from gaps in arrival.

## Design

Goals: every client has its own decoder and sequence state, and the client that unmutes owns the shared microphone output, with a clean handover when it mutes or disconnects.

1. Per client state. A new `mic_source_t` holds the Opus decoder, the pending packet map, the cursor and the playout flags that are now inside the writer class. Keep them in a map keyed by the launch session id, under one mutex, with a shared pointer so a decoder stays alive during an unlocked decode. The render thread decodes and plays only the owner's source.
2. Interface. Pass a source id through `audio::write_mic_data` and the Windows `write_data`. Add `add_mic_source`, `remove_mic_source` and `set_mic_owner`. The Linux and macOS stubs only forward. Add a source when a session starts and remove it when the session ends, and keep the reference count for the backend itself.
3. Arbiter in `micRecvThread`, after decryption and after checking the payload with `opus_packet_get_nb_samples`. Track the last receive time and the start of the current burst per session. A gap of about 400 ms starts a new burst, which resets that source's cursor and decoder state. With no owner, or an inactive owner, the sender claims ownership. A takeover needs a later burst start, at least 100 ms of activity from the new sender, and at least 1 s of ownership by the current owner, which stops flapping. Packets from a non-owner are dropped and a handover flushes the old source and logs it.
4. Handover rules. Owner mutes: it goes silent for 400 ms and the next active sender claims the output. Owner disconnects without muting: ending the session removes its source and clears the owner at once. Both unmute together: the later burst start wins and a tie goes to the lower session id.
5. Edge cases. Two clients on the same IP: bind the sender's UDP source port at its first successful decrypt and match the full endpoint afterwards. `find_mic_session` returns a raw pointer after releasing the session lock, and `release_mic_redirect_device` races with `write_mic_data`, so both need locking. Rate and channel mismatch is harmless because the decoders are fixed at 48 kHz mono and libopus converts. Take the frame duration from `opus_packet_get_nb_samples`, because the timestamp unit differs between the clients.
6. Cheaper variant, about 100 lines and no interface change: only the arbiter plus a reset of the backend on handover. It gives the ownership behaviour but keeps one shared decoder, so it does not meet the per client state goal.

## Build and test plan

Build on Windows with MSYS2 UCRT64 and the package list in Apollo's `docs/building.md`, plus the official Node.js on the path (the MSYS2 Node crashes under the newer gcc). Clone with submodules, configure with CMake and Ninja, build, then package with CPack. The disk and time figures (about 8 to 10 GB, 15 to 30 minutes plus the npm step) are estimates. Branch from the tag, which is known to build, and merge upstream master afterwards. The fork has no CI workflow, so a remote build would need one.

Test without touching the live service: run the built executable with its own config file and a different base port, with `stream_mic` enabled and the Steam audio drivers installed. Record 5 seconds from "Microphone (Steam Streaming Microphone)" and print the level and the strongest frequency. Play 440 Hz into the first client and 880 Hz into the second, so the strongest frequency shows whose voice is audible. Cases: first client alone, first unmuted with the second muted, second unmutes (expect 880 Hz and a handover log line), second mutes (440 Hz returns within about 0.4 s), first disconnects without muting, both unmute within 20 ms, and a run of more than 22 minutes to cover the 16 bit sequence wrap. The owner should show no stale drops.

## Decisions for the owner

- Replacing the running host executable needs administrator rights and interrupts streaming. Build and test with a separate config first. The previous executable (`sunshine_0.4.6_backup.exe`) already sits next to the installed one.
- Open a public pull request only after testing and with the owner's approval.
- Licence: Apollo and the fork are GPL-3.0, so the patch stays GPL-3.0 and a distributed binary needs its source offered. Keep Logan Abell's authorship, add Co-authored-by and Refs lines, a `credits.json` entry and a CHANGELOG line, and credit the review bot findings.

## Until it is fixed

Stream from one device at a time, and quit the stream on the first device before starting the second. A second session that is still open, even in the background, keeps the microphone.

## Has anyone fixed it already (searched 2026-12-06)

Yes, once, in a different code base. Public GitHub only, and other forks may exist that the search did not reach.

- AlkaidLab/foundation-sunshine (GPL-3.0, active). Pull request 929, merged 2026-08-10: every client session gets its own cipher, Opus decoder and bounded queue plus an endpoint binding, a new `mic_mixer` mixes all active sources into one stream for the single virtual microphone, and a packet is routed by authenticated client address, then endpoint, then key id, then trial decrypt. An endpoint belongs to one session at a time. Pull request 1015, merged 2026-08-31, adds a per session jitter buffer with sequence wraparound, a 20 ms playout clock and non blocking WASAPI writes. Fixes 1061 and 1065 (2026-09-18) handle queue overflow. It cannot be merged as a patch, because its `mic_write.cpp` shares about 4 percent of its lines with the Apollo tag and it changes the platform interface to mixed PCM. `mic_mixer` itself is self contained (Opus and Boost only), so the plan is to lift it and port the session registry and routing by hand. Wire compatibility with the logabell client format looks probable (same type, magic and encryption flag, same header layout) but is not confirmed at byte level.
- Not usable on this host: Hermes (Linux), Vibepollo pull requests 293, 169 and 247 (a different wire format, and the last two were closed unmerged), JimothySnicket/Apollo `moonlight-mic` (a different wire format) and craigmdennis/Apollo (one mic at a time).
- Apollo pull request 1428 is still open and last commented on 2026-07-16. The maintainer said on 2026-05-20 that it might not get a release, and Apollo has no microphone branches. The logabell fork has no commits after the tag on `master`.
- Sunshine pull request 4078 (microphone) was closed unmerged, and a reviewer there asked for multi client support through a client identifying header outside the encrypted payload.

Decision: port the AlkaidLab per client design onto the Apollo tag and harden it, rather than inventing a new design. Credit AlkaidLab (GPL-3.0 compatible), Logan Abell and the review bot findings.

## Security notes

A code review of the stock microphone receive path found weaknesses in sender checks, thread safety and permission handling. The patched host addresses them. Details are held back until the upstream author has been told.

The `v2026.3.18-mic.1` tag also predates the Apollo fix for CVE-2026-32253 (certificate validation bypass, Apollo pull request 1496). The patched build includes that fix.
