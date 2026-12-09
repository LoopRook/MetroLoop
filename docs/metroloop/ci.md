# MetroLoop CI and releases

The fork inherits Metrolist's workflows and adds two of its own. Inherited workflows keep
upstream behaviour; fork-only workflows are named `metroloop-*.yml` and run on GitHub-hosted
`ubuntu-latest` runners, so they do not depend on Blacksmith being installed on the fork.

## What runs on the fork

| Workflow | Trigger | What it does | On the fork |
|---|---|---|---|
| `metroloop-upstream-sync.yml` | Mondays 06:00 UTC, manual | Merges upstream main, runs the gate, opens a PR or an issue | **Fork workflow** |
| `metroloop-release.yml` | tag `v*` | Builds a signed APK and publishes a GitHub release | **Fork workflow** |
| `ci.yml` | PR, manual, daily 02:00 | Android/debug, desktop and iOS checks plus repository scripts | PR and manual runs stay; the daily run is upstream-only |
| `build-android.yml` | manual | Debug or release APK artifact | Debug only; release is guarded |
| `build-desktop.yml`, `build-desktop-native.yml` | manual | Desktop packages | Kept for manual use |
| `build-ios.yml` | manual | iOS framework/IPA | Kept for manual use |
| `build-ffmpeg-cache.yml` | weekly, push to scripts | Six-platform FFmpeg cache | Guarded: upstream-only |
| `nightly.yml` | daily 03:00, manual | Publishes the `nightly` prerelease | Guarded: upstream-only |
| `release.yml` | tag `v*.*.*` | Full Metrolist release, packaging and distribution | Guarded: upstream-only |
| `pr-ai-disclosure.yml` | PR events | Comments the AI disclosure reminder | Guarded: upstream-only |
| `reporter-labels.yml` | issue comments | `/label` and `/unlabel` bot | Guarded: upstream-only |
| `verify-aur-package.yml`, `verify-repository-checks.yml` | manual | Arch and Flatpak packaging checks | Kept for manual use |
| `reusable-*.yml` | called only | Shared build jobs | No direct trigger |

Guards use `if: github.repository == 'MetrolistGroup/Metrolist'`, or an equivalent condition,
so an upstream merge does not need to reconcile deleted files. Where a guarded job is the root
of the workflow (`nightly.yml` version, `release.yml` prepare, `ci.yml` changes), every other job
depends on it and is skipped too.

Inherited CI still targets Blacksmith runner labels. Without the Blacksmith GitHub App installed
on the fork those jobs stay queued; the fork's own workflows do not use them. If the fork adds
Blacksmith later, `ci.yml` PR checks start working without changes.

The upstream `nightly` tag is not published on the fork, so the in-app updater's nightly channel
finds nothing and stays quiet. Stable releases are the only update path.

## Weekly upstream sync

`metroloop-upstream-sync.yml` runs on Monday mornings and by hand.

1. Fetch `MetrolistGroup/Metrolist` `main` without using any secret; the repository is public.
2. If upstream has moved, create `metroloop/upstream-sync-<YYYY-MM-DD>` and merge upstream into it.
3. If the merge conflicts, abort it and open an issue listing the conflicting files. Nothing is
   pushed.
4. If the merge is clean, push the branch and run the gate on Linux:

   ```
   :shared:desktopTest --tests com.metrolist.shared.ui.metroloop.* --tests com.metrolist.shared.settings.MetroLoop*
     --tests com.metrolist.shared.update.MetroLoop* --tests com.metrolist.shared.playback.automix.*
   :shared:ktlintCheck :androidApp:ktlintCheck :androidApp:assembleDebug :desktopApp:compileKotlinJvm
   ```

   The job prepares FFmpeg natives, JDK 25, the Gradle cache and the Android SDK the same way
   the inherited Android build does. The first run compiles the Linux FFmpeg natives; later runs
   restore that cache.
5. A passing gate opens a PR to `main`. A failing gate leaves the branch pushed for inspection and
   opens an issue with the run link and the files changed on both sides since the merge base.

