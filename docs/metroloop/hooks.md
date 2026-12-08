# MetroLoop hooks and upstream sync

MetroLoop's player work lives in fork-owned files under `shared/src/*/kotlin/com/metrolist/shared/ui/obsidian/`, which never conflict. The rest is a small set of hooks inside upstream files, each marked with a `// MetroLoop:` comment.

Line numbers below are from `main` at `bdabcf56`. They move when upstream lands; always re-run the grep after a merge.

```powershell
git -C C:/dev/wt/t10-docs grep -n "MetroLoop:"
```

That currently returns **193 tagged lines in 15 upstream files**, plus the untagged changes listed at the end.

## Hook list

### `androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueTransitions.kt` (T12)

| Lines | Purpose |
|---|---|
| 15–16, 35 | Imports for `PlannedMixWindow`, `plainCrossfadeMixWindow` and `asStateFlow`. |
| 83 | Holds and publishes the mix window of the current song for the progress marker. |
| 174 | Recomputes the window on every input of the crossfade decision, not only position ticks. |
| 268 | `updatePlannedMixWindow` picks the span by the same rules that decide whether a crossfade happens. |

### `androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt` (T12)

| Lines | Purpose |
|---|---|
| 131 | Import of `PlannedMixWindow`. |
| 439 | `plannedMixWindow` exposed from the transition controller for the UI. |

### `androidApp/src/main/kotlin/com/metrolist/android/playback/PlayerConnection.kt` (T12)

| Lines | Purpose |
|---|---|
| 40 | Import of `PlannedMixWindow`. |
| 338 | Local state that mirrors the service's mix window. |
| 460 | Clears the mirrored window when the connection is torn down. |
| 767 | Collects the service flow into the mirrored value. |

### `androidApp/src/main/kotlin/com/metrolist/android/ui/MetrolistApp.kt` (Obsidian morph)

| Lines | Purpose |
|---|---|
| 369–371 | Imports for the sheet motion, the prism overlay and the style resolver. |
| 1127 | Reads the resolved Obsidian style for the player sheet. |
| 1935 | Adds `.obsidianPrismOverlay(...)` to the player sheet, starting at the mini player's centre and only while `0 < progress < 1`. |

### `androidApp/src/main/kotlin/com/metrolist/android/ui/player/AndroidPlayerPlatform.kt` (T12, T14b)

| Lines | Purpose |
|---|---|
| 70, 84 | Imports for `PlannedMixWindow` and `StateFlow`. |
| 135 | Exposes the connection's mix window to the shared player. |
| 153 | Reads the song id when called, so the artwork flip signal stays fresh when the URL does not change. |
| 227 | Immersive hides the status bar only; the navigation bar stays. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt` (Obsidian style)

| Lines | Purpose |
|---|---|
| 160–168 | Imports of the nine MetroLoop preference keys. |
| 1054 | One block of nine `by preference(...)` properties: master switch, layout, song transition, progress bar, morph, squish, blur-in, Live Background, Immersive. Master defaults off, the rest `AUTO`. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/BottomSheet.kt` (Obsidian morph, sheetOverlay)

| Lines | Purpose |
|---|---|
| 76–77 | Imports for `SheetReleasePolicy` and `SheetSettle`. |
| 212, 372 | `sheetOverlay: Modifier` parameter, drawn over the sheet surface only; no-op unless the morph passes one. |
| 473, 655 | `releasePolicy` field on the sheet state, used instead of the stock rule when non-null. |
| 766 | `obsidianReleaseSettle`: the Obsidian decision, but null (stock rule) when no policy is set or the sheet is in the dismiss zone. |
| 793–794, 816, 818 | `rememberBottomSheetState` takes `spatialSpec` and `releasePolicy`; both default to null (stock Material behaviour) and are state keys. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/sliders/PlaybackProgressSlider.kt` (H9)

| Lines | Purpose |
|---|---|
| 15, 58 | Imports for pressed interaction and `ObsidianLinearTrack`. |
| 78–80 | Opt-in parameters: `obsidianSquiggly`, `obsidianLinear`, `mixWindow` (0..1 range, linear track only). |
| 105 | Branch that draws the chosen Obsidian track while the M3 `Slider` keeps seek, drag and semantics. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobileApp.kt` (Obsidian morph, T12)

