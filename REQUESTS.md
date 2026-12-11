# Jellyfin Requests for Google TV

This fork adds Swiftfin's catalog and download bridge to Jellyfin Android TV v0.20.0 (upstream commit `45c52925661ff51427cea46ebabcd3de656276cc`). The custom app ID is `org.aghostraa.jellyfin.requests`. The debug APK uses `org.aghostraa.jellyfin.requests.debug`.

## Install and connect

1. Install the signed APK on Google TV. With an authorized ADB connection, use `adb install -r Jellyfin-Requests-0.20.0-requests.5-private.apk` for the configured private build.
2. Open **Jellyfin Requests** and sign in to your Jellyfin server.
3. Open **Requests → Bridge settings** and enter the existing bridge URL and access key from the private Swiftfin connection file. Select **Save and test connection**. The TV must be able to reach the private bridge, for example through Tailscale.
4. Open **Explore** to browse or search the catalog. Choose a title, preview files, select the quality, then confirm. **Downloads** shows the shared queue and enables playback when the server reports that the file is ready.
5. Use **Other options → Find OpenSubtitles** on a library movie or episode. For a growing download, use **Find subtitles** in the player. Subtitle search uses the exact episode when applicable.

For the existing HTTP deployment, the app accepts a Tailscale address in the CGNAT range. HTTPS bridge addresses also work. The bridge key is encrypted per Jellyfin server and user on the device.

## Build and maintain

Use JDK 21 and the Android SDK versions pinned by `gradle/libs.versions.toml`.

```sh
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest --tests org.jellyfin.androidtv.ui.requests.BridgeContractTest
./gradlew :app:assembleRelease
```

The debug APK is under `app/build/outputs/apk/debug`. For a private release, sign the unsigned release APK with the same local key for every update. The initial key and its password file are in the Git-ignored `.signing/` directory. Keep a secure backup of both files. Use `apksigner verify --verbose` to check the resulting APK.

The signed test release and its SHA-256 checksum are under `build/distributions`. The Android Lint analyzer threw `ArrayStoreException` on `RequestsFragment.kt`. This local release was assembled with `-x :app:lintVitalRelease` while that tool failure remains open. Kotlin and Java compilation, packaging, and the bridge contract tests passed.

The custom screens, bridge client, playback adapter, and watch history live in `app/src/main/java/org/jellyfin/androidtv/ui/requests`. The remaining changes are entry points in Jellyfin's toolbar, search and item details, application identity, and a session-scoped history sync. Use the `upstream` Git remote and merge future stable Jellyfin releases into the `swiftfin-features` branch. The included upstream license applies to the Android fork.

## Private configured build

Version `0.20.0-requests.5` loads private build settings from the ignored `.signing/private-build.properties` file. Its properties are `jellyfinUrl`, `jellyfinId`, `jellyfinName`, `jellyfinVersion`, `bridgeUrl`, `bridgeKey`, `wakeMac`, and `wakeBroadcast`. Without that file, these defaults are empty.

The configured Jellyfin server appears automatically when there are no saved servers. The bridge connection is initialized for users signing into that specific Jellyfin server and saved to the existing Keystore-backed preferences. Saved connections take precedence. Jellyfin account authentication uses the normal sign-in flow.

The private APK contains the bridge access key and must be kept private. Store the build properties and APK outside shared source archives. This key is extractable from the APK even though its saved copy on the TV is encrypted.

The private configuration targets the existing `homelab` server. The bridge service must be running for catalog requests, downloads, subtitles, and sleep controls.

## TV interface and playback

The custom screens share Jellyfin's theme and card/button components. Explore uses poster shelves with explicit remote focus borders, short metadata, and library badges. Detail screens use a backdrop with a contrast gradient. Downloads show transfer progress and a clear Watch action. Text colors are explicit so dark screens remain readable.