Both the PR and the issue point at [hooks.md](hooks.md), because a clean text merge can still
drop a `// MetroLoop:` hook or one of the untagged changes listed there.

A same-day rerun force-updates the dated branch and comments on the existing PR instead of
opening a second one.

PRs opened with `GITHUB_TOKEN` do not trigger other workflows, so the sync PR has no CI run of
its own. Treat the gate run linked in the PR body as the CI evidence, review the hook table, and
merge by hand.

Permissions are limited to `contents: write`, `pull-requests: write` and `issues: write`.

## Signed releases

`metroloop-release.yml` runs when a `v*` tag is pushed.

It requires a tag of the form `vMAJOR.MINOR.PATCH` whose version equals `appVersion` in
`gradle.properties`, and a `versionCode` that is at least `versionCodeFloor` and above every earlier
release's; anything else fails before building. It writes the `versionCode` into the release body for the updater. The tag is the version the updater
compares against, so a mismatch would ship an APK that never updates.

It then decodes the keystore, builds `:androidApp:assembleRelease` with the same environment
variables `androidApp/build.gradle.kts` reads (`KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`), verifies the APK with `apksigner`, and publishes a GitHub release containing:

- `MetroLoop.apk` — the asset name is `releaseApkName` in [`metroloop.properties`](../../metroloop.properties).
  The in-app updater prefers that same value first (`BuildConfig.RELEASE_APK_NAME` heads
  `PREFERRED_APK_NAMES` in `AppUpdateManager.kt`) and still accepts `Metrolist.apk`; names containing
  `debug`, `unsigned`, `unaligned`, `test` or `benchmark` are rejected by the updater. Upstream's
  `scripts/collect_android_apks.py` always writes `Metrolist.apk`; the workflow renames it afterwards so
  that script stays upstream's.
- `SHA256SUMS`.

The workflow creates a draft release, uploads, then publishes, so the updater never sees a release
without its APK. Re-running a failed job uploads with `--clobber`.

Permissions are limited to `contents: write`.

### Secrets the owner adds

Add these in the fork's **Settings → Secrets and variables → Actions**. Never commit the keystore.

| Secret | Purpose |
|---|---|
| `METROLOOP_KEYSTORE_BASE64` | The signing keystore file, base64-encoded |
| `KEYSTORE_PASSWORD` | Keystore password |
| `KEY_ALIAS` | Key alias inside the keystore |
| `KEY_PASSWORD` | Key password |
| `LASTFM_API_KEY` | Optional; enables last.fm scrobbling |
| `LASTFM_SECRET` | Optional; pairs with the key above |

Use the same signing key as the builds already installed on the owner's devices. Android refuses
an update whose signature differs, and the in-app updater's signature check rejects it first.

Base64 the keystore on Windows with PowerShell, without printing it:

```powershell
$keystore = "$HOME\keys\metroloop-release.p12"
[Convert]::ToBase64String([IO.File]::ReadAllBytes($keystore)) |
  gh secret set METROLOOP_KEYSTORE_BASE64 --repo LoopRook/MetroLoop
```

`gh secret set` reads the value from standard input. For the other three, run the command and
paste the value at the hidden prompt:

```powershell
gh secret set KEYSTORE_PASSWORD --repo LoopRook/MetroLoop
gh secret set KEY_ALIAS --repo LoopRook/MetroLoop
gh secret set KEY_PASSWORD --repo LoopRook/MetroLoop
```

`gh secret list --repo LoopRook/MetroLoop` shows the names only. A PKCS#12 (`.p12`) keystore is
what `keytool` produces on modern JDKs; a `.jks` file works too because the workflow only decodes
the bytes. Back the file up somewhere outside the repository; losing it means installed builds
can no longer be updated.

**Settings → Actions → General → Workflow permissions** must allow read and write, otherwise the
`permissions:` blocks above are capped to read-only and the release and sync workflows cannot
push or publish.

## Cutting a release

