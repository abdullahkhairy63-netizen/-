# TeleConnect Media Player — Engine Decision

Status: Media3/ExoPlayer is the active in-app playback engine. Telegram playback uses a random-access byte source backed by the user's authorized TDLib session.

## Active architecture

- Media3 ExoPlayer is the only bundled playback engine.
- The player reads Telegram media through `Media3ByteSourceDataSource`.
- Every Media3 `open()` creates a fresh Telegram `MediaByteSource`. Media3 can close and reopen a DataSource while probing containers, seeking, or reading metadata near the end of a file.
- The Telegram byte source is closed only for its own open cycle; a later open obtains a new source.
- Direct Telegram access remains in the app. No external TeleDrive service or public media URL is required.
- Downloading remains a separate full-file operation.

## Removed unused experiments

- Removed the unused LibVLC controller and LibVLC dependency; the active player did not call them and they substantially increased package size.
- Removed the unused loopback HTTP media server; the active Media3 DataSource path does not use it.
- Removed the experimental FFmpeg CI build. It was not the fix for the closed Telegram source issue and would have added build complexity and native binaries.

## Playback behavior to verify

- Initial playback from a Telegram channel message.
- Media3 close/reopen during container probing.
- Seeking forward and backward, including MP4 metadata/index reads near end of file.
- Repeated open/close cycles without reusing a closed Telegram byte source.
- Pause/resume, buffering, lifecycle changes and recovery after network interruption.
- Downloading independently from streaming.

## Acceptance matrix

Test on at least one low-end Android device and one newer Android device:
- H.264 MP4, HEVC MKV, VP9/AV1 samples, AVI, WebM and MPEG-TS.
- Audio and subtitle track behavior where supported by Media3 and the device.
- Seeking, resume, rotation, background/foreground, interrupted streaming and offline download.
- Record exact pass/fail by device, Android version and ABI.
- Measure APK size, memory use, startup time, battery and thermal behavior.

## Release gate

A successful CI build confirms compilation only. Do not mark Telegram streaming as fixed until playback and seeking are verified on a real device using a known approved Telegram message.