Growing-file playback uses the entire video surface. Media3 transport controls and the title/action overlay hide after four seconds. Subtitle selection opens as a dialog without resizing the video, and the completion panel clears the playback timeline. Video retains its source aspect ratio; cinematic content may still have natural letterboxing.

Library episodes started from the series or episode page (Play, or the Next episode card) queue that episode and the following ones, fetched with their media sources, as upstream's details page does. Next Up and autoplay then work, and the queue stops at the first archived or missing episode. Before this, the page queued one episode from its light library list, which has no media sources: autoplay had nothing to play, and the second playback of an app session crashed in `PlaybackController.buildExoPlayerOptions` while matching the previous episode's audio language.

## Server wake and sleep

Open **Server** in the main toolbar or Requests tabs. The configured build sends a Wake-on-LAN packet automatically on app foreground if the configured Jellyfin server is unreachable. **Wake server** sends it manually; **Wake automatically** toggles the foreground behavior. The TV must share the server's home LAN, and the server's Ethernet adapter must support and have magic-packet wake enabled.

The sender validates that a physical Wi-Fi/Ethernet interface shares the configured broadcast subnet. With a split-tunnel VPN whose routes do not capture that address, it uses normal Android socket routing. Otherwise it explicitly binds the socket to the physical network when Android permits this. This avoids Tailscale's `EPERM` restriction on explicit network binding without altering VPN settings. If VPN policy blocks the local socket, the UI gives a local-access error instead of exposing the raw exception. Three route tests cover Tailscale peer routes, VPN default/overlapping routes, and explicit LAN exclusions.

From `requests.4`, **Wake server** also appears in the startup toolbar before account selection or sign-in. It needs no Jellyfin session or bridge key. Automatic startup wake shows the same progress dialog when the public Jellyfin health check fails, polls for server availability, then retries saved sign-in or refreshes the account chooser. **Check connection** retries without sending another packet. A timeout or LAN error leaves retry controls available. **Back to sign-in** cancels waiting, and leaving the activity cancels its delayed connection task.

**Sleep server…** asks for confirmation, schedules a 30-second countdown, and offers **Cancel sleep**. Active or queued downloads block scheduling. Sleep affects all server users and playback. It uses the existing host suspend service through authenticated bridge endpoints, not a shell command from the TV. The server host service must publish a fresh heartbeat and acknowledge the request. Duplicate request IDs do not reset the countdown.

The bridge requires `ServerBridge/power_control.py` in its image and the existing `/sleep-control` mount. The power endpoint is `/v1/power/status` (GET) and `/v1/power` (POST). The existing host service handles the final suspend. See `../ServerBridge/power/README.md` for adapter setup and hardware diagnostics.

## Verification and remaining parity work

Five Android contract tests cover request offers, transfer readiness and progress, subtitle identity, bridge address validation, and Wake-on-LAN packet bytes. Six backend power tests cover acknowledgment, idempotency, busy-download protection, cancellation, input validation, and stale host status. Read-only live power status and a harmless cancel request were acknowledged by the host service after deployment.

Five additional startup-wake tests cover wake before authentication, waiting for the public health endpoint before resuming sign-in, offline timeout, connection retry, cancellation, and LAN-send failure. A fresh debug install on the Android 14 Google TV emulator had no saved account: remote navigation reached **Wake server**, displayed the expected home-LAN error (the emulator is outside that LAN), and **Check connection** returned to the account chooser when the live public endpoint responded.

During the physical `requests.4` check, a TV-initiated sleep countdown was visible and the server subsequently became unreachable. The startup wake dialog was accessible before authentication, but a manual wake attempt reported `Network.bindSocket` failing with `EPERM`. Connectivity diagnostics showed Tailscale `bypassable=false`, no VPN lockdown filtering rules, Wi-Fi `<LAN address>`, and only tailnet peer/DNS routes in the VPN. This motivated the normal-routing correction in `requests.5`; it does not disable or reconfigure the VPN.

