# MetroLoop hooks and upstream sync

MetroLoop's player work lives in fork-owned files under `shared/src/*/kotlin/com/metrolist/shared/ui/metroloop/`, which never conflict. The rest is a small set of hooks inside upstream files, each marked with a `// MetroLoop:` comment.

Line numbers below are from `main` at `bdabcf56`, except in the sections a later task changed (those give the task and are current as of it; T32 rechecked the T31, T32 and newly listed sections). They move when upstream lands, so refresh them after every merge.

**Refreshing the line numbers** (run in the worktree; any shell):

1. Every tagged line, by file: `git grep -n "MetroLoop:" -- . ":!**/metroloop/**"`. Fork-owned files (the `MetroLoop (Metrolist fork)` header) are listed in NOTICE.md, not here; skip them. The workflows' tags are described in `ci.md`.
2. For one file: `git grep -n "MetroLoop:" -- <path>`, then copy the numbers into that file's table. A row named by code (for example `` `ml.lyricsBackdropCovers` ``) needs no number; search for the code.
3. The tagged-line count of a file: `git grep -c "MetroLoop:" -- <path>`.
4. Untagged edits: `git diff --stat $(git merge-base HEAD upstream/main) HEAD -- . ":!**/metroloop/**"` lists every upstream file the fork has changed. Each must have a section below or a row in the untagged table; `git diff -U0 <merge-base> HEAD -- <path>` gives the line numbers.

As of T31, `PlayerScreen.kt` has 58 tagged lines (T17 left 52, T21 added 1, T22 added 2, T31 added 3 and changed 1); the other files below are unchanged by T17. Their counts in the tables are from `bdabcf56`.

## Hook list

### `androidApp/src/main/kotlin/com/metrolist/android/di/AppModule.kt` (Automix)

| Lines | Purpose |
|---|---|
| 14, 30–32, 45 | Imports (untagged): `AutomixAnalysisScheduler`, `AnalysisStore`, `FileAnalysisDirectory`, `Settings`, `java.io.File`. |
| 80 | `SongDownloadManager(onDownloaded = ...)`: a finished download is handed to the Automix analysis scheduler (untagged). |
| 84–99 | `// MetroLoop: Automix analysis cache, shared with the planner.`: the `AnalysisStore` (files under `automix_analysis`) and `AutomixAnalysisScheduler` singletons; the scheduler runs only while `metroLoopAutomix` is on. |

### `androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidPlaybackPlayer.kt` (T15, Automix)

| Lines | Purpose |
|---|---|
| 14, 41–42 | T15: `playedAudioFormat`, the format the player selected for the current song (tagged import and KDoc). |
| 114–121 | Automix (untagged): `holdNextPlaybackAtStart` takes a position (default 0, so upstream callers are unchanged), and `releaseNextPlaybackHold`. |
| 125–137 | `// MetroLoop: Automix phase B.`: `setNextPlaybackRate`, `setPrimaryPlaybackRate` and `setAutomixPollLead`, implemented in `ExoPlaybackPlayer.kt`. |

### `androidApp/src/main/kotlin/com/metrolist/android/playback/AndroidQueueTransitions.kt` (T12)

| Lines | Purpose |
|---|---|
| 21, 23, 45 | Imports for `PlannedMixWindow`, `plainCrossfadeMixWindow` and `asStateFlow`. |
| 101 | Holds and publishes the mix window of the current song for the progress marker. |
| 210 | Recomputes the window on every input of the crossfade decision, not only position ticks. |
| 346 | `updatePlannedMixWindow` picks the span by the same rules that decide whether a crossfade happens. |

A7 adds more hooks in this file (find them with `git grep -n "MetroLoop: Automix"`; no line numbers, they move):

| Hook | Purpose |
|---|---|
| Constructor `analysisStore`, `analysisStored` | The analysis cache and the "analysis stored" signal Automix plans from. |
| Position collector, first lines | With `metroLoopAutomix` on, `noteAutomixSeek` then `maybeStartAutomixMix` run and the crossfade decision below never does. A seek (a position jump playing cannot explain, `AutomixTransitions.isSeek`) bumps `automixSeekEpoch`, an input of the replan. |
| `automixNextSong` | Automix's next song is only the song right after the current one (the one the preload prepares), so the repeat-all wrap gets no plan and no marker. |
| `updatePlannedMixWindow`, first branch | With Automix on, the window is the planner's; with it off the T12 code below runs untouched. |
| `replanAutomix`, `applyAutomixHold`, `maybeStartAutomixMix` | Planning, parking the incoming track at its cue, and the start rule. |
| `startAndroidCrossfade(mix)` | The optional `mix` replaces the fade window, the incoming cue and the gains; with `mix == null` it is the old crossfade. A late start fades over `MixTiming.fadeWindowFrom` (never shorter than 1.5 s). |
| `applyAutomixHold(sleepTimer)` | Parks the incoming track only for a live Mix decision; with stop-after-song it drops the preload. |

Phase B (tempo matching, `// MetroLoop: Automix phase B`). Everything here is behind `MixTiming.isMatched`, which is only true when the Match tempo option is on and the pair is beat matched; with the option off none of it runs:

