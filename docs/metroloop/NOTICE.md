# MetroLoop notices and provenance

MetroLoop is a fork of [Metrolist](https://github.com/MetrolistGroup/Metrolist). MetroLoop is licensed under **GPL-3.0**, the same licence as Metrolist. The full text is in [LICENSE](../../LICENSE).

## Obsidian Music

The player look and motion in MetroLoop are modelled on **Obsidian Music v3.5.1 by Varun** (github.com/Varun7009).

**Licence status.** The Obsidian Music repository labels itself Apache-2.0, but the release is a closed-source APK, and that APK bundles code under GPL and AGPL licences (its lyrics renderer is AGPL-3.0). The Apache-2.0 label therefore cannot be relied on for the released build, and no source under that label is available to check. A source request is open as [Varun7009/Obsidian-Music#62](https://github.com/Varun7009/Obsidian-Music/issues/62). MetroLoop ships no Obsidian file: the components below were rebuilt in Kotlin from recorded parameters, except the Sketch Wave and Prism shaders, which are ports of the AGSL recovered from the released APK, and the three warp lines of the Live Background shader, which reproduce Obsidian's expressions. If Obsidian's source is released under a licence compatible with GPL-3.0, this notice will be updated with the exact terms and attribution.

## Components

`S/` is `shared/src/commonMain/kotlin/com/metrolist/shared/`.

| Component | Modelled on | What was reused |
|---|---|---|
| `S/ui/metroloop/ResolvedStyle.kt` | Obsidian's player style settings | Re-implemented from recorded parameters; no source copied. |
| `S/ui/metroloop/MetroLoopMotionTokens.kt` | Obsidian `theme/AnimationTokens.kt`, `theme/Motion.kt` and the player screen | Spring and tween constants (damping, stiffness, durations, curves) recovered from those files; no source copied. |
| `S/ui/metroloop/title/MetroLoopTitleTransition.kt` | title and artist entrance | Re-implemented; recovered durations and slide distances. |
| `S/ui/metroloop/transition/ArtworkChangeSource.kt` | song-change driver selection | Re-implemented; no source copied. |
| `S/ui/metroloop/transition/ArtworkSwipePolicy.kt` | song-change and swipe policy | Re-implemented; no source copied. |
| `S/ui/metroloop/transition/ClassicTransition.kt` | the Classic song-change transition | Re-implemented; no source copied. |
| `S/ui/metroloop/transition/MetroLoopArtworkTransition.kt` | song-change artwork transition | Re-implemented; no source copied. |
| `S/ui/metroloop/transition/SketchWaveTimeline.kt` | Sketch Wave stage timeline | Re-implemented; stage boundaries and curves reused. |
| `S/ui/metroloop/transition/SketchWaveShaderSource.kt` | Obsidian's AGSL `shader04`, recovered by decompiling the APK | Ported: the equations, constants and statement order follow the original; identifiers were renamed and the code split into helpers and adapted for MetroLoop. |
| `S/ui/metroloop/transition/SketchEffects.kt` (+ `.android.kt`, `.skiko.kt`) | platform plumbing for the ported shaders | expect/actual only; the AGSL comes from the file above. |
| `S/ui/metroloop/transition/SketchWaveCompat.kt` | Sketch Wave fallback wipe below API 33 | Re-implemented from recorded parameters; no source copied. |
| `S/ui/metroloop/motion/BlurIn.kt` | text blur-in | Re-implemented; no source copied. |
| `S/ui/metroloop/motion/PressSquish.kt` | press squish | Re-implemented; no source copied. |
| `S/ui/metroloop/morph/MetroLoopSheetMotion.kt` | mini to full player morph | Re-implemented; spring constants (0.86 / 295) and the release thresholds reused. |
| `S/ui/metroloop/morph/PrismShaderSource.kt` | Obsidian's AGSL `shader03`, recovered by decompiling the APK | Ported: the equations, constants and statement order follow the original; identifiers renamed and code split into helpers. |
| `S/ui/metroloop/morph/PrismOverlay.kt` (+ `.android.kt`, `.skiko.kt`) | platform plumbing for the ported shaders | expect/actual only; the AGSL comes from the file above. |
| `S/ui/metroloop/slider/MetroLoopLinearTrack.kt` | linear glowing progress bar and mix marker | Re-implemented; geometry and glow parameters reused. The mix marker span comes from `PlannedMixWindow`. |
| `S/ui/metroloop/slider/MetroLoopSquigglyTrack.kt` | squiggly progress bar | Re-implemented; sine parameters reused. |
| `S/ui/metroloop/slider/GlowLine.kt` (+ `.android.kt`, `.skiko.kt`) | blurred glow strokes of the linear bar | Re-implemented; radii and alphas reused. |
| `S/ui/metroloop/layout/MetroLoopLayoutPlan.kt` | player layout | Re-implemented; no source copied. |
| `S/ui/metroloop/layout/MetroLoopPlayerChrome.kt` | player layout (top bar, controls, action row, codec badge) | Re-implemented over Metrolist's player; the visual design was the reference. |
| `S/ui/metroloop/background/MetroLoopMeshBackground.kt` | Live Background | Re-implemented; no source copied. |
| `S/ui/metroloop/background/MetroLoopMeshShaderSource.kt` | Obsidian's `FLUID_SHADER` (shader01) | Math after Obsidian: the three sinusoidal warp lines reproduce Obsidian's expressions with the same constants (amplitudes 0.4 / 0.4 / 0.2, time speeds 0.3 / 0.4 / 0.2, spatial frequencies 2.0 / 2.5 / 1.5, the third warp x-only and a cosine). The rest of the AGSL is written for MetroLoop. |
| `S/ui/metroloop/background/MetroLoopMeshEffect.kt` (+ `.android.kt`, `.skiko.kt`) | platform plumbing for the mesh shader | expect/actual only; the AGSL comes from the file above. |
| `S/ui/metroloop/background/MetroLoopMeshPalette.kt` | four-colour mesh palette container | Re-implemented; no source copied. |
| `S/ui/metroloop/background/MeshColorSelection.kt` | Obsidian's palette selection thresholds (androidx Palette, 32 colours, no filters) | Thresholds reused from the recorded parameters; no source copied. MetroLoop feeds it from `MeshQuantizer` so the choice is identical on every platform. |
| `S/ui/metroloop/background/MeshQuantizer.kt` | median-cut colour quantiser, the published technique androidx Palette uses (Apache-2.0) | Written from the technique, not copied. |
| `S/ui/metroloop/background/MeshArtworkPalette.kt` | artwork to palette cache | Re-implemented; no source copied. |
| `S/ui/metroloop/background/MeshAnimationGate.kt` | mesh run gate and frame clock | Re-implemented; no source copied. |
| `S/ui/metroloop/background/MeshFallbackGeometry.kt` | fallback circles where no shader runs | Re-implemented; no source copied. |
| `S/ui/metroloop/immersive/MetroLoopImmersive.kt` | Immersive Player Mode behaviour | Re-implemented; no source copied. |
| `S/ui/metroloop/immersive/MetroLoopImmersiveArtwork.kt` | Immersive Player Mode artwork | Re-implemented; no source copied. |
| `S/ui/metroloop/immersive/MetroLoopImmersiveGeometry.kt` | Immersive artwork geometry | Numbers reused (fade stops, 36 dp overlap, 32 dp card radius, `H - nav - 296 dp`); no source copied. |
| `S/ui/metroloop/immersive/MetroLoopImmersiveState.kt` | expand/collapse state machine | Re-implemented; debounce and idle delays reused. |
| `S/ui/metroloop/immersive/FullBleedTransitionGate.kt` | song-change transition on the full-bleed cover | Re-implemented; no source copied. |
| `S/ui/metroloop/immersive/MetroLoopFullBleedArtworkTransition.kt` | the same transition on the expanded artwork | Re-implemented; no source copied. |
| `S/constants/MetroLoopPreferenceKeys.kt` | MetroLoop only (fork preference keys) | Nothing from Obsidian. |
| `S/settings/MetroLoopSettingEnums.kt` | Obsidian style settings model | Re-implemented; no source copied. |
| `S/ui/settings/MetroLoopSettingsRegistration.kt` | Obsidian style settings UI | Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/MetroLoopLyricsHost.kt`, `LyricsHostGate.kt`, `LyricsStyleTraits.kt` (T22) | the lyrics style choice (Fluid, Kinetic, Timeline) | Re-implemented from recorded behaviour; no source copied. |
| `S/playback/automix/PlannedMixWindow.kt` (T12) | the transition window Obsidian shows on the progress bar | Window semantics re-implemented from recorded behaviour; no source copied. |

## Automix analysis

Obsidian's "analysis" is synthesised from a hash of the track id; there is no audio analysis in the APK to learn from. MetroLoop's analysis core is therefore built from published algorithms: the librosa documentation (ISC licence, https://librosa.org), the papers cited in each file header, and Krumhansl's published key profiles. No librosa, qm-dsp, Mixxx, aubio or Obsidian source is copied. qm-dsp (GPL-2.0-or-later, compatible with GPL-3.0) stays the documented fallback reference if the beat tracker proves weak on real music; if its code is ever ported, this table must say so. Everything here is pure Kotlin in `commonMain` (the java.io folder in `jvmSharedMain`).

| Component | Based on | What was reused |
|---|---|---|
| `S/playback/automix/TrackAnalysis.kt` | the field set recorded from Obsidian's `TrackAnalysis` | Field names and the mix candidate vocabulary (`outro_start`, `energy_cliff`, `content_end`, `intro_drop`, `main_drop`, `pickup`, `phrase`); no source copied. |
| `S/playback/automix/AnalysisStore.kt`, `Sha1.kt`, `jvmSharedMain/.../FileAnalysisDirectory.kt` | Obsidian's analysis cache behaviour | One JSON file per track, atomic writes, small memory LRU, pruning by age, 5 s duration check; re-implemented, no source copied. SHA-1 is written from FIPS 180-4. |
| `S/playback/automix/dsp/Fft.kt` | Cooley and Tukey (1965); Sorensen et al. (1987) | Textbook radix-2 FFT with the real-input packing; no source copied. |
| `S/playback/automix/dsp/Stft.kt` | `librosa.stft` conventions (ISC) | Centred frames and periodic Hann window; written from the definition. |
| `S/playback/automix/dsp/Resampler.kt` | Crochiere and Rabiner (1983); Kaiser (1974) | Polyphase FIR resampler with a Kaiser-windowed sinc, plus a 2:1 half-band mode (transition band centred on the new Nyquist; zero taps skipped). The half-band mode deliberately lets 100% to 120% of the new Nyquist fold into 80% to 100% of it; the onset mel bank stops at 80%, so the fold is never measured. Written from the references. |
| `S/playback/automix/dsp/MelBank.kt` | Slaney, Auditory Toolbox (1998); `librosa.filters.mel` (ISC) | Slaney mel scale and area normalisation; re-derived, no source copied. |
| `S/playback/automix/analysis/OnsetEnvelope.kt` | spectral flux (Masri 1996; Bello et al. 2005); `librosa.onset.onset_strength` (ISC) | Mean over mel bands of the half-wave rectified log-power difference; written from the definition. |
| `S/playback/automix/analysis/TempoEstimator.kt` | Ellis, "Beat Tracking by Dynamic Programming" (2007); `librosa.beat.tempo` (ISC) | Autocorrelation with a log-normal prior at 120 BPM; the Fourier refinement is original. No source copied. |
| `S/playback/automix/analysis/BeatTracker.kt` | Ellis (2007); `librosa.beat.beat_track` (ISC) | The dynamic-programming recursion and tail rule; the attack refinement, grid fit and confidence are original. No source copied. qm-dsp TempoTrackV2 is not used. |
| `S/playback/automix/analysis/DownbeatPicker.kt` | Goto and Muraoka (1999); Davies and Plumbley (2006) | Bar phase from bass onset and harmonic change at beats; written from the ideas. |
| `S/playback/automix/analysis/EnergyCurves.kt` | RMS level (textbook); the 0.5 s curve schema recorded from Obsidian | Re-implemented; Obsidian synthesises the values, MetroLoop measures them. |
| `S/playback/automix/analysis/Structure.kt` | the audible-range (10% of the 85th-percentile level) and 0.7 x mean energy rules recorded from Obsidian | The two thresholds reused; the bar-level reading, phrase snapping and code are original. |
| `S/playback/automix/analysis/MixCandidates.kt` | the candidate type names recorded from Obsidian | Names reused; detection and scoring are original. |
| `S/playback/automix/analysis/KeyDetector.kt` | Krumhansl and Schmuckler key finding; Krumhansl-Kessler (1982) profiles (published data) | The 24-profile correlation; chroma by plain semitone banding over C2-B6. Mixxx and qm-dsp key detectors (GPL-2.0-or-later) were not copied. |
| `S/playback/automix/AutomixPlanner.kt` (A6) | the planner branches, fade table, 25% cue limit, candidate weights and alignment tolerances recorded from Obsidian's `AutomixPlanner` and `TransitionPlannerKt` | Parameters and rule order read from the decompiled planner and re-implemented in new Kotlin. The helper names `incomingCuePoint`, `capIncomingSkip` and `alignedStart` are kept from the decompiled planner for traceability; the bodies are new and no Obsidian source is copied. Where the decompilation was unclear, or the rule needs vocal or tempo-matching data, the rule is simplified or omitted (see `reports/automix-a6.md`). |
| `S/playback/automix/PlannerConstants.kt`, `AutomixPlan.kt` (A6) | the constants and plan fields recorded from Obsidian, including its 0.8 / 1.6 FILTER gain exponents | Numbers and field names only. The plain sin/cos equal-power pair is textbook; the 0.8 / 1.6 exponents are Obsidian's parameters (its advanced mode) and are attributed to it. No source copied. |

## Lyric styles (core and fonts)

The lyric styles (Fluid, Kinetic and Timeline) are modelled on the Obsidian Music v3.5.1 styles of the same look. The shared core comes first, then each style's rows. `S/ui/metroloop/lyrics/core/` is `shared/src/commonMain/kotlin/com/metrolist/shared/ui/metroloop/lyrics/core/` (`.jvm.kt` is in `jvmSharedMain`, `.ios.kt` in `iosMain`).

Where Obsidian fakes a behaviour, MetroLoop does not copy it: Obsidian invents per-word timings for plain-LRC lines and wipes them as if sung, and MetroLoop keeps a line-synced line line-synced. Nothing from Spicy Lyrics (AGPL-3.0) is used.

| Component | Modelled on | What was reused |
|---|---|---|
| `S/ui/metroloop/lyrics/core/LyricsRenderModel.kt`, `LyricsRowBuilder.kt` | the lyric row list and gap rows of Obsidian's styles | The 4000 ms gap threshold, the line-only duration guess (320 ms per word plus 40 ms per character, 1500 to 4500 ms), duet lanes and backing vocals as behaviours. One shared builder replaces Obsidian's per-style gap thresholds. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/core/EstimatedWordTiming.kt` | Obsidian's Kinetic and Timeline word splitters | The weights (visual width; acoustic: vowel groups times 3, plus length 1 to 16, plus 4), the 90 ms floor and the 120 ms per word budget. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/core/ScriptProfile.kt`, `UnspacedSegmenter.kt` (+ `.jvm.kt`, `.ios.kt`) | Obsidian's script classes and `BreakIterator` use | The Unicode ranges and the width weights (1.85, 1.32, 1), as numbers; the system word-break service on Android and desktop. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/core/LineFalloff.kt`, `LyricsMotionTokens.kt` | the alpha, blur and scale falloff and the motion curves of the Apple-style and Kinetic lyric views | Tables and cubic-bezier numbers (which are plain numbers) and durations. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/core/LyricsTypeface.kt` | Obsidian's SF Pro Display typeface | Not reused. SF Pro cannot be embedded under Apple's font licence, so the file loads Inter. |
| `S/ui/metroloop/lyrics/FluidLyricsView.kt`, `FluidLineItem.kt`, `FluidGapRow.kt`, `FluidBackingVocals.kt`, `FluidScroll.kt`, `FluidFocus.kt`, `FluidSpec.kt`, `FluidText.kt` (T25) | the Fluid lyrics style (Obsidian's default list style) | The layout, the falloff steps, the instrumental dots, the backing-vocal window, the duet lanes and the scroll lead as recorded numbers and behaviour. The word wipe is Metrolist's own (`WordLevelLyrics`). The system sans-serif is used, not SF Pro. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/timeline/*.kt` (planner, interpolator, world layout, camera, metrics, palette) | the Timeline lyric style of Obsidian | The recorded numbers only: the 4000 ms instrumental threshold, three dot words, the 1800 ms and 1600 ms connector rules, the 0.72 word fraction, the instrumental window, the four layout presets, 96 and 118 dp node widths, the camera follow shares (0.04, 0.62, 0.45 to 0.88) and the palette scoring and hue separations. Re-implemented; no Obsidian source copied. The connector ring path, the camera follower and the wash tint follow the original's recorded rules; long-line cutting and per-phrase reading direction are new design. |
| `S/ui/metroloop/lyrics/TimelineLyricsView.kt`, `S/ui/metroloop/lyrics/timeline/TimelineStage.kt`, `TimelineRibbonCanvas.kt`, `TimelineWordLayer.kt`, `TimelineBackdrop.kt`, `TimelineViewMath.kt`, `TimelineBuild.kt` (T29) | the Timeline lyric style of Obsidian (the view) | The recorded look and motion as numbers and behaviour: full-colour tracks and connectors revealed phrase by phrase with a comet, the pale sung trail, a dot per word with its 4.5x halo, sung fill, last-word swell and instrumental pulse, the current word ExtraBold white and the others tinted, the word glow pass, the reveal cascade, focus scales, the exponential camera, the edge fade, and the backdrop (base, then the artwork, 38 px blur at 72% when the lyrics-blur setting is on, then the three-stop wash and one halo). Inter stands in for SF Pro. Re-implemented; no Obsidian source copied. The frame clock, the line-only marker, the browse gesture (it returns as Kinetic does, after 4.5 s), the limited per-frame word pass and the values listed as chosen in the T29 report are new design. |
| `S/ui/metroloop/lyrics/kinetic/KineticPlanner.kt`, `KineticModels.kt`, `KineticTimeline.kt`, `KineticProgress.kt`, `KineticScroll.kt` | the Kinetic planner and stage of Obsidian | The recorded rules as behaviours: row breaking (10 to 28 cells, 4 or 5 words), the four word roles, the connector word list, capitals for Latin only, instrumental blocks, the 460 to 600 ms scroll lead, and the word progress and cursor timings. Where a rule looked odd it was changed and the code says so. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/kinetic/KineticMetrics.kt`, `KineticPalette.kt` | Obsidian Kinetic layout presets and accent colours | The four preset tables and the disc size rule as numbers, and the colour thresholds (saturation and lightness ranges, 4.5 contrast, 720 ms). The colours come from MetroLoop's own mesh colour choice. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/KineticLyricsView.kt`, `S/ui/metroloop/lyrics/kinetic/KineticStageList.kt`, `KineticBlockView.kt`, `KineticBlockLayout.kt`, `KineticDisc.kt`, `KineticViewRules.kt` (T27) | the Kinetic lyrics view of Obsidian (stage, word looks, cursor, artwork disc, instrumental bars, resume after browsing) | The recorded numbers and behaviours: the falloff steps, the 460 to 600 ms scroll with a four-step 0.085 cascade, the per-word 0.95 to 1.02 pop, the boxed fill, the outline colour, the 7 to 52 dp cursor, the disc (size rule, 12 degrees a second, the soft mask stops), five instrumental bars on a 1600 ms period, and the 4.5 s return after a drag. The fix round took the anchor (the middle of the free height), centred rows, the per-word pop, box and block padding, cursor, edge fade, instrumental row, halo, wash and disc tint from the recording too; `KineticViewSpecTest` pins each with its place in the recording. The stage list's internals were not recovered, so its structure and the block spacing are new design. Inter (OFL) replaces SF Pro. Re-implemented; no source copied. |
| `S/ui/metroloop/lyrics/LyricsBackdrop.kt` (T31) | the full-screen lyrics backdrops of Obsidian's Kinetic and Timeline views (how they open over the player) | The recorded numbers only: the open spring, the Kinetic backdrop fully drawn at 48% of the open progress, the disc fading in from 52% over 26%, the wash centre kept between 15% and 85% of the height, each Timeline wash and halo stop scaled by the open progress and nothing drawn at or below 0.004, and the system bar edge shadows. Re-implemented; no Obsidian source copied. The gap hold, the style swap, the covered threshold and the light-content threshold are new design. |
| `S/ui/metroloop/lyrics/LyricsPreview.kt` (T32) | nothing in Obsidian (its settings have no lyrics preview) | New design: the Lyrics settings preview draws the Fluid style with the preview's own clock, and says why Kinetic and Timeline (full-screen styles) keep Metrolist's preview. |

### Inter (typeface)

| Item | Detail |
|---|---|
| Font | Inter 4.1 (Inter Project Authors, https://github.com/rsms/inter), release `Inter-4.1.zip`, static `extras/ttf` Regular, Medium, SemiBold, Bold, ExtraBold and Black |
| Licence | SIL Open Font License 1.1, copyright (c) 2016 The Inter Project Authors. The licence has no Reserved Font Name. The text is in `shared/src/commonMain/composeResources/files/licenses/inter/OFL.txt` |
| Files | `shared/src/commonMain/composeResources/font/inter_regular.ttf`, `inter_medium.ttf`, `inter_semibold.ttf`, `inter_bold.ttf`, `inter_extrabold.ttf`, `inter_black.ttf` |
| Changes | Cut down to Latin (Basic Latin, Latin-1, Latin Extended-A, some Vietnamese, general punctuation, euro, trademark, arrows) with fontTools `pyftsubset`, hinting removed, layout features kern, liga, ccmp, locl, mark, mkmk and case kept, name records kept. The font names inside the files are unchanged. This is a modified version under OFL section 3, and it is not sold on its own |
| Use | `rememberInterFontFamily()` and `rememberLyricsFontFamily()` in `LyricsTypeface.kt`, weights 400 to 900, in the Kinetic and Timeline styles. A line is set in Inter only when every letter is in the subset (`LyricsTypeRules.faceFor`). Any other line (CJK, Hangul, Indic, Thai, Arabic, Hebrew, and also Cyrillic or Greek) is set in the platform sans-serif at ExtraBold, or Bold for CJK and Hangul, so a line never mixes Inter with a fallback face. The Timeline style sets both faces at its recorded Normal weight, and the word being sung at ExtraBold |

No Haze, Kawarp, Spicy Lyrics, compose-cupertino or SF Pro code or assets are bundled. Blur goes through Compose's own blur and Metrolist's `BlurCompat`. Icons come from Material Symbols, except the equaliser glyph on Kinetic's resume pill, which is five bars drawn in code (`KineticStageList.kt`). Fonts follow the app setting, except in the lyric styles: Kinetic and Timeline use the bundled Inter subset for Latin text, and Fluid uses the platform sans-serif.