The signed `requests.5` release was installed on the Smart TV Pro and verified as version code `200005`. With the server still asleep and Tailscale enabled on the TV, launching StartupActivity sent the wake request without `EPERM`. The host journal records deep suspend at 14:50:07 CET and resume at 14:59:43 CET on 12 November 2026. Jellyfin's public endpoint returned HTTP 200, SSH reconnected, and the TV automatically returned to the saved user's Jellyfin home. This completes one live sleep → pre-login wake → saved sign-in cycle. All 13 Android contract/startup/routing tests passed. The existing lint analyzer bypass remains necessary as documented above.

The signed private release `0.20.0-requests.3` was installed in place on the physical Smart TV Pro. ADB reported version code `200003`; a cold launch reached the saved Jellyfin home with the new Server toolbar entry and existing account intact. APK signatures verified using v1, v2, and v3. The TV then switched apps and its debugging connection went offline, preventing further physical custom-screen and power-button checks. On 12 November the previous debugging port refused reconnection. No actual server suspend was triggered during verification.

Android 14 Google TV emulator checks cover poster focus, readable catalog/details, edge-to-edge generated-video playback, hiding/showing transport controls, and the completion layout. The debug-only preview activity and media fixture are excluded from release builds. The owner confirmed that the server's Ethernet cable reaches the same router/switch as the TV; saved magic-packet wake and adapter wake permission were checked. Library subtitle downloads are exposed in item details. Subtitle timing adjustment and downloading subtitles from inside the normal Jellyfin player remain open.


## requests.7 repairs

The original Home Movies and Series library tiles remain in place; the duplicate “sort & browse” tiles were removed. Hold Select or press Menu on either original library tile to choose its saved sort order and open the native library grid. The existing grid retains its sort and unwatched/favorites controls. Smart library pages also expose a Sort button in their header. Series “Last played” uses Jellyfin's series-specific sort field.

Directors uses the same landscape library-card presenter as the neighboring Home tiles, with native library artwork and caption. Director browsing uses photo cards. Both director cards and director links in title details request director-only movie credits.

The matching backend deployment enables `/v1/movies/archive`, preserves Telegram recovery hooks, connects the bridge to Jellyfin's network, and excludes archive cards from physical-file ownership checks. The deployed backend and source backups are retained under `state/requests7-backup` and `swiftfin-requests:requests7-before`.


## requests.8 director history

The local Directors tile is excluded from server-item refresh on returning Home. It has no server item ID to refresh; a server 404 must not remove it. A regression test checks that returning through the refresh helper performs no server request or adapter removal.

The Directors page defaults to Last watched and also offers Most watched, Most in library, and Name. The selection is saved per server/user. Watched counts use distinct completed movies in the current library, co-directed movies count for each director, acting and series credits are excluded, and unseen directors sort after dated viewing history. Each portrait shows the watched/total count and latest watched date. Home's Directors artwork favors directors with the most watched movies.

## requests.10 native series flow

Library and Requests series entries now use `SeriesDetailsFragment` with the same detail overview, action strip, backdrop service, and card presenters as native Jellyfin pages. The program page lists all TMDB seasons in number order with release years. Each season retains the complete episode list, including missing and upcoming episodes. Missing artwork is desaturated, playable episodes retain normal artwork, and watched episodes use the native check indicator. Catalog browsing does not queue files.

Season actions include downloading the season, marking released episodes watched/unwatched, cleaning watched episode files, downloading the next season, and cleaning the previous season's watched files. Episode pages offer this episode only, this episode through the available season end, and a next-episode card that plays a local file or opens file selection for downloading and watching the remainder. Continue starts after the latest watched episode; whole-season downloads explicitly include earlier episodes. Upcoming/unknown release dates remain listed but cannot initiate downloads. The file chooser submits immediately on a quality click.