| Lines | Purpose |
|---|---|
| 245–247 | Imports for the sheet motion, prism overlay and style resolver. |
| 253 | Imports `LocalPlayerPlatformOrNull`. |
| 2059 | Reads the resolved Obsidian style for the iOS player sheet. |
| 2122 | Provides the player platform (with its mix window) into the composition. |
| 2142 | Adds the prism overlay; a no-op on iOS and desktop. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerArtworkBackground.kt` (T14a)

| Lines | Purpose |
|---|---|
| 88–89 | Imports of the full-bleed transition host and source. |
| 276 | `artworkTransition` parameter that lets the transition take over the static cover. |
| 382, 395 | Body extracted so the normal path and the transition path draw the same background. |
| 466 | Classic / Sketch Wave take over the static cover; everything else keeps Metrolist's cross-fade. |
| 825 | Made `internal` so the transition panes can load their own cover. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerPlatform.kt` (T12, T14b)

| Lines | Purpose |
|---|---|
| 13–14, 18 | Imports for the mix-window types and `StateFlow`. |
| 23 | Exposes the crossfade engine's own progress for the Sketch Wave transition. |
| 37 | Declares the mix window of the current song for the progress marker; null when none is planned. |
| 66 | Adds the `hideStatusBars` flag (status bar alone) next to `hideSystemBars`. |
| 178 | `LocalPlayerPlatformOrNull`, so optional readers (the mix marker) never crash. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerProgressSlider.kt` (H10)

| Lines | Purpose |
|---|---|
| 40, 42, 50–51 | Imports: `NoPlannedMixWindow`, `ProgressBarStyle`, the style resolver and `obsidianMixWindowFractions`. |
| 158 | Forwards the opt-in Obsidian bar to the slider; Metrolist styles and the stock path are unchanged. |
| 208–210 | Passes `obsidianSquiggly`, `obsidianLinear` and `mixWindow` through. |
| 267 | `rememberObsidianMixWindow`: turns the platform window into 0..1 fractions; a window of another song gives null. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt` (H3–H8, T13, T14a, T14b)

| Lines | Purpose |
|---|---|
| 117, 307 | Imports for `MotionDurationScale` and reduced motion, the H5 title gate. |
| 260–279 | Imports for Immersive Player Mode, the full-bleed transition and the live background. |
| 280–293, 296 | Imports for the Obsidian layout components and `rememberObsidianStyle`. |
| 294–295, 297 | Imports for `obsidianBlurIn`, the motion gate and the title transform. |
| 298–304 | Imports for the song-change driver, tracker and swipe policy. |
| 358–658 | `ArtworkSwipeBox`: `slideEnabled` (no panes or held artwork in Classic / Sketch Wave), the swipe direction callback, no stuck offsets, and the neighbour-pane gate. |
| 1055–1070 | Style resolved higher up, and Metrolist's FULLSCREEN thumbnail set aside on Immersive-capable phones. |
| 1121 | One remembered "moving cover" predicate (animated cover, canvas, on-screen song). |
| 1152–1181 | Immersive state and its status-bar rule; the Obsidian option wins over Metrolist's `immersivePlayer`. |
| 1205–1213 | Live Background replaces the background style chain; Immersive without the mesh fades the art into the static blur. |
| 1298 | Passes `hideStatusBars` to the system-bar call. |
| 1366–1373 | H5 title motion gate and H6 artwork shape. |
| 1417 | The Obsidian layout applies to portrait phones only. |
| 1579–1588 | Hoists the full-bleed transition state, the swipe-source flag and the crossfade/idle inputs; video or animated covers keep the Metrolist fade. |
| 1669 | `.immersiveInteractions(...)` modifier on the player root. |
| 1680 | Live Background draws instead of the background style chain. |
| 1741 | The expanded Immersive artwork layer, above the background and behind the controls. |
| 1795 | Classic / Sketch Wave draw on the full-bleed cover. |
| 2050 | Immersive keeps the room of the hidden status bar so the deck does not jump. |
| 2108–2124 | Obsidian top bar; the stock top bar is hidden in the Obsidian layout. |
| 2566–2603 | Classic / Sketch Wave replace the pane slide; the card stays for moving covers; the full-bleed layer counts as a transition slot; the slide gate. |
| 2620 | Marks the change source and gesture direction before a swipe navigates. |
| 2635–2656 | Expanded artwork gestures: tap, seek, swipe and the Immersive tap handler. |
| 2732–2744 | Artwork bottom fade, root coordinates, the transition host and its `enabled` flag. |
| 2881–2908 | H5 title slide and fade, and the blur-in on the title and artist line (visual only). |
| 2919–2953 | Obsidian title and action text styles. |
| 3004 | Title-row menu button (like moves to the top bar, share into the menu). |
| 3099–3105 | Light bar in the Obsidian layout, and the real codec/bitrate label when known. |
| 3126–3145 | H7 Obsidian controls, and the Listen Together guest exception. |
| 3357 | Obsidian action row in the queue peek; the sheet still drags open. |
| 3614 | Audio/video switch moves into the player menu. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/AppearanceSettingsRegistration.kt` (Obsidian style)

| Lines | Purpose |
|---|---|
| 363 | Calls `obsidianStyleGroup(settings)` in the Appearance page, non-desktop block. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/PlayerViewModel.kt` (song-change transition)

