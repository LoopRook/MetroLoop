/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): settings model.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.settings

// AUTO is legacy: it followed the old master switch and is converted to an explicit value on first read (MetroLoopStyle.kt),
// never offered in the UI and never written. It stays so stored ordinals keep their meaning. Never reorder.

enum class MetroLoopPlayerLayout { AUTO, METROLIST, METROLOOP }

enum class SongTransitionStyle { AUTO, METROLIST, CLASSIC, SKETCH_WAVE }

// METROLIST means the existing sliderStyle setting applies.
// LINEAR_GLOW is appended (ordinal 3) so stored ordinals keep their meaning.
enum class ProgressBarStyle { AUTO, METROLIST, SQUIGGLY, LINEAR_GLOW }

enum class MetroLoopToggle { AUTO, ON, OFF }

// The lyrics style is a standalone option outside the presets (T22). METROLIST is Metrolist's own lyrics view, unchanged.
// Stored as the ordinal under metroloop_lyrics_style: append only, never reorder.
enum class MetroLoopLyricsStyle { METROLIST, FLUID, TIMELINE, KINETIC }

// Where the Timeline lyrics style takes its ribbon, word-tint and halo colours: the artwork (default), the app's colour scheme
// as the app shows it, the same scheme made vivid and spread apart (what APP_THEME did in T33; T38), or one picked colour (T38).
// Stored as the ordinal under metroloop_timeline_colors: append only, never reorder.
enum class TimelineColorSource { ALBUM_ART, APP_THEME, BRIGHT, ONE_COLOR }

// The home styles (T39): the two hidden looks, or Metrolist's own. Stored as the ordinal under metroloop_home_style:
// append only, never reorder. The visible names "Bold" and "Depth" are placeholders for HOME_A and HOME_B.
enum class HomeStyle { METROLIST, HOME_A, HOME_B }

// Where a home style takes its page colours from, stored under metroloop_home_theme_a and metroloop_home_theme_b:
// append only, never reorder. CUSTOM is the only one that reads the style's own background or wall colour.
enum class HomeThemeChoice { LIGHT, DARK, FROM_COVER, SYSTEM, CUSTOM }

// Style A's lettering colour, under metroloop_home_lettering_a: append only, never reorder.
enum class HomeLettering { PLAIN, FROM_COVER, OWN }

// Home bottom bar shape, under metroloop_home_bar_shape: append only, never reorder.
enum class HomeBarShape { FLOATING, EDGE }

// Home bottom bar material, under metroloop_home_bar_material_a and metroloop_home_bar_material_b:
// append only, never reorder.
enum class HomeBarMaterial { FROSTED, ACRYLIC, MICA, SOLID }

// What the home tabs do on an opened page (T42), under metroloop_home_opened_tabs: append only, never reorder.
// SHRINK_NOW folds them as the page opens, STAY keeps them, SHRINK_ON_SCROLL waits for the first scroll and HIDE never
// shows them on an opened page.
enum class OpenedPageTabs { SHRINK_NOW, STAY, SHRINK_ON_SCROLL, HIDE }

// Style B's top buttons (T49), under metroloop_home_top_buttons_b: append only, never reorder.
enum class HomeTopButtons { WITH_NAMES, ICONS_ONLY }

// Style B's Your Mix look (T49), under metroloop_home_mix_look_b: append only, never reorder.
enum class HomeMixLook { NAMES, FLOATING, CUBES }

// Style B's cube sides (T49), under metroloop_home_cube_sides_b: append only, never reorder.
enum class HomeCubeSides { ACRYLIC, PLAIN, COVER_ART }

// Where style A puts the Music/Podcasts choice (T59), under metroloop_home_podcasts_a: append only, never reorder.
// SWITCH_AT_TOP draws a switch in the page's top row; BUTTON_IN_BAR uses the bottom bar's side button, as style B does.
enum class HomeAPodcasts { SWITCH_AT_TOP, BUTTON_IN_BAR }
