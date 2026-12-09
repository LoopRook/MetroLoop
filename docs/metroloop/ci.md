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
