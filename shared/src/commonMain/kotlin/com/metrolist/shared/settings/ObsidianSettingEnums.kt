/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): settings model.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.settings

// AUTO follows the master "Obsidian style" switch. Portable settings store the ordinal, so never reorder.

enum class ObsidianPlayerLayout { AUTO, METROLIST, OBSIDIAN }

enum class SongTransitionStyle { AUTO, METROLIST, CLASSIC, SKETCH_WAVE }

// METROLIST means the existing sliderStyle setting applies.
enum class ProgressBarStyle { AUTO, METROLIST, OBSIDIAN_SQUIGGLY }

enum class ObsidianToggle { AUTO, ON, OFF }
