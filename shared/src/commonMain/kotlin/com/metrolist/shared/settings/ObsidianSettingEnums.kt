/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): settings model.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.settings

// AUTO is legacy: it followed the old master switch and is converted to an explicit value on first read (MetroLoopStyle.kt),
// never offered in the UI and never written. It stays so stored ordinals keep their meaning. Never reorder.

enum class ObsidianPlayerLayout { AUTO, METROLIST, OBSIDIAN }

enum class SongTransitionStyle { AUTO, METROLIST, CLASSIC, SKETCH_WAVE }

// METROLIST means the existing sliderStyle setting applies.
// OBSIDIAN_LINEAR is appended (ordinal 3) so stored ordinals keep their meaning.
enum class ProgressBarStyle { AUTO, METROLIST, OBSIDIAN_SQUIGGLY, OBSIDIAN_LINEAR }

enum class ObsidianToggle { AUTO, ON, OFF }
