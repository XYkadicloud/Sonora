# Task: NEW standalone Android TV music player — native Kotlin, low-end TV first
Build in this directory only. NOT a modification of myune_music (read-only ref: ~/workspace/myune_music-ref).
User TV has weak CPU/RAM: performance is top priority.

## Stack (lightweight)
- Kotlin, single Activity, Android Views (NOT Compose — lighter on weak GPU), Leanback-style D-pad focus (native focus, visible focus scale/border)
- Media3 ExoPlayer for streaming (MP3 FLAC WAV OGG AAC M4A Opus), small buffer config (DefaultLoadControl small min/max buffer)
- OkHttp for network, org.json (no Gson/Moshi), Coil or manual bitmap downsampling for covers (prefer manual/minimal; if Coil, set small memory cache)
- No heavy libs. minSdk 23, targetSdk 34. Gradle Kotlin DSL build files, AndroidManifest with leanback launcher + TV banner placeholder + landscape.
- SharedPreferences for settings/tokens. NO hardcoded credentials.

## Reuse logic from myune_music (port logic/interfaces to Kotlin, note source in comments)
- Google Drive: lib/services/network/google_drive_auth.dart (user-supplied OAuth client_id/secret + refresh_token), google_drive_client.dart (Drive API v3 list files/folders, stream via alt=media with Authorization header through ExoPlayer OkHttp data source)
- WebDAV: lib/services/network/webdav_client.dart (PROPFIND browse, stream with basic auth)
- Lyrics: lib/lyrics/online_lyrics.dart + fetcher/* approach; implement LRCLIB (lrclib.net) synced lyrics fetch + LRC parse, highlight current line
- Online songs: myune_music has no online audio source (only lyrics fetchers). Implement online search UI + pluggable source; iTunes Search API metadata+30s preview as default, clearly labelled preview; interface ready for full-song source.

## UI: Apple Music modern style, all screens, but cheap to render
- Dark theme, red accent, big bold type, rounded cards, big cover art
- Screens (fragments or view-switching in one activity): Home/Library grid, Now Playing (big cover left, synced lyrics right), Search online, Sources/Settings (Drive/WebDAV add), Queue
- Background: STATIC pre-blurred/darkened cover bitmap or gradient from cover colors — NO realtime blur, NO continuous animation. Settings toggle to disable animations/transitions entirely (performance mode default ON for weak TVs)
- Lists: RecyclerView virtualized, cover downsampled to display size, image cache capped small (default ~32MB, adjustable)
- Streaming only, never download whole song; cache cap adjustable

## Deliverables
- Full Gradle project files, Kotlin sources organized (data/, player/, ui/)
- README.md: Drive OAuth setup (how user gets client_id/secret/refresh_token via desktop loopback like myune_music), WebDAV, build APK (Android Studio / gradlew), install on TV via adb, remote controls, performance settings
- Syntactically valid Kotlin. No placeholder dead screens except labelled online-preview limitation.
Write all files now, no questions.