1. Bump `appVersion` in `gradle.properties` and `versionCode` in `androidApp/build.gradle.kts`
   on `main` (see [Versioning](#versioning); `versionCode` only ever goes up), and raise `versionCodeFloor`
   in `metroloop.properties` to the new `versionCode`.
2. Make sure the weekly sync PR is merged or intentionally skipped.
3. Push the tag (a human action; this repository does not tag automatically):

   ```powershell
   git tag v0.1.0
   git push origin v0.1.0
   ```

4. Watch **Actions → MetroLoop release**. It fails early if a secret is missing, the tag does
   not match `appVersion`, or the keystore cannot be opened with the given password and alias.
5. Check the published release: it must contain `MetroLoop.apk`. Release notes are generated from
   commits since the previous tag; add the Metrolist base version (see below).

Tags that do not match the declared `appVersion` are the usual cause of a red run. Fix the tag or
the version and push again; do not move a tag that already published assets without checking the
updater's version comparison.

## Versioning

MetroLoop has its own semantic version and does not follow Metrolist's numbers.

- `appVersion` in `gradle.properties` is MetroLoop's version: `0.1.0` now, and the first tag is `v0.1.0`.
  It stays `0.x` while the fork is settling and becomes `1.0.0` when the owner calls it solid. The tag
  must equal `appVersion` (the release workflow checks this).
- `versionCode` in `androidApp/build.gradle.kts` is what Android compares for upgrades. It is `157`; the
  build before the rebrand was `156`. **It never goes down**, even though `appVersion` is now lower than the
  `14.1.0` it replaced: Android refuses to install a build with a lower `versionCode` over an existing
  install. Raise it by one for every build that ships; do not reset it when the semantic version changes.
- Enforced three ways. The build fails if `versionCode` is below `versionCodeFloor` in
  [`metroloop.properties`](../../metroloop.properties) (raise the floor to each shipped code, never lower it).
  The release workflow fails if it is below the floor or not above the code of every earlier release.
  And the updater decides by it (next point).
- **The in-app updater compares `versionCode`, not the version name.** Names restarted at `0.1.0`, so by
  name a `0.1.0` release is older than an install of `14.1.0` and would never be offered. The workflow
  writes `<!-- metroloop-version-code: N -->` at the top of the release body; the updater reads it and offers a
  release whose code is higher than the installed one (`MetroLoopUpdatePolicy.kt`, tested by
  `MetroLoopUpdatePolicyTest`: 0.1.0 with code 157 is newer than 14.1.0 with code 156). A release without the
  marker (not built by our workflow) falls back to comparing names, as Metrolist's updater does. The first
  release must have a code above any build already installed; 157 is above the 156 builds that exist now.
  Do not push old `v14.x` tags.
- Every release's notes name the Metrolist base version the build was merged with, for example
  "Based on Metrolist 14.1.0". The base is the version in upstream's `gradle.properties` at the
  merge that went into the release (`git show upstream/main:gradle.properties`).
- The weekly upstream sync merges Metrolist's `appVersion` and `versionCode` lines too. When it conflicts
  there, keep MetroLoop's `appVersion`, and keep the **higher** `versionCode`.
- Nothing tags or publishes automatically. Tagging is a human step.

## Branding

[`metroloop.properties`](../../metroloop.properties) in the repository root is the one place for:

| Key | Value now | Used by |
|---|---|---|
| `appId` | `com.metroloop.music` | `applicationId` in `androidApp/build.gradle.kts` (debug adds `.debug`) |
| `displayName` | `MetroLoop` | launcher label (debug adds ` Debug`) |
| `iconResource` | `mipmap/ic_launcher` | the manifest's application icon and the default launcher entries (`.MainActivityOriginal`, `.MainActivityDynamicBg`, `.MainActivityDefault`, `.MainActivityDynamic`), through the `appIcon` placeholder; the build fails if no such resource exists. The themed icons in the app's icon picker keep their own icons. |
| `versionCodeFloor` | `157` | the build and the release workflow refuse a lower `versionCode` (see Versioning) |
| `releaseApkName` | `MetroLoop.apk` | the release workflow's asset and `BuildConfig.RELEASE_APK_NAME` for the updater |

The shared `app_name` string (`values/strings.xml`, a Compose resource also shown on desktop) cannot read
the file, so `androidApp/build.gradle.kts` fails the build when it differs from `displayName`. Change both
together. Desktop packaging names (`desktopApp`) are not part of this config; the desktop app is not released.

### Rebrand checklist

Everything to change for a future rename, in the order that keeps the build green. Nothing here is done now;
the owner chose to leave the remaining "Metrolist" strings until a rebrand, so upstream syncs stay cheap.

1. **`metroloop.properties`**: `appId`, `displayName`, `iconResource`, `releaseApkName`, `versionCodeFloor`.
   A new `appId` is a different app to Android: no in-place update, a separate data directory (restore from a backup),
   and installed builds will never see the new releases. Keep `versionCodeFloor` as it is or raise it.
2. **`app_name`** in `shared/src/commonMain/composeResources/values/strings.xml`. Must equal `displayName`; the build fails otherwise.
3. **`metroloop_style_name`** in `shared/src/commonMain/composeResources/values/metroloop_strings.xml` ("MetroLoop style"). The user-facing
   labels reference it, so this is a one-line edit. It is the only literal "MetroLoop" in that file.
4. **Icon resources.** The launcher set is the file `iconResource` names (`mipmap-anydpi/ic_launcher.xml` and `mipmap-anydpi-v26/ic_launcher.xml`),
   which point at `drawable/ic_launcher_foreground.xml`, `drawable/ic_launcher_monochrome.xml` and `drawable/app_icon_original_background.xml`.
   The splash screen (`values/themes.xml`) reuses `ic_launcher_foreground` and the `ic_launcher_background` colour. Also replace:
   - `mipmap-xhdpi/tv_banner.png` (Android TV banner, set by `android:banner` in the manifest);
   - `Res.drawable.logo` (`shared/.../composeResources/drawable/logo.png`): the About screen logo, the placeholder for playlist covers
     without artwork, and the lyrics and Wrapped share cards;
   - `drawable/logo_foreground.xml` (shared; desktop window icon in `desktopApp/.../Main.kt`);
   - desktop packaging icons in `desktopApp/src/desktopMain/resources/` (`logo.ico`, `logo.icns`, `logo.png`, `logo.svg`, `logo_dark.png`,
     `installer_background.tiff`; the desktop app is not released);
   - the in-app icon picker's themed icons (`ic_launcher_aurum_dark` and the rest) keep their own artwork; leave them or redo them as a set.
5. **Release asset**: `releaseApkName` (item 1) drives the workflow and `BuildConfig.RELEASE_APK_NAME`. Also update the fixed names in the
   updater's `PREFERRED_APK_NAMES` (`AppUpdateManager.kt`: `Metrolist.apk`, `Metrolist-Android-release.apk`, `nightly-Metrolist-Android-release.apk`),
   and the `Metrolist.apk` rename in `metroloop-release.yml`'s collect step, if the new name should still accept them or drop them.
   The updater's `User-Agent` and the downloaded file name (`Metrolist-<version>.apk`) in the same file say "Metrolist" too.
   The release URLs name the repository (`LoopRook/MetroLoop`): update them if the repository is renamed (`RELEASES_URL`, `NIGHTLY_RELEASE_URL`, the
   workflow, the `gh secret set` commands in this document and `docs/`).
6. **Strings audit below**: rename the RENAME-ON-REBRAND rows in base `values/strings.xml`. Translations in the 60 `values-*` folders follow
   (find them by string name); they are not audited here.
7. **Anything else found by grep** (no string-resource change needed unless stated):
   - *Manifest*: the launcher label comes from `${appLabel}` (item 1), so the manifest needs no edit. Its only literal brand text is a comment
     (line 64). Intent data that deep links in (`metrolist.cc` host, `metrolist://` and `metrolist-auth://` schemes, the
     `com.metrolist.music.action.*` shortcut actions) is an identifier, not a label. Renaming it breaks shared links and shortcuts; leave it.
   - *Notification channels*: the names are `playback_notification_channel_name` ("Playback"), `updates_channel_name` ("App updates"),
     `downloads`, `completed_downloads`, `listen_together`, `brand_lastfm`, `import_notification_*` and `widget_recognizer_channel_name`. None contains the
     app name. Only `updates_channel_description` does (audit). The foreground notification title reads `app_name`.
   - *Where `app_name` is shown*: the Android Auto and car browse root, the playback service notification, the About screen
     (`androidApp/.../settings/AboutScreen.kt` and the shared one), Discord activity name, connected devices, onboarding, share cards, desktop
     dialogs. All read the string, so item 2 covers them.
   - *About screen links*: the repository and licence links in `shared/.../ui/screens/AboutContent.kt` point at `MetrolistGroup/Metrolist`. That is credit
     and can stay. If the fork's own page should be linked, add it beside them rather than replacing them.
   - *Hardcoded, user-visible*: the Discord defaults (`DiscordDefaults.kt` and `Settings.kt`: "Visit Metrolist" and the upstream URL), the clipboard
     label "Metrolist" (`AndroidPlayerPlatformServices.kt`, `SongMenu.kt`), the public folders `Metrolist/Downloads`, `Metrolist/Cache` and
     `Metrolist` (artist photos). **Do not rename the folders without a migration**: existing downloads and caches live there.
   - *Hardcoded, not shown to users*: wake lock tags, trace names, HTTP `User-Agent` and `X-Title` headers, the ListenBrainz `submission_client`, log headers,
     class names (`MetrolistCarAppService`, `Theme.Metrolist`, `MetrolistPlaylistWidget*` styles). Rename for tidiness only.
   - *Store metadata*: `fastlane/metadata/android/*/title.txt` ("Metrolist"), upstream's; the fork does not publish there.
   - *Desktop packaging (not released)*: `desktopApp/build.gradle.kts` (`packageName`, `description`, `copyright`, `vendor`, `dockName`, `bundleID`
     `com.metrolist.desktop`, the Windows cache path), `DesktopUpdateManager.kt` (registry key, `Metrolist.exe`, `MetrolistManager.exe`), `Main.kt`
     (window titles, `awt.app.id`), the tray and single-instance names, `desktopApp/.../DesktopWebViewStorage.kt` (data folders),
     plus `aur/`, `flatpak/` and `packaging/` (winget, homebrew, nix). Only worth doing if the desktop app ships.
   - *Do not rename*: package names (`com.metrolist.*`), preference and DataStore keys, backup entry names. They are stored data; see
     [Names versus stored data](hooks.md#names-versus-stored-data-t19). The same rule applies to `metroloop_obsidian_master`.
   - *Credits stay*: `docs/metroloop/NOTICE.md`, the licence line and the provenance comments naming Metrolist and Obsidian are attribution.

### User-visible "Metrolist" strings (audit)

Audited on `main` at T36, base `values/` only. Android has no strings of its own: `androidApp/src/main/res/values/` holds only colours, styles
and themes, and its `R.string` is generated from the shared resources. The 60 translation folders (`values-*`) follow the base strings, so each
rename needs the same edit in every one that has the string (or the translation falls back to the base text only where it is missing).
Strings marked "not translated" (`translatable="false"`) exist only in the base file. Nothing in this table has been changed.

82 strings in the base `values/` files mention Metrolist: 11 KEEP, 71 RENAME-ON-REBRAND.

**KEEP (credit/attribution)**

| String | Current text | Why it stays |
|---|---|---|
| `account_menu_license` | GPL-3.0 MetrolistGroup | licence line |
| `classic_recommendations_desc` | Build Quick picks from your own listening history and play your personal YouTube up next in order, like Metrolist 13 | names a specific upstream version |
| `classic_recommendations_desc_desktop` | Play your personal YouTube up next in order, like Metrolist 13 | names a specific upstream version |
| `credits_creator` | Creator of Metrolist | credit |
| `support_prompt_message` | Support Metrolist's development by supporting the developers behind it. Tap someone to open their support page. | credit: points supporters at upstream's developers |
| `credits_license_desc` | Metrolist is licensed under GPL-3.0 | licence line |
| `discord_button2_text_default` | Visit Metrolist | labels a link to upstream's repository (`DiscordDefaults.kt`, `Settings.kt`); change label and URL together |
| `matugen_colors_description` | Use the wallpaper palette Matugen writes to ~/.config/metrolist/matugen.properties | file path the desktop app reads, not wording; renaming it is a code change |
| `onboarding_migration_description` | We found a standalone Metrolist database. Migrate playlists, history, likes, and library data in place. You can recover the original database if migration fails. | names the old standalone Metrolist app the data comes from |
| `equalizer_usage_warning` | The Metrolist team assumes no responsibility for your use of MetroEQ. | upstream team's disclaimer; reword only if MetroLoop issues its own |
| `metroloop_option_metrolist` | Metrolist | fork file; names the stock Metrolist player style the option restores |

**RENAME-ON-REBRAND**

| String | Current text | Note |
|---|---|---|
| `playlist_cover_local` | Only in Metrolist |  |
| `discord_listen_to_metrolist` | Listen to Metrolist |  |
| `discord_error_connection_failed` | Could not connect to Discord. Metrolist will retry automatically. |  |
| `settings_updates_available_description` | A new Metrolist update is available |  |
| `settings_about_title` | About Metrolist |  |
| `app_font_picker_desc` | Select a TTF or OTF file. Metrolist copies it to private app storage. |  |
| `spotify_choose_playlists_supporting` | Select the playlists you want to import into Metrolist. |  |
| `backup_restore_import_desc` | Restore a Metrolist backup. The app will restart after a successful restore. |  |
| `automatic_backup_location` | Backups stay on this device. Mobile operating systems may defer them. Desktop backups run while Metrolist is open. |  |
| `restore_in_progress` | Restoring your backup…\nMetrolist will restart automatically. |  |
| `restore_database_incompatible` | This backup uses database version %1$d, but this app supports up to version %2$d. Update Metrolist and try again. |  |
| `updates_no_updates` | Metrolist is up to date |  |
| `updates_status_current` | Updated to Metrolist %1$s |  |
| `updates_installing_prompt_description` | Confirm the system update prompt if shown. Metrolist will close briefly while Android applies the update. |  |
| `updates_install_failed_notification_title` | Metrolist update failed |  |
| `updates_version` | Metrolist version |  |
| `updates_available_title` | Metrolist %1$s is available |  |
| `updates_notification_title` | Metrolist %1$s is ready |  |
| `updates_channel_description` | Notifications about new Metrolist versions |  |
| `updates_release_notes_title` | What\u0027s new in Metrolist %1$s |  |
| `side_menu_welcome` | Welcome to Metrolist |  |
| `tap_to_play` | Tap to open Metrolist |  |
| `crash_report_subject` | Metrolist crash report | not translated |
| `onboarding_migration_complete_description` | Your account, playlists, history, likes, and library data are ready in this version of Metrolist. |  |
| `onboarding_crash_reports_title` | Help improve Metrolist |  |
| `onboarding_settings_hint` | Open Settings from the menu in the top right to customize Metrolist. |  |
| `account_menu_title` | Metrolist-KMP (%1$s) | desktop account label; not translated |
| `account_keyring_required` | Metrolist needs access to your system keyring to restore your account. Unlock the keyring. Metrolist will retry automatically. |  |
| `account_linux_keyring_required` | Metrolist needs a system keyring to restore your account. Install libsecret-tools or your distribution's package that provides secret-tool, and make sure your keyring is running and unlocked. Metrolist will retry automatically. |  |
| `webview_runtime_unavailable` | The embedded browser could not start. Install or repair Microsoft Edge WebView2 Runtime, then restart Metrolist. |  |
| `menu_about_metrolist` | About Metrolist |  |
| `restore_backup_desc` | Import an Android or desktop Metrolist backup and restart |  |
| `restoring_backup` | Restoring your backup…\nMetrolist will restart automatically. |  |
| `onboarding_backup_picker_title` | Restore Metrolist backup |  |
| `backup_picker_title` | Restore Metrolist backup |  |
| `create_backup_dialog_title` | Create Metrolist backup |  |
| `restore_replaces_data` | This replaces your current settings, credentials, accounts, and library data. Metrolist will restart automatically. |  |
| `backup_filename_prefix` | metrolist-backup | file name of new backups; old backups keep theirs; not translated |
| `desktop_minimize_to_tray_desc` | Closing the window will minimize Metrolist to the tray instead |  |
| `desktop_tray_toggle_on_click_desc` | Left-clicking the tray icon will open or close the Metrolist window |  |
| `desktop_tray_toggle_on_click_desc_mac` | Right-clicking the tray icon will open or close the Metrolist window |  |
| `tray_quit_metrolist` | Quit Metrolist |  |
| `discord_continue_in_browser` | Continue signing in to Discord in your browser. Return to Metrolist when you are done. |  |
| `startup_error_title` | Metrolist startup error |  |
| `no_compatible_devices` | No compatible Google Cast, FCast, DLNA, or Metrolist device found. | "Metrolist device" means another instance of the app; check whether the cast protocol keeps the name |
| `play_on_app` | Play in Metrolist |  |
| `onboarding_library_migrated_description` | Your playlists, history, likes, and library data are ready in this version of Metrolist. |  |
| `desktop_platform_unsupported` | This operating system is not supported by Metrolist. Use Windows 10 or later, macOS, or a Linux distribution other than Omarchy. |  |
| `desktop_omarchy_unsupported` | Metrolist does not run on Omarchy. Use another Linux distribution, Windows 10 or later, or macOS. |  |
| `desktop_display_unavailable` | Metrolist could not connect to this session’s X display. Launch it from your desktop session with DISPLAY set. |  |
| `download_folder_unavailable` | Could not use this folder. Choose a writable folder that your system or sandbox allows Metrolist to access. |  |
| `discord_error_gateway_configuration` | Discord rejected the connection configuration. Update Metrolist before trying again. |  |
| `backup_unsupported_format` | This backup format is not supported by this version of Metrolist. |  |
| `backup_unsupported_database` | The database version in this backup is not supported by this version of Metrolist. |  |
| `database_downgrade` | Database downgrades are never supported because they would cause data loss. Install the newer version of Metrolist again. | not translated |
| `crash_imminent_title` | Metrolist is about to crash | not translated |
| `crash_updates_prompt_text` | Metrolist %1$s may already fix this crash. Install it now? | not translated |
| `crash_updates_install_failed_notification_title` | Metrolist update failed | not translated |
| `crash_updates_installing_prompt_description` | Confirm the system update prompt if shown. Metrolist will close briefly while Android applies the update. | not translated |
| `crash_updates_no_updates` | Metrolist is up to date | not translated |
| `crash_updates_version` | Metrolist version | not translated |
| `settings_supported_links_overview` | Choose which YouTube links open in Metrolist |  |
| `settings_notification_access_summary` | Choose which notifications Android allows for Metrolist |  |
| `settings_stop_on_close_summary` | Stop playback when Metrolist is swiped out of recent apps. On Android TV, playback also pauses when you leave the app. |  |
| `settings_check_releases_summary` | Check GitHub for a newer Metrolist release |  |
| `ai_setup_account_description` | OpenRouter connects Metrolist to AI models that translate lyrics. |  |
| `wrapped` | Metrolist Wrapped |  |
| `car_lights_auto_connect_description` | Connect to saved lights in range while Metrolist is running |  |
| `car_lights_auto_connect_description_legacy` | Connect while Metrolist is open or playing. Android 10 and 11 restrict background scans. |  |
| `diagnostics_report` | Metrolist: %1$s\n%2$s: %3$s\nDevice: %4$s\nAccount: %5$s\nIntegrations: Discord [%6$s], Last.fm [%7$s]\nCrashes: %8$s\nDevtools: %9$s, %10$s | first line of the pasted diagnostics; not translated |
| `linux_audio_legacy_fallback` | Metrolist uses PipeWire for audio on Linux. PipeWire is unavailable, so playback is using the legacy audio output. PulseAudio users can keep listening or switch to PipeWire. |  |
