# TeleConnect Media Player — Engine Decision

Status: LibVLC Android integration spike added; build and device compatibility are pending.

## Goal

Build an in-app player with VLC-class format coverage, a TeleConnect-owned interface, and no forced hand-off to an external player. "All formats" is a compatibility target, not a guarantee that every codec works on every Android device.

## Engine selection

### Primary compatibility engine: official LibVLC for Android
- The app now includes VideoLAN's official Android artifact `org.videolan.android:libvlc-all:3.7.8`.
- The engine is wrapped in `LibVlcPlaybackController`; player UI must not depend directly on LibVLC APIs.
- Official VideoLAN documentation describes LibVLC as supporting a broad range of media formats, codecs and streaming protocols. Actual compatibility still requires device testing.
- Maven Central lists the artifact under LGPL 2.1. The current AAR is large (about 88 MB before APK packaging/compression), so measure final APK/AAB size and ABI splits before release.
- The official VideoLAN Android app itself is GPLv2-or-later; do not copy its app code/assets. Use the separately licensed LibVLC engine only after meeting LGPL obligations and preserving notices/source access requirements.

### Android-native streaming option: Media3
- TeleDrive upstream uses AndroidX Media3 ExoPlayer 1.11.1, HLS, UI and session components, with FFmpeg decoder support optional at build time.
- Media3 remains a possible specialized path for Android media sessions/adaptive streaming, but do not bundle both engines in release until measured.
- Keep the player engine boundary so Media3 can be introduced only if real test cases require it.

## Implemented in this branch
- Native Android player Activity using LibVLC.
- Embedded VLC video surface, play/pause and ±10 second seek controls.
- Audio-track and subtitle-track selection, subtitle off, subtitle delay adjustment and playback speed presets (0.5x–4x).
- Keeps the screen awake during playback; resumes after lifecycle changes only if playback was active.
- Network caching option and hardware-decoder preference.
- Home-screen URL/URI field for development testing.
- Supported URI schemes currently accepted by the test launcher: HTTPS, HTTP, RTSP, RTMP, content, file, SMB and FTP.
- No media catalog or production stream source is connected yet.

## Required capabilities before release
- Local files, app downloads and supported network sources.
- MP4, MKV, AVI, MOV, WebM, TS and other containers where the engine/device supports them.
- H.264/AVC, H.265/HEVC, VP9, AV1 and other codecs where supported by engine/device/build.
- AAC, MP3, FLAC, Opus, AC3/E-AC3 and DTS where supported by engine/device/build and legal distribution configuration.
- SRT, ASS/SSA and embedded subtitle tracks where supported.
- Audio-track selection, subtitle selection, subtitle delay and font/size controls.
- Playback speed, seek, resume, orientation, brightness/volume gestures, lock controls, picture-in-picture and fullscreen.
- HLS/DASH and HTTP sources where the source server supports the required streaming behavior.
- Low-memory handling, decoder error reporting, safe release on lifecycle changes and persistent watch progress.

## Acceptance matrix

Test on at least one low-end Android device (including the user's Infinix Smart 8 when available) and a newer Android device:
- H.264 MP4, HEVC MKV, VP9/AV1 samples, AVI, WebM, MPEG-TS.
- AAC, MP3, FLAC, Opus, AC3/E-AC3 and DTS samples.
- SRT and ASS subtitle files plus embedded subtitle tracks.
- Local file, direct HTTPS file, HLS, DASH and at least one live/network protocol.
- Seeking, resume, audio/subtitle switching, PiP, screen rotation, background/foreground, interrupted download and offline playback.
- Record exact pass/fail by device, Android version, ABI and engine.
- Measure APK size, memory use, startup time, battery and thermal behavior.

## Licensing and release gate
- LibVLC Android 3.7.8 is published under LGPL 2.1 according to its Maven metadata. Review the exact packaging/distribution obligations, preserve notices and provide required source/relinking materials.
- TeleDrive upstream is Apache-2.0, but that does not relicense its third-party dependencies.
- Review every bundled native library and codec dependency independently.
- Do not ship an engine or codec package until its distribution terms and APK size are reviewed.