`/v1/catalog/season` supplies season and episode metadata; series detail responses include `season_cards`. File offers retain single/rest scope and skipped episode numbers on the server. Season shortcuts can locate the next episode actually listed by the source. A single-episode request does not advance the stored next season. The worker downloads only source-manifest episodes. Archived or stale Jellyfin episode paths do not block redownloads.

`/v1/episodes/archive` requires a fresh Jellyfin session, deletion permission, an authoritative watched Episode item, and a local video under `/media/TV Shows` (overridable by `EPISODE_CLEANUP_ROOT`). It reuses movie cleanup's prepare-before-delete checks, saving episode NFO metadata, artwork, watched state and an archive stub. Redownloading replaces only the matching season/episode stub, retaining other archived episodes. Manual watched actions also clean episode files. Cleanup failure leaves watched state set and reports the error; files remain if metadata preparation fails.

Validation: 27 Android request regression tests and 163 isolated backend tests passed. Read-only live checks confirmed Twin Peaks' chronological seasons/release years and full first-season episode metadata. The episode cleanup route rejected missing authentication. Verification triggered no downloads or user-file deletions. Physical TV UI validation is reserved for the owner; installation does not launch or navigate the app. Server rollback is retained in `state/requests10-series-backup` and image `swiftfin-requests:series10-before`.

The signed `0.20.0-requests.10` release (version code `200010`) was installed in place on the TV over ADB. Its signing certificate matches requests.9. Final APK SHA-256: `d7e8fda9eb74ef06bf7b833efbcafa1b7bc6f8f56aff45a88c5f3afb807a1fc9`. No app launch, remote navigation, screenshots, or live cleanup were performed for this installation.

## Automatic updates

Release builds check the latest GitHub release of `Aghostraa/jellyfin-androidtv-requests` when the home screen opens (at most every 3 hours) and offer to install a newer version. **Later** hides that version for 24 hours. **Requests → Bridge settings → Check for app updates** checks immediately.

Every merge to `main` ships a release. The `Requests / Release` workflow picks the next version by itself (the highest `v<base>-requests.<N>` tag plus one, with the base such as `0.20.0` read from `requestsVersionLiteral` in `app/build.gradle.kts`), passes it to Gradle as `-PrequestsVersion`, runs the Requests and updater tests, builds the APK signed with the existing key, verifies the certificate fingerprint and the APK's `versionName`, and publishes release `v<version>` with the `jellyfin-requests.apk` asset. Nothing is committed back to `main`. Pushes that only change docs (`**.md`, `.github/ISSUE_TEMPLATE/**`) publish nothing, and **Run workflow** (`workflow_dispatch`) releases the current `main` by hand. Each merge is offered to every installed TV within 3 hours, so CI on the pull request is the only gate: a bad merge is fixed by the next merge, or by deleting its GitHub release. The `versionCode` rises with every number (`0.20.0-requests.12` is `200012`, above `.11`); the script stops at number 99, where the code would collide, and then the base version must be raised. A local build uses the literal unless you pass `-PrequestsVersion=…`. `.github/scripts/test-next-requests-version.sh` tests the version picking.

The workflow needs two repository secrets: `RELEASE_KEYSTORE_BASE64` (the base64 of `.signing/requests.p12`) and `RELEASE_KEYSTORE_PASSWORD`. Published APKs contain no private settings: the Jellyfin server and bridge connection saved on each TV are kept across updates. The first version with the updater (`requests.11`) must be installed manually once; Android asks to allow installs from this app the first time an update is installed.

## HTTPS bridge

From `requests.11` the bridge must be reached over HTTPS. Plain-HTTP tailnet addresses are rejected because `100.64.0.0/10` is also used by carrier networks, where the access key would travel in cleartext. Expose the bridge through Tailscale HTTPS on the server, then enter the `https://<machine>.<tailnet>.ts.net:<port>` address in **Bridge settings**; the saved access key is reused when moving from the old tailnet IP address to a `ts.net` HTTPS address.
