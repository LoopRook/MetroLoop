/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Which release counts as newer than the installed build. Pure logic, no UI.
 */

package com.metrolist.shared.update

/**
 * The versionCode of a MetroLoop release, written into the release body by metroloop-release.yml as
 * `<!-- metroloop-version-code: 157 -->`. GitHub's release JSON has no field for it, so the body carries it.
 * Null for a release without the marker (not built by that workflow).
 */
fun parseReleaseVersionCode(body: String?): Int? {
    if (body == null) return null
    val match = Regex("""metroloop-version-code:\s*(\d+)""").find(body) ?: return null
    return match.groupValues[1].toIntOrNull()
}

/**
 * True when a release should be offered over the installed build.
 *
 * The versionCode decides when the release has one, because it is the number Android itself compares and it only goes
 * up. MetroLoop's own version name restarted at 0.1.0 while the build it replaced was 14.1.0, so comparing names
 * would hide every MetroLoop release from an install made before the rebrand. A release without a versionCode falls
 * back to comparing version names, which is the behaviour Metrolist's updater has always had.
 */
fun isNewerRelease(
    releaseVersion: String,
    releaseVersionCode: Int?,
    installedVersion: String,
    installedVersionCode: Int,
): Boolean {
    if (releaseVersionCode != null) return releaseVersionCode > installedVersionCode
    val release = ReleaseVersion.parse(releaseVersion) ?: return false
    val installed = ReleaseVersion.parse(installedVersion) ?: return false
    return release > installed
}

/** Orders releases newest first when sorted with this comparator on (right, left): by versionCode if both have one. */
fun compareReleases(
    leftVersion: String,
    leftVersionCode: Int?,
    rightVersion: String,
    rightVersionCode: Int?,
): Int {
    if (leftVersionCode != null && rightVersionCode != null) return leftVersionCode.compareTo(rightVersionCode)
    val left = ReleaseVersion.parse(leftVersion) ?: return 0
    val right = ReleaseVersion.parse(rightVersion) ?: return 0
    return left.compareTo(right)
}
