/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T19 fix round: a MetroLoop 0.1.0 release must be offered over the 14.1.0 build it replaces.
 */

package com.metrolist.shared.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MetroLoopUpdatePolicyTest {
    @Test
    fun version010WithAHigherCodeIsNewerThan1410() {
        assertTrue(isNewerRelease("0.1.0", 157, "14.1.0", 156))
    }

    @Test
    fun theSameOrALowerCodeIsNotNewerWhateverTheName() {
        assertFalse(isNewerRelease("0.1.0", 156, "14.1.0", 156))
        assertFalse(isNewerRelease("99.0.0", 155, "0.1.0", 156))
        assertFalse(isNewerRelease("0.1.0", 157, "0.1.0", 157))
    }

    @Test
    fun aLaterMetroLoopReleaseIsNewer() {
        assertTrue(isNewerRelease("0.1.1", 158, "0.1.0", 157))
    }

    @Test
    fun aReleaseWithoutACodeFallsBackToTheVersionName() {
        assertTrue(isNewerRelease("14.2.0", null, "14.1.0", 156))
        assertFalse(isNewerRelease("0.1.0", null, "14.1.0", 156))
        assertFalse(isNewerRelease("not-a-version", null, "14.1.0", 156))
    }

    @Test
    fun theCodeIsReadFromTheReleaseBody() {
        assertEquals(157, parseReleaseVersionCode("Notes\n\n<!-- metroloop-version-code: 157 -->\n"))
        assertEquals(12, parseReleaseVersionCode("<!--metroloop-version-code:12-->"))
        assertNull(parseReleaseVersionCode("Generated notes only"))
        assertNull(parseReleaseVersionCode(null))
    }

    @Test
    fun releasesSortByCodeWhenBothHaveOne() {
        assertTrue(compareReleases("0.1.0", 157, "14.1.0", 156) > 0)
        assertTrue(compareReleases("0.1.0", null, "14.1.0", null) < 0)
    }
}
