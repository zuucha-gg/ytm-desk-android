# YTM Desk Android — independent rewrite

This is a new Android application, not a renamed Metrolist application. It depends directly on InnerTubeX v0.11.2 for YouTube integration and Android Media3 for playback. It does not compile or reference the sibling Metrolist application or its compatibility module.

**Status: first implementation preview, not full feature parity with the previous Android app.** No connected Android device was available during the initial build; account login, stream playback, visual layout and PC pairing still need device acceptance testing. A successful APK build is not proof that every YouTube account or song works.

## Implemented

- Compose shell, home song listing, explicit search, recent history, queue and device tab.
- Native playback service, audio focus, headset unplug handling, media notification/session, seek, application volume, previous/next, shuffle and repeat. The player uses labeled icons and has three persisted color themes.
- Single-track offline downloads and playback through the same Media3 service, with a 1 GiB library limit. The phone equalizer uses the active local audio session and stores its band settings.
- Lazy InnerTubeX stream resolution on the media loading thread. URLs are not permanently saved in the queue. Unsupported SABR/bounded-range transports produce an error rather than partial playback.
- Google login WebView, session extraction, encrypted Android Keystore-backed persistence, logout. No cookies or API keys are shipped in the APK.
- Concurrent Better Lyrics (Portato/Legato/Better Lyrics/BiniLyrics/Musixmatch/LRCLIB), Unison, LRCLIB and YouTube Music lyric adapters. Availability depends on each service and song; the menu includes source status instead of silently hiding failures.
- Better Lyrics challenge screen and encrypted token persistence, incremental provider results, source selection, local cache and per-track LRC import. Manual choices are pinned; automatic selection prefers actual word timing over line timing.
- Independent LRC, enhanced LRC, TTML and QRC parsing. Embedded translations and romanization stay separate from the original text. On Android 10 and newer, missing readings can be generated locally for supported Japanese, Chinese and Korean lines. Word sweep requires real word timing.
- Desktop protocol v2 discovery/pairing and encrypted v1 control, encrypted pairing persistence, foreground status polling, remote queue/queue modes and home-song selection routed to the paired PC.
- Bounded diagnostics containing event identifiers and exception types, available through Account → Copy diagnostics.

## Still required for full replacement

- Complete PC-aligned provider priority settings, Unison variant browsing/host failover, YouTube captions, translation and romanization generation/prefetch, more real-service parser fixtures.
- Album/playlist browsing, continuation pages, personal library and full playlist operations; current home/search adapter exposes playable track rows.
- Collection downloads, lyrics library management and bulk migration from the older app.
- Remote lock-screen controls/Hyper Island, account-dependent stream token fallback and long-session reliability testing.
- All interface languages, onboarding and UI/device accessibility acceptance.
- Queue restore after process death. The active queue survives activity navigation/recreation via the service but is not yet persisted after the service is killed.

Do not remove the existing application yet. Package ID `app.ytmdesk.android.rewrite` installs beside it under the name **YTM Desk Next**. Windows source and the previous Android source are unchanged.

## Source map

- `catalog/`: own track models, renderer adapter, history and InnerTubeX gateway.
- `account/`: Google login and encrypted storage.
- `playback/`: Media3 service owns the playback lifecycle and queue.
- `lyrics/`: independent format/timeline parser and cache repository.
- `connect/`: desktop transport protocol.
- `ui/`: custom accessible slider.
- `core/`: bounded IO and diagnostics.
- `DeskViewModel.kt`: screen orchestration and local/remote control routing.

## Build

Requires JDK 21 and Android SDK platform 37. Set `JAVA_HOME` and `ANDROID_SDK_ROOT` (or configure `local.properties`). Run `./build.ps1`; `-Offline` works after dependencies have been downloaded. APK: `app/build/outputs/apk/debug/app-debug.apk`.

The debug APK is for testing, not a production-signed release. Source archives exclude local configuration, caches, keys and generated builds.

## Device acceptance

1. Install alongside the old app; launch without signing in, then try a song search.
2. Log in through the official Google page; return and verify personalized content. Google may restrict embedded login on some accounts.
3. Play, seek, skip twice, repeat one/all and shuffle; background the app and test notification controls.
4. Import an enhanced LRC and check before-first-line behavior, seek backwards and instrumental gaps.
5. Enable computer pairing on the same LAN, compare confirmation codes, approve on PC, then select several different songs from the phone home/search pages.
6. Disconnect Wi-Fi, reconnect, verify state recovery; return to local playback without duplicate audio.

The app permits cleartext transport only to support the existing LAN HTTP protocol; the transport implementation restricts destinations to discovered private IPv4 hosts and encrypts/authenticates command bodies. Public service calls use HTTPS.