| Hook | Purpose |
|---|---|
| Replan inputs and `replanAutomix` | `Settings.metroLoopMatchesTempo` is an input of the replan and is passed to `AutomixTransitions.plan(matchTempo = …)`. The two analyses of a matched plan are kept (`automixGrids`) for the phase lock. The plan also publishes the fine-poll lead (`player.setAutomixPollLead`). With repeat-one the planner gets the current song as the next one, so its repeat-one reason is the one logged. |
| `maybeStartAutomixMix` | A window that passed without a mix (a 5 s background poll stepped over it) bumps `automixSeekEpoch` once per window, so the plan is made again from the real position. |
| `startAndroidCrossfade(mix)` | For a matched mix: sets the incoming rate (`setNextPlaybackRate`), parks the incoming track at a pre-rolled cue (`BeatPhase.preRolledCueMs`, from the measured start latency `startLatency`), runs the phase lock in the frame loop (`MatchRun.step`, logs `phase err=…` under the `Automix` tag), and after the swap eases the rate back to 1.0 (from above or below) over 8 bars of the playing song, 10 to 20 s, on a cosine curve every 100 ms (B2: `easeRateBack(from, durationMs)`, `RateEase.backMs`; cancelled by `cancelAndroidCrossfade`). `maxGainStep` is only measured while no skip ramp runs. |
| B3 (`// MetroLoop: Automix phase B`, same function) | The pre-roll uses `usedLatencyMs` from `StartLatencyTracker` (a prior, calibrated per mix, not timed). Once the phase lock has its first settled error (`PhaseLockLoop.settledErrorMs`, taken after the 400 ms in which a fresh player's position is ignored) `MatchRun.takeSettledError` feeds `StartLatencyTracker.calibrate`; a pre-roll the planner's limit cut (`preRollClamped`) never calibrates, and one mix moves the estimate by at most 80 ms. The loop gets its correction horizon from the blend length (`PhaseLock.horizonFor`) and holds the heard rate to 0.9-1.1. Log lines (tag `Automix`): `match start ... preRoll(cue= outAtPreRoll= behind= renderedAfterMs= incStepMs= clamped= unclampedHold=)`, `phase err=...ms(settling) ... outPos= incPos=`, `latency calibrated usedMs= settledErrorMs= inferredLatencyMs= recordedMs= preRollClamped= nextEstimateMs=`, `mix skip requested ...` (also `... before the first frame (setup)` from `finishCrossfadeForSkip`), `mix done ... atProgress= elapsedMs= plannedMs= ended=completed|skipped@p`, `match done ... within20msAll= settledMs=`. |
| B3 planner changes (shared, no hook; they apply with Automix on whatever Match tempo says) | `AutomixPlanner.beatOnlyMix` ends a window at the last beat when a quiet tail (`tailIsRingOut`: tail energy at most half the 16 s before it) of up to 8 s and 16 beats follows it, where phase A fell back to a timed fade. Intentional, also with Match tempo off (`RealPairsReplayTest.theMatchTempoOffPlansAreAlsoFreeOfFallbacksOnTheseSongs`); with Between songs set to Off or Crossfade the planner is not called. Fallback plans carry `note=` with the numbers. Matched blends are at least 16 beats (12 s cap); a long blend needs one calm edge, is 8/16 bars with a trusted downbeat and 32 beats (`bars=0`) without. |
| B4 nudge (`// MetroLoop: Automix B4` comments in `startAndroidCrossfade`, `matchRunFor`, `MatchRun`) | `matchRunFor` builds the loop with `nudgeEnabled = true` and the blend length, and `MatchRun` gets the player. In the frame loop the incoming gain is `mix.gainsAt(progress, incomingCap)` with `incomingCap = matchRun.incomingCap(now, progress)` (-18 dB while the nudge waits and on the burst's ramp, -14 dB for the rest of the burst and until the rate is back within 1% of its base, then released at 0.6 a second, one frame counting for at most 100 ms; 1 during a skip and for a mix that starts past 25% of its blend). B4 fix round: `MatchRun.step(now, progress, gain)` delegates to the shared `MatchStepper` (`MatchStep.kt`, tested with a fake player) through a `MatchPlayer` adapter over the player; the stepper reads `automixPositionSources()` every tick while the nudge is open and once a second after, and passes `MeasurementSource.trusted(...)` (two timestamps, one route, latencies within 15 ms) and `MeasurementSource.measurable(...)` (no player paused) to the loop. `MatchRun.takeSettledError()` takes the stepper's `takeCalibrationError()`, which is null for a mix whose slow lock settled on untrusted samples (logged once as `latency not calibrated reason=untrusted-source`), so such a mix never calibrates the start latency. A skip calls `matchRun.onSkip` (stops a running burst) and keeps stepping only while `matchRun.unwinding`. Log lines: `nudge=start method=rate measuredMs= direction= expectedMs= partial=`, `nudge=burst|none|off method=rate result=settled|deadline|tiny|skip|untrusted-source|window-closed|no-rate-room|lost-measurement|no-measurement measuredMs= residualMs= burstMs= peakPct= source=out/in trusted= measurable= outLatencyMs= incLatencyMs= outRoute= incRoute= latencyGate=on|off progress= incomingGain=`; `phase err=…` adds `raw= src= gain= nudge=`; `match start` adds `source= outLatencyMs= incLatencyMs= outRoute= incRoute=`; `match done` adds `within20msRawAll= nudge= nudgeMeasuredMs= nudgeResidualMs= nudgeBurstMs= audibleSamples= within20msAudible= within20msRawAudible=` (and keeps `within20msAll=`). |
| `App.onCreate`, debug branch | `AutomixFileLogTree.createOrNull(File(filesDir, "automix-log"), BuildConfig.DEBUG)` (`// MetroLoop: Automix`): debug builds only copy the `Automix` and `MetroLoopAutomix` log tags to `files/automix-log/automix.log` and `automix.log.1` (1 MB each). Pull with `adb exec-out run-as com.metroloop.music.debug cat files/automix-log/automix.log`. Release builds never create the tree. |
| B2 tuning (`// MetroLoop: Automix B2`): meet in the middle | The tempo change is split. `MatchRun` moves the outgoing track too (`setPrimaryPlaybackRate`, `outgoingMoved`, the loop's `outgoingRate`) from 1.0 (or from the speed of an ease-back that is still running, `easingRate`) to the meeting tempo over half the blend (2 to 6 s), and the incoming rate is the locked relative rate times the outgoing speed. Every abort, cancel and no-swap path gives the outgoing track its own speed back (`abandonMatch`, `restore` in `cancelAndroidCrossfade`). |
| `fadeWindowFrom(position, trackEndMs)` | A late fade is capped to the end of the outgoing track (at least 300 ms), so it never runs past `transitionEndMs` into the next song's start. |

Merge notes (upstream sync 2026-12-09, PR #1):

- Upstream's skip-during-crossfade (`crossfadeSkip`, `finishCrossfadeForSkip`, `player.skipDuringCrossfade`) is shared with Automix: the skip ramp raises `progress`, and the gains then come from the plan's curve when `mix != null`. The two edits sit next to each other in the frame loop (`crossfadeSkip?.let { … }` is upstream's, the `mix?.gainsAt(progress) ?: playbackCrossfadeGains(progress)` line is ours). If upstream changes how `progress` feeds the gains, keep the `mix` ternary.
- The Automix hold only exists while the incoming track is preloaded and not yet started, and upstream's skip path only acts on a started incoming track (`nextStarted`), so a skip while parked still goes through `consumePreloadedNext`, which releases the hold.
| `startPreloadedNextAtEof`, `consumePreloadedNext` | Release an Automix hold so a track that ends without a mix starts the next one from its start. |

### `androidApp/src/main/kotlin/com/metrolist/android/playback/ExoPlaybackPlayer.kt` (A7)

| Hook | Purpose |
|---|---|
| `holdNextPlaybackAtStart(positionMs)`, `releaseNextPlaybackHold` | Parks the preloaded next player at a position (the cue) before it starts; nothing called the old no-argument version. |
| `metroLoopMixesBetweenSongs` in the offload check, the preference snapshot and the next-track preload test | Automix counts as crossfade here: no audio offload, and the next track is preloaded as a second player. |
| Progress poll `Triple(...)` and `crossfadeDurationMs` | Fine position polling starts 20 s before the end when Automix is on. Upstream's `urgentBackgroundCheck` argument sits next to it; both stay. |

Phase B adds to this file (all `// MetroLoop: Automix phase B`):

| Hook | Purpose |
|---|---|
| `primaryRateFactor` / `primaryRatePlayer`, `nextRateFactor` / `nextRatePlayer`, `primaryFactor()`, `nextFactor()`, `scaled(...)` | A rate factor (0.9 to 1.1) for the incoming (next) and the playing (primary) player. It is bound to the player instance it was set for, so a stale factor never leaks onto a replaced player. It multiplies the user's own speed and goes through the same tempo/pitch-lock path (Sonic), so pitch is unchanged. |
| `setNextPlaybackRate`, `setPrimaryPlaybackRate` | The interface calls the engine uses. `applyTempoPitch`, `setPlaybackSpeed` and `setPlaybackPitch` multiply the factor in, so a speed change in the middle of a mix keeps both. |
| `swapToPreloaded` | The next player's factor moves to the primary at the swap (`carriedRate`), so the incoming track keeps its speed until the ease-back lowers it. |
| `automixPositionSources()` (B4, `// MetroLoop: Automix B4` and the `MeasurementSource` import) | Reports, for the playing and the next player, where its reported position comes from now (`SilenceSkippingSupport.positionSource`: audio timestamp, playhead fallback or paused), the platform's output latency and the routed device type. Read-only; used by the nudge's trust test and its log lines. |
| `automixPollLeadMs`, `setAutomixPollLead` | The fine-poll lead is the plan's (window start to file end, 20 s to 120 s) instead of a fixed 20 s; used in the progress poll `Triple(...)` only with Automix on. |

Merge note: upstream's native repeat-one (`setRepeatOne`, `repeatLoopCount`) needs no hook: Automix never mixes on repeat-one (the planner decision is NoMix) and the repeat-one queue schedules no preload.

### `androidApp/src/main/kotlin/com/metrolist/android/playback/MusicService.kt` (T12, A7)

| Lines | Purpose |
|---|---|
| 133 | Import of `PlannedMixWindow`. |
| 457 | `plannedMixWindow` exposed from the transition controller for the UI. |
| `AndroidQueueTransitions(...)` call | A7 passes `analysisStore` and `analysisStored` from the analysis scheduler. |

### `androidApp/src/main/kotlin/com/metrolist/android/playback/PlayerConnection.kt` (T12)

| Lines | Purpose |
|---|---|
| 40 | Import of `PlannedMixWindow`. |
| 338 | Local state that mirrors the service's mix window. |
| 460 | Clears the mirrored window when the connection is torn down. |
| 767 | Collects the service flow into the mirrored value. |

### `androidApp/src/main/kotlin/com/metrolist/android/ui/MetrolistApp.kt` (MetroLoop morph, T39, T40)

| Lines | Purpose |
|---|---|
| 369–371 | Imports for the sheet motion, the prism overlay and the style resolver. |
| 1127 | Reads the resolved MetroLoop style for the player sheet. |
| 1935 | Adds `.metroLoopPrismOverlay(...)` to the player sheet, starting at the mini player's centre and only while `0 < progress < 1`. |
| T39 (`// MetroLoop: T39`) | Imports `SystemBarAppearance`, `HomeLookTheme`, `rememberHomeLook`; resolves `homeLook` once from `homeCoverColor` and upright-phone checks, publishes `homeLook` and `isPlayerExpandedOrExpanding` into `SystemBarAppearance`, wraps `MetrolistNavigationScaffold` via `HomeLookTheme(homeLook, ...)` with `containerColor = homeLook?.background ?: ...`, and wraps `BottomSheetMenu` in `HomeLookTheme(if (isPlayerExpandedOrExpanding) null else homeLook)`. The two pure black top bar colours apply only while `homeLook == null`. |
| T40 (`// MetroLoop: T40`) | Imports `previewThumbnailUrl`, `HomeStyle`, and the `home.bar` API; computes `homeBarLayout` from the settled tab target (`if (shouldShowNavigationBar) 1f else 0f`), and `homeBarPaint` (`liveBlur = false`), and `homeBarMiniPlayerStyle` when `homeLook != null`; derives `miniPlayerHeight` (MODERN), `miniPlayerCollapsedBound`, `floatingActionsMinInset`, and snackbar bottom padding from that settled layout, while `miniPlayerContentInset` and the collapsed clip compute their own moving layout inside the layout/draw lambdas; passes `HomeBar` through `MetrolistNavigationScaffold`'s `customBottomBar` slot with `tabsShown = { navigationVisibilityProgress.value }` (read only in layout/draw); and provides `LocalInHomeBar` and `LocalHomeBarMiniPlayerStyle` around `MiniPlayer` inside `collapsedContent` without wrapping the player sheet in `HomeLookTheme`. `homeBarSheetOffsetNow` gives the sheet and `HomeBar` the distance the folding tabs still have to travel, so the mini player and tabs move as one. |
| T41 (`// MetroLoop: T41`) | Imports `rememberLiveBackdrop` and `supportsNativeBlur`; computes `homeBarPaint` with `liveBlur = supportsNativeBlur()` (Solid's paint below Android 12), creates `homeBarBackdrop` with `rememberLiveBackdrop(material, blurSupported, barVisible, playerOpen)` beside the sheet state so `playerBottomSheetState.progress` is read in draw only, and passes it to `MetrolistNavigationScaffold` as `pageBackdrop` and to `HomeBar` as `backdrop`. Also passes `fadeInEnd = HOME_BAR_WAVE_FADE_IN_END` to `metroLoopPrismOverlay` while the home bar is on, so the opening wave fades in as the card lifts off the tabs. |
| T42 (`// MetroLoop: T42`) | Renames the old `shouldShowNavigationBar` expression to `topLevelPageShowsTabs` and makes `shouldShowNavigationBar` its own answer (`tabsFolding.tabsShown`) while a home style is on, so the tabs fold on opened pages and the bar still shows the mini player. Owns one `TabsFolding`, calls `onPage` from a `SideEffect` (same page is a no-op) and drives it from one `NestedScrollConnection` added to the Scaffold modifier's `nestedScroll` chain (post-scroll, signs flipped so pulling down is positive; reads only, no state write unless the answer changes). Gives `animateFloatAsState` the plan's 300 ms tween and easing while the home bar is on (Metrolist keeps its spring), passes `homeButton = homeButtonInBar` to `homeBarLayout`, passes `homeItem` (the Home tab) to `HomeBar`, provides `LocalHomeBarHomeRoom` around `MiniPlayer`, adds `homeButtonInBar` to the backdrop's `barVisible`, and shifts the prism origin by half the Home button's room so the wave still starts at the mini player's centre. Draws `FloatingHomeButton` for `HomeButtonPlace.BESIDE_BACK` after the scaffold, inside `HomeLookTheme`. |
| T48 (`// MetroLoop: T48`) | Reads `metroLoopHomeBarNames`; passes it to `homeBarTabsHeight` and to `HomeBar` as `showNames`, so without names the tabs are icons only and the bar is lower. |
| T49 (`// MetroLoop: T49`) | Style B's Home page. Imports (`LocalAppAccountButton`, `LocalOpenPlayer`, `HomeBRoute`, `HomeBSlots`, `rememberHomeBAccountExtras`, `LocalHomeLook`); `shouldShowTopBar` is false on Home while B is on (about line 962); `val homeBSlots` and `val homeBOn` (about 1132) and the two providers `LocalOpenPlayer` and `LocalAppAccountButton` beside `LocalPlaylistAdder` (about 1157); the account menu gets History and the extra rows while B is on (about 1190); `SideEffect`, only while B is on, that hands `appAccountButton` to the slots (about 1218); `homeBSlots.openPlayerAction` next to `pendingOpenPlayer` (about 1337); `entry<Screen.Home>` shows `HomeBRoute` instead of `HomeScreen` while B is on (about 2907). |

### `androidApp/src/main/kotlin/com/metrolist/android/ui/Navigation.kt` (T40)

| Hook | Purpose |
|---|---|
| `customBottomBar` parameter, `useFloatingNavigation`, and `AdaptiveNavigationScaffold(..., customBottomBar = customBottomBar)` (`// MetroLoop: T40`) | Passes an optional bottom bar slot through to `AdaptiveNavigationScaffold`, reusing `items`, `selectedKey`, `onSelect`, and `itemModifier` (keeping Search's long press and TalkBack action). While non-null, disables `floatingNavigationItems()` reordering so the tabs follow `visibleNavigationItems()` (Home, Search, Library) and honour show/hide settings. |
| `pageBackdrop` parameter and `AdaptiveNavigationScaffold(..., pageBackdrop = pageBackdrop)` (`// MetroLoop: T41`) | Passes the live backdrop through to the page slot. Null (the default) leaves every other caller unchanged. |

### `androidApp/src/main/kotlin/com/metrolist/android/ui/components/MiniPlayer.kt` (T40)

| Hook | Purpose |
|---|---|
| Imports of `HomeBarShape`, bar geometry constants, `LocalInHomeBar`, `LocalHomeBarMiniPlayerStyle` (`// MetroLoop: T40`) | Read home bar state and ink via composition locals without wrapping the player sheet in `HomeLookTheme`. |
| `MiniPlayer`, `MiniPlayerCard`, `ModernMiniPlayerContent` (`// MetroLoop: T40`) | While `LocalInHomeBar.current` is true, forces Metrolist's MODERN layout at the bar's width (12 dp horizontal padding for Floating, 0 dp for Edge), clips the card to that width so a sideways skip cannot draw its content over the page, suppresses blurred/gradient/solid-black mini player backgrounds, drops card elevation and border, passes `paint.base` and `transparentWhenCollapsed = true` to `PlayerSheetSurface`, and uses `paint.ink` / `paint.inkSoft` for text, progress ring, and actions. Leaves every gesture and TalkBack action untouched. |
| T42 (`// MetroLoop: T42`) | Reads `LocalHomeBarHomeRoom` and, inside the home bar only, adds one `layout` modifier after the horizontal padding that measures the player `room` narrower and places it `room` from the start (`placeRelative`, so it mirrors in RTL). The room is 0 unless the bar's Home button is there, so the card keeps its width on every other page and gesture bounds follow the narrower card, which is what keeps a sideways skip inside the player's own part. |

### `androidApp/src/main/kotlin/com/metrolist/android/ui/player/AndroidPlayerPlatform.kt` (T12, T14b)

| Lines | Purpose |
|---|---|
| 70, 84 | Imports for `PlannedMixWindow` and `StateFlow`. |
| 135 | Exposes the connection's mix window to the shared player. |
| 153 | Reads the song id when called, so the artwork flip signal stays fresh when the URL does not change. |
| 227 | Immersive hides the status bar only; the navigation bar stays. |

### `androidApp/src/main/kotlin/com/metrolist/android/ui/theme/Theme.kt` (T31, T39)

| Lines | Purpose |
|---|---|
| 69 | `val mlBackdropLight = ...metroLoopLyricsBackdropLightSystemBars()`: true while a lyrics style's dark backdrop is at least half drawn (`LyricsBackdrop.lightContent`). |
| 74 | `isAppearanceLightNavigationBars = pageDarkIcons && !mlBackdropLight`: light navigation bar icons over the lyrics backdrop, or following `pageIconsAreDark` otherwise. |
| T39 (`// MetroLoop: T39`) | Imports `HomeLook` and `pageIconsAreDark`, adds `homeLook` and `homePlayerOpen` to `SystemBarAppearance`, and routes both status and navigation bar icon darkness through `pageIconsAreDark(SystemBarAppearance.homeLook, darkTheme, SystemBarAppearance.homePlayerOpen)` while keeping `playerLightStatusBars`, `imageOwners` and T31 rules ahead of it. |

### `androidApp/src/main/kotlin/com/metrolist/android/viewmodels/PlaybackViewModel.kt` (T39)

| Hook | Purpose |
|---|---|
| Imports of `BuildConfig` and `HomeStyle` (`// MetroLoop: T39`) | Gate cover colour extraction to debug builds while a home style is active. |
| `_homeCoverColor`, `homeCoverColor`, `homeCoverUrl`, `init` collector, `extractHomeCoverColor` (`// MetroLoop: T39`) | Second cover colour flow extracted like `seedColor`, only while `BuildConfig.DEBUG` and `metroLoopHomeStyle != METROLIST`; leaves `seedColor` untouched. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/settings/Settings.kt` (MetroLoop style)

| Lines | Purpose |
|---|---|
| 160–168 | Imports of the nine MetroLoop preference keys. |
| 163, 1082 | Automix phase B: the `MetroLoopMatchTempoKey` import and `var metroLoopMatchTempo by preference(MetroLoopMatchTempoKey, false)`. |
| 1054 | One block of nine `by preference(...)` properties: master switch, layout, song transition, progress bar, morph, squish, blur-in, Live Background, Immersive. Master defaults off, the rest `AUTO`. |
| T22 | Lyrics style, `// MetroLoop: lyrics style key` on the two imports (`MetroLoopLyricsStyleKey`, `MetroLoopLyricsBlurKey`) and one block of two properties after the Immersive one: `metroLoopLyricsStyle` (default `METROLIST`) and `metroLoopLyricsBlur` (default `ON`). New keys, so no migration: a missing key reads the default, and `METROLOOP_STYLE_KEYS` and the presets do not include them. |
| T33 | Timeline colour source: the `MetroLoopTimelineColorsKey` import (`// MetroLoop: T33 Timeline colour source key`) and one property after the blur one, `metroLoopTimelineColors` (`TimelineColorSource`, default `ALBUM_ART`, `// MetroLoop: T33`). A new key with no migration, outside the presets. |
| T38 | Timeline picked colour: the `MetroLoopTimelineOneColorKey` import and one property after it, `metroLoopTimelineOneColor` (`Long`, default `0L`, same format as `selectedThemeColor`). The fork settings reuse `ThemeSeedColorSetting` and the backdrop reuses `parseThemeSeedColor`. |
| T39 | Home styles: eight imports (`// MetroLoop: T39 home style keys`) and one block of eight properties after `metroLoopTimelineOneColor`: `metroLoopHomeStyle` (`HomeStyle`, default `METROLIST`), `metroLoopHomeThemeA` and `metroLoopHomeThemeB` (`HomeThemeChoice`, `LIGHT`), `metroLoopHomeBackgroundA`, `metroLoopHomeLetteringA` (`HomeLettering`, `PLAIN`), `metroLoopHomeLetteringColorA`, `metroLoopHomeWallB` and `metroLoopHomeAccentB` (colours as `Long`, defaults `0xF6EFE2`, `0x1C6B45`, `0xB9C8DA`, `0xE4354A`). New keys, no migration, outside the presets. |
| T40 | Home bottom bar: three imports (`// MetroLoop: T40 home bar keys`) and three properties after `metroLoopHomeAccentB`: `metroLoopHomeBarShape` (`HomeBarShape`, default `FLOATING`), `metroLoopHomeBarMaterialA` (`HomeBarMaterial`, default `FROSTED`), and `metroLoopHomeBarMaterialB` (`HomeBarMaterial`, default `ACRYLIC`). New keys, no migration, outside the presets. |
| T42 | Tabs on opened pages: the `MetroLoopHomeOpenedTabsKey` import (`// MetroLoop: T42 opened page tabs key`) and `metroLoopHomeOpenedTabs` (`OpenedPageTabs`, default `SHRINK_NOW`) after `metroLoopHomeBarMaterialB`. The enum is appended in `MetroLoopSettingEnums.kt`. New key, no migration, outside the presets. |
| T48 | Tab names: the `MetroLoopHomeBarNamesKey` import and `metroLoopHomeBarNames` (`Boolean`, default `false`) after `metroLoopHomeOpenedTabs`. New key, no migration, outside the presets. |
| T49 | Style B page: three imports (`// MetroLoop: T49 style B page keys`) and three properties after `metroLoopHomeBarNames`: `metroLoopHomeTopButtonsB` (`HomeTopButtons`, default `WITH_NAMES`), `metroLoopHomeMixLookB` (`HomeMixLook`, default `NAMES`), `metroLoopHomeCubeSidesB` (`HomeCubeSides`, default `ACRYLIC`). New keys, no migration, outside the presets. |
| T47 | The day's picks: two `blobPreference` properties after `lastHomePageJson`, `metroloopHomePicksJson` and `metroloopHomeReleasesJson` (the saved day and the release store). Both are new keys, outside the presets, and are added to `largeSettingKeys` in `PlatformSettings.kt`. |
| T56 | The podcast side: one `blobPreference` property after the T47 pair, `metroloopHomePodcastsJson` (the podcast first-seen store). A new key, outside the presets, also added to `largeSettingKeys` in `PlatformSettings.kt`. |

### T49: style B page (other upstream hooks)

| File | Hook | Purpose |
|---|---|---|
| `androidApp/.../LocalComposition.kt` | `LocalOpenPlayer`, `LocalAppAccountButton` and their two imports (`// MetroLoop: T49`) | Style B plays, then opens the full player, and shows the app's account button in its own top row. MetrolistApp provides both. |
| `androidApp/.../ui/components/AccountMenu.kt` | Two parameters `onNavigateToHistory`, `afterMenuContent`, passed to `AccountPopupDialog` (`// MetroLoop: T49`) | While B is on the account menu also lists History, Listen Together, Devtools and Recognition. Both default to null, so nothing changes otherwise. |
| `shared/.../ui/settings/MetroLoopHomeSettingsRegistration.kt` | Three imports and the call `homeBPageRows(settings)` in the `HOME_B` branch (`// MetroLoop: T49`) | The rows Top buttons, Your Mix look and Cube sides. This file is MetroLoop's own. |
| `shared/.../constants/MetroLoopPreferenceKeys.kt`, `settings/MetroLoopSettingEnums.kt` | Three keys, three enums (no marker: both files are MetroLoop's own; the enum file names T49 in its comments) | `metroloop_home_top_buttons_b`, `metroloop_home_mix_look_b`, `metroloop_home_cube_sides_b`. Stored as ordinals, append only. |

### T47: today's picks (upstream hooks)

The picks themselves are in `shared/.../ui/metroloop/home/picks/`; only the stored text is touched outside it. Search the files for `// MetroLoop: T47`.

| File | Hook |
|---|---|
| `settings/PlatformSettings.kt` | `metroloopHomePicksJson` and `metroloopHomeReleasesJson` in `largeSettingKeys`, so both are whole files, not preferences. |
| `auth/YouTubeSession.kt` | `clearStoredYouTubeSession` clears both texts next to `lastHomePageJson`, because the saved picks belong to the account that was cleared. |
| `state/GlobalYouTube.kt` | `applyContentRegion` clears both texts where `lastHomePageJson` is cleared, on a country or language change. |
| `viewmodels/HomeViewModel.kt` | The session-change branch and `invalidateCacheForLocaleChange` clear both texts, like `lastHomePageJson`. |
| `api/YouTubeRepository.kt` | `getAlbumWithoutFallback(albumId)` below `getAlbum`: the album list with `allowOfflineFallback = false`, so a complete downloaded album is a good answer and a failed request throws. Used by `YouTubeHomePicksSource.album` for Go deeper. |

### T58: the Podcasts/Music button (upstream hooks)

The side rules are MetroLoop's own (`shared/.../ui/metroloop/home/side/HomeSide.kt`, moved there from `home/b/` by T59). Search the files for `// MetroLoop: T58`.

| File | Change | Why |
|---|---|---|
| `androidApp/.../ui/MetrolistApp.kt` | Four string imports, four class imports (one an alias, `SideBackHandler`), the block that builds `homeSideButton` and `homeSideBackEnabled` (after `homeBarNames`), `sideButton = homeSideButton` in the `HomeBar` call, a `SideBackHandler` registered after the scene's own handler, the side's back first in the scene's `onBack`, and the predictive back state off while it applies (all `// MetroLoop: T58`) | The bar gets a Podcasts/Music button only with style B and podcasts not hidden. It closes opened pages (`navigateToRoot(Screen.Home)`) and goes to the side it names. Back on the podcast side returns to music before anything else. |

`HomeBar.kt` is MetroLoop's own file: it gained `HomeBarSideButton` and an optional `sideButton` parameter (default null), so nothing changes without a button.

### T59: style A's frame (upstream hooks)

Style A's pages are MetroLoop's own (`shared/.../ui/metroloop/home/a/`, `androidApp/.../ui/metroloop/HomeARoute.kt`). Search the files for `// MetroLoop: T59`.

| File | Change | Why |
|---|---|---|
| `androidApp/.../ui/MetrolistApp.kt` | Imports `HomeARoute` and `homeSideUse`; `HomeSide` and `HomeSideHolder` imports now come from `home.side` (T58 lines, new package). `shouldShowTopBar` is also false on Home while A is on. `homeBOn` is now "style A or B is on" (History, the extra account rows and the account button slot). The block that builds `homeSideButton` asks `homeSideUse(style, Settings.shared.metroLoopHomePodcastsA, hidePodcasts)`: the bar button is B always, A only with "Button in the bottom bar"; side back is on for both. `entry<Screen.Home>` shows `HomeARoute` while A is on. | A draws its own top row and Home page; the Podcasts/Music choice is a switch at the top unless the owner puts it in the bar. |
| `shared/.../settings/Settings.kt`, `constants/MetroLoopPreferenceKeys.kt`, `settings/MetroLoopSettingEnums.kt` | Key `metroloop_home_podcasts_a`, property `metroLoopHomePodcastsA` (`HomeAPodcasts`, default `SWITCH_AT_TOP`), enum `HomeAPodcasts { SWITCH_AT_TOP, BUTTON_IN_BAR }` (ordinals, append only) | New key, no migration, outside the presets. |
| `shared/.../ui/settings/MetroLoopHomeSettingsRegistration.kt`, `composeResources/values/metroloop_strings.xml` | The "Podcasts sits" row in the `HOME_A` branch; five strings (three for the setting, two for the placeholder boxes) | MetroLoop's own files. |
| `shared/.../ui/metroloop/home/side/HomeSide.kt` | New `HomeSideUse` and `homeSideUse(style, placementA, podcastsHidden)`: which styles get the bar button and side back | MetroLoop's own file; MetrolistApp reads it (T59 lines above). |
| `shared/.../ui/metroloop/home/HomeLook.kt` (`// MetroLoop: T59`) | Style A's From the cover lettering uses `fromCoverInk` (the mockup's OKLab rule, then moved until it reads 4.5:1) instead of the cover moved towards black or white | MetroLoop's own file. Only the hidden style A Custom look changes. |

### T56: podcast picks (upstream hooks)

The picks and service are in `shared/.../ui/metroloop/home/podcasts/`; only the saved text and one parser parameter are touched outside it. Search the files for `// MetroLoop: T56`.

| File | Hook |
|---|---|
| `settings/PlatformSettings.kt` | `metroloopHomePodcastsJson` in `largeSettingKeys`, so the first-seen store is a whole file, not a preference. |
| `settings/Settings.kt` | The `blobPreference("metroloopHomePodcastsJson")` property after the T47 pair. |
| `api/YouTubePodcastParser.kt` | `SongItem.toEpisodeItem` takes an optional `publishDateText` and copies it into the `EpisodeItem`. A `SongItem` carries no date, so only a caller that already knows the text can pass it; rows that arrive as `EpisodeItem` keep their own date. |
| `auth/YouTubeSession.kt` | `clearStoredYouTubeSession` clears `metroloopHomePodcastsJson` beside the T47 picks, because the store belongs to the account that was cleared. |
| `state/GlobalYouTube.kt` | `applyContentRegion` clears `metroloopHomePodcastsJson` in both resets (country and language) where the T47 picks are cleared. |
| `viewmodels/HomeViewModel.kt` | The session-change branch and `invalidateCacheForLocaleChange` clear `metroloopHomePodcastsJson` beside the T47 picks. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/BottomSheet.kt` (MetroLoop morph, sheetOverlay, T40)

| Lines | Purpose |
|---|---|
| 76–77 | Imports for `SheetReleasePolicy` and `SheetSettle`. |
| 212, 372 | `sheetOverlay: Modifier` parameter, drawn over the sheet surface only; no-op unless the morph passes one. |
| T40 (`// MetroLoop: T40`) | In `morphCollapsedContainer`, when `style.transparentWhenCollapsed` is true, keeps the sheet surface fill at alpha 0 while `progress <= 0f` (so `HomeBar` shows cleanly behind the collapsed mini player) and ramps it smoothly to full opacity over `progress` in `0f..HOME_BAR_SHEET_FILL_END` (the constant shared with `HomeBarLayout.kt`) using `style.color` (`paint.base`) -> `expandedColor` as the player opens. `sheetOffset` (default 0 dp) draws the sheet that much higher and moves the drag area with it; the sheet state itself is unchanged. T41: with no mini player yet (`style == null`) a collapsed sheet draws no fill, so app start shows no blank card. |
| 473, 655 | `releasePolicy` field on the sheet state, used instead of the stock rule when non-null. |
| 766 | `metroLoopReleaseSettle`: the MetroLoop decision, but null (stock rule) when no policy is set or the sheet is in the dismiss zone. |
| 793–794, 816, 818 | `rememberBottomSheetState` takes `spatialSpec` and `releasePolicy`; both default to null (stock Material behaviour) and are state keys. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/MiniPlayerActions.kt` (T40)

| Hook | Purpose |
|---|---|
| `LocalHomeBarMiniPlayerStyle` in `MiniPlayerActions` (`// MetroLoop: T40`) | On the home bar, the filled heart uses `paint.heart` and a subscribed artist uses `paint.ink`, because the app theme's colours can be too pale there. Elsewhere the colours are unchanged. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/PlayerSheetContainer.kt` (T40)

| Hook | Purpose |
|---|---|
| `transparentWhenCollapsed: Boolean = false` on `PlayerSheetContainerStyle` and `PlayerSheetSurface` (`// MetroLoop: T40`) | Allows `MiniPlayer` inside `HomeBar` to keep recording its collapsed bounds and morph colour (`paint.base`) while drawing no card background, border, or shadow while collapsed. Defaults to `false`, leaving all other callers unchanged. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/navigation/AdaptiveNavigationScaffold.kt` (T40)

| Hook | Purpose |
|---|---|
| `customBottomBar` slot, `hasCustomBottomBar`, `floatingBar`, `slimBar`, `customNavigation`, overlay `Box` (`// MetroLoop: T40`) | Optional bottom bar slot rendered at `Alignment.BottomCenter` beside `FloatingNavigation`. When non-null on a navigation-bar layout, disables both `floatingBar` and `slimBar` and passes `visibleItems`, `selectedKey`, `onSelect`, and `itemModifier` to the custom bar; when null, every code path is unchanged. |
| `pageBackdrop` parameter and `.recordBackdrop(pageBackdrop)` on the page slot's `Box` (`// MetroLoop: T41`) | While `backdropActive` is true the page records itself into the backdrop's sharp `page` layer and draws that layer. The bar records its own blurred copy of the part behind it into a second, bar-sized layer, so scrolling costs one page record and one blurred draw. With no backdrop (or while inactive) the modifier adds nothing and the page draws exactly as before, with no extra layer. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/components/sliders/PlaybackProgressSlider.kt` (H9)

| Lines | Purpose |
|---|---|
| 15, 58 | Imports for pressed interaction and `MetroLoopLinearTrack`. |
| 78–80 | Opt-in parameters: `metroLoopSquiggly`, `metroLoopLinear`, `mixWindow` (0..1 range, linear track only). |
| 105 | Branch that draws the chosen MetroLoop track while the M3 `Slider` keeps seek, drag and semantics. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobileApp.kt` (MetroLoop morph, T12)

| Lines | Purpose |
|---|---|
| 245–247 | Imports for the sheet motion, prism overlay and style resolver. |
| 253 | Imports `LocalPlayerPlatformOrNull`. |
| 2059 | Reads the resolved MetroLoop style for the iOS player sheet. |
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

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerLayout.kt` (T22, lyrics style)

One hook in `LyricsViewWithPosition`, placed first in the function (find it with `git grep -n "MetroLoop: lyrics style"`; no line numbers, they move):

| Hook | Purpose |
|---|---|
| Import of `MetroLoopLyricsHost` | One tagged import. |
| `hostIsPhonePortrait: Boolean = false` | A new defaulted parameter. Only the phone player's call in `PlayerScreen.kt` sets it, so landscape, tablets, the fullscreen sheet and every other caller keep Metrolist's view. |
| `@Suppress("ktlint:standard:max-line-length", "ktlint:standard:argument-list-wrapping") // MetroLoop: lyrics style` and the `if (MetroLoopLyricsHost(hostIsPhonePortrait, viewModel, lyrics, ...)) return` below it | One call, one line. The suppression is needed: 13 arguments do not fit 140 columns, and ktlint then demands one argument per line (20 lines). The host draws a fork lyrics style and returns true, or returns false having drawn nothing, and then the rest of the function (Metrolist's `LyricsView` call) runs untouched. With the style at Metrolist, or a style whose renderer has not landed, the host reads one setting and returns false before it looks at the lyrics. |

The host file is `shared/src/commonMain/kotlin/com/metrolist/shared/ui/metroloop/lyrics/MetroLoopLyricsHost.kt`.

T25 (Fluid) adds no hook and no edit to an upstream file. `FluidLyricsReady` is now `true`, so choosing Fluid on the portrait phone draws `FluidLyricsView` and six lyrics row locks start to apply for it (the eight rows minus singer lanes and auto-scroll, which Fluid reads). Fluid calls two upstream functions, so a signature change shows up as a compile error in `FluidLyricsView.kt` or `FluidLineItem.kt`: `WordLevelLyrics` (the word wipe) and `rememberSmoothLyricsPositionState`, plus `resolveLyricsTextColor`, `LyricsViewWithPosition` (the empty-rows safety net) and `isLocalLyricsProvider`.

T29 (Timeline) adds no hook and no edit to an upstream file. `TimelineLyricsReady` is now `true`, so choosing Timeline on the portrait phone draws `TimelineLyricsView` and all eight lyrics row locks apply for it (Timeline reads none of them; it reads `lyricsTextSize`, `lyricsClickToSeek`, `isLyricsRomanizationActive` and `lyricsRomanizeAsMain`, plus the fork's `metroLoopLyricsBlur`, which in Timeline blurs the backdrop artwork as in the original, since it has no blurred lines, and (T33) `metroLoopTimelineColors` with the app's colour scheme (`LocalPlayerAppColorScheme`, else `MaterialTheme.colorScheme`); its words are white and tinted as the original, so it does not read the text colour). Timeline calls these upstream functions, so a signature change shows up as a compile error in `TimelineLyricsView.kt` or `timeline/TimelineBackdrop.kt`: `rememberSmoothLyricsPositionState`, `isSameLyricsText`, `LyricsViewWithPosition` (the empty-plan safety net), `PlayerPlatform.lyricsShareAction`, `supportsNativeBlur` and `BlurredArtworkBackground`.

Timeline's and Kinetic's own backdrops are drawn by T31's backdrop layer (see the `PlayerScreen.kt` section): while a view draws with the lyrics open it requests its style in `LyricsBackdropSignal` (computed with `lyricsOwnsBackdropNow`), `LyricsBackdropDriver` (called from `rememberMetroLoopPlayer`) turns the request into `LyricsBackdrop.target` and the open progress, and `MetroLoopLyricsBackdropLayer` draws it full screen. The layer registers itself in `LyricsBackdropSignal` while composed (`layerPresent`); the Kinetic disc and the Timeline view ask `LyricsBackdrop.layerShows(style)` (the layer is present and is drawing or about to draw that style), so where it is not (desktop, any other host) the disc keeps full opacity and the Timeline view draws its backdrop inside its own stage, as before. T29's `MetroLoopLyricsBackdropSwap` is gone.

T27 (Kinetic) adds no hook and no edit to an upstream file. `KineticLyricsReady` is now `true`, so choosing Kinetic on the portrait phone draws `KineticLyricsView` and all eight lyrics row locks apply for it: Kinetic reads none of them (it always follows the song, has no singer lanes or line spacing, and draws its own blur). It reads the text size (as a scale), tap to seek, the offsets, the romanization settings ("romanize as main" swaps the text, as in Fluid) and the MetroLoop blur toggle. Upstream functions it calls, so a signature change shows up as a compile error in `KineticLyricsView.kt` or `kinetic/KineticViewRules.kt`: `rememberSmoothLyricsPositionState`, `LyricsViewWithPosition` (the empty-plan safety net), `isLocalLyricsProvider`, `lyricsProviderUrl`, `romanizedSyllableText`, `isSameLyricsText` and the platform's `lyricsShareAction`. Its backdrop is `kinetic/KineticDisc.kt`'s `KineticLyricsBackdrop`, drawn full screen by T31's layer; the disc and halo stay in the stage, which publishes the disc centre (`LyricsBackdrop.kineticDiscCenterYDp`) so the wash centres on it.

Merge note: the hook passes the parameters of `LyricsViewWithPosition` by position into `MetroLoopLyricsHost`, which copies them into `LyricsHostParams`. If upstream adds a parameter **with a default** to `LyricsViewWithPosition`, nothing fails to compile and a fork style would not receive it. Add it to the hook call, `MetroLoopLyricsHost` and `LyricsHostParams` when a style needs it. A parameter without a default, or a renamed one, fails to compile in the hook.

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
| 40, 42, 50–51 | Imports: `NoPlannedMixWindow`, `ProgressBarStyle`, the style resolver and `metroLoopMixWindowFractions`. |
| 158 | Forwards the opt-in MetroLoop bar to the slider; Metrolist styles and the stock path are unchanged. |
| 208–210 | Passes `metroLoopSquiggly`, `metroLoopLinear` and `mixWindow` through. |
| 267 | `rememberMetroLoopMixWindow`: turns the platform window into 0..1 fractions; a window of another song gives null. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt` (T17: H3–H8, T13, T14a, T14b)

T17 moved all of MetroLoop's player code out of this file into `ui/metroloop/player/` (`MetroLoopPlayer.kt`, `MetroLoopScene.kt`). Against the merge-base with upstream (`4c740121`) the diff went from +472/−69 to +229/−48, and every untagged line outside `ArtworkSwipeBox` is upstream's again. What is left is one import block, the swipe-box edits, and one call per place where the code used to be inline.

The calls come in three stages, each at the spot where the old inline code sat, so composition order and state lifetimes are unchanged:

| Stage | Call | Purpose |
|---|---|---|
| 1 | `mlStyle = rememberMetroLoopStyle(...)` (near the `shouldHideSystemBars` rule) | Resolved MetroLoop style, phone check, Immersive capability. |
| 2 | `ml = rememberMetroLoopPlayer(...)` (right after `usesCanvasThumbnail`) | Immersive state, moving-cover predicate, Live Background decision. |
| 3 | `mlScene = ml.scene(...)` (after `staticFullscreenArtwork`) | MetroLoop layout plan, tracker, song-change transition inputs. |

Hook calls in the body (find them with `git grep -nE "mlScene|mlStyle|ml\." -- shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/PlayerScreen.kt`):

| Call | Purpose |
|---|---|
| `mlStyle.immersiveCapable` in `shouldHideSystemBars`, `usesFullscreenThumbnail`, `prefersTallCover` | Immersive sets Metrolist's `immersivePlayer` rule and FULLSCREEN style aside. One edited token per line. |
| `ml.backgroundStyle(...)` | The `playerBackground` stand-in (BLURRED_ARTWORK) while the mesh or Immersive shows. |
| `hideStatusBars = mlStyle.hidesStatusBarOnly(...)` | Immersive hides the status bar alone. |
| `mlStyle.artworkShape ?: ...` | MetroLoop artwork corner radius. |
| `ml.liveBackgroundVisible` + `mlScene.background(...)` | Live Background draws instead of the background style chain. T31 adds `\|\| ml.lyricsBackdropCovers` to the same tagged line: while a lyrics style's backdrop covers the player, this branch is taken with Live Background on or off and draws nothing, so neither the mesh nor Metrolist's background style is composed under it. |
| `&& !ml.lyricsBackdropCovers` on the `LyricsContrastScrim` condition (T31, `// MetroLoop: T31 no scrim`) | No contrast scrim under a lyrics style's own backdrop. |
| `mlScene.lyricsBackdrop(currentSong?.displayThumbnail)` (T31, after the scrim, before the Immersive art) | The full-screen backdrop of the drawing lyrics style (Kinetic, Timeline): `MetroLoopLyricsBackdropLayer` in `ui/metroloop/lyrics/LyricsBackdrop.kt`. Draws nothing for any other style or case. |
| `ml.lyricsBackdropLight \|\|` as the first term of the `textBackgroundColor` condition (T31) | Light text, controls and status bar icons over the dark backdrop, whatever the background style; animated by the existing spring. It follows what is drawn, not the target: true while the backdrop is at least half opaque (`LyricsBackdrop.lightContent`), so on a light theme the content stays light while the backdrop fades out and turns dark only once the backdrop is mostly gone. |
| `mlScene.immersiveArtwork(...)` | The expanded Immersive artwork layer, above the background and behind the controls. |
| `artworkTransition = mlScene.fullBleedSource(...)` | Classic / Sketch Wave on the FULLSCREEN cover. |
| `mlScene.deckInsets(...)` | Immersive keeps the room of the hidden status bar. |
| `MetroLoopTopBar(...)` and `&& !mlScene.portrait` | MetroLoop top bar; Metrolist's is hidden in the MetroLoop layout. |
| `mlScene.swipe(...)` plus `slideEnabled`, `onSwipeNavigate`, `fill` | Classic / Sketch Wave replace the pane slide. See the note below. |
| `.then(mlScene.cardModifier)`, `mlScene.artworkCard(...)`, `mlScene.cardPlaysCover` | Compact artwork card: bottom fade, song-change transition, hidden with Immersive. |
| `metroLoopTitleTransition(mlScene)` | H5 title slide and fade. |
| `ml.immersiveCapable` in the title `modifier`, `mlScene.titleBlurIn`, `titleStyle`, `titleWeight` | Title measurement for Immersive, blur-in, MetroLoop text styles. |
| `like = mlScene.like(isLiked, toggleDisplayedLike)` inside the `titleActions` call (T21) | The title-row heart while the top bar is not on screen (Immersive, or open lyrics). One tagged line; the call and the host rule (`metroLoopLikeHost`) live in `MetroLoopScene.kt`. |
| `mlScene.titleActions(...)`, `mlScene.codecBadge(...)`, `mlScene.controls(...)`, `mlScene.actionRow(...)`, `mlScene.menuActions(...)` | MetroLoop title-row menu, codec label, transport controls, action row and menu actions. |
| `hostIsPhonePortrait = rememberLyricsPhonePortraitHost()` on the `LyricsViewWithPosition` call, plus its import (T22, `// MetroLoop: lyrics style`) | Tells the lyrics hook this is the portrait phone player (smallest width under 600 dp, not a TV, portrait window). This is the only call that sets it; see the `PlayerLayout.kt` section. |

`ArtworkSwipeBox` (top of the file) keeps about 14 tagged edits inside the gesture code: `slideEnabled` and `onSwipeNavigate` parameters, and the places that skip the pane slide. They cannot move without copying Metrolist's gesture code, so they stay.

Merge notes:

- `MetroLoopScene.swipe(...)` mirrors the condition of Metrolist's compact artwork card (`!usesFullscreenThumbnail && !usesCanvasThumbnail && !artworkBesideTitle && …`) through `artworkTransitionSlotAvailable`. The card's `else if` is upstream's own text, so a change to it upstream merges silently. When that condition changes, change `artworkTransitionSlotAvailable` to match.
- If upstream changes the arguments of a call that a hook wraps (`CrossfadeArtwork` on the card, the `MetroLoopMeshBackground` inputs, `MetroLoopPlayerControls`), the fix is in the hook file, not in PlayerScreen.

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/AppearanceSettingsRegistration.kt` (MetroLoop style, T39)

| Lines | Purpose |
|---|---|
| 363 | Calls `metroLoopStyleGroup(settings, host)` in the Appearance page, non-desktop block. Since T32 the lyrics style and its blur are not in it: they are on the Lyrics page (see `LyricsSettingsRegistration.kt`). |
| 364 | T39 (`// MetroLoop: T39`): calls `metroLoopHomeGroup(settings, host)` beside `metroLoopStyleGroup`; registers the hidden "Home page" group only on Android debug builds. |
| `disableAnimatedArtworkOnMobileData` switch (T36) | The description points at `metroloop_animated_artwork_mobile_data_desc` in `metroloop_strings.xml` instead of upstream's `disable_animated_artwork_on_mobile_data_desc`, which does not mention Canvas videos. One tagged line (`// MetroLoop: Canvas wording`); the title is upstream's. If a merge conflicts here, take upstream's block and re-apply the one line. The upstream string stays in `strings.xml`, unused by this switch. |

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/LyricsSettingsPreview.kt` (T32, lyrics style)

The preview at the top of the Lyrics page follows the chosen lyrics style. Seven tagged lines; the fork side is `ui/metroloop/lyrics/LyricsPreview.kt`.

| Lines | Purpose |
|---|---|
| 58–59 | Imports of `MetroLoopLyricsPreviewNote` and `metroLoopLyricsPreview`. |
| 179–180 | `@Suppress("ktlint")` and `val mlStyle = metroLoopLyricsPreview(...)`: the chosen style's content for the preview (Fluid, with the preview's lyrics and clock, or the playing song's), or null. The call is kept on one line on purpose (`@Suppress("ktlint")`), so a merge shows it as one line. Null for Metrolist, Kinetic, Timeline, unsynced lyrics and any window but the portrait phone. |
| 184 | `MetroLoopLyricsPreviewNote()` under the "Preview" label: one note when the preview cannot show the chosen style (Kinetic and Timeline fill the whole player; any style outside the portrait phone). Draws nothing otherwise. |
| 214–215 | A `when` branch before `else`: `mlStyle != null -> { mlStyle() }` (its closing brace is untagged), so Metrolist's `LyricsView` is not drawn while the style is. |

Merge note: the call passes the preview's own values by position (`useCurrentLyrics`, the lyrics, agents, `provider`, `timingOffsetMs`, `position`, `currentPosition`, `positionReader`, `isPlaying`, `previewPlaying`, `playbackSpeed`, `songId`, `isCasting`, `isBuffering`, `onSeek`, and a lambda that sets `seekPosition`). If upstream renames one, the call stops compiling; pass the new name. The `key(...)` list of the `else` branch is upstream's and was not changed. Do not turn the branch into an early `return@key` inside `else`: a non-local return out of that inline composable block fails dexing for Android (`$$$$$NON_LOCAL_RETURN$$$$$`).

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/LyricsSettingsRegistration.kt` (T22, lyrics style)

Line 66 (T32): `metroLoopLyricsGroup(settings, host)`, the first line of the Lyrics page, registers the "Lyrics" group with the lyrics style choice (`metroloopLyricsStyle`), "Blur unfocused lines" (`metroloopLyricsBlur`) and, only while Timeline is the style, "Timeline colours" (`metroloopTimelineColors`: Album art / App theme, key `metroloop_timeline_colors`, T33). They used to sit in Appearance > MetroLoop style; that group is gone from there, so there is one place, and the settings search (built from the registry) finds them here. The stored keys `metroloop_lyrics_style` and `metroloop_lyrics_blur` did not change. The function is in `MetroLoopSettingsRegistration.kt`; it registers nothing on desktop. `SettingsOrdering.kt` puts the group first.

Up to eight Metrolist rows are locked while a fork lyrics style is **ready** (its renderer has landed) and does not read them: six under Fluid, all eight under Kinetic and Timeline. The lock is **static**: the settings page has no song context, so it cannot know whether the style draws for the song on screen. Metrolist's own view still draws, and still reads these rows, for unsynced, placeholder and loading lyrics, landscape, tablets and the fullscreen sheet. The lock text says so (`isLyricsRowOverridden`, which takes the host's readiness set, so nothing locks while a style is still a stub). Each locked row has the same three tagged lines: a `val xLock = metroLoopRowLock(settings, host, MetroLoopOverriddenRow.LYRICS_…, <its own description>)` before the row, then `description = xLock.description` and `enabled = xLock.enabled` inside it. One import is tagged too. Find them with `git grep -n "MetroLoop: lyrics style" -- shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/LyricsSettingsRegistration.kt`. The lock text is "Not used by the <Style> lyrics style".

| Row id | `MetroLoopOverriddenRow` | Other readers of the value (why it is or is not lockable) |
|---|---|---|
| `lyricsPosition` | `LYRICS_TEXT_POSITION` | `LyricsView`; `LyricsShareDialog` (opened only from the view's selection); the default alignment of `ActiveLyricsLineContent`, which every caller overrides with `activeLyricsTextPosition`. |
| `respectAgentPositioning` | `LYRICS_AGENT_POSITIONING` | `LyricsView` (`assignLineAlignments`); the desktop player menu (desktop has no lock). Live under Fluid. |
| `lyricsAutoScroll` | `LYRICS_AUTO_SCROLL` | `LyricsView` only. Live under Fluid. |
| `lyricsAlwaysShowBackgroundLines` | `LYRICS_BACKGROUND_LINES` | `LyricsView` / `InlineLyricsLine` only. |
| `lyricsLineSpacing` | `LYRICS_LINE_SPACING` | `InlineLyricsLine` only. |
| `lyricsActiveByRealTiming` | `LYRICS_REAL_TIMING` | `LyricsView` only. |
| `lyricsProgressiveBlur` | `LYRICS_PROGRESSIVE_BLUR` | `LyricsView` only. |
| `lyricsPlusLighter` | `LYRICS_PLUS_LIGHTER` | `LyricsView` only. |
| `lyricsAnimation` (never locked) | none | `ActiveLyricsLineContent` (the one-line caption in `PlayerLayout.kt` and `FullscreenPlayer.kt`) and the caption's clock (`rememberCaptionLyricsPositionState`). |
| `lyricsColor` (never locked) | none | `resolveLyricsTextColor`: the caption and `LyricsContrastScrim`. |
| `activeLyricsPosition` (never locked) | none | The caption, in `PlayerLayout.kt`, `FullscreenPlayer.kt` and the desktop player. |

If upstream adds a reader of a locked value outside `LyricsView` (a new caption, a widget), unlock that row. The stored Metrolist values are never written by a lock.

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/PlaybackSettingsRegistration.kt` (Between songs)

| Lines | Purpose |
|---|---|
| 22 | Imports `metroLoopMixesBetweenSongs`. |
| 259 | One call, `metroLoopBetweenSongsRow(settings, host)`, in place of Metrolist's `crossfadeEnabled` switch (that switch block is deleted here; the function re-emits it unchanged on desktop and iOS). |
| 273–275 | Crossfade length: disabled under Automix, with the note "Automix picks the length of each transition." (Automix's planner never reads `crossfadeDuration`). |
| 285 | Gapless (same album): enabled for crossfade or Automix. |

Phase B: `metroLoopBetweenSongsRow` (in `MetroLoopSettingsRegistration.kt`) adds a "Match tempo" switch (`metroloopMatchTempo`) right under the choice, only on Android and only while Automix is the selected choice (`metroLoopShowsMatchTempo`). It is off by default and sits in the Between songs group, so `PlaybackSettingsRegistration.kt` needs no change.

Merge notes: the function and the choice are in `MetroLoopSettingsRegistration.kt`; the row keeps the id `crossfadeEnabled`. If upstream changes the switch's text or behaviour, copy the change into the non-Android branch of `metroLoopBetweenSongsRow`. The Between songs choice used to sit in Appearance > MetroLoop style; that group, its order entry and its string are gone.

### `shared/src/commonMain/kotlin/com/metrolist/shared/ui/settings/SettingsOrdering.kt` (MetroLoop style, T32, T39)

| Lines | Purpose |
|---|---|
| 11–17 | Appearance: the MetroLoop style groups (`metroloopStyle`, `metroloopLayout`, `metroloopBackground`, `metroloopMotion`, `metroloopProgressBar`) and `"metroloopHome"` (`// MetroLoop: T39`, debug Android only) right after `theme`. |
| 31 | Lyrics: `"metroloopLyrics"` first in the page's order, so the lyrics style sits right under the preview (T32, tagged). |

### `shared/src/commonMain/kotlin/com/metrolist/shared/viewmodels/PlayerViewModel.kt` (song-change transition)

| Lines | Purpose |
|---|---|
| 72 | Imports `ManualSkipSignal`. |
| 1121, 1126 | Marks next and previous as manual skips, so the transition does not treat them as a track end. |

### Song marks (T39)

| File | Purpose (`// MetroLoop: T39`) |
|---|---|
| `shared/.../ui/components/Badges.kt`, `ui/menu/SheetMediaMenu.kt`, `ui/screens/ArtistScreen.kt`, `androidApp/.../ui/components/HomeScreenItems.kt` | The heart, library, download and explicit icons take `songBadgeTint(...)` instead of `Color.Unspecified`. It is unspecified while no home style is active and in the player, so both are unchanged. |
| `shared/.../ui/components/SpeedDialGrid.kt` | The marks on a speed dial tile sit on artwork, so they are drawn with `LocalHomeLook` set to null and keep their light colours. |

### `androidApp/src/main/kotlin/com/metrolist/android/playback/`: `AndroidPlaybackPlayer.kt`, `AudioPositionDiagnostics.kt`, `SilenceSkippingSupport.kt`, `TimestampAudioOutput.kt` (Automix B4)

All tagged `// MetroLoop: Automix B4`; all read-only additions, nothing upstream computes changed.

| Hook | Purpose |
|---|---|
| `AndroidPlaybackPlayer`: `AutomixPositionSources`, `automixPositionSources()` with a default | The interface call, and `AutomixPositionSources` as a type alias of the shared `PositionSources` (B4 fix round: the trust test and the engine step that read it are shared and tested). The default reports everything unknown: the nudge does not trust it (it stays off and the slow lock runs as in B3), so other players (fakes, tests) need nothing. |
| `TimestampAudioOutput.positionSource` | Set in `getPositionUs()`: `timestamp` when the AudioTrack timestamp clock gave the position, `fallback` when Media3's own position was used, `paused` while not playing. The position returned is unchanged. |
| `AudioPositionDiagnostics`: `ActiveOutput.timestampOutput`, `positionSource`, `outputLatencyMs`, `routeType` | The timestamp output is kept next to the wrapped one so its source can be read; the latency is the hidden `AudioTrack.getLatency()` the diagnostics already call (null when blocked). |
| `SilenceSkippingSupport.positionSource`, `outputLatencyMs`, `outputRouteType` | Pass-throughs to the player's own `AudioPositionDiagnostics` (each player has its own, built by `createPlayer`). |

## Untagged changes (found by diff)

Some of these carry no `// MetroLoop:` tag, so grep alone will miss them. Verify them with `git diff upstream/main...HEAD --stat`.

| File | Where | Change |
|---|---|---|
| `androidApp/src/main/kotlin/com/metrolist/android/playback/SongDownloadManager.kt` | 65, 323, 558–566 | Automix: an `onDownloaded` listener (default no-op), called after a download is stored and not cancelled, through `notifyDownloaded`, which logs and swallows a listener failure so it never fails the download. `AppModule.kt` passes the Automix analysis scheduler. |
| `androidApp/build.gradle.kts` | `import java.util.Properties`; the `branding` block (`brand(key)`) | T19: reads `metroloop.properties`. Followed by the `sharedAppName` check (`app_name` equals `displayName`, parsed with the DOM parser, so attribute order does not matter) and the `iconResource` existence check. Line numbers are left out on purpose: they move with every upstream edit, so search for these names. |
| `androidApp/build.gradle.kts` | `applicationId = brand("appId")` | The value is `com.metroloop.music`, from `metroloop.properties`. Tagged. |
| `androidApp/build.gradle.kts` | `buildConfigField("String", "RELEASE_APK_NAME", ...)` and `manifestPlaceholders["appIcon"]` | The updater's asset name and the launcher icon placeholder. Tagged. |
| `androidApp/build.gradle.kts` | `manifestPlaceholders["appLabel"]` in `release` and `debug` | `displayName` and `displayName + " Debug"`. |
| `androidApp/build.gradle.kts` | `versionCode = 157` and the `check(... versionCodeFloor ...)` after the `android { }` block | `versionCode` only ever goes up: the build fails below `versionCodeFloor` in `metroloop.properties`, and the release workflow fails unless it is above every earlier release's code (see ci.md, Versioning). On an upstream conflict keep the higher number. |
| `gradle.properties` | `appVersion` | `0.1.0`, MetroLoop's own version. On an upstream conflict keep ours. |
| `androidApp/src/main/AndroidManifest.xml` | `<application android:icon>` and the four `activity-alias` entries that used `@mipmap/ic_launcher` (`.MainActivityOriginal`, `.MainActivityDynamicBg`, `.MainActivityDefault`, `.MainActivityDynamic`) | `android:icon="${appIcon}"`, from `metroloop.properties`. The themed alternatives in the icon picker keep their own icons. After an upstream merge, check that no alias went back to `@mipmap/ic_launcher`. |
| `androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt` | `PREFERRED_APK_NAMES`, `GitHubRelease.versionCode`, `isNewerThanInstalled`, the release sort | Tagged. `BuildConfig.RELEASE_APK_NAME` is first in `PREFERRED_APK_NAMES`. A release is newer when its versionCode (read from the release body marker `<!-- metroloop-version-code: N -->`) is higher than `BuildConfig.VERSION_CODE`; the decision is in the fork-only `shared/.../update/MetroLoopUpdatePolicy.kt` and falls back to the version name when a release has no marker. |
| `shared/src/commonMain/composeResources/values/strings.xml` | 11 | `app_name` = MetroLoop. |
| `androidApp/src/main/kotlin/com/metrolist/android/update/AppUpdateManager.kt` | 133–134 | Release and nightly URLs point at `LoopRook/MetroLoop`. |
| `desktopApp/src/jvmMain/kotlin/com/metrolist/desktop/update/DesktopUpdateManager.kt` | 42 | `API_BASE` points at `LoopRook/MetroLoop`. |
| `shared/src/commonMain/kotlin/com/metrolist/shared/update/LatestRelease.kt` | 8 | `LATEST_RELEASE_URL` points at `LoopRook/MetroLoop`. |
| `shared/src/commonMain/kotlin/com/metrolist/shared/ui/mobile/MobilePlayerPlatform.kt` | 111 | Adds the no-op `hideStatusBars` parameter (T14b). |
| `shared/src/commonMain/kotlin/com/metrolist/shared/ui/player/FullscreenArtworkBleed.kt` | 155–156, 212–213, 330–345 | `sharpLayer` and `measureContrast` parameters, so the Sketch Wave effect moves the sharp cover only (T14a). |

Fork-only files (no tags needed, take ours on conflict): everything under `shared/src/*/kotlin/com/metrolist/shared/ui/metroloop/`, `settings/MetroLoopSettingEnums.kt`, `constants/MetroLoopPreferenceKeys.kt`, `ui/settings/MetroLoopSettingsRegistration.kt`, `ui/settings/MetroLoopHomeSettingsRegistration.kt`, `playback/automix/PlannedMixWindow.kt`, and `composeResources/values/metroloop_strings.xml`, `metroloop.properties` (the branding config) and `update/MetroLoopUpdatePolicy.kt`.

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
powershell -NoProfile -File C:\dev\scripts\gradle-locked.ps1 -WorkDir <dir> -LogName <name> -GradleArgs ":shared:desktopTest --rerun --tests com.metrolist.shared.ui.metroloop.* --tests com.metrolist.shared.settings.MetroLoop* --tests com.metrolist.shared.update.MetroLoop* :shared:ktlintCheck :androidApp:ktlintCheck :androidApp:assembleDebug :desktopApp:compileKotlinJvm"
```

`<dir>` is the worktree and `<name>` the log name for that run.

Known Windows-only failures, unrelated to MetroLoop code: `CredentialPersistenceTest`, `LegacyDownloadImportTest` and `LegacyPlaylistCoverRecoveryTest`. Check they are the only failures before treating the gate as passed.

## Names versus stored data (T19)

The `Obsidian*` identifiers were renamed to `MetroLoop*` or plain names (`ResolvedStyle`, `PlayerTopBar`, `SQUIGGLY`, `LINEAR_GLOW`). Stored data did not move:

- The style options are stored as **enum ordinals** (`putInt`) under fixed key strings (`metroloop_player_layout` and the rest in `MetroLoopPreferenceKeys.kt`). Backups carry the key, the type and the ordinal as text, never a name. So renaming a constant changes nothing on disk, and the enums must keep their order: `MetroLoopPlayerLayout` AUTO, METROLIST, METROLOOP; `ProgressBarStyle` AUTO, METROLIST, SQUIGGLY, LINEAR_GLOW; `MetroLoopToggle` AUTO, ON, OFF.
- The old master switch key keeps its string, `metroloop_obsidian_master`, because installs and backups made before T19 carry it. Only the Kotlin names changed (`MetroLoopLegacyMasterKey`, `metroLoopLegacyMaster`).
- `MetroLoopStoredValuesTest` pins the stored values the T19 brief described (layout 2, transition 3, progress 3, toggles 1), covers progress 2 (the value the phone's DataStore actually had) and the order above.
- Provenance comments ("Effect design after Obsidian Music v3.5.1 by Varun…") and `NOTICE.md` still name Obsidian on purpose.
