# TeleConnect Media Player — Engine Decision

Status: approved product requirement; engine integration is not yet complete.

## Goal

Build an in-app player with VLC-class format coverage, a TeleConnect-owned interface, and no forced hand-off to an external player. "All formats" is a compatibility target, not a guarantee that every codec works on every Android device.

## Candidate engines

### LibVLC (VLC engine)
- Strong candidate for broad container/codec/subtitle/protocol coverage.
- Must be evaluated for Android AAR availability, native ABI size, license/notice obligations, hardware decoding, subtitle behavior, seeking and memory use on low-RAM phones.
- Do not assume desktop VLC feature parity on Android without device tests.

### AndroidX Media3 / ExoPlayer
- Strong Android-native baseline for common formats and adaptive streaming such as HLS/DASH.
- TeleDrive upstream currently uses Media3 ExoPlayer + HLS and has an optional FFmpeg decoder dependency. This is not equivalent to the full VLC codec matrix.
- Better fit for Android lifecycle, media sessions and standard Android playback integrations.

## Current direction

Run a small engine spike comparing LibVLC and Media3 + FFmpeg on real sample files. Prefer a hybrid abstraction if it proves materially better:
- Media3 for common Android/adaptive streams and media-session integration.
- LibVLC fallback for formats that Media3 cannot decode, if its Android build, license, size and performance are acceptable.
- A single player UI and playback-state interface hides engine selection from the user.

Do not add both engines to the release APK until APK size and runtime cost are measured. Avoid bundling a heavyweight FFmpeg stack without a demonstrated compatibility need.

## Required player capabilities

- Local files, app-managed downloads and supported network sources.
- MP4, MKV, AVI, MOV, WebM, TS and other containers where the selected engine supports them.
- H.264/AVC, H.265/HEVC, VP9, AV1 and other codecs where supported by engine/device/build.
- AAC, MP3, FLAC, Opus, AC3/E-AC3 and DTS where supported by engine/device/build and legal distribution configuration.
- SRT, ASS/SSA and embedded subtitle tracks where supported.
- Audio-track selection, subtitle selection, subtitle delay and font/size controls.
- Playback speed, seek, resume, orientation, brightness/volume gestures, lock controls, picture-in-picture and fullscreen.
- HLS/DASH and HTTP sources where the backend provides valid streaming behavior.
- Media3/LibVLC engine fallback without resetting position when switching is supported.
- Low-memory handling, decoder error reporting, safe release on lifecycle changes and persistent watch progress.

## Acceptance matrix

Test on at least one low-end Android device (including the user's Infinix Smart 8 when available) and a newer Android device:
- H.264 MP4, HEVC MKV, VP9/AV1 samples, AVI, WebM, MPEG-TS.
- AAC, MP3, FLAC, Opus, AC3/E-AC3 and DTS samples.
- SRT and ASS subtitle files plus embedded subtitle tracks.
- Local file, direct HTTPS file, HLS and DASH.
- Seeking, resume, audio/subtitle switching, PiP, screen rotation, background/foreground, interrupted download and offline playback.
- Record exact pass/fail by device, Android version, ABI and engine.

## Licensing and release gate

Review LibVLC/VLC and every bundled codec/library license for the exact Android packaging choice. Preserve required notices and source/license offers where applicable. TeleDrive upstream is Apache-2.0, but that does not relicense its third-party dependencies. Do not ship an engine or codec package until its distribution terms are reviewed.