| Lines | Purpose |
|---|---|
| 72 | Imports `ManualSkipSignal`. |
| 1121, 1126 | Marks next and previous as manual skips, so the transition does not treat them as a track end. |

## Untagged changes (found by diff)

These carry no `// MetroLoop:` tag, so grep alone will miss them. Verify them with `git diff upstream/main...HEAD --stat`.

| File | Lines | Change |
|---|---|---|
| `androidApp/build.gradle.kts` | 264 | `applicationId = "com.metroloop.music"`. |
| `androidApp/build.gradle.kts` | 305, 328 | `appLabel` placeholders: "MetroLoop" and "MetroLoop Debug". |
| `shared/src/commonMain/composeResources/values/strings.xml` | 11 | `app_name` = MetroLoop. |
| `androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt` | 133–134 | Release and nightly URLs point at `LoopRook/MetroLoop`. |
| `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/update/DesktopUpdateManager.kt` | 42 | `API_BASE` points at `LoopRook/MetroLoop`. |
| `shared/src/commonMain/kotlin/com/metrolist/shared/update/LatestRelease.kt` | 8 | `LATEST_RELEASE_URL` points at `LoopRook/MetroLoop`. |
| `shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobilePlayerPlatform.kt` | 111 | Adds the no-op `hideStatusBars` parameter (T14b). |
| `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/FullscreenArtworkBleed.kt` | 155–156, 212–213, 330–345 | `sharpLayer` and `measureContrast` parameters, so the Sketch Wave effect moves the sharp cover only (T14a). |

Fork-only files (no tags needed, take ours on conflict): everything under `shared/src/*/kotlin/com/metrolist/shared/ui/obsidian/`, `settings/ObsidianSettingEnums.kt`, `constants/MetroLoopPreferenceKeys.kt`, `ui/settings/ObsidianSettingsRegistration.kt`, `playback/automix/PlannedMixWindow.kt`, and `composeResources/values/metroloop_strings.xml`.

## Merging upstream Metrolist

```powershell
git -C C:/dev/wt/t10-docs fetch upstream
git -C C:/dev/wt/t10-docs merge upstream/main
```

On conflicts:

1. Fork-only files: keep ours.
2. Upstream files: take the upstream version, then re-apply each `// MetroLoop:` hunk by grepping this branch at the pre-merge commit (`git grep -n "MetroLoop:" HEAD`). Each tag states what it does, so a moved function usually needs the same small edit in a new place.
3. Re-check the untagged table above; it is the part grep cannot protect.
4. If the merge rewrote a hook beyond recognition, re-read the matching spec section rather than guessing: `plans/piece1-player-transitions.md` (H3–H14) and `plans/piece1b-spec.md` (linear bar, Live Background, Immersive, mix window).

Then run the gate:

```powershell
powershell -NoProfile -File C:\dev\scripts\gradle-locked.ps1 -WorkDir <dir> -LogName <name> -GradleArgs ":shared:desktopTest --rerun --tests com.metrolist.shared.ui.obsidian.* :shared:ktlintCheck :androidApp:ktlintCheck :androidApp:assembleDebug :desktopApp:compileKotlinJvm"
```

`<dir>` is the worktree and `<name>` the log name for that run.

Known Windows-only failures, unrelated to MetroLoop code: `CredentialPersistenceTest`, `LegacyDownloadImportTest` and `LegacyPlaylistCoverRecoveryTest`. Check they are the only failures before treating the gate as passed.
