package com.appkiller.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DesiredPolicyTest {

    @Test
    fun defaultPolicyIsEmpty() {
        assertTrue(DesiredPolicy().isEmpty)
        assertTrue(DesiredPolicy(BackgroundMode.DEFAULT, false).isEmpty)
    }

    @Test
    fun nonDefaultPolicyIsNotEmpty() {
        assertFalse(DesiredPolicy(backgroundMode = BackgroundMode.RESTRICTED).isEmpty)
        assertFalse(DesiredPolicy(restrictBackgroundData = true).isEmpty)
        assertFalse(DesiredPolicy(BackgroundMode.UNRESTRICTED, true).isEmpty)
    }

    @Test
    fun modeDriftOnlyForNonDefaultDesiredMode() {
        val restricted = DesiredPolicy(backgroundMode = BackgroundMode.RESTRICTED)
        assertFalse(restricted.modeDrifted(BackgroundMode.RESTRICTED))
        assertTrue(restricted.modeDrifted(BackgroundMode.DEFAULT))
        assertTrue(restricted.modeDrifted(BackgroundMode.UNRESTRICTED))

        val default = DesiredPolicy(restrictBackgroundData = true)
        assertFalse(default.modeDrifted(BackgroundMode.DEFAULT))
        assertFalse(default.modeDrifted(BackgroundMode.RESTRICTED))

        val unrestricted = DesiredPolicy(backgroundMode = BackgroundMode.UNRESTRICTED)
        assertTrue(unrestricted.modeDrifted(BackgroundMode.RESTRICTED))
        assertFalse(unrestricted.modeDrifted(BackgroundMode.UNRESTRICTED))
    }

    @Test
    fun dataDriftOnlyWhenRestrictionWantedAndMissing() {
        val restricted = DesiredPolicy(restrictBackgroundData = true)
        assertTrue(restricted.dataDrifted(currentRestricted = false))
        assertFalse(restricted.dataDrifted(currentRestricted = true))

        val allowed = DesiredPolicy(backgroundMode = BackgroundMode.RESTRICTED)
        assertFalse(allowed.dataDrifted(currentRestricted = false))
        assertFalse(allowed.dataDrifted(currentRestricted = true))
    }
}
